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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.huber_and.docs.Configuration;
import io.github.huber_and.docs.Configuration.Mapper;
import io.github.huber_and.docs.Page;
import io.github.huber_and.docs.parser.Parser;
import io.github.huber_and.docs.transformer.LinkResolver;
import io.github.huber_and.docs.transformer.LinkResolver.MapperPages;

class XWikiTargetTest {

	private static final String SPACE_HOME = "xwiki:Docs.WebHome";

	private static final String ROOT = "xwiki:Docs.Architecture.WebHome";

	/** Reads files that contain nothing but an article. */
	private static final class ArticleParser implements Parser {
		@Override
		public void init(final Configuration config) {
			// nothing to prepare
		}

		@Override
		public List<Page> resolvePages(final Path root) {
			throw new UnsupportedOperationException();
		}

		@Override
		public Element loadContent(final Page page) throws IOException {
			return Jsoup.parse(Files.readString(page.getSource())).selectFirst("article");
		}
	}

	@TempDir
	private Path dir;

	private FakeXWiki wiki;

	private final Configuration config = new Configuration();

	/** The page tree of each mapper, as the publisher would have parsed it. */
	private final Map<Mapper, List<Page>> parsed = new LinkedHashMap<>();

	@BeforeEach
	void setUp() throws IOException {
		wiki = new FakeXWiki();
		wiki.add(SPACE_HOME, "Welcome", "Written by hand");
		config.setUrl(wiki.url());
		config.setUsername("publisher");
		config.setPassword("test-password");
		config.setMappers(new LinkedHashSet<>());
	}

	@AfterEach
	void tearDown() {
		wiki.close();
	}

	private Path file(final String name, final String html) throws IOException {
		final var file = dir.resolve(name);
		Files.createDirectories(file.getParent());
		return Files.writeString(file, "<article>" + html + "</article>");
	}

	private Mapper mapper(final String space, final String root, final String path, final Page... pages) {
		final var mapper = new Mapper(space, root, dir.resolve(path).toString(), true);
		config.getMappers().add(mapper);
		parsed.put(mapper, List.of(pages));
		return mapper;
	}

	/** Runs the target like the publisher does and returns the writing requests. */
	private List<String> publish() throws Exception {
		wiki.writes.clear();
		final var target = new XWikiTarget();
		target.init(config, new ArticleParser(),
				LinkResolver.of(parsed.entrySet().stream().map(e -> new MapperPages(e.getKey().getSpace(),
						Path.of(e.getKey().getPath()), e.getKey().getRoot(), e.getValue())).toList()));
		for (final var entry : parsed.entrySet()) {
			target.publish(entry.getKey(), entry.getValue());
		}
		return List.copyOf(wiki.writes);
	}

	/** A root page with one page that has a child and an image. */
	private Mapper sample() throws IOException {
		file("a/index.html", "<p>root</p>");
		Files.writeString(dir.resolve("a/pic.png"), "abc");
		final var chapter = new Page("1. Chapter",
				file("a/01_chapter.html", "<p>x <a href=\"v1.2.html\">y</a> <img src=\"pic.png\"></p>"), null);
		new Page("Section", file("a/v1.2.html", "<p>z</p>"), chapter);
		return mapper("Docs", "Architecture", "a", chapter);
	}

	@Test
	void publishesTheTreeAsNestedPages() throws Exception {
		sample();
		assertEquals(List.of("PUT " + ROOT, "PUT xwiki:Docs.Architecture.01_chapter.WebHome",
				"PUT xwiki:Docs.Architecture.01_chapter.WebHome@pic.png",
				"PUT xwiki:Docs.Architecture.01_chapter.v1\\.2.WebHome"), publish());

		assertEquals("Architecture", wiki.pages.get(ROOT).title);
		final var chapter = wiki.pages.get("xwiki:Docs.Architecture.01_chapter.WebHome");
		assertEquals("1. Chapter", chapter.title);
		assertEquals("x [[y>>doc:Docs.Architecture.01_chapter.v1\\.2.WebHome]] [[image:pic.png]]", chapter.content);
		assertArrayEquals("abc".getBytes(), chapter.attachments.get("pic.png"));
	}

	@Test
	void secondRunWritesNothing() throws Exception {
		sample();
		publish();
		assertEquals(List.of(), publish());
	}

	@Test
	void onlyChangesAreWritten() throws Exception {
		sample();
		publish();
		file("a/v1.2.html", "<p>new</p>");
		// Same size, so only the hash tells the difference.
		Files.writeString(dir.resolve("a/pic.png"), "abd");
		assertEquals(List.of("PUT xwiki:Docs.Architecture.01_chapter.WebHome@pic.png",
				"PUT xwiki:Docs.Architecture.01_chapter.v1\\.2.WebHome"), publish());

		file("a/01_chapter.html", "<p>x</p>");
		assertEquals(List.of("PUT xwiki:Docs.Architecture.01_chapter.WebHome",
				"DELETE xwiki:Docs.Architecture.01_chapter.WebHome@pic.png"), publish());
	}

	@Test
	void linksReachThePagesOfOtherMappers() throws Exception {
		file("a/index.html", "<p><a href=\"../b/x.html#s\">x</a></p>");
		file("b/index.html", "<p><a href=\"../a/index.html\">a</a></p>");
		mapper("Docs", "Architecture", "a");
		mapper("Team.Notes", null, "b", new Page("X", file("b/x.html", "<p>x</p>"), null),
				new Page("Home", dir.resolve("b/index.html"), null));
		publish();
		assertEquals("[[x>>doc:Team.Notes.x.WebHome||anchor=\"s\"]]", wiki.pages.get(ROOT).content);
		assertEquals("[[a>>doc:Docs.Architecture.WebHome]]",
				wiki.pages.get("xwiki:Team.Notes.index.WebHome").content);
	}

	@Test
	void navigationEntryWithoutPageListsItsChildren() throws Exception {
		file("a/index.html", "");
		final var group = new Page("Group / [[A]]", null, null);
		new Page("B {{b}}", file("a/b.html", "<p>b</p>"), group);
		mapper("Docs", "Architecture", "a", group);
		publish();
		assertEquals("* [[B ~~{~~{b~~}~~}>>doc:Docs.Architecture.Group / [[A~]~].b.WebHome]]",
				wiki.pages.get("xwiki:Docs.Architecture.Group / [[A]].WebHome").content);
	}

	@Test
	void pagesOfTheSameNameGetDistinctAddresses() throws Exception {
		file("a/index.html", "");
		mapper("Docs", "Architecture", "a", new Page("One", file("a/m1/x.html", "<p>1</p>"), null),
				new Page("Two", file("a/m2/x.html", "<p>2</p>"), null));
		publish();
		assertEquals("1", wiki.pages.get("xwiki:Docs.Architecture.x.WebHome").content);
		assertEquals("2", wiki.pages.get("xwiki:Docs.Architecture.x-2.WebHome").content);
	}

	@Test
	void orphansAreDeletedButNothingElse() throws Exception {
		sample();
		wiki.add("xwiki:Docs.Architecture.gone.deep.WebHome", "", "");
		wiki.add("xwiki:Docs.Architecture.gone.WebPreferences", "", "");
		wiki.add("xwiki:Docs.Architecture.WebPreferences", "", "");
		wiki.add("xwiki:Docs.Other.WebHome", "", "");
		assertEquals(List.of("DELETE xwiki:Docs.Architecture.gone.deep.WebHome"),
				publish().stream().filter(w -> w.startsWith("DELETE")).toList());
	}

	@Test
	void orphansAreOnlyReportedWhenDeletingIsDisabled() throws Exception {
		sample().setDeleteOrphans(false);
		final var mappers = new ArrayList<>(parsed.entrySet());
		// The mapper is a hash key, so it has to be registered again after the change.
		parsed.clear();
		mappers.forEach(e -> parsed.put(e.getKey(), e.getValue()));
		config.setMappers(Set.copyOf(parsed.keySet()));
		wiki.add("xwiki:Docs.Architecture.gone.WebHome", "", "");
		publish();
		assertTrue(wiki.pages.containsKey("xwiki:Docs.Architecture.gone.WebHome"));
	}

	@Test
	void pagesOfAnotherMapperAreNoOrphans() throws Exception {
		sample();
		file("b/index.html", "<p>b</p>");
		mapper("Docs.Architecture", "Nested", "b");
		// Failed to parse, so it is configured but not part of this run.
		config.getMappers().add(new Mapper("Docs.Architecture", "Broken", "c", true));
		wiki.add("xwiki:Docs.Architecture.Broken.WebHome", "", "");
		wiki.add("xwiki:Docs.Architecture.Broken.x.WebHome", "", "");
		publish();
		assertEquals(List.of(), publish());
		assertTrue(wiki.pages.containsKey("xwiki:Docs.Architecture.Nested.WebHome"));
	}

	@Test
	void withoutRootNothingIsDeleted() throws Exception {
		wiki.add("xwiki:Docs.gone.WebHome", "", "");
		mapper("Docs", " ", "a", new Page("X", file("a/x.html", "<p>x</p>"), null));
		assertEquals(List.of("PUT xwiki:Docs.x.WebHome"), publish());
	}

	@Test
	void orphanThatMayNotBeDeletedDoesNotFailTheRun() throws Exception {
		sample();
		wiki.undeletable = "xwiki:Docs.Architecture.a.WebHome";
		wiki.add(wiki.undeletable, "", "");
		wiki.add("xwiki:Docs.Architecture.b.WebHome", "", "");
		publish();
		assertTrue(wiki.pages.containsKey(wiki.undeletable));
		assertTrue(!wiki.pages.containsKey("xwiki:Docs.Architecture.b.WebHome"));
	}

	/** Pages whose order in the navigation is not the alphabetical one. */
	private void unsorted() throws IOException {
		file("a/index.html", "");
		final var two = new Page("2. Two", file("a/two.html", "<p>2</p>"), null);
		new Page("Z", file("a/z.html", "<p>z</p>"), two);
		new Page("A", file("a/a.html", "<p>a</p>"), two);
		mapper("Docs", "Architecture", "a", two, new Page("10. Ten", file("a/ten.html", "<p>10</p>"), null));
	}

	@Test
	void pagesArePinnedInTheOrderOfTheNavigation() throws Exception {
		unsorted();
		publish();
		assertEquals(Map.of(ROOT, List.of("xwiki:Docs.Architecture.two.WebHome", "xwiki:Docs.Architecture.ten.WebHome"),
				"xwiki:Docs.Architecture.two.WebHome", List.of("xwiki:Docs.Architecture.two.z.WebHome",
						"xwiki:Docs.Architecture.two.a.WebHome")),
				wiki.pinned);
		assertEquals(List.of(), publish());
	}

	@Test
	void pagesPinnedBySomeoneElseStayPinned() throws Exception {
		unsorted();
		wiki.pinned.put(ROOT, List.of("xwiki:Docs.Architecture.ten.WebHome", "xwiki:Docs.Architecture.Terminal"));
		publish();
		assertEquals(List.of("xwiki:Docs.Architecture.two.WebHome", "xwiki:Docs.Architecture.ten.WebHome",
				"xwiki:Docs.Architecture.Terminal"), wiki.pinned.get(ROOT));

		wiki.pinned.put(ROOT, List.of("xwiki:Docs.Architecture.Terminal", "xwiki:Docs.Architecture.two.WebHome",
				"xwiki:Docs.Architecture.ten.WebHome"));
		assertEquals(List.of(), publish());
	}

	@Test
	void olderXWikiWithoutPinningIsPublishedUnsorted() throws Exception {
		unsorted();
		wiki.pinned = null;
		publish();
		assertEquals(6, wiki.pages.size());
	}

	@Test
	void missingSpaceHomeIsCreatedOnce() throws Exception {
		sample();
		wiki.pages.remove(SPACE_HOME);
		assertTrue(publish().contains("PUT " + SPACE_HOME));
		assertEquals("Docs", wiki.pages.get(SPACE_HOME).title);
		assertEquals("{{children/}}", wiki.pages.get(SPACE_HOME).content);
		assertEquals(List.of(), publish());
	}

	@Test
	void existingSpaceHomeIsLeftAlone() throws Exception {
		sample();
		assertTrue(!publish().contains("PUT " + SPACE_HOME));
		assertEquals("Written by hand", wiki.pages.get(SPACE_HOME).content);
	}

	@Test
	void spaceHomeThatMayNotBeCreatedDoesNotFailTheRun() throws Exception {
		sample();
		wiki.pages.remove(SPACE_HOME);
		wiki.unwritable = SPACE_HOME;
		publish();
		assertTrue(wiki.pages.containsKey(ROOT));
		assertTrue(!wiki.pages.containsKey(SPACE_HOME));
	}

	@Test
	void spaceHomeSomeoneIsWritingDoesNotFailTheRun() throws Exception {
		unsorted();
		wiki.pages.remove(SPACE_HOME);
		wiki.locked = SPACE_HOME;
		publish();
		assertTrue(!wiki.pages.containsKey(SPACE_HOME));
		assertTrue(wiki.pinned.containsKey(ROOT));
	}

	@Test
	void lockedPageFailsTheRunAfterEverythingElseIsPublished() throws Exception {
		unsorted();
		wiki.add("xwiki:Docs.Architecture.gone.WebHome", "", "");
		wiki.locked = "xwiki:Docs.Architecture.two.WebHome";
		final var e = assertThrows(IOException.class, this::publish);
		assertTrue(e.getMessage().contains(wiki.locked), e.getMessage());
		assertTrue(!wiki.pages.containsKey(wiki.locked));
		assertTrue(wiki.pages.containsKey("xwiki:Docs.Architecture.two.z.WebHome"));
		assertTrue(wiki.pages.containsKey("xwiki:Docs.Architecture.ten.WebHome"));
		assertTrue(!wiki.pages.containsKey("xwiki:Docs.Architecture.gone.WebHome"));
		assertTrue(wiki.pinned.containsKey(ROOT));

		final var page = wiki.locked;
		wiki.locked = "";
		assertEquals(List.of("PUT " + page), publish());
	}

	@Test
	void homeOfASpaceBelowAnotherRootIsNoOrphan() throws Exception {
		file("b/index.html", "<p>b</p>");
		mapper("Docs.Architecture.team", "Nested", "b");
		sample();
		publish();
		assertTrue(wiki.pages.containsKey("xwiki:Docs.Architecture.team.WebHome"));
		assertEquals(List.of(), publish());
	}

	@Test
	void debugModeDoesNotContactTheWiki() throws Exception {
		sample();
		config.setDebug(true);
		config.setUrl("http://127.0.0.1:1");
		assertEquals(List.of(), publish());
	}

	@Test
	void pageWithoutContentFailsInsteadOfBeingEmptied() throws Exception {
		file("a/index.html", "");
		Files.writeString(dir.resolve("a/index.html"), "<p>redirect</p>");
		mapper("Docs", "Architecture", "a");
		final var e = assertThrows(IOException.class, this::publish);
		assertTrue(e.getMessage().contains("index.html"), e.getMessage());
		assertEquals(List.of(), wiki.writes);
	}

	@Test
	void unknownWikiFailsBeforePublishing() throws Exception {
		sample();
		config.getOptions().put("xwiki.wiki", "team");
		assertThrows(IOException.class, this::publish);
		assertEquals(List.of(), wiki.writes);
	}
}
