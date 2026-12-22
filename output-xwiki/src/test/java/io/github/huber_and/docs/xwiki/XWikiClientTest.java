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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sun.net.httpserver.HttpServer;

import io.github.huber_and.docs.xwiki.XWikiClient.RemotePage;
import tools.jackson.databind.json.JsonMapper;

/** Tests the client against an HTTP server that replays prepared responses. */
class XWikiClientTest {

	private static final String HOME = "/xwiki/rest/wikis/xwiki/spaces/Docs/pages/WebHome";

	private record Request(String method, String uri, String contentType, String authorization, String body) {
		@Override
		public String toString() {
			return method + " " + uri;
		}
	}

	private record Response(int status, String body, Map<String, String> headers) {
	}

	private final Deque<Response> responses = new ArrayDeque<>();

	private final List<Request> requests = new ArrayList<>();

	private final XWikiPageRef page = XWikiPageRef.ofSpace("xwiki", "Docs");

	private HttpServer server;

	private XWikiClient client;

	@BeforeEach
	void start() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			final var headers = exchange.getRequestHeaders();
			requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
					headers.getFirst("Content-Type"), headers.getFirst("Authorization"),
					new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
			final var next = responses.isEmpty() ? new Response(599, "unexpected request", Map.of())
					: responses.poll();
			next.headers().forEach(exchange.getResponseHeaders()::set);
			final var body = next.body().getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(next.status(), body.length == 0 ? -1 : body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
		client = new XWikiClient(url() + "/xwiki/", "xwiki", "publisher", "test-password");
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private String url() {
		return "http://" + server.getAddress().getAddress().getHostAddress() + ":" + server.getAddress().getPort();
	}

	private void respond(final int status, final String body) {
		responses.add(new Response(status, body, Map.of()));
	}

	private List<String> sent() {
		return requests.stream().map(Request::toString).toList();
	}

	@Test
	void checkLoginAcceptsAnAuthenticatedAnswer() throws Exception {
		responses.add(new Response(200, "{}", Map.of("XWiki-User", "xwiki:XWiki.publisher")));
		client.checkLogin();
		assertEquals(List.of("GET /xwiki/rest/wikis/xwiki"), sent());
		assertEquals("Basic cHVibGlzaGVyOnRlc3QtcGFzc3dvcmQ=", requests.getFirst().authorization());
	}

	@Test
	void checkLoginRejectsAnAnswerGivenToAGuest() {
		respond(200, "{}");
		final var e = assertThrows(XWikiException.class, client::checkLogin);
		assertTrue(e.getMessage().contains("did not accept"), e.getMessage());
	}

	@Test
	void checkLoginReportsAMissingWiki() {
		responses.add(new Response(404, "", Map.of("XWiki-User", "xwiki:XWiki.publisher")));
		final var e = assertThrows(XWikiException.class, client::checkLogin);
		assertTrue(e.getMessage().contains("no wiki 'xwiki'"), e.getMessage());
	}

	@Test
	void redirectIsReportedAndNotFollowed() {
		responses.add(new Response(302, "", Map.of("Location", url() + "/elsewhere")));
		final var e = assertThrows(XWikiException.class, client::checkLogin);
		assertTrue(e.getMessage().contains("/elsewhere"), e.getMessage());
		assertEquals(1, requests.size());
	}

	@Test
	void getPageReadsTheRawTitle() throws Exception {
		respond(200, """
				{"title":"A &amp; B","rawTitle":"A & B","content":"= Ü =\\n","syntax":"xwiki/2.1",
				 "enforceRequiredRights":true}""");
		final var remote = client.getPage(page).orElseThrow();
		assertEquals(new RemotePage("A & B", "= Ü =\n", "xwiki/2.1", true), remote);
		assertEquals(List.of("GET " + HOME), sent());
	}

	@Test
	void getPageIsEmptyForAMissingPage() throws Exception {
		respond(404, "");
		assertEquals(Optional.empty(), client.getPage(page));
	}

	@Test
	void getPageReportsAnHtmlAnswer() {
		respond(200, "<html>login</html>");
		final var e = assertThrows(IOException.class, () -> client.getPage(page));
		assertTrue(e.getMessage().contains("Not a JSON response"), e.getMessage());
	}

	@Test
	void remotePageMatchesOnlyWhenNothingWouldChange() {
		final var remote = new RemotePage("T", "c", "xwiki/2.1", true);
		assertTrue(remote.matches("T", "c"));
		assertFalse(remote.matches("T2", "c"));
		assertFalse(remote.matches("T", "c\n"));
		assertFalse(new RemotePage("T", "c", "markdown/1.2", true).matches("T", "c"));
		assertFalse(new RemotePage("T", "c", "xwiki/2.1", false).matches("T", "c"));
	}

	@Test
	void putPageSendsJsonWithSyntaxAndEnforcedRights() throws Exception {
		respond(201, "{}");
		client.putPage(page, "Ü \"$x\"", "a\nb");
		final var request = requests.getFirst();
		assertEquals("PUT " + HOME, request.toString());
		assertEquals("application/json", request.contentType());
		final var body = JsonMapper.shared().readTree(request.body());
		assertEquals("Ü \"$x\"", body.path("title").asString());
		assertEquals("a\nb", body.path("content").asString());
		assertEquals("xwiki/2.1", body.path("syntax").asString());
		assertTrue(body.path("enforceRequiredRights").asBoolean());
	}

	@Test
	void putPageRejectsATitleXWikiCannotStore() throws Exception {
		respond(202, "");
		client.putPage(page, "x".repeat(768), "");
		final var tooLong = "x".repeat(769);
		assertThrows(IllegalArgumentException.class, () -> client.putPage(page, tooLong, ""));
		assertEquals(1, requests.size());
	}

	@Test
	void missingRightsAreReportedWithoutRetry() {
		respond(401, "");
		final var e = assertThrows(XWikiException.class, () -> client.putPage(page, "T", "c"));
		assertEquals(401, e.getStatus());
		assertTrue(e.getMessage().contains("lacks the right"), e.getMessage());
		assertFalse(e.getMessage().contains("test-password"));
		assertEquals(1, requests.size());
	}

	@Test
	void serverErrorIsRetriedOnce() throws Exception {
		respond(503, "busy");
		respond(202, "");
		client.putPage(page, "T", "c");
		assertEquals(2, requests.size());

		respond(500, "first");
		respond(500, "second");
		final var e = assertThrows(XWikiException.class, () -> client.putPage(page, "T", "c"));
		assertTrue(e.getMessage().endsWith("returned 500: second"), e.getMessage());
	}

	@Test
	void connectionFailureNamesTheRequest() {
		server.stop(0);
		final var e = assertThrows(IOException.class, () -> client.getPage(page));
		assertTrue(e.getMessage().startsWith("GET " + url() + HOME), e.getMessage());
	}

	@Test
	void deletePageTellsWhetherThePageExisted() throws Exception {
		respond(204, "");
		respond(404, "");
		assertTrue(client.deletePage(page));
		assertFalse(client.deletePage(page));
		assertEquals(List.of("DELETE " + HOME, "DELETE " + HOME), sent());
	}

	@Test
	void findPagesBelowFollowsPagingAndSkipsOtherSpaces() throws Exception {
		respond(200, """
				{"spaces":[{"id":"xwiki:Docs"},{"id":"xwiki:Docs2"}]}""");
		respond(200, """
				{"spaces":[{"id":"xwiki:Docs.gone.v1\\\\.2"}]}""");
		respond(200, "{\"spaces\":[]}");
		respond(200, """
				{"pageSummaries":[{"id":"xwiki:Docs.WebHome"},{"id":"xwiki:Docs.Terminal"}]}""");
		respond(200, "{\"pageSummaries\":[]}");
		respond(200, """
				{"pageSummaries":[{"id":"xwiki:Docs.gone.v1\\\\.2.WebHome"}]}""");
		respond(200, "{\"pageSummaries\":[]}");

		assertEquals(List.of(new XWikiPageRef("xwiki", List.of("Docs"), "Terminal"), page.child("gone").child("v1.2")),
				client.findPagesBelow(page));
		final var base = "GET /xwiki/rest/wikis/xwiki/spaces";
		assertEquals(List.of(base + "?start=0&number=100", base + "?start=2&number=100", base + "?start=3&number=100",
				base + "/Docs/pages?start=0&number=100", base + "/Docs/pages?start=2&number=100",
				base + "/Docs/spaces/gone/spaces/v1.2/pages?start=0&number=100",
				base + "/Docs/spaces/gone/spaces/v1.2/pages?start=1&number=100"), sent());
	}

	@Test
	void getAttachmentsReturnsSizesByName() throws Exception {
		respond(200, """
				{"attachments":[{"name":"a bü.png","size":3,"longSize":3},{"name":"b.pdf","longSize":5000000000}]}""");
		respond(200, "{\"attachments\":[]}");
		assertEquals(Map.of("a bü.png", 3L, "b.pdf", 5_000_000_000L), client.getAttachments(page));
	}

	@Test
	void attachmentIsUploadedHashedAndDeleted(@TempDir final Path dir) throws Exception {
		final var file = Files.writeString(dir.resolve("local.png"), "abc");
		respond(201, "{}");
		client.putAttachment(page, "a bü.png", file);
		assertEquals("abc", requests.getFirst().body());
		assertEquals("application/octet-stream", requests.getFirst().contentType());

		respond(200, "abc");
		assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
				client.getAttachmentHash(page, "a bü.png"));
		respond(204, "");
		assertTrue(client.deleteAttachment(page, "a bü.png"));

		final var path = " " + HOME + "/attachments/a%20b%C3%BC.png";
		assertEquals(List.of("PUT" + path, "GET" + path, "DELETE" + path), sent());
	}

	@Test
	void missingAttachmentIsNotHashed() {
		respond(404, "");
		assertEquals(404,
				assertThrows(XWikiException.class, () -> client.getAttachmentHash(page, "x.png")).getStatus());
	}

	@Test
	void invalidSettingsAreRejected() {
		assertThrows(IllegalArgumentException.class, () -> new XWikiClient(null, "xwiki", "u", "p"));
		assertThrows(IllegalArgumentException.class, () -> new XWikiClient("wiki.example.org", "xwiki", "u", "p"));
		assertThrows(IllegalArgumentException.class, () -> new XWikiClient("https://x.example", "xwiki", "u", null));
	}
}
