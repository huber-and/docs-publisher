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
package io.github.huber_and.docs.confluence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.huber_and.docs.Page;
import io.github.huber_and.docs.transformer.LinkResolver;

class ConfluenceTransformerTest {

	private final ConfluenceTransformer transformer = new ConfluenceTransformer();

	@Test
	void pathTraversalImageIsSkipped(@TempDir final Path tmp) throws IOException {
		final var pageDir = Files.createDirectories(tmp.resolve("space/section"));
		final var pageFile = Files.writeString(pageDir.resolve("page.html"), "");
		final var page = new Page("Page", pageFile, null);

		final var html = "<div><img src=\"../../../etc/passwd\" alt=\"x\"/></div>";
		final var content = Jsoup.parse(html).body();

		final var result = transformer.transform(page, content);

		assertTrue(result.getAttachments().isEmpty(),
				"Path-traversal image must not produce an attachment");
		assertFalse(result.getContent().contains("etc/passwd"),
				() -> "Storage format leaked traversal target: " + result.getContent());
	}

	@Test
	void unknownLanguageIsDropped() {
		final var page = new Page("Page", Path.of("/tmp/page.html"), null);
		final var html = "<pre><code data-lang=\"&lt;script&gt;\">x = 1</code></pre>";
		final var content = Jsoup.parse(html).body();

		final var result = transformer.transform(page, content);

		assertFalse(result.getContent().contains("<script>"),
				() -> "language attribute leaked: " + result.getContent());
		assertFalse(result.getContent().contains("ac:name=\"language\""),
				() -> "Unknown language should drop the language parameter, but got: "
						+ result.getContent());
	}

	@Test
	void knownLanguageIsKept() {
		final var page = new Page("Page", Path.of("/tmp/page.html"), null);
		final var html = "<pre><code data-lang=\"java\">x = 1</code></pre>";
		final var content = Jsoup.parse(html).body();

		final var result = transformer.transform(page, content);

		assertTrue(result.getContent().contains("ac:name=\"language\""));
		assertTrue(result.getContent().contains(">java<"),
				() -> "Expected language 'java' in storage format: " + result.getContent());
	}

	/** Transforms a single code block and returns what Confluence gets to see. */
	private String transformCode(final String codeHtml) {
		final var page = new Page("Page", Path.of("/tmp/page.html"), null);
		final var document = Jsoup.parse("<div><pre><code data-lang=\"xml\">" + codeHtml + "</code></pre></div>");
		document.outputSettings().prettyPrint(false); // as the Antora parser does
		return transformer.transform(page, document.body()).getContent();
	}

	@Test
	void markupInCodeIsNotEscapedInsideCdata() {
		final var storage = transformCode("&lt;mapper&gt;a &amp;&amp; b&lt;/mapper&gt;");

		assertTrue(storage.contains("<![CDATA[<mapper>a && b</mapper>]]>"), () -> storage);
	}

	@Test
	void entityWrittenInCodeStaysAnEntity() {
		final var storage = transformCode("&amp;lt;b&amp;gt;");

		assertTrue(storage.contains("<![CDATA[&lt;b&gt;]]>"), () -> storage);
	}

	@Test
	void htmlInCodeIsNotTouchedByTheCleanup() {
		final var storage = transformCode("a&lt;br&gt;b&lt;a id=\"x\"&gt;&lt;/a&gt;");

		assertTrue(storage.contains("<![CDATA[a<br>b<a id=\"x\"></a>]]>"), () -> storage);
	}

	@Test
	void cdataEndInCodeDoesNotEndTheSection() {
		final var storage = transformCode("&lt;![CDATA[x]]&gt;&lt;script&gt;");

		assertTrue(storage.contains("<![CDATA[<![CDATA[x]]]]><![CDATA[><script>]]>"), () -> storage);
	}

	@Test
	void elementsInCodeAreReducedToTheirText() {
		final var storage = transformCode(
				"run <a href=\"https://example.com\">it</a> <span class=\"jira\">KEY-1</span> <b class=\"conum\">(1)</b>");

		assertTrue(storage.contains("<![CDATA[run it KEY-1 (1)]]>"), () -> storage);
	}

	@Test
	void indentationAndLineBreaksInCodeAreKept() {
		final var storage = transformCode("&lt;a&gt;\n    &lt;b/&gt;\n\n&lt;/a&gt;");

		assertTrue(storage.contains("<![CDATA[<a>\n    <b/>\n\n</a>]]>"), () -> storage);
	}

	@Test
	void nonNumericWidthIsDropped(@TempDir final Path tmp) throws IOException {
		final var pageDir = Files.createDirectories(tmp.resolve("space"));
		final var pageFile = Files.writeString(pageDir.resolve("page.html"), "");
		Files.writeString(pageDir.resolve("foo.png"), "x");
		final var page = new Page("Page", pageFile, null);

		final var html = "<div><img src=\"foo.png\" width=\"100;background:url(javascript:alert(1))\"/></div>";
		final var content = Jsoup.parse(html).body();

		final var result = transformer.transform(page, content);

		assertFalse(result.getContent().contains("javascript"),
				() -> "Width attribute injected unsafe content: " + result.getContent());
		assertFalse(result.getContent().contains("ac:width"),
				() -> "Non-numeric width must be dropped: " + result.getContent());
	}

	@Test
	void numericWidthIsKept(@TempDir final Path tmp) throws IOException {
		final var pageDir = Files.createDirectories(tmp.resolve("space"));
		final var pageFile = Files.writeString(pageDir.resolve("page.html"), "");
		Files.writeString(pageDir.resolve("foo.png"), "x");
		final var page = new Page("Page", pageFile, null);

		final var html = "<div><img src=\"foo.png\" width=\"480px\"/></div>";
		final var content = Jsoup.parse(html).body();

		final var result = transformer.transform(page, content);

		assertTrue(result.getContent().contains("ac:width=\"480px\""),
				() -> "Numeric width must be preserved: " + result.getContent());
	}

	// --- link resolution -------------------------------------------------

	/** A two-mapper fixture, mirroring the layout {@code LinkResolverTest} uses. */
	private record Fixture(ConfluenceTransformer transformer, Page chapter, Page adr, Path spec) {
	}

	private static Fixture fixture(final Path tmp) throws IOException {
		final var docsA = Files.createDirectories(tmp.resolve("docsA"));
		final var docsB = Files.createDirectories(tmp.resolve("docsB"));
		final var chapterFile = Files.writeString(docsA.resolve("09_decisions.html"), "");
		final var adrFile = Files.writeString(Files.createDirectories(docsA.resolve("adr")).resolve("0001.html"), "");
		final var specFile = Files.writeString(docsA.resolve("spec.pdf"), "pdf");
		final var otherFile = Files.writeString(docsB.resolve("other.html"), "");
		// Mirrors Antora's layout: one flat images directory at the mapper root,
		// referenced relatively from a page that sits one level below it.
		Files.writeString(Files.createDirectories(docsA.resolve("_images")).resolve("plan.png"), "png");
		final var chapter = new Page("Chapter 9", chapterFile, null);
		final var adr = new Page("ADR 1", adrFile, null);

		final var resolver = LinkResolver
				.of(List.of(new LinkResolver.MapperPages("SPACEA", docsA, "Architecture", List.of(chapter, adr)),
						new LinkResolver.MapperPages("SPACEB", docsB, null, List.of(new Page("Other Doc", otherFile, null)))));
		return new Fixture(new ConfluenceTransformer(resolver), chapter, adr, specFile);
	}

	/**
	 * Regression test for issue #25: a page below the mapper root must still reach
	 * an image that sits in a sibling directory, as long as it stays inside the
	 * mapper root.
	 */
	@Test
	void imageInSubdirectoryResolvesAgainstMapperRoot(@TempDir final Path tmp) throws IOException {
		final var f = fixture(tmp);
		final var content = Jsoup.parse("<div><img src=\"../_images/plan.png\" alt=\"x\"/></div>").body();

		final var result = f.transformer().transform(f.adr(), content);

		assertEquals(1, result.getAttachments().size());
		assertEquals(tmp.resolve("docsA/_images/plan.png"), result.getAttachments().getFirst().getSource());
		assertTrue(result.getContent().contains("ri:filename=\"plan.png\""), result::getContent);
	}

	/**
	 * The wider boundary from #25 must stop exactly at the mapper root, not
	 * beyond it.
	 */
	@Test
	void imageBeyondMapperRootIsStillRejected(@TempDir final Path tmp) throws IOException {
		final var f = fixture(tmp);
		// A sibling of docsA/docsB: outside every configured mapper root.
		Files.writeString(tmp.resolve("outside.png"), "png");
		final var content = Jsoup.parse("<div><img src=\"../../outside.png\" alt=\"x\"/></div>").body();

		final var result = f.transformer().transform(f.adr(), content);

		assertTrue(result.getAttachments().isEmpty(),
				"Image outside every mapper root must not become an attachment");
		assertFalse(result.getContent().contains("outside.png"),
				() -> "Storage format leaked a path beyond the mapper root: " + result.getContent());
	}

	@Test
	void internalLinkBecomesPageLinkWithoutSpaceKey(@TempDir final Path tmp) throws IOException {
		final var f = fixture(tmp);
		final var content = Jsoup.parse("<p><a href=\"adr/0001.html\">Decision One</a></p>").body();

		final var storage = f.transformer().transform(f.chapter(), content).getContent();

		assertTrue(storage.contains("<ac:link"), () -> storage);
		assertTrue(storage.contains("ri:content-title=\"ADR 1\""), () -> storage);
		assertTrue(storage.contains("<![CDATA[Decision One]]>"), () -> storage);
		assertFalse(storage.contains("ri:space-key"), () -> "Same-space link must not carry a space key: " + storage);
		assertFalse(storage.contains("href="), () -> "The relative href must be gone: " + storage);
	}

	@Test
	void crossSpaceLinkCarriesSpaceKey(@TempDir final Path tmp) throws IOException {
		final var f = fixture(tmp);
		final var content = Jsoup.parse("<p><a href=\"../docsB/other.html\">Other</a></p>").body();

		final var storage = f.transformer().transform(f.chapter(), content).getContent();

		assertTrue(storage.contains("ri:content-title=\"Other Doc\""), () -> storage);
		assertTrue(storage.contains("ri:space-key=\"SPACEB\""), () -> storage);
	}

	@Test
	void fragmentBecomesAcAnchor(@TempDir final Path tmp) throws IOException {
		final var f = fixture(tmp);
		final var content = Jsoup.parse("<p><a href=\"adr/0001.html#_context\">Context</a></p>").body();

		final var storage = f.transformer().transform(f.chapter(), content).getContent();

		assertTrue(storage.contains("ac:anchor=\"_context\""), () -> storage);
	}

	@Test
	void unresolvableLinkKeepsOnlyItsText(@TempDir final Path tmp) throws IOException {
		final var f = fixture(tmp);
		final var content = Jsoup.parse("<p><a href=\"99_missing.html\">Missing Page</a></p>").body();

		final var storage = f.transformer().transform(f.chapter(), content).getContent();

		assertTrue(storage.contains("Missing Page"), () -> "The link text must survive: " + storage);
		assertFalse(storage.contains("99_missing.html"), () -> "Dead href must be dropped: " + storage);
		assertFalse(storage.contains("<ac:link"), () -> storage);
	}

	@Test
	void externalLinkIsLeftUntouched(@TempDir final Path tmp) throws IOException {
		final var f = fixture(tmp);
		final var content = Jsoup.parse("<p><a href=\"https://arc42.org/\">arc42</a></p>").body();

		final var storage = f.transformer().transform(f.chapter(), content).getContent();

		assertTrue(storage.contains("href=\"https://arc42.org/\""), () -> storage);
		assertFalse(storage.contains("<ac:link"), () -> storage);
	}

	/**
	 * Antora's empty section anchors must keep being removed. Turning them into link
	 * elements would leave empty shells that the removal no longer matches.
	 */
	@Test
	void emptySectionAnchorIsStillRemoved(@TempDir final Path tmp) throws IOException {
		final var f = fixture(tmp);
		final var content = Jsoup.parse("<h2>Goals<a class=\"anchor\" href=\"#_goals\"></a></h2>").body();

		final var storage = f.transformer().transform(f.chapter(), content).getContent();

		assertFalse(storage.contains("<ac:link"), () -> "Empty anchor must not become a link: " + storage);
		assertFalse(storage.contains("<a "), () -> "Empty anchor must be removed: " + storage);
	}

	/**
	 * A textless anchor that points at a real page still deserves a link — unlike the
	 * section anchors, which point at a pure fragment. The target title fills in, which
	 * is what Antora renders for {@code xref:page.adoc[]} anyway.
	 */
	@Test
	void emptyLinkTextFallsBackToTargetTitle(@TempDir final Path tmp) throws IOException {
		final var f = fixture(tmp);
		final var content = Jsoup.parse("<p><a href=\"adr/0001.html\"></a></p>").body();

		final var storage = f.transformer().transform(f.chapter(), content).getContent();

		assertTrue(storage.contains("<ac:link"), () -> storage);
		assertTrue(storage.contains("<![CDATA[ADR 1]]>"),
				() -> "Empty text must fall back to the target title: " + storage);
	}

	@Test
	void fileLinkBecomesAttachmentLink(@TempDir final Path tmp) throws IOException {
		final var f = fixture(tmp);
		final var content = Jsoup.parse("<p><a href=\"spec.pdf\">The Specification</a></p>").body();

		final var result = f.transformer().transform(f.chapter(), content);

		assertTrue(result.getContent().contains("ri:filename=\"spec.pdf\""), result::getContent);
		assertEquals(1, result.getAttachments().size());
		assertEquals(f.spec(), result.getAttachments().getFirst().getSource());
	}

	// --- anchors and admonitions -----------------------------------------

	@Test
	void idBecomesAnchorMacroAndIsRemoved() {
		final var page = new Page("Page", Path.of("/tmp/page.html"), null);
		final var content = Jsoup.parse("<h2 id=\"_quality_goals\">Quality Goals</h2>").body();

		final var storage = transformer.transform(page, content).getContent();

		assertTrue(storage.contains("ac:name=\"anchor\""), () -> storage);
		assertTrue(storage.contains(">_quality_goals<"), () -> storage);
		assertFalse(storage.contains("id=\"_quality_goals\""), () -> "The HTML id has no purpose left: " + storage);
	}

	@Test
	void admonitionTypesMapToConfluenceMacros() {
		final var page = new Page("Page", Path.of("/tmp/page.html"), null);
		assertEquals("info", macroOf(page, "note"));
		assertEquals("tip", macroOf(page, "tip"));
		assertEquals("warning", macroOf(page, "important"));
		assertEquals("warning", macroOf(page, "warning"));
		assertEquals("note", macroOf(page, "caution"));
	}

	@Test
	void unknownAdmonitionTypeIsLeftUnchanged() {
		final var page = new Page("Page", Path.of("/tmp/page.html"), null);
		final var storage = transformer.transform(page, admonition("mystery", null)).getContent();

		assertFalse(storage.contains("ac:structured-macro"), () -> storage);
		assertTrue(storage.contains("Body text"), () -> storage);
	}

	@Test
	void admonitionTitleBecomesMacroParameter() {
		final var page = new Page("Page", Path.of("/tmp/page.html"), null);
		final var storage = transformer.transform(page, admonition("note", "Please note")).getContent();

		assertTrue(storage.contains("ac:name=\"title\""), () -> storage);
		assertTrue(storage.contains("Please note"), () -> storage);
		assertTrue(storage.contains("<ac:rich-text-body>"), () -> storage);
	}

	/**
	 * Content inside an admonition is moved, not serialized, so the later steps must
	 * still reach it.
	 */
	@Test
	void linkInsideAdmonitionIsResolved(@TempDir final Path tmp) throws IOException {
		final var f = fixture(tmp);
		final var html = "<div class=\"admonitionblock note\"><table><tr><td class=\"icon\"></td>"
				+ "<td class=\"content\"><p>See <a href=\"adr/0001.html\">Decision One</a></p></td></tr></table></div>";

		final var storage = f.transformer().transform(f.chapter(), Jsoup.parse(html).body()).getContent();

		assertTrue(storage.contains("ac:name=\"info\""), () -> storage);
		assertTrue(storage.contains("ri:content-title=\"ADR 1\""),
				() -> "Link inside the admonition must be resolved too: " + storage);
	}

	private static final String JIRA_MACRO = "<ac:structured-macro ac:name=\"jira\"><ac:parameter ac:name=\"key\">";

	@Test
	void jiraKeySpanBecomesJiraMacroInTextHeadingAndTable() {
		final var page = new Page("Page", Path.of("/tmp/page.html"), null);
		final var html = "<p>Tracked in <span class=\"jira\">XCLOUD-1785</span>.</p>"
				+ "<h2>Decision <span class=\"jira\">CORE-661</span></h2>"
				+ "<table><tr><td><span class=\"jira\">IT-49</span></td></tr></table>";

		final var storage = transformer.transform(page, Jsoup.parse(html).body()).getContent()
				.replaceAll(">\\s+<", "><");

		for (final var key : List.of("XCLOUD-1785", "CORE-661", "IT-49")) {
			assertTrue(storage.contains(JIRA_MACRO + key
					+ "</ac:parameter><ac:parameter ac:name=\"showSummary\">false</ac:parameter></ac:structured-macro>"),
					() -> "No Jira macro for " + key + ": " + storage);
		}
		assertFalse(storage.contains("class=\"jira\""), () -> "span.jira leaked: " + storage);
		assertFalse(storage.contains("ac:name=\"server"), () -> "Unexpected server parameter: " + storage);
	}

	private static final String JIRA = "https://jira.example.com";

	private static String transformWith(final JiraOptions jira, final String html) {
		final var page = new Page("Page", Path.of("/tmp/page.html"), null);
		return new ConfluenceTransformer(LinkResolver.empty(), jira).transform(page, Jsoup.parse(html).body())
				.getContent();
	}

	@Test
	void jiraKeyBecomesPlainLinkWithLinkRendering() {
		final var storage = transformWith(new JiraOptions(JIRA + "/", JiraOptions.Rendering.LINK, false),
				"<p>Tracked in <span class=\"jira\">XCLOUD-1785</span>.</p>");

		assertTrue(storage.contains("<a href=\"" + JIRA + "/browse/XCLOUD-1785\">XCLOUD-1785</a>"), () -> storage);
		assertFalse(storage.contains("ac:name=\"jira\""), () -> "No macro expected: " + storage);
	}

	@Test
	void noneRenderingLeavesKeysUnchanged() {
		final var storage = transformWith(new JiraOptions(null, JiraOptions.Rendering.NONE, false),
				"<p><span class=\"jira\">XCLOUD-1785</span></p>");

		assertFalse(storage.contains("ac:name=\"jira\""), () -> storage);
		assertTrue(storage.contains("XCLOUD-1785"), () -> storage);
	}

	@Test
	void detectedJiraLinkWithKeyAsTextBecomesMacro() {
		final var storage = transformWith(new JiraOptions(JIRA, JiraOptions.Rendering.MACRO, true),
				"<p>See <a href=\"" + JIRA + "/browse/CORE-661?focusedCommentId=1\">CORE-661</a>.</p>")
				.replaceAll(">\\s+<", "><");

		assertTrue(storage.contains(JIRA_MACRO + "CORE-661</ac:parameter>"), () -> storage);
		assertFalse(storage.contains("/browse/CORE-661"), () -> "Link should be replaced: " + storage);
	}

	@Test
	void detectedJiraLinkWithOwnTextStaysALink() {
		final var html = "<p>See <a href=\"" + JIRA + "/browse/CORE-661\">the migration ticket</a>.</p>";

		final var storage = transformWith(new JiraOptions(JIRA, JiraOptions.Rendering.MACRO, true), html);

		assertFalse(storage.contains("ac:name=\"jira\""), () -> storage);
		assertTrue(storage.contains("the migration ticket"), () -> storage);
	}

	@Test
	void jiraLinksAreLeftAloneWithoutDetection() {
		final var storage = transformWith(new JiraOptions(JIRA, JiraOptions.Rendering.MACRO, false),
				"<p><a href=\"" + JIRA + "/browse/CORE-661\">CORE-661</a></p>");

		assertFalse(storage.contains("ac:name=\"jira\""), () -> storage);
	}

	@Test
	void linkToOtherHostIsNotDetected() {
		final var storage = transformWith(new JiraOptions(JIRA, JiraOptions.Rendering.MACRO, true),
				"<p><a href=\"https://evil.example.com/browse/CORE-661\">CORE-661</a></p>");

		assertFalse(storage.contains("ac:name=\"jira\""), () -> storage);
	}

	@Test
	void invalidJiraOptionsAreRejected() {
		assertThrows(IllegalArgumentException.class,
				() -> new JiraOptions("javascript:alert(1)", JiraOptions.Rendering.LINK, false));
		assertThrows(IllegalArgumentException.class, () -> new JiraOptions(null, JiraOptions.Rendering.LINK, false));
		assertThrows(IllegalArgumentException.class, () -> new JiraOptions(null, JiraOptions.Rendering.MACRO, true));
	}

	@Test
	void jiraSpanWithoutIssueKeyIsLeftUnchanged() {
		final var page = new Page("Page", Path.of("/tmp/page.html"), null);
		final var html = "<p><span class=\"jira\">not a key</span> and <span class=\"jira\">ADR-XCLOUD-014</span></p>";

		final var storage = transformer.transform(page, Jsoup.parse(html).body()).getContent();

		assertFalse(storage.contains("ac:name=\"jira\""), () -> "Must not create a macro: " + storage);
		assertTrue(storage.contains("not a key"), () -> storage);
		assertTrue(storage.contains("ADR-XCLOUD-014"), () -> storage);
	}

	private String macroOf(final Page page, final String type) {
		final var storage = transformer.transform(page, admonition(type, null)).getContent();
		final var marker = "ac:name=\"";
		final var start = storage.indexOf(marker) + marker.length();
		return storage.substring(start, storage.indexOf('"', start));
	}

	private static org.jsoup.nodes.Element admonition(final String type, final String title) {
		final var titleDiv = title == null ? "" : "<div class=\"title\">" + title + "</div>";
		return Jsoup.parse("<div class=\"admonitionblock " + type + "\"><table><tr><td class=\"icon\"></td>"
				+ "<td class=\"content\">" + titleDiv + "<p>Body text</p></td></tr></table></div>").body();
	}
}
