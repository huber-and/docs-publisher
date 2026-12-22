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

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Address of an XWiki page: the wiki, the nested spaces and the page name.
 *
 * XWiki writes such an address as a <em>reference</em>, for example
 * {@code xwiki:Docs.Architecture.WebHome}, in which a backslash escapes the
 * separators. In the REST API the same address is a path with one segment per
 * space. This class holds the unescaped names and converts to both forms.
 *
 * @param wiki   the wiki identifier, {@code xwiki} for the main wiki
 * @param spaces the nested spaces, outermost first, at least one
 * @param name   the page name, {@value #HOME} for a page that can have children
 * @author Andreas Huber
 */
public record XWikiPageRef(String wiki, List<String> spaces, String name) {

	/** Page name of the page that stands for its space. */
	public static final String HOME = "WebHome";

	/**
	 * Validates the names and copies the list of spaces.
	 *
	 * @throws IllegalArgumentException if a name is blank, {@code .} or {@code ..},
	 *                                  or if there is no space
	 */
	public XWikiPageRef {
		spaces = List.copyOf(spaces);
		if (spaces.isEmpty()) {
			throw new IllegalArgumentException("An XWiki page needs at least one space");
		}
		requireName(wiki);
		spaces.forEach(XWikiPageRef::requireName);
		requireName(name);
	}

	/**
	 * Creates the reference of a space's home page.
	 *
	 * @param wiki  the wiki identifier
	 * @param space the space, with dots between nested spaces and a backslash in
	 *              front of a dot that belongs to a name, e.g.
	 *              {@code Docs.Publisher}
	 * @return the home page of the space
	 */
	public static XWikiPageRef ofSpace(final String wiki, final String space) {
		return new XWikiPageRef(wiki, split(space, '.'), HOME);
	}

	/**
	 * Parses an absolute page reference as returned by the REST API.
	 *
	 * @param reference the reference, e.g. {@code xwiki:Docs.v1\.2.WebHome}
	 * @return the parsed reference
	 * @throws IllegalArgumentException if the wiki or the space is missing
	 */
	public static XWikiPageRef parse(final String reference) {
		final var colon = indexOfSeparator(reference, ':', 0);
		if (colon < 0) {
			throw new IllegalArgumentException("Not an absolute page reference: " + reference);
		}
		final var names = split(reference.substring(colon + 1), '.');
		if (names.size() < 2) {
			throw new IllegalArgumentException("Page reference without a space: " + reference);
		}
		return new XWikiPageRef(unescape(reference.substring(0, colon)), names.subList(0, names.size() - 1),
				names.getLast());
	}

	/**
	 * Returns the home page of a space nested in this page's space.
	 *
	 * @param child the unescaped name of the nested space
	 * @return the reference of the nested page
	 */
	public XWikiPageRef child(final String child) {
		final var nested = new ArrayList<>(spaces);
		nested.add(child);
		return new XWikiPageRef(wiki, nested, HOME);
	}

	/**
	 * Tests whether this page lies below another page, at any depth.
	 *
	 * @param ancestor the possible ancestor
	 * @return {@code true} if this is a different page in the ancestor's space or in
	 *         a space nested in it
	 */
	public boolean isBelow(final XWikiPageRef ancestor) {
		return HOME.equals(ancestor.name) && wiki.equals(ancestor.wiki) && !equals(ancestor)
				&& spaces.size() >= ancestor.spaces.size()
				&& spaces.subList(0, ancestor.spaces.size()).equals(ancestor.spaces);
	}

	/**
	 * Returns the escaped reference without the wiki, as used in links between pages
	 * of the same wiki.
	 *
	 * @return the reference, e.g. {@code Docs.v1\.2.WebHome}
	 */
	public String localReference() {
		return spaces.stream().map(XWikiPageRef::escape).collect(Collectors.joining(".")) + "." + escape(name);
	}

	/**
	 * Returns the path of the page in the REST API, relative to {@code /rest}.
	 *
	 * @return the percent-encoded path, starting with a slash
	 */
	public String restPath() {
		return spacePath() + "/pages/" + encode(name);
	}

	/**
	 * Returns the path of the page's space in the REST API, relative to
	 * {@code /rest}.
	 *
	 * @return the percent-encoded path, starting with a slash
	 */
	String spacePath() {
		return "/wikis/" + encode(wiki)
				+ spaces.stream().map(space -> "/spaces/" + encode(space)).collect(Collectors.joining());
	}

	@Override
	public String toString() {
		return escape(wiki) + ":" + localReference();
	}

	/**
	 * Percent-encodes a single path segment.
	 *
	 * @param segment the raw segment
	 * @return the encoded segment, with {@code %20} for a space
	 */
	static String encode(final String segment) {
		return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
	}

	private static void requireName(final String name) {
		// "." and ".." would address a different resource once used as a path segment.
		if (name == null || name.isBlank() || ".".equals(name) || "..".equals(name)) {
			throw new IllegalArgumentException("Not a valid XWiki name: '" + name + "'");
		}
	}

	private static String escape(final String name) {
		return name.replace("\\", "\\\\").replace(".", "\\.").replace(":", "\\:");
	}

	private static String unescape(final String escaped) {
		final var result = new StringBuilder();
		for (var i = 0; i < escaped.length(); i++) {
			if (escaped.charAt(i) == '\\' && i + 1 < escaped.length()) {
				i++;
			}
			result.append(escaped.charAt(i));
		}
		return result.toString();
	}

	private static List<String> split(final String reference, final char separator) {
		final List<String> names = new ArrayList<>();
		var start = 0;
		var end = indexOfSeparator(reference, separator, start);
		while (end >= 0) {
			names.add(unescape(reference.substring(start, end)));
			start = end + 1;
			end = indexOfSeparator(reference, separator, start);
		}
		names.add(unescape(reference.substring(start)));
		return names;
	}

	private static int indexOfSeparator(final String text, final char separator, final int from) {
		for (var i = from; i < text.length(); i++) {
			if (text.charAt(i) == '\\') {
				i++;
			} else if (text.charAt(i) == separator) {
				return i;
			}
		}
		return -1;
	}
}
