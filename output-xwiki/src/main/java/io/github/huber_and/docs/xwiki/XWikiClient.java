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
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import org.apache.commons.lang3.StringUtils;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Minimal client for the parts of the XWiki REST API that publishing needs.
 *
 * Reads, writes and deletes pages and attachments of one wiki. It knows nothing
 * about the local documentation; deciding what has to change is up to the caller.
 *
 * @author Andreas Huber
 */
@Slf4j
public class XWikiClient {

	/** The syntax pages are written in. */
	public static final String SYNTAX = "xwiki/2.1";

	/** Longest title XWiki can store; a longer one is answered with status 500. */
	static final int MAX_TITLE_LENGTH = 768;

	/** Response header naming the authenticated user, absent for a guest. */
	private static final String USER_HEADER = "XWiki-User";

	private static final String PINNED_PAGES = "/pinnedChildPages";

	private static final String JSON = "application/json";

	private static final String BINARY = "application/octet-stream";

	/** Number of entries requested at once from the paged lists. */
	private static final int PAGE_SIZE = 100;

	private static final int MAX_ATTEMPTS = 2;

	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);

	private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

	private final String restUrl;

	private final String wiki;

	private final String authorization;

	private final HttpClient http;

	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * A page as stored in XWiki.
	 *
	 * @param title          the title as entered, not the rendered one
	 * @param content        the source text
	 * @param syntax         the syntax of {@code content}
	 * @param rightsEnforced whether the page runs no scripts even if its author may
	 */
	public record RemotePage(String title, String content, String syntax, boolean rightsEnforced) {

		/**
		 * Tests whether writing the given title and content would change nothing.
		 *
		 * @param newTitle   the title to be published
		 * @param newContent the content to be published
		 * @return {@code true} if the page is up to date
		 */
		public boolean matches(final String newTitle, final String newContent) {
			return rightsEnforced && SYNTAX.equals(syntax) && newTitle.equals(title) && newContent.equals(content);
		}
	}

	/**
	 * Creates a client for one wiki.
	 *
	 * @param url      the base URL of the XWiki instance, e.g.
	 *                 {@code https://wiki.example.org/xwiki}
	 * @param wiki     the wiki identifier, {@code xwiki} for the main wiki
	 * @param username the user name
	 * @param password the password
	 * @throws IllegalArgumentException if the URL or the credentials are missing or
	 *                                  the URL is not an HTTP URL
	 */
	public XWikiClient(final String url, final String wiki, final String username, final String password) {
		if (url == null || !url.matches("(?i)https?://.+")) {
			throw new IllegalArgumentException("The XWiki URL must start with http:// or https://");
		}
		if (StringUtils.isAnyBlank(username, password)) {
			throw new IllegalArgumentException("XWiki needs a username and a password");
		}
		this.restUrl = StringUtils.stripEnd(url, "/") + "/rest";
		this.wiki = wiki;
		this.authorization = "Basic "
				+ Base64.getEncoder().encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
		// Redirects are not followed: the credentials would be sent along to wherever they point.
		this.http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(CONNECT_TIMEOUT)
				.followRedirects(HttpClient.Redirect.NEVER).build();
	}

	/**
	 * Checks that the wiki exists and accepts the credentials.
	 *
	 * Needed because XWiki does not reject wrong credentials on a read: it answers
	 * as if a guest had asked.
	 *
	 * @throws IOException          if the wiki does not exist or the login fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	public void checkLogin() throws IOException, InterruptedException {
		final var path = "/wikis/" + XWikiPageRef.encode(wiki);
		final var response = send(request(path).GET(), discardingOnSuccess());
		final var status = response.statusCode();
		if (status == 404) {
			throw new XWikiException(status, "There is no wiki '" + wiki + "' at " + restUrl);
		}
		final var guest = response.headers().firstValue(USER_HEADER).isEmpty();
		if (guest && (status == 200 || status == 401 || status == 403)) {
			throw new XWikiException(status, "XWiki did not accept the username and password");
		}
		require(response, 200);
	}

	/**
	 * Reads a page.
	 *
	 * @param page the page
	 * @return the page, or empty if it does not exist
	 * @throws IOException          if the request fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	public Optional<RemotePage> getPage(final XWikiPageRef page) throws IOException, InterruptedException {
		final var response = send(request(page.restPath()).GET(), text());
		if (response.statusCode() == 404) {
			return Optional.empty();
		}
		require(response, 200);
		final var node = parse(response);
		return Optional.of(new RemotePage(node.path("rawTitle").asString(""), node.path("content").asString(""),
				node.path("syntax").asString(""), node.path("enforceRequiredRights").asBoolean(false)));
	}

	/**
	 * Creates a page or replaces its title and content.
	 *
	 * The page is stored with enforced rights, so XWiki does not run scripts in it.
	 * Otherwise a title such as {@code $doc.fullName} would be evaluated when the
	 * publishing user has script rights.
	 *
	 * @param page    the page
	 * @param title   the title, at most {@value #MAX_TITLE_LENGTH} characters
	 * @param content the content in {@value #SYNTAX}
	 * @throws IllegalArgumentException if the title is too long
	 * @throws IOException              if the request fails
	 * @throws InterruptedException     if the thread is interrupted
	 */
	public void putPage(final XWikiPageRef page, final String title, final String content)
			throws IOException, InterruptedException {
		if (title.codePointCount(0, title.length()) > MAX_TITLE_LENGTH) {
			throw new IllegalArgumentException("The title of " + page + " is longer than " + MAX_TITLE_LENGTH
					+ " characters");
		}
		final var body = json.createObjectNode().put("title", title).put("content", content).put("syntax", SYNTAX)
				.put("enforceRequiredRights", true);
		final var response = send(request(page.restPath()).header("Content-Type", JSON)
				.PUT(BodyPublishers.ofString(json.writeValueAsString(body))), discardingOnSuccess());
		require(response, 201, 202);
	}

	/**
	 * Moves a page to the recycle bin. Pages below it stay.
	 *
	 * @param page the page
	 * @return {@code false} if the page did not exist
	 * @throws IOException          if the request fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	public boolean deletePage(final XWikiPageRef page) throws IOException, InterruptedException {
		return delete(page.restPath());
	}

	/**
	 * Finds all pages below a page, at any depth.
	 *
	 * Goes through the list of spaces rather than the children of each page, because
	 * the latter leaves out pages whose parent page does not exist.
	 *
	 * @param root the home page of a space
	 * @return the pages below {@code root}, without {@code root} itself
	 * @throws IOException          if a request fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	public List<XWikiPageRef> findPagesBelow(final XWikiPageRef root) throws IOException, InterruptedException {
		final List<XWikiPageRef> homes = new ArrayList<>();
		forEach("/wikis/" + XWikiPageRef.encode(wiki) + "/spaces", "spaces", space -> {
			// The id of a space is a reference without a page name.
			final var home = XWikiPageRef.parse(space.path("id").asString() + "." + XWikiPageRef.HOME);
			if (home.equals(root) || home.isBelow(root)) {
				homes.add(home);
			}
		});
		final List<XWikiPageRef> result = new ArrayList<>();
		for (final XWikiPageRef home : homes) {
			forEach(home.spacePath() + "/pages", "pageSummaries", summary -> {
				final var page = XWikiPageRef.parse(summary.path("id").asString());
				if (page.isBelow(root)) {
					result.add(page);
				}
			});
		}
		return result;
	}

	/**
	 * Reads which child pages are pinned, that is, shown first and in this order in
	 * the navigation. XWiki sorts all other child pages by title.
	 *
	 * @param home the home page of the space holding the child pages
	 * @return the pinned pages in order, or empty if this version of XWiki does not
	 *         offer pinning through the REST API (added in 16.4.7, 16.10.5 and 17.2)
	 * @throws IOException          if the request fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	public Optional<List<XWikiPageRef>> getPinnedPages(final XWikiPageRef home)
			throws IOException, InterruptedException {
		final var response = send(request(home.spacePath() + PINNED_PAGES).GET(), text());
		if (response.statusCode() == 404) {
			return Optional.empty();
		}
		require(response, 200);
		final List<XWikiPageRef> result = new ArrayList<>();
		parse(response).forEach(reference -> result.add(XWikiPageRef.parse(reference.asString())));
		return Optional.of(result);
	}

	/**
	 * Replaces the pinned child pages.
	 *
	 * @param home     the home page of the space holding the child pages
	 * @param children the child pages in the order they should be shown
	 * @throws IOException          if the request fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	public void setPinnedPages(final XWikiPageRef home, final List<XWikiPageRef> children)
			throws IOException, InterruptedException {
		final var body = json.writeValueAsString(children.stream().map(XWikiPageRef::toString).toList());
		final var response = send(request(home.spacePath() + PINNED_PAGES).header("Content-Type", JSON)
				.POST(BodyPublishers.ofString(body)), discardingOnSuccess());
		require(response, 202);
	}

	/**
	 * Lists the attachments of a page.
	 *
	 * @param page the page
	 * @return the size in bytes by file name
	 * @throws IOException          if the request fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	public Map<String, Long> getAttachments(final XWikiPageRef page) throws IOException, InterruptedException {
		final Map<String, Long> result = new LinkedHashMap<>();
		forEach(page.restPath() + "/attachments", "attachments", attachment -> result
				.put(attachment.path("name").asString(), attachment.path("longSize").asLong(-1)));
		return result;
	}

	/**
	 * Downloads an attachment and computes its hash.
	 *
	 * @param page     the page
	 * @param fileName the name of the attachment
	 * @return the SHA-256 hash as a lowercase hex string
	 * @throws IOException          if the request fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	public String getAttachmentHash(final XWikiPageRef page, final String fileName)
			throws IOException, InterruptedException {
		final var response = send(request(attachmentPath(page, fileName)).setHeader("Accept", "*/*").GET(),
				BodyHandlers.ofInputStream());
		try (var body = response.body()) {
			if (response.statusCode() != 200) {
				throw failure(response, new String(body.readNBytes(1000), StandardCharsets.UTF_8));
			}
			return sha256(body);
		}
	}

	/**
	 * Uploads an attachment, creating it or adding a new version.
	 *
	 * @param page     the page, which must exist
	 * @param fileName the name of the attachment
	 * @param source   the local file
	 * @throws IOException          if the file cannot be read or the request fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	public void putAttachment(final XWikiPageRef page, final String fileName, final Path source)
			throws IOException, InterruptedException {
		final BodyPublisher body = BodyPublishers.ofFile(source);
		final var response = send(request(attachmentPath(page, fileName)).header("Content-Type", BINARY).PUT(body),
				discardingOnSuccess());
		require(response, 201, 202);
	}

	/**
	 * Deletes an attachment.
	 *
	 * @param page     the page
	 * @param fileName the name of the attachment
	 * @return {@code false} if the attachment did not exist
	 * @throws IOException          if the request fails
	 * @throws InterruptedException if the thread is interrupted
	 */
	public boolean deleteAttachment(final XWikiPageRef page, final String fileName)
			throws IOException, InterruptedException {
		return delete(attachmentPath(page, fileName));
	}

	/**
	 * Computes the SHA-256 hash of a stream without holding it in memory.
	 *
	 * @param source the stream, read to its end but not closed
	 * @return the hash as a lowercase hex string
	 * @throws IOException if reading fails
	 */
	static String sha256(final InputStream source) throws IOException {
		try {
			final var digest = MessageDigest.getInstance("SHA-256");
			new DigestInputStream(source, digest).transferTo(OutputStream.nullOutputStream());
			return HexFormat.of().formatHex(digest.digest());
		} catch (final NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 not available", e);
		}
	}

	private static String attachmentPath(final XWikiPageRef page, final String fileName) {
		return page.restPath() + "/attachments/" + XWikiPageRef.encode(fileName);
	}

	private boolean delete(final String path) throws IOException, InterruptedException {
		final var response = send(request(path).DELETE(), discardingOnSuccess());
		if (response.statusCode() == 404) {
			return false;
		}
		require(response, 204);
		return true;
	}

	/** Passes every entry of a paged list to {@code action}. */
	private void forEach(final String path, final String field, final Consumer<JsonNode> action)
			throws IOException, InterruptedException {
		var start = 0;
		while (true) {
			final var response = send(request(path + "?start=" + start + "&number=" + PAGE_SIZE).GET(), text());
			require(response, 200);
			final var entries = parse(response).path(field);
			entries.forEach(action);
			// Only an empty page ends the list: the server may return fewer entries than asked for.
			if (entries.isEmpty()) {
				return;
			}
			start += entries.size();
		}
	}

	private HttpRequest.Builder request(final String path) {
		return HttpRequest.newBuilder(URI.create(restUrl + path)).timeout(REQUEST_TIMEOUT)
				.header("Authorization", authorization).header("Accept", JSON);
	}

	/**
	 * Sends a request and repeats it once after a connection problem or a server
	 * error. All requests of this client can safely be repeated.
	 */
	private <T> HttpResponse<T> send(final HttpRequest.Builder builder, final BodyHandler<T> handler)
			throws IOException, InterruptedException {
		final var request = builder.build();
		for (var attempt = 1;; attempt++) {
			try {
				final var response = http.send(request, handler);
				log.debug("{} {} -> {}", request.method(), request.uri(), response.statusCode());
				if (response.statusCode() < 500 || attempt == MAX_ATTEMPTS) {
					return response;
				}
				if (response.body() instanceof final InputStream body) {
					body.close();
				}
			} catch (final IOException e) {
				if (attempt == MAX_ATTEMPTS) {
					throw new IOException(request.method() + " " + request.uri() + " failed: " + e, e);
				}
			}
		}
	}

	private static BodyHandler<String> text() {
		return BodyHandlers.ofString(StandardCharsets.UTF_8);
	}

	/** Keeps the body of an error for the message; a success body is of no interest. */
	private static BodyHandler<String> discardingOnSuccess() {
		return info -> info.statusCode() < 300 ? HttpResponse.BodySubscribers.replacing("")
				: HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
	}

	private JsonNode parse(final HttpResponse<String> response) throws IOException {
		try {
			return json.readTree(response.body());
		} catch (final JacksonException e) {
			throw new IOException("Not a JSON response from " + response.uri() + ", is the XWiki URL correct?", e);
		}
	}

	private static void require(final HttpResponse<String> response, final int... expected) throws XWikiException {
		for (final int status : expected) {
			if (response.statusCode() == status) {
				return;
			}
		}
		throw failure(response, response.body());
	}

	private static XWikiException failure(final HttpResponse<?> response, final String body) {
		final var status = response.statusCode();
		final var hint = switch (status) {
		case 401, 403 -> "the user lacks the right to do this";
		case XWikiException.LOCKED -> "the page is locked, someone is editing it";
		case 301, 302, 303, 307, 308 -> "redirected to " + response.headers().firstValue("Location").orElse("?")
				+ ", check the XWiki URL";
		default -> StringUtils.abbreviate(StringUtils.normalizeSpace(body), 200);
		};
		return new XWikiException(status, response.request().method() + " " + response.uri() + " returned " + status
				+ (hint.isBlank() ? "" : ": " + hint));
	}
}
