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

import java.util.List;

import org.junit.jupiter.api.Test;

class XWikiPageRefTest {

	@Test
	void ofSpaceSplitsNestedSpacesAtUnescapedDots() {
		assertEquals(new XWikiPageRef("xwiki", List.of("Docs", "v1.2"), "WebHome"),
				XWikiPageRef.ofSpace("xwiki", "Docs.v1\\.2"));
	}

	@Test
	void parseReadsReferencesAsReturnedByXWiki() {
		assertEquals(new XWikiPageRef("xwiki", List.of("Spike", "a.b", "a:b", "a\\b", "a/b"), "x:y@z.w"),
				XWikiPageRef.parse("xwiki:Spike.a\\.b.a\\:b.a\\\\b.a/b.x:y@z\\.w"));
	}

	@Test
	void parseIsTheInverseOfToString() {
		final var page = new XWikiPageRef("my:wiki", List.of("a.b", "c:d", "e\\"), "f.g:h\\i");
		assertEquals(page, XWikiPageRef.parse(page.toString()));
	}

	@Test
	void parseRejectsIncompleteReferences() {
		assertThrows(IllegalArgumentException.class, () -> XWikiPageRef.parse("Docs.WebHome"));
		assertThrows(IllegalArgumentException.class, () -> XWikiPageRef.parse("xwiki:WebHome"));
		assertThrows(IllegalArgumentException.class, () -> XWikiPageRef.parse("xwiki:Docs..WebHome"));
	}

	@Test
	void childIsNestedPageWithEscapedReference() {
		final var child = XWikiPageRef.ofSpace("xwiki", "Docs").child("v1.2_x");
		assertEquals("Docs.v1\\.2_x.WebHome", child.localReference());
		assertEquals("xwiki:Docs.v1\\.2_x.WebHome", child.toString());
	}

	@Test
	void restPathHasOneEncodedSegmentPerSpace() {
		assertEquals("/wikis/xwiki/spaces/Docs/spaces/a%20b%2Bc%2Fd/spaces/%C3%BC%23%3F/pages/WebHome",
				XWikiPageRef.ofSpace("xwiki", "Docs").child("a b+c/d").child("ü#?").restPath());
	}

	@Test
	void namesThatWouldChangeThePathAreRejected() {
		final var space = XWikiPageRef.ofSpace("xwiki", "Docs");
		assertThrows(IllegalArgumentException.class, () -> space.child(".."));
		assertThrows(IllegalArgumentException.class, () -> space.child("."));
		assertThrows(IllegalArgumentException.class, () -> space.child(" "));
		final List<String> none = List.of();
		assertThrows(IllegalArgumentException.class, () -> new XWikiPageRef("xwiki", none, "WebHome"));
	}

	@Test
	void isBelowComparesWholeNames() {
		final var root = XWikiPageRef.ofSpace("xwiki", "Docs.Root");
		assertTrue(root.child("a").isBelow(root));
		assertTrue(root.child("a").child("b").isBelow(root));
		assertTrue(new XWikiPageRef("xwiki", List.of("Docs", "Root"), "Terminal").isBelow(root));
		assertFalse(root.isBelow(root));
		assertFalse(XWikiPageRef.ofSpace("xwiki", "Docs").isBelow(root));
		assertFalse(XWikiPageRef.ofSpace("xwiki", "Docs.Root2").isBelow(root));
		assertFalse(XWikiPageRef.ofSpace("other", "Docs.Root.a").isBelow(root));
	}
}
