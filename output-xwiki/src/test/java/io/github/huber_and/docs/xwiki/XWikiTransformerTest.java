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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.huber_and.docs.Page;
import io.github.huber_and.docs.transformer.LinkResolver;
import io.github.huber_and.docs.transformer.LinkResolver.MapperPages;
import io.github.huber_and.docs.transformer.Transformer.Result;

/** The expected markup was checked against the rendering of XWiki 18.10.1. */
class XWikiTransformerTest {

	@TempDir
	private Path root;

	private Page page;

	private XWikiTransformer transformer;

	@BeforeEach
	void setUp() throws IOException {
		page = new Page("Page", root.resolve("main/page.html"), null);
		final var other = new Page("Other", root.resolve("main/v1.2.html"), null);
		final var unmapped = new Page("Unmapped", root.resolve("main/unmapped.html"), null);
		Files.createDirectories(root.resolve("main"));
		Files.createDirectories(root.resolve("_images"));
		Files.writeString(root.resolve("_images/pic.png"), "png");
		Files.writeString(root.resolve("main/a@b.pdf"), "pdf");
		final var home = XWikiPageRef.ofSpace("xwiki", "Docs");
		final var refs = Map.of(page.getSource(), home.child("page"), other.getSource(), home.child("v1.2"));
		transformer = new XWikiTransformer(
				LinkResolver.of(List.of(new MapperPages("Docs", root, null, List.of(page, other, unmapped)))),
				refs::get);
	}

	private Result transform(final String html) {
		return transformer.transform(page, parse(html));
	}

	private String convert(final String html) {
		return transform(html).getContent();
	}

	/** Parses like the Antora input does, with the XML parser. */
	private static Element parse(final String html) {
		return Jsoup.parse("<article class=\"doc\">" + html + "</article>", "", Parser.xmlParser())
				.selectFirst("article");
	}

	@Test
	void pageTitleIsLeftOutAndSourceIsNotModified() {
		final var content = parse("<h1 class=\"page\">T</h1><p>x</p>");
		assertEquals("x", transformer.transform(page, content).getContent());
		assertEquals("T", content.selectFirst("h1").text());
	}

	@Test
	void headingsGetAnAnchorAndEscapedEqualSigns() {
		assertEquals("{{id name=\"_a\"/}}\n\n== A ~= ##b## ==",
				convert("<h2 id=\"_a\"><a class=\"anchor\" href=\"#_a\"></a>A = <code>b</code></h2>"));
	}

	@Test
	void inlineFormatsAreConverted() {
		assertEquals("**a** //b// ##c## --d-- __e__ x^^2^^ H,,2,,O (% class=\"mark\" %)m(%%)",
				convert("<p><strong>a</strong> <em>b</em> <code>c</code> <span class=\"line-through\">d</span> "
						+ "<u>e</u> x<sup>2</sup> H<sub>2</sub>O <mark>m</mark></p>"));
	}

	@Test
	void spacesMoveOutOfMarksAndMarksAreNotRepeated() {
		assertEquals("a **b** c", convert("<p>a<strong> b </strong>c</p>"));
		assertEquals("a [[b>>||anchor=\"x\"]] c", convert("<p>a<a href=\"#x\"> b </a>c</p>"));
		assertEquals("**a b**", convert("<p><strong>a <b>b</b></strong></p>"));
		assertEquals("a b", convert("<p>a <strong> </strong>\n  b</p>"));
	}

	@Test
	void textIsEscaped() {
		assertEquals("~*~*a~*~* ~{~{velocity~}~} ~[~[b~]~] ~~ c~|d 1 * 2 image~:x https~:~/~/e.org",
				convert("<p>**a** {{velocity}} [[b]] ~ c|d 1 * 2 image:x https://e.org</p>"));
		assertEquals("a: b, c. (d) e-f", convert("<p>a: b, c. (d) e-f</p>"));
		assertEquals("x ~(% y", convert("<p>x (% y</p>"));
		assertEquals("##attach~:## x", convert("<p><code>attach:</code> x</p>"));
	}

	@Test
	void textCannotStartABlock() {
		assertEquals("~1986. x", convert("<p>1986. x</p>"));
		assertEquals("~* x", convert("<p>* x</p>"));
		assertEquals("~= x ~=", convert("<p>= x =</p>"));
		assertEquals("~; x", convert("<p>; x</p>"));
		assertEquals("~-~-~-~-", convert("<p>----</p>"));
	}

	@Test
	void commasDoNotJoinSubscriptMarks() {
		assertEquals("**a**, b", convert("<p><strong>a</strong>, b</p>"));
		assertEquals("a~,,,x,,~, b", convert("<p>a,<sub>x</sub>, b</p>"));
	}

	@Test
	void unclosedLineBreakKeepsTheFollowingText() {
		assertEquals("a\\\\b **c**", convert("<p>a<br>\nb <strong>c</strong></p>"));
	}

	@Test
	void simpleListsAreNested() {
		assertEquals("* a\n** b\n**1. c\n* d", convert("""
				<div class="ulist"><ul>
				<li><p>a</p><div class="ulist"><ul><li><p>b</p>
				<div class="olist arabic"><ol class="arabic"><li><p>c</p></li></ol></div></li></ul></div></li>
				<li><p>d</p></li></ul></div>"""));
	}

	@Test
	void listItemWithBlocksUsesAGroup() {
		assertEquals("* a (((\nb\n\n{{code language=\"none\"}}\nc\n{{/code}}\n)))\n* d", convert(
				"<ul><li><p>a</p><div class=\"paragraph\"><p>b</p></div><pre>c</pre></li><li><p>d</p></li></ul>"));
	}

	@Test
	void orderedListKeepsStartAndStyle() {
		assertEquals("(% style=\"list-style-type: lower-roman\" start=\"4\" %)\n1. a",
				convert("<ol class=\"lowerroman\" start=\"4\"><li>a</li></ol>"));
	}

	@Test
	void checklistShowsItsState() {
		assertEquals("* \u2611 a\n* \u2610 b", convert("<ul class=\"checklist\"><li><p><i class=\"fa "
				+ "fa-check-square-o\"></i> a</p></li><li><p><i class=\"fa fa-square-o\"></i> b</p></li></ul>"));
	}

	@Test
	void definitionListIsConverted() {
		assertEquals("; a\n: b\n; c\n: (((\n* d\n)))", convert("<dl><dt>a</dt><dd><p>b</p></dd>"
				+ "<dt>c</dt><dd><div class=\"ulist\"><ul><li>d</li></ul></div></dd></dl>"));
	}

	@Test
	void tableIsConvertedDespiteUnclosedColumns() {
		assertEquals("""
				**Table 1. T**

				|=(% style="width: 25%;" %)H1|=(% style="width: 75%; text-align: right;" %)H2
				|(% colspan="2" %)a ~| b
				| |(((
				c

				d
				)))""", convert("""
				<table class="tableblock"><caption class="title">Table 1. T</caption>
				<colgroup><col style="width: 25%;"><col style="width: 75%;"></colgroup>
				<thead><tr><th class="halign-left">H1</th><th class="halign-right">H2</th></tr></thead>
				<tbody><tr><td colspan="2"><p class="tableblock">a | b</p></td></tr>
				<tr><td></td><td><p>c</p><p>d</p></td></tr></tbody></table>"""));
	}

	@Test
	void nestedTableStaysInItsCell() {
		assertEquals("|(((\n|x\n)))\n|y",
				convert("<table><tr><td><table><tr><td>x</td></tr></table></td></tr><tr><td>y</td></tr></table>"));
	}

	@Test
	void codeIsKeptVerbatim() {
		assertEquals("{{code language=\"java\"}}\n  a < b && \"**x** ~ {{velocity}}\";\n\n}\n{{/code}}", convert(
				"<pre><code class=\"language-java\" data-lang=\"java\">\n  a &lt; b &amp;&amp; \"**x** ~ {{velocity}}\";"
						+ "\n\n}\n</code></pre>"));
	}

	@Test
	void unknownCodeLanguageIsDropped() {
		assertEquals("{{code language=\"none\"}}\nx\n{{/code}}",
				convert("<pre><code data-lang=\"x&quot; onload\">x</code></pre>"));
	}

	@Test
	void codeWithMacroTagsCannotEndTheMacroAroundIt() {
		assertEquals("{{html clean=\"true\"}}<pre class=\"box\">&lt;b&gt; &amp; &#123;&#123;/code}} "
				+ "&#123;&#123;/html}}</pre>{{/html}}",
				convert("<pre>&lt;b&gt; &amp; {{/code}} {{/html}}</pre>"));
		assertTrue(convert("<pre>{{ / INFO }}</pre>").startsWith("{{html"));
	}

	@Test
	void admonitionBecomesAMessageMacro() {
		assertEquals("{{warning title=\"A ~\"b~\" ~~*~~*\"}}\nx\n\n* y\n{{/warning}}", convert("""
				<div class="admonitionblock caution"><table><tr><td class="icon"><i class="fa icon-caution"></i></td>
				<td class="content"><div class="title">A "b" **</div><div class="paragraph"><p>x</p></div>
				<ul><li>y</li></ul></td></tr></table></div>"""));
	}

	@Test
	void unknownAdmonitionKeepsItsContent() {
		assertEquals("x", convert("<div class=\"admonitionblock custom\"><table><tr><td class=\"icon\">i</td>"
				+ "<td class=\"content\">x</td></tr></table></div>"));
	}

	@Test
	void linksArePointedAtTheWiki() {
		assertEquals("[[O>>doc:Docs.v1\\.2.WebHome||anchor=\"_x\"]]", convert("<p><a href=\"v1.2.html#_x\">O</a></p>"));
		assertEquals("[[Other>>doc:Docs.v1\\.2.WebHome]]", convert("<p><a href=\"v1.2.html\"></a></p>"));
		assertEquals("[[up>>||anchor=\"_x\"]]", convert("<p><a href=\"#_x\">up</a></p>"));
		assertEquals("[[m>>mailto:a@example.org]]", convert("<p><a href=\"mailto:a@example.org\">m</a></p>"));
		assertEquals("[[e>>url:https://example.org/a%5Bb%5D?c=d%7Ce]]",
				convert("<p><a href=\"https://example.org/a[b]?c=d|e\">e</a></p>"));
	}

	@Test
	void linkLabelIsEscapedTwice() {
		assertEquals("[[**a** ~~{~~{b~~}~~} c~~~|d>>||anchor=\"x\"]]",
				convert("<p><a href=\"#x\"><strong>a</strong> {{b}} c|d</a></p>"));
	}

	@Test
	void unusableLinksKeepTheirText() {
		assertEquals("a", convert("<p><a href=\"missing.html\">a</a></p>"));
		assertEquals("a", convert("<p><a href=\"unmapped.html\">a</a></p>"));
		assertEquals("a", convert("<p><a href=\"javascript:alert(1)\">a</a></p>"));
	}

	@Test
	void linkedFileBecomesAnAttachment() {
		final var result = transform("<p><a href=\"a@b.pdf\">f</a></p>");
		assertEquals("[[f>>attach:a\\@b.pdf]]", result.getContent());
		assertEquals("a@b.pdf", result.getAttachments().getFirst().getFileName());
	}

	@Test
	void imageBecomesAnAttachmentOnce() {
		final var result = transform("<p><img src=\"../_images/pic.png\" alt=\"A &quot;b&quot; ]]\" width=\"50%\"> x "
				+ "<img src=\"../_images/pic.png\" width=\"1;x\"/></p>");
		assertEquals("[[image:pic.png||alt=\"A ~\"b~\" ~]~]\" width=\"50~%\"]] x [[image:pic.png]]",
				result.getContent());
		assertEquals(1, result.getAttachments().size());
		assertEquals(root.resolve("_images/pic.png"), result.getAttachments().getFirst().getSource());
	}

	@Test
	void imageTitleBecomesTheCaption() {
		assertEquals("[[Figure 1. **T**>>image:pic.png||alt=\"a\"]]", convert("<div class=\"imageblock\"><div "
				+ "class=\"content\"><img src=\"../_images/pic.png\" alt=\"a\"></div><div class=\"title\">Figure 1. "
				+ "<strong>T</strong></div></div>"));
	}

	@Test
	void linkedImageIsNested() {
		assertEquals("[[~[~[image:pic.png~]~]>>url:https://example.org/]]", convert(
				"<p><a class=\"image\" href=\"https://example.org/\"><img src=\"../_images/pic.png\"></a></p>"));
	}

	@Test
	void missingOrOutsideImageIsReplacedByItsText() throws IOException {
		final var outside = Files.createTempFile("outside", ".png");
		try {
			for (final var src : List.of("missing.png", outside.toString(), "../../" + outside.getFileName(), "")) {
				final var result = transform("<p><img src=\"" + src + "\" alt=\"A\"></p>");
				assertEquals("A", result.getContent(), src);
				assertTrue(result.getAttachments().isEmpty(), src);
			}
		} finally {
			Files.delete(outside);
		}
	}

	@Test
	void htmlFromTheSourceIsNotPassedThrough() {
		final var content = convert("<p onclick=\"x()\">a<script>alert(1)</script><custom>b</custom></p>"
				+ "<iframe src=\"https://example.org\">c</iframe>");
		assertEquals("ab", content);
		assertFalse(content.contains("html"));
	}

	@Test
	void boxesQuotesAndCollapsiblesAreGrouped() {
		assertEquals("(% class=\"box\" %)\n(((\n**T**\n\nx\n)))", convert("<div class=\"sidebarblock\"><div "
				+ "class=\"content\"><div class=\"title\">T</div><p>x</p></div></div>"));
		assertTrue(convert("<blockquote><p>a</p><p>b</p></blockquote>").endsWith("\n(((\na\n\nb\n)))"));
		assertEquals("**S**\n\n(% class=\"box\" %)\n(((\nx\n)))",
				convert("<details><summary class=\"title\">S</summary><p>x</p></details>"));
	}

	@Test
	void verseKeepsItsLines() {
		assertEquals("a\\\\b", convert("<div class=\"verseblock\"><pre class=\"content\">a\n  b</pre></div>"));
	}

	@Test
	void ruleDoesNotSwallowWhatFollows() {
		assertEquals("a\n\n----\n\nb", convert("<p>a</p><hr><p>b</p>"));
	}
}
