/*
 * Copyright 2025-2026 Andreas Huber
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.huber_and.docs.xwiki;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

/** An XWiki that keeps its pages in memory and answers the requests of the client. */
final class FakeXWiki implements AutoCloseable {

	/** A stored page. */
	static final class StoredPage {
		String title;
		String content;
		final Map<String, byte[]> attachments = new TreeMap<>();
	}

	/** The pages by absolute reference. */
	final Map<String, StoredPage> pages = new TreeMap<>();

	/** The pinned pages by the reference of the page above them, null if not supported. */
	Map<String, List<String>> pinned = new TreeMap<>();

	/** The writing requests, e.g. {@code PUT xwiki:Docs.WebHome@a.png}. */
	final List<String> writes = new ArrayList<>();

	/** A page that must not be deleted, as if it belonged to someone else. */
	String undeletable = "";

	/** A page that must not be created or changed. */
	String unwritable = "";

	/** A page someone is editing. */
	String locked = "";

	private final JsonMapper json = JsonMapper.shared();

	private final HttpServer server;

	FakeXWiki() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/rest/wikis/xwiki", this::handle);
		server.start();
	}

	String url() {
		return "http://" + server.getAddress().getAddress().getHostAddress() + ":" + server.getAddress().getPort();
	}

	StoredPage add(final String reference, final String title, final String content) {
		final var page = new StoredPage();
		page.title = title;
		page.content = content;
		pages.put(reference, page);
		return page;
	}

	@Override
	public void close() {
		server.stop(0);
	}

	private void handle(final HttpExchange exchange) throws IOException {
		final var spaces = new ArrayList<String>();
		String name = null;
		String attachment = null;
		var list = "";
		final var parts = exchange.getRequestURI().getRawPath().substring("/rest/wikis/xwiki".length()).split("/");
		for (var i = 1; i < parts.length; i += 2) {
			final var value = i + 1 < parts.length ? URLDecoder.decode(parts[i + 1], StandardCharsets.UTF_8) : null;
			if (value == null) {
				list = parts[i];
			} else {
				switch (parts[i]) {
				case "spaces" -> spaces.add(value);
				case "pages" -> name = value;
				default -> attachment = value;
				}
			}
		}
		final var body = exchange.getRequestBody().readAllBytes();
		exchange.getResponseHeaders().set("XWiki-User", "xwiki:XWiki.publisher");
		if ("pinnedChildPages".equals(list)) {
			pinned(exchange, new XWikiPageRef("xwiki", spaces, XWikiPageRef.HOME).toString(), body);
		} else if (!list.isEmpty()) {
			final var first = String.valueOf(exchange.getRequestURI().getQuery()).startsWith("start=0&");
			respond(exchange, 200, first ? list(list, spaces, name) : "{}");
		} else if (name == null) {
			respond(exchange, 200, "{}");
		} else {
			final var reference = new XWikiPageRef("xwiki", spaces, name).toString();
			if (!"GET".equals(exchange.getRequestMethod())) {
				writes.add(exchange.getRequestMethod() + " " + reference + (attachment == null ? "" : "@" + attachment));
			}
			if (attachment == null) {
				page(exchange, reference, body);
			} else {
				attachment(exchange, pages.get(reference), attachment, body);
			}
		}
	}

	private void pinned(final HttpExchange exchange, final String home, final byte[] body) throws IOException {
		if (pinned == null) {
			respond(exchange, 404, "");
		} else if ("POST".equals(exchange.getRequestMethod())) {
			writes.add("POST " + home);
			pinned.put(home, json.readTree(body).valueStream().map(node -> node.asString()).toList());
			respond(exchange, 202, "");
		} else {
			respond(exchange, 200, json.writeValueAsString(pinned.getOrDefault(home, List.of())));
		}
	}

	private void page(final HttpExchange exchange, final String reference, final byte[] body) throws IOException {
		final var page = pages.get(reference);
		switch (exchange.getRequestMethod()) {
		case "PUT" -> {
			if (reference.equals(unwritable)) {
				respond(exchange, 401, "");
				return;
			}
			if (reference.equals(locked)) {
				respond(exchange, 412, "");
				return;
			}
			final var sent = json.readTree(body);
			final var stored = page == null ? add(reference, null, null) : page;
			stored.title = sent.path("title").asString();
			stored.content = sent.path("content").asString();
			respond(exchange, page == null ? 201 : 202, "");
		}
		case "DELETE" -> {
			if (reference.equals(undeletable)) {
				respond(exchange, 401, "");
			} else {
				respond(exchange, pages.remove(reference) == null ? 404 : 204, "");
			}
		}
		default -> {
			if (page == null) {
				respond(exchange, 404, "");
			} else {
				respond(exchange, 200, json.createObjectNode().put("rawTitle", page.title).put("content", page.content)
						.put("syntax", "xwiki/2.1").put("enforceRequiredRights", true).toString());
			}
		}
		}
	}

	private static void attachment(final HttpExchange exchange, final StoredPage page, final String name,
			final byte[] body) throws IOException {
		switch (exchange.getRequestMethod()) {
		case "PUT" -> respond(exchange, page.attachments.put(name, body) == null ? 201 : 202, "");
		case "DELETE" -> respond(exchange, page.attachments.remove(name) == null ? 404 : 204, "");
		default -> {
			final var content = page.attachments.get(name);
			exchange.sendResponseHeaders(200, content.length);
			exchange.getResponseBody().write(content);
			exchange.close();
		}
		}
	}

	private String list(final String kind, final List<String> spaces, final String name) {
		final var result = json.createObjectNode();
		switch (kind) {
		case "spaces" -> ids(result.putArray("spaces"), pages.keySet().stream()
				.map(id -> id.substring(0, id.lastIndexOf('.'))).collect(Collectors.toCollection(TreeSet::new)));
		case "pages" -> ids(result.putArray("pageSummaries"), pages.keySet().stream()
				.filter(id -> XWikiPageRef.parse(id).spaces().equals(spaces)).toList());
		default -> {
			final var array = result.putArray("attachments");
			pages.get(new XWikiPageRef("xwiki", spaces, name).toString()).attachments.forEach(
					(file, content) -> array.addObject().put("name", file).put("longSize", (long) content.length));
		}
		}
		return result.toString();
	}

	private static void ids(final ArrayNode array, final Collection<String> ids) {
		ids.forEach(id -> array.addObject().put("id", id));
	}

	private static void respond(final HttpExchange exchange, final int status, final String body) throws IOException {
		final var bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
		exchange.getResponseBody().write(bytes);
		exchange.close();
	}
}
