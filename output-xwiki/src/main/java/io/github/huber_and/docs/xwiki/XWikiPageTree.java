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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;

import io.github.huber_and.docs.Page;
import lombok.extern.slf4j.Slf4j;

/**
 * Assigns an address in the wiki to every page of a page tree.
 *
 * Pages are nested like the navigation. A page is named after its source file, so
 * its address survives a change of the title; the root page is named after its
 * title.
 *
 * @param base    the page everything is placed below: the root page, or the home
 *                page of the space if there is none
 * @param hasRoot whether {@code base} is a root page that is published itself
 * @param top     the pages directly below {@code base}
 * @param entries the pages, each parent before its children, starting with the root
 *                page if there is one
 * @author Andreas Huber
 */
@Slf4j
record XWikiPageTree(XWikiPageRef base, boolean hasRoot, List<Entry> top, List<Entry> entries) {

	/**
	 * A page and its address.
	 *
	 * @param page     the local page
	 * @param ref      the address in the wiki
	 * @param children the pages directly below it
	 */
	record Entry(Page page, XWikiPageRef ref, List<Entry> children) {
	}

	/**
	 * Builds the tree for the pages of one mapper.
	 *
	 * @param wiki      the wiki identifier
	 * @param space     the space, with dots between nested spaces
	 * @param rootTitle the title of the root page, may be blank
	 * @param path      the directory of the mapper
	 * @param pages     the parsed page tree
	 * @return the pages with their addresses
	 */
	static XWikiPageTree of(final String wiki, final String space, final String rootTitle, final Path path,
			final List<Page> pages) {
		final var spaceHome = XWikiPageRef.ofSpace(wiki, space);
		final List<Entry> entries = new ArrayList<>();
		if (StringUtils.isBlank(rootTitle)) {
			final List<Entry> top = new ArrayList<>();
			addAll(entries, top, spaceHome, pages);
			return new XWikiPageTree(spaceHome, false, top, List.copyOf(entries));
		}
		final var root = spaceHome.child(rootTitle.strip());
		final List<Entry> children = new ArrayList<>();
		entries.add(new Entry(new Page(rootTitle, path.resolve("index.html"), null), root, children));
		addAll(entries, children, root, pages);
		return new XWikiPageTree(root, true, children, List.copyOf(entries));
	}

	private static void addAll(final List<Entry> entries, final List<Entry> siblings, final XWikiPageRef parent,
			final List<Page> pages) {
		final Set<String> used = new HashSet<>();
		for (final Page page : pages) {
			final var name = name(page);
			var unique = name;
			for (var i = 2; !used.add(unique); i++) {
				unique = name + "-" + i;
			}
			if (!unique.equals(name)) {
				log.warn("There is more than one page '{}' below {}, publishing '{}' as '{}'", name, parent,
						page.getTitle(), unique);
			}
			final var entry = new Entry(page, parent.child(unique), new ArrayList<>());
			siblings.add(entry);
			entries.add(entry);
			addAll(entries, entry.children(), entry.ref(), page.getChildren());
		}
	}

	private static String name(final Page page) {
		if (page.getSource() == null) {
			return page.getTitle().strip();
		}
		return page.getSource().getFileName().toString().replaceFirst("(?i)\\.html?$", "");
	}
}
