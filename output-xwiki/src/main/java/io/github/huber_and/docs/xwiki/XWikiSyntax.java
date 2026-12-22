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

import java.util.regex.Pattern;

/**
 * Escaping rules of the {@code xwiki/2.1} syntax.
 *
 * @author Andreas Huber
 */
final class XWikiSyntax {

	/** Characters that only mean something in pairs, such as {@code **} or {@code [[}. */
	private static final String PAIRED = "*/_-#^{}[]()\\>=!";

	/** Characters that additionally mean something at the start of a line. */
	private static final String LINE_START = PAIRED + ":;";

	/**
	 * A colon that may turn the word before it into a link or an image, as in
	 * {@code image:x}. At the end of the text, the markup behind it would be the target.
	 */
	private static final Pattern SCHEME = Pattern.compile("(?<=[\\p{Alnum}]):(?=\\S|$)");

	/** Text at the start of a block that would begin a numbered list. */
	private static final Pattern NUMBERED = Pattern.compile("^(?=\\d+\\.)");

	private XWikiSyntax() {
	}

	/**
	 * Escapes text so that XWiki shows it literally.
	 *
	 * A character that is only special in pairs is escaped when it is doubled, and
	 * at both ends of the text, where it could pair up with the markup around it.
	 * Commas are only escaped when doubled, because they so often follow markup; the
	 * caller has to look after {@code ,,} itself.
	 *
	 * @param text the literal text, without line breaks
	 * @return the escaped text
	 */
	static String escape(final String text) {
		final var numbered = NUMBERED.matcher(text).find();
		final var result = new StringBuilder(numbered ? "~" : "");
		final var schemes = SCHEME.matcher(text);
		final var last = text.length() - 1;
		for (var i = 0; i <= last; i++) {
			final var c = text.charAt(i);
			final boolean special;
			if (c == '~' || c == '|') {
				special = true;
			} else if (i == 0) {
				special = LINE_START.indexOf(c) >= 0 || text.startsWith(",,");
			} else if (c == ':') {
				special = schemes.find(i) && schemes.start() == i;
			} else {
				final var doubled = text.charAt(i - 1) == c || i < last && text.charAt(i + 1) == c;
				special = PAIRED.indexOf(c) >= 0 && (doubled || i == last) || c == ',' && doubled;
			}
			// "(%" opens parameters although the characters differ.
			if (special || c == '(' && text.startsWith("(%", i)) {
				result.append('~');
			}
			result.append(c);
		}
		return result.toString();
	}

	/**
	 * Escapes a value for use between double quotes in macro, link or block
	 * parameters.
	 *
	 * @param value the literal value
	 * @return the escaped value, on a single line
	 */
	static String parameter(final String value) {
		return value.replaceAll("\\s+", " ").replace("~", "~~").replace("\"", "~\"").replace("]", "~]")
				.replace("|", "~|").replace("}", "~}").replace("%", "~%");
	}

	/**
	 * Escapes inline markup for use as the label of a link or image.
	 *
	 * XWiki first removes one level of escaping to find the end of the label and then
	 * parses the rest as wiki syntax.
	 *
	 * @param markup inline markup in which text is already escaped
	 * @return the escaped label
	 */
	static String label(final String markup) {
		return markup.replaceAll("[~\\[\\]>|]", "~$0");
	}

	/**
	 * Escapes a page, attachment or image reference for use inside {@code [[...]]}.
	 *
	 * @param reference the reference
	 * @return the escaped reference
	 */
	static String reference(final String reference) {
		return reference.replace("~", "~~").replace("]", "~]").replace(">", "~>").replace("|", "~|");
	}
}
