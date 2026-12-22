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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import io.github.huber_and.docs.Attachment;
import io.github.huber_and.docs.Page;
import io.github.huber_and.docs.transformer.LinkResolver;
import io.github.huber_and.docs.transformer.LinkResolver.LinkTarget;
import io.github.huber_and.docs.transformer.Transformer;
import io.github.huber_and.docs.util.SafePaths;
import lombok.extern.slf4j.Slf4j;

/**
 * Transformer that converts HTML content to {@code xwiki/2.1} source.
 *
 * Walks the HTML and writes the matching wiki markup, block by block. All text is
 * escaped, and no HTML from the source is passed through: an element without a
 * counterpart in the wiki syntax is reduced to its text.
 *
 * @author Andreas Huber
 */
@Slf4j
public class XWikiTransformer implements Transformer {

	/**
	 * Languages accepted as {@code language} parameter of the code macro. Unknown
	 * values are dropped.
	 */
	private static final Set<String> CODE_LANGUAGES = Set.of("bash", "c", "cpp", "csharp", "css", "diff", "docker",
			"dockerfile", "go", "groovy", "haskell", "html", "http", "ini", "java", "javascript", "js", "json",
			"kotlin", "perl", "php", "powershell", "properties", "python", "ruby", "rust", "scala", "sh", "shell",
			"sql", "swift", "toml", "ts", "typescript", "xml", "yaml", "yml");

	/** Maps the Asciidoctor admonition types onto the XWiki message macros. */
	private static final Map<String, String> ADMONITION_MACROS = Map.of("note", "info", "tip", "info", "warning",
			"warning", "caution", "warning", "important", "error");

	/**
	 * Macro tags of our own macros. The content of a macro cannot be escaped, so code
	 * containing one of these would end the macro around it.
	 */
	private static final Pattern MACRO_TAG = Pattern
			.compile("\\{\\{\\s*/?\\s*(?:code|html|info|warning|error)\\b", Pattern.CASE_INSENSITIVE);

	/** Schemes a link may use. Leaves out {@code javascript:} and the like. */
	private static final Pattern SAFE_LINK = Pattern.compile("(?i)(?:https?:|ftp:|mailto:|//).*");

	private static final Pattern WEB_URL = Pattern.compile("(?i)(?:https?:)?//.*");

	private static final Pattern IMG_SIZE = Pattern.compile("[0-9]+(?:px|%)?");

	private static final Pattern LIST_START = Pattern.compile("[0-9]+");

	/** CSS list styles by the class Asciidoctor puts on an ordered list. */
	private static final Map<String, String> LIST_STYLES = Map.of("loweralpha", "lower-alpha", "upperalpha",
			"upper-alpha", "lowerroman", "lower-roman", "upperroman", "upper-roman", "lowergreek", "lower-greek");

	private static final Set<String> BLOCKS = Set.of("address", "article", "aside", "blockquote", "center", "details",
			"div", "dl", "figure", "footer", "h1", "h2", "h3", "h4", "h5", "h6", "header", "hr", "main", "nav", "ol",
			"p", "pre", "section", "table", "ul");

	/** Elements whose text is not meant to be read. */
	private static final Set<String> DROPPED = Set.of("script", "style", "svg", "object", "embed", "iframe",
			"template", "noscript");

	/** Markup that is written in front of and behind the content of an inline element. */
	private static final Map<String, String> INLINE_MARKS = Map.ofEntries(Map.entry("strong", "**"),
			Map.entry("b", "**"), Map.entry("em", "//"), Map.entry("code", "##"), Map.entry("tt", "##"),
			Map.entry("kbd", "##"), Map.entry("samp", "##"), Map.entry("del", "--"), Map.entry("s", "--"),
			Map.entry("ins", "__"), Map.entry("u", "__"), Map.entry("sup", "^^"), Map.entry("sub", ",,"));

	/** Resolves hrefs to pages, anchors and files. */
	private final LinkResolver resolver;

	/** Maps the source file of a published page to its address in the wiki. */
	private final Function<Path, XWikiPageRef> pageRefs;

	/**
	 * Creates a transformer.
	 *
	 * @param resolver the link index built for this publish run
	 * @param pageRefs maps the source file of a published page to its address in the
	 *                 wiki, or to null if the page has none
	 */
	public XWikiTransformer(final LinkResolver resolver, final Function<Path, XWikiPageRef> pageRefs) {
		this.resolver = resolver;
		this.pageRefs = pageRefs;
	}

	/**
	 * Transforms page content to {@code xwiki/2.1}.
	 *
	 * The page title is left out because XWiki shows the title of the page itself.
	 *
	 * @param page    the page being transformed
	 * @param content the HTML content to transform, not modified
	 * @return the wiki source and the attachments it refers to
	 */
	@Override
	public Result transform(final Page page, final Element content) {
		log.info("Transform Page {} from {}", page.getTitle(), page.getSource());
		final var result = new Result();
		final var body = content.clone();
		final var title = body.selectFirst("h1.page");
		if (title != null) {
			title.remove();
		}
		body.removeAttr("id");
		result.setContent(join(new Conversion(page, result).blocks(body.childNodes())));
		return result;
	}

	private static String join(final Collection<String> blocks) {
		return String.join("\n\n", blocks);
	}

	private static String group(final String parameters, final Collection<String> blocks) {
		return parameters + (parameters.isEmpty() ? "" : "\n") + "(((\n" + join(blocks) + "\n)))";
	}

	private static String macro(final String name, final String parameters, final String content) {
		return "{{" + name + parameters + "}}\n" + content + "\n{{/" + name + "}}";
	}

	private static String param(final String name, final String value) {
		return " " + name + "=\"" + XWikiSyntax.parameter(value) + "\"";
	}

	private static boolean isBlock(final Node node) {
		return node instanceof final Element element && BLOCKS.contains(element.normalName());
	}

	/** Tests for the empty link Antora puts next to every heading. */
	private static boolean isSectionAnchor(final Element link) {
		return link.attr("href").startsWith("#") && link.text().isBlank() && link.selectFirst("img") == null;
	}

	/** The conversion of a single page. */
	private final class Conversion {

		private final Page page;

		private final Result result;

		/** Set while converting a heading, which any unescaped {@code =} would end. */
		private boolean inHeading;

		Conversion(final Page page, final Result result) {
			this.page = page;
			this.result = result;
		}

		/**
		 * Converts nodes to blocks. Inline content between block elements becomes a
		 * paragraph of its own.
		 */
		List<String> blocks(final Collection<Node> nodes) {
			final List<String> blocks = new ArrayList<>();
			final List<Node> pending = new ArrayList<>();
			for (final Node node : nodes) {
				if (isBlock(node)) {
					addParagraph(blocks, pending);
					addBlock(blocks, (Element) node);
				} else {
					pending.add(node);
				}
			}
			addParagraph(blocks, pending);
			return blocks;
		}

		private void addParagraph(final List<String> blocks, final List<Node> inline) {
			final var text = inline(inline);
			if (!text.isEmpty()) {
				blocks.add(text);
			}
			inline.clear();
		}

		private void addBlock(final List<String> blocks, final Element element) {
			final var id = element.id();
			if (StringUtils.isNotBlank(id)) {
				blocks.add(anchor(id));
			}
			switch (element.normalName()) {
			case "h1", "h2", "h3", "h4", "h5", "h6" -> addHeading(blocks, element);
			case "ul", "ol" -> addList(blocks, element);
			case "dl" -> addDefinitions(blocks, element);
			case "table" -> addTable(blocks, element);
			case "pre" -> addPreformatted(blocks, element);
			case "blockquote" -> blocks.add(group("(% class=\"blockquote\" style=\"border-left: 4px solid #ccc;"
					+ " padding-left: 1em;\" %)", blocks(element.childNodes())));
			case "details" -> addDetails(blocks, element);
			case "hr" -> {
				blocks.add("----");
				// The XML parser puts whatever follows an unclosed <hr> inside it.
				blocks.addAll(blocks(element.childNodes()));
			}
			case "div" -> addDiv(blocks, element);
			default -> blocks.addAll(blocks(element.childNodes()));
			}
		}

		private void addDiv(final List<String> blocks, final Element div) {
			if (div.hasClass("admonitionblock")) {
				addAdmonition(blocks, div);
			} else if (div.hasClass("imageblock")) {
				addImageBlock(blocks, div);
			} else if (div.hasClass("title")) {
				addTitle(blocks, div);
			} else if (div.hasClass("exampleblock") || div.hasClass("sidebarblock")) {
				final var content = blocks(div.childNodes());
				if (!content.isEmpty()) {
					blocks.add(group("(% class=\"box\" %)", content));
				}
			} else {
				blocks.addAll(blocks(div.childNodes()));
			}
		}

		/** Adds the title of a block such as a listing as a bold line. */
		private void addTitle(final List<String> blocks, final Element title) {
			final var text = inline(title.childNodes(), Set.of("**"));
			if (!text.isEmpty()) {
				blocks.add("**" + text + "**");
			}
		}

		private void addHeading(final List<String> blocks, final Element heading) {
			inHeading = true;
			final var text = inline(heading.childNodes());
			inHeading = false;
			if (!text.isEmpty()) {
				final var marks = "=".repeat(heading.normalName().charAt(1) - '0');
				blocks.add(marks + " " + text + " " + marks);
			}
		}

		private void addDetails(final List<String> blocks, final Element details) {
			final var summary = details.selectFirst("> summary");
			if (summary != null) {
				addTitle(blocks, summary);
				summary.remove();
			}
			final var content = blocks(details.childNodes());
			if (!content.isEmpty()) {
				blocks.add(group("(% class=\"box\" %)", content));
			}
		}

		/**
		 * Converts an admonition, a table with an icon and a content cell whose content
		 * may start with a title. An unknown type keeps its content.
		 */
		private void addAdmonition(final List<String> blocks, final Element block) {
			final var cell = block.selectFirst("td.content");
			final var macro = block.classNames().stream().map(c -> ADMONITION_MACROS.get(c.toLowerCase(Locale.ROOT)))
					.filter(m -> m != null).findFirst().orElse(null);
			if (cell == null || macro == null) {
				log.warn("Keeping only the content of admonition '{}' on page {}", block.className(), page.getTitle());
				blocks.addAll(blocks((cell == null ? block : cell).childNodes()));
				return;
			}
			var parameters = "";
			final var title = cell.selectFirst("> div.title");
			if (title != null) {
				title.remove();
				// The macro parses its title as wiki syntax, hence escaped twice.
				parameters = param("title", XWikiSyntax.escape(title.text()));
			}
			blocks.add(macro(macro, parameters, join(blocks(cell.childNodes()))));
		}

		/** Converts an image block; a plain image gets its title as the caption. */
		private void addImageBlock(final List<String> blocks, final Element block) {
			final var title = block.selectFirst("> div.title");
			final var image = block.selectFirst("img");
			if (title == null || image == null || block.selectFirst("a[href] img") != null) {
				blocks.addAll(blocks(block.childNodes()));
				return;
			}
			final var markup = image(image);
			final var caption = inline(title.childNodes());
			if (markup.startsWith("[[") && !caption.isEmpty()) {
				blocks.add("[[" + XWikiSyntax.label(caption) + ">>" + markup.substring(2));
			} else {
				blocks.addAll(blocks(block.childNodes()));
			}
		}

		private void addPreformatted(final List<String> blocks, final Element pre) {
			final var code = pre.selectFirst("> code");
			if (code == null && pre.hasClass("content") && pre.parents().is(".verseblock")) {
				blocks.add(String.join("\\\\", pre.wholeText().strip().lines()
						.map(line -> XWikiSyntax.escape(line.strip())).toList()));
				return;
			}
			final var text = StringUtils.stripEnd((code != null ? code : pre).wholeText().replace("\r\n", "\n"), null)
					.replaceFirst("^(?:[ \\t]*\\n)+", "");
			if (MACRO_TAG.matcher(text).find()) {
				// Written with entities, since macro content has no escape character.
				blocks.add("{{html clean=\"true\"}}<pre class=\"box\">" + text.replace("&", "&amp;")
						.replace("<", "&lt;").replace(">", "&gt;").replace("{", "&#123;") + "</pre>{{/html}}");
				return;
			}
			blocks.add(macro("code", param("language", language(code)), text));
		}

		private String language(final Element code) {
			final var raw = code == null ? "" : code.attr("data-lang").strip().toLowerCase(Locale.ROOT);
			if (CODE_LANGUAGES.contains(raw)) {
				return raw;
			}
			if (!raw.isEmpty() && !"text".equals(raw)) {
				log.warn("Dropping unknown code language '{}' on page {}", raw, page.getTitle());
			}
			return "none";
		}

		private void addList(final List<String> blocks, final Element list) {
			final var style = LIST_STYLES.entrySet().stream().filter(e -> list.hasClass(e.getKey()))
					.map(Map.Entry::getValue).findFirst();
			final var start = list.attr("start");
			var parameters = style.map(s -> param("style", "list-style-type: " + s)).orElse("");
			if (LIST_START.matcher(start).matches()) {
				parameters += param("start", start);
			}
			final var items = new StringBuilder();
			addItems(items, list, "");
			if (!items.isEmpty()) {
				blocks.add((parameters.isEmpty() ? "" : "(%" + parameters + " %)\n") + items);
			}
		}

		/** Writes the items of a list; {@code outer} holds the marks of the lists around it. */
		private void addItems(final StringBuilder out, final Element list, final String outer) {
			final var ordered = "ol".equals(list.normalName());
			final var marks = outer + (ordered ? "1" : "*");
			for (final Element item : list.children()) {
				if (!"li".equals(item.normalName())) {
					continue;
				}
				out.append(out.isEmpty() ? "" : "\n").append(marks).append(ordered ? ". " : " ");
				final var nodes = new ArrayList<>(item.childNodes());
				if (!item.id().isBlank()) {
					out.append(anchor(item.id()));
				}
				final var text = leadingText(nodes);
				out.append(text.isEmpty() ? "\u00a0" : text);
				final var nested = nestedLists(nodes);
				if (nested != null) {
					nested.forEach(child -> addItems(out, child, marks));
				} else {
					final var rest = blocks(nodes);
					if (!rest.isEmpty()) {
						out.append(' ').append(group("", rest));
					}
				}
			}
		}

		/**
		 * Takes the text a list item or definition starts with, either loose or as a
		 * first paragraph, out of {@code nodes} and converts it.
		 */
		private String leadingText(final List<Node> nodes) {
			nodes.removeIf(node -> node instanceof final TextNode text && text.isBlank()
					&& (nodes.size() == 1 || isBlock(text.nextSibling()) || isBlock(text.previousSibling())));
			final List<Node> inline = new ArrayList<>();
			while (!nodes.isEmpty() && !isBlock(nodes.getFirst())) {
				inline.add(nodes.removeFirst());
			}
			if (!inline.isEmpty() || nodes.isEmpty() || !(nodes.getFirst() instanceof final Element first)) {
				return inline(inline);
			}
			if ("p".equals(first.normalName())) {
				nodes.removeFirst();
				return (first.id().isBlank() ? "" : anchor(first.id())) + inline(first.childNodes());
			}
			return "";
		}

		/**
		 * Returns the lists in {@code nodes} if there is nothing else and they can be
		 * written as nested items, otherwise null.
		 */
		private List<Element> nestedLists(final List<Node> nodes) {
			final List<Element> lists = new ArrayList<>();
			for (final Node node : nodes) {
				if (!(node instanceof Element element)) {
					return null;
				}
				if (element.is("div.ulist, div.olist") && element.id().isBlank() && element.childrenSize() == 1) {
					element = element.child(0);
				}
				// Parameters are only possible on the outermost list. Lower-alpha is what
				// Asciidoctor picks for every second level, so that style may get lost.
				if (!element.is("ul, ol") || !element.id().isBlank() || element.hasAttr("start")
						|| LIST_STYLES.keySet().stream().anyMatch(element::hasClass)
								&& !element.hasClass("loweralpha")) {
					return null;
				}
				lists.add(element);
			}
			return lists;
		}

		private void addDefinitions(final List<String> blocks, final Element list) {
			final List<String> lines = new ArrayList<>();
			for (final Element child : list.children()) {
				final var id = child.id().isBlank() ? "" : anchor(child.id());
				if ("dt".equals(child.normalName())) {
					lines.add("; " + id + inline(child.childNodes()));
				} else if ("dd".equals(child.normalName())) {
					final var nodes = new ArrayList<>(child.childNodes());
					final var text = id + leadingText(nodes);
					final var rest = blocks(nodes);
					lines.add(": " + text + (rest.isEmpty() ? "" : (text.isEmpty() ? "" : " ") + group("", rest)));
				}
			}
			if (!lines.isEmpty()) {
				blocks.add(String.join("\n", lines));
			}
		}

		private void addTable(final List<String> blocks, final Element table) {
			final List<Element> rows = new ArrayList<>();
			final List<String> widths = new ArrayList<>();
			collectRows(table, blocks, rows, widths);
			final List<String> lines = new ArrayList<>();
			for (final Element row : rows) {
				final var cells = row.children().stream().filter(c -> c.is("th, td")).toList();
				final var line = new StringBuilder();
				for (var i = 0; i < cells.size(); i++) {
					final var width = lines.isEmpty() && cells.size() == widths.size() ? widths.get(i) : "";
					line.append(cell(cells.get(i), width));
				}
				if (!line.isEmpty()) {
					lines.add(line.toString());
				}
			}
			if (!lines.isEmpty()) {
				blocks.add(String.join("\n", lines));
			}
		}

		/**
		 * Collects the rows and column widths of a table, without those of nested tables.
		 *
		 * Descends into every other element, because the XML parser puts whatever follows
		 * an unclosed {@code <col>} inside it.
		 */
		private void collectRows(final Element parent, final List<String> blocks, final List<Element> rows,
				final List<String> widths) {
			for (final Element child : parent.children()) {
				switch (child.normalName()) {
				case "tr" -> rows.add(child);
				case "caption" -> addTitle(blocks, child);
				case "col" -> {
					final var matcher = Pattern.compile("width:\\s*([0-9.]+%)").matcher(child.attr("style"));
					widths.add(matcher.find() ? matcher.group(1) : "");
					collectRows(child, blocks, rows, widths);
				}
				default -> collectRows(child, blocks, rows, widths);
				}
			}
		}

		private String cell(final Element cell, final String width) {
			final var style = new StringBuilder();
			if (!width.isEmpty()) {
				style.append("width: ").append(width).append("; ");
			}
			for (final String align : List.of("center", "right")) {
				if (cell.hasClass("halign-" + align)) {
					style.append("text-align: ").append(align).append("; ");
				}
			}
			var parameters = "";
			for (final String span : List.of("colspan", "rowspan")) {
				if (LIST_START.matcher(cell.attr(span)).matches()) {
					parameters += param(span, cell.attr(span));
				}
			}
			if (!style.isEmpty()) {
				parameters += " style=\"" + style.toString().strip() + "\"";
			}
			final var nodes = new ArrayList<>(cell.childNodes());
			final var id = cell.id().isBlank() ? "" : anchor(cell.id());
			final var text = leadingText(nodes);
			final var rest = blocks(nodes);
			final String content;
			if (rest.isEmpty()) {
				content = id + text;
			} else {
				if (!text.isEmpty()) {
					rest.addFirst(text);
				}
				content = id + group("", rest);
			}
			return ("th".equals(cell.normalName()) ? "|=" : "|")
					+ (parameters.isEmpty() ? "" : "(%" + parameters + " %)") + (content.isEmpty() ? " " : content);
		}

		private String anchor(final String id) {
			return "{{id" + param("name", id) + "/}}";
		}

		private String inline(final Collection<Node> nodes) {
			return inline(nodes, Set.of());
		}

		/**
		 * Converts nodes to inline markup.
		 *
		 * @param active the marks already open around the nodes, which must not be
		 *               repeated because that would close them
		 */
		private String inline(final Collection<Node> nodes, final Set<String> active) {
			final var out = new StringBuilder();
			nodes.forEach(node -> addInline(out, node, active));
			return StringUtils.strip(out.toString(), " ");
		}

		private void addInline(final StringBuilder out, final Node node, final Set<String> active) {
			if (node instanceof final TextNode text) {
				append(out, text.getWholeText().replaceAll("[ \\t\\r\\n\\f]+", " "));
			} else if (node instanceof final Element element) {
				if (!element.id().isBlank()) {
					out.append(anchor(element.id()));
				}
				addInlineElement(out, element, active);
			}
		}

		private void append(final StringBuilder out, final String text) {
			final var from = text.startsWith(" ") && (out.isEmpty() || out.charAt(out.length() - 1) == ' '
					|| out.toString().endsWith("\\\\")) ? 1 : 0;
			// Escaped without the spaces, so that the first and last visible character count as the ends.
			final var core = text.substring(from).strip();
			if (core.isEmpty()) {
				out.append(text, from, text.length());
				return;
			}
			final var start = text.indexOf(core, from);
			var escaped = XWikiSyntax.escape(core);
			if (inHeading) {
				escaped = escaped.replaceAll("(?<!~)=", "~=");
			}
			if (start == from && core.startsWith(",") && !out.isEmpty() && out.charAt(out.length() - 1) == ',') {
				out.append('~');
			}
			out.append(text, from, start).append(escaped).append(text.substring(start + core.length()));
		}

		private void addInlineElement(final StringBuilder out, final Element element, final Set<String> active) {
			final var name = element.normalName();
			if (DROPPED.contains(name)) {
				log.warn("Dropping <{}> on page {}", name, page.getTitle());
				return;
			}
			switch (name) {
			case "br" -> {
				out.append("\\\\");
				// As with <hr>, following content may have ended up inside.
				element.childNodes().forEach(child -> addInline(out, child, active));
			}
			case "img" -> {
				out.append(image(element));
				element.childNodes().forEach(child -> addInline(out, child, active));
			}
			case "a" -> addLink(out, element, active);
			case "mark" -> surround(out, element, active, "(% class=\"mark\" %)", "(%%)");
			case "i" -> {
				if (element.hasClass("fa-check-square-o")) {
					out.append('\u2611');
				} else if (element.hasClass("fa-square-o")) {
					out.append('\u2610');
				}
				surround(out, element, active, "//", "//");
			}
			case "span" -> {
				final var mark = element.hasClass("line-through") ? "--" : element.hasClass("underline") ? "__" : "";
				surround(out, element, active, mark, mark);
			}
			default -> {
				final var mark = INLINE_MARKS.getOrDefault(name, "");
				surround(out, element, active, mark, mark);
			}
			}
		}

		/** Writes the content of an element between marks, keeping outer spaces outside. */
		private void surround(final StringBuilder out, final Element element, final Set<String> active,
				final String open, final String close) {
			if (open.isEmpty() || active.contains(open)) {
				element.childNodes().forEach(child -> addInline(out, child, active));
				return;
			}
			final var inner = new StringBuilder();
			final var marks = new HashSet<>(active);
			marks.add(open);
			element.childNodes().forEach(child -> addInline(inner, child, marks));
			final var text = inner.toString();
			final var core = StringUtils.strip(text, " ");
			if (core.isEmpty()) {
				append(out, text);
				return;
			}
			addOuterSpace(out, element);
			if (open.startsWith(",") && !out.isEmpty() && out.charAt(out.length() - 1) == ',') {
				// Keeps the comma in front from joining the mark.
				out.insert(out.length() - 1, '~');
			}
			out.append(open).append(core).append(close).append(text.endsWith(" ") ? " " : "");
		}

		/** Writes the space an element's text starts with, before any markup is opened. */
		private void addOuterSpace(final StringBuilder out, final Element element) {
			final var text = element.wholeText();
			if (!text.isEmpty() && Character.isWhitespace(text.charAt(0))) {
				append(out, " ");
			}
		}

		private void addLink(final StringBuilder out, final Element link, final Set<String> active) {
			final var href = link.attr("href").strip();
			if (isSectionAnchor(link)) {
				return;
			}
			addOuterSpace(out, link);
			var label = inline(link.childNodes(), active);
			final var target = resolver.resolve(page.getSource(), href).orElse(null);
			if (target == null) {
				out.append(label);
				return;
			}
			final var reference = reference(target, href);
			if (reference == null) {
				log.warn("Cannot link to '{}' on page {}, keeping the text only", href, page.getTitle());
				out.append(label);
				return;
			}
			if (label.isEmpty()) {
				label = XWikiSyntax.escape(StringUtils.firstNonBlank(target.title(),
						target.file() != null ? target.fileName() : null, href));
			}
			out.append("[[").append(XWikiSyntax.label(label)).append(">>").append(reference);
			if (StringUtils.isNotBlank(target.anchor())) {
				out.append("||").append(param("anchor", target.anchor()).strip());
			}
			out.append("]]").append(link.wholeText().endsWith(" ") ? " " : "");
		}

		/** Returns the link reference for a target, or null if there is nothing to link to. */
		private String reference(final LinkTarget target, final String href) {
			return switch (target.kind()) {
			case PAGE -> {
				final var ref = pageRefs.apply(target.file());
				yield ref == null ? null : "doc:" + XWikiSyntax.reference(ref.localReference());
			}
			case ANCHOR -> "";
			case ATTACHMENT -> "attach:" + attach(target.file());
			case EXTERNAL -> externalReference(href);
			case UNRESOLVED -> null;
			};
		}

		/** Registers a file as an attachment and returns the reference to it. */
		private String attach(final Path file) {
			final var attachment = new Attachment();
			attachment.setFileName(file.getFileName().toString());
			attachment.setSource(file);
			result.add(attachment);
			return XWikiSyntax.reference(attachment.getFileName().replace("\\", "\\\\").replace("@", "\\@"));
		}

		private static String externalReference(final String href) {
			if (!SAFE_LINK.matcher(href).matches()) {
				return null;
			}
			return (href.toLowerCase(Locale.ROOT).startsWith("mailto:") ? "" : "url:") + url(href);
		}

		/** Percent-encodes the characters that have a meaning in the link syntax. */
		private static String url(final String href) {
			final var absolute = href.startsWith("//") ? "https:" + href : href;
			return absolute.replace(" ", "%20").replace("[", "%5B").replace("]", "%5D").replace("|", "%7C")
					.replace("<", "%3C").replace(">", "%3E").replace("\"", "%22").replace("~", "~~");
		}

		/**
		 * Converts an image. A local one becomes an attachment; one that is missing or
		 * lies outside the documentation is replaced by its alternative text.
		 */
		private String image(final Element image) {
			final var src = image.attr("src").strip();
			final var alt = image.attr("alt");
			final String reference;
			if (WEB_URL.matcher(src).matches()) {
				reference = "url:" + url(src);
			} else {
				final var file = imageFile(src);
				if (file == null) {
					return XWikiSyntax.escape(alt.strip());
				}
				reference = attach(file);
			}
			var parameters = alt.isBlank() ? "" : param("alt", alt);
			for (final String size : List.of("width", "height")) {
				final var value = image.attr(size);
				if (IMG_SIZE.matcher(value).matches()) {
					parameters += param(size, value);
				} else if (!value.isBlank()) {
					log.warn("Dropping image {} '{}' of {}", size, value, src);
				}
			}
			return "[[image:" + reference + (parameters.isEmpty() ? "" : "||" + parameters.strip()) + "]]";
		}

		private Path imageFile(final String src) {
			final var pageDir = page.getSource().getParent();
			final Path file;
			try {
				file = pageDir.resolve(src).normalize();
			} catch (final RuntimeException e) {
				log.warn("Dropping image with invalid src '{}' on page {}", src, page.getTitle());
				return null;
			}
			// Antora keeps all images of a version in one directory, so the page's own
			// directory is too narrow a boundary.
			if (!SafePaths.isWithin(pageDir, file) && !resolver.isWithinAnyRoot(file)) {
				log.warn("Dropping image outside the documentation '{}' on page {}", src, page.getTitle());
				return null;
			}
			if (src.isEmpty() || !Files.isRegularFile(file)) {
				log.warn("Image '{}' on page {} does not exist", src, page.getTitle());
				return null;
			}
			return file;
		}
	}
}
