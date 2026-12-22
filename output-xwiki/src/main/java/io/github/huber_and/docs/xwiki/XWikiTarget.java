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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;

import io.github.huber_and.docs.Attachment;
import io.github.huber_and.docs.Configuration;
import io.github.huber_and.docs.Configuration.Mapper;
import io.github.huber_and.docs.Page;
import io.github.huber_and.docs.parser.Parser;
import io.github.huber_and.docs.target.Target;
import io.github.huber_and.docs.transformer.LinkResolver;
import io.github.huber_and.docs.transformer.LinkResolver.MapperPages;
import io.github.huber_and.docs.transformer.Transformer;
import io.github.huber_and.docs.transformer.Transformer.Result;
import lombok.extern.slf4j.Slf4j;

/**
 * Output that publishes the page tree to XWiki.
 *
 * Selected by the output name {@value #NAME}. The mapper's space is the XWiki
 * space, with dots between nested spaces. The option {@value #OPTION_WIKI} names the
 * wiki of a multi-wiki installation, {@value #DEFAULT_WIKI} by default.
 *
 * Only what differs from the wiki is written: pages are compared by title and
 * content, attachments by size and hash. Pages are shown in the order of the local
 * navigation. If the space has no home page yet, a simple one is created, which is
 * never changed or deleted afterwards.
 *
 * XWiki locks a page while someone edits it. Such a page is left out, and the run
 * fails after everything else has been published.
 *
 * @author Andreas Huber
 */
@Slf4j
public class XWikiTarget implements Target {

	/** The name this output is selected by. */
	public static final String NAME = "xwiki";

	/** Option naming the wiki to publish to. */
	public static final String OPTION_WIKI = "xwiki.wiki";

	/** The main wiki of every XWiki installation. */
	public static final String DEFAULT_WIKI = "xwiki";

	/** Lists the child pages, whatever they are at the time of viewing. */
	private static final String SPACE_HOME_CONTENT = "{{children/}}";

	private Configuration config;

	private Parser parser;

	private String wiki;

	private XWikiClient client;

	private Transformer transformer;

	/** The addresses of all pages of this run, whatever mapper they belong to. */
	private final Set<XWikiPageRef> published = new HashSet<>();

	@Override
	public String name() {
		return NAME;
	}

	/**
	 * Assigns the addresses of all pages and logs in.
	 *
	 * @throws IOException          if XWiki cannot be reached or rejects the login
	 * @throws InterruptedException if the thread is interrupted
	 */
	@Override
	public void init(final Configuration config, final Parser parser, final LinkResolver resolver)
			throws IOException, InterruptedException {
		this.config = config;
		this.parser = parser;
		wiki = StringUtils.defaultIfBlank(config.getOptions().get(OPTION_WIKI), DEFAULT_WIKI).strip();
		published.clear();
		final Map<Path, XWikiPageRef> refs = new HashMap<>();
		for (final MapperPages source : resolver.sources()) {
			final var tree = XWikiPageTree.of(wiki, source.space(), source.rootTitle(), source.path(), source.pages());
			tree.entries().forEach(entry -> published.add(entry.ref()));
			// Root page last, so that a page of the navigation wins over the root page with the
			// same source, and the first of several entries for a page wins over the others.
			final var entries = new ArrayList<>(tree.entries());
			if (tree.hasRoot()) {
				entries.add(entries.removeFirst());
			}
			entries.stream().filter(entry -> entry.page().getSource() != null)
					.forEach(entry -> refs.putIfAbsent(entry.page().getSource().normalize(), entry.ref()));
		}
		transformer = new XWikiTransformer(resolver, refs::get);
		if (config.isDebug()) {
			log.info("Debug mode, XWiki is not contacted");
			return;
		}
		client = new XWikiClient(config.getUrl(), wiki, config.getUsername(), config.getPassword());
		client.checkLogin();
	}

	@Override
	public void publish(final Mapper mapper, final List<Page> pages) throws IOException, InterruptedException {
		if (transformer == null) {
			throw new IllegalStateException("init() must be called before publish()");
		}
		final var tree = XWikiPageTree.of(wiki, mapper.getSpace(), mapper.getRoot(), Path.of(mapper.getPath()), pages);
		final List<XWikiPageRef> locked = new ArrayList<>();
		for (final XWikiPageTree.Entry entry : tree.entries()) {
			try {
				publishPage(entry);
			} catch (final XWikiException e) {
				if (!e.isLocked()) {
					throw e;
				}
				log.error("Page {} not published: {}", entry.ref(), e.getMessage());
				locked.add(entry.ref());
			}
		}
		if (!config.isDebug()) {
			createSpaceHome(XWikiPageRef.ofSpace(wiki, mapper.getSpace()));
		}
		if (!tree.hasRoot()) {
			log.warn("No root page configured for space {}, skipping orphan detection", mapper.getSpace());
		} else if (config.isDebug()) {
			log.info("Debug mode, skipping orphan detection below {}", tree.base());
		} else {
			removeOrphans(tree.base(), mapper);
		}
		if (!config.isDebug()) {
			sortNavigation(tree);
		}
		if (!locked.isEmpty()) {
			throw new IOException("Everything is published except for " + locked.size()
					+ " page(s) that someone is editing, publish again later: "
					+ locked.stream().map(XWikiPageRef::toString).collect(Collectors.joining(", ")));
		}
	}

	/**
	 * Creates the home page of the space if there is none, because the navigation
	 * links to it. An existing one belongs to the people using the wiki.
	 */
	private void createSpaceHome(final XWikiPageRef home) throws IOException, InterruptedException {
		if (published.contains(home)) {
			return;
		}
		try {
			if (client.getPage(home).isEmpty()) {
				log.info("Creating missing home page {}", home);
				client.putPage(home, home.spaces().getLast(), SPACE_HOME_CONTENT);
			}
		} catch (final XWikiException e) {
			// The user may have been granted access to the root page only, and a page that is
			// locked is just being written by someone else.
			if (e.getStatus() != 401 && e.getStatus() != 403 && !e.isLocked()) {
				throw e;
			}
			log.warn("Home page {} not created: {}", home, e.getMessage());
		}
	}

	/**
	 * Makes XWiki show the pages in the order of the local navigation instead of
	 * sorted by title, by pinning them.
	 */
	private void sortNavigation(final XWikiPageTree tree) throws IOException, InterruptedException {
		final Map<XWikiPageRef, List<XWikiPageTree.Entry>> levels = new LinkedHashMap<>();
		levels.put(tree.base(), tree.top());
		tree.entries().forEach(entry -> levels.put(entry.ref(), entry.children()));
		for (final var level : levels.entrySet()) {
			// A single page has no order, and pinning it would only add a settings page.
			if (level.getValue().size() < 2) {
				continue;
			}
			final var pinned = client.getPinnedPages(level.getKey());
			if (pinned.isEmpty()) {
				log.warn("This version of XWiki cannot set the page order, pages are sorted by title");
				return;
			}
			final var order = new ArrayList<>(level.getValue().stream().map(XWikiPageTree.Entry::ref).toList());
			// Pages pinned by someone else stay pinned, behind ours unless the order is right already.
			if (pinned.get().stream().filter(order::contains).toList().equals(order)) {
				continue;
			}
			pinned.get().stream().filter(page -> !order.contains(page)).forEach(order::add);
			log.info("Setting the order of the pages below {}", level.getKey());
			client.setPinnedPages(level.getKey(), order);
		}
	}

	private void publishPage(final XWikiPageTree.Entry entry) throws IOException, InterruptedException {
		final var page = entry.page();
		final var ref = entry.ref();
		final Result result;
		if (page.getSource() == null) {
			// A navigation entry without a page only groups others, so it lists them.
			result = new Result();
			result.setContent(entry.children().stream()
					.map(child -> "* [[" + XWikiSyntax.label(XWikiSyntax.escape(child.page().getTitle())) + ">>doc:"
							+ XWikiSyntax.reference(child.ref().localReference()) + "]]")
					.collect(Collectors.joining("\n")));
		} else {
			final var content = parser.loadContent(page);
			if (content == null) {
				throw new IOException("No page content found in " + page.getSource());
			}
			result = transformer.transform(page, content);
		}
		if (config.isDebug()) {
			log.info("Debug mode, not publishing {} with {} attachment(s)", ref, result.getAttachments().size());
			return;
		}
		final var remote = client.getPage(ref);
		if (remote.isPresent() && remote.get().matches(page.getTitle(), result.getContent())) {
			log.info("Page {} is up-to-date, skipping update", ref);
		} else {
			log.info("{} page {}", remote.isPresent() ? "Updating" : "Creating", ref);
			client.putPage(ref, page.getTitle(), result.getContent());
		}
		syncAttachments(ref, result.getAttachments());
	}

	/**
	 * Uploads new and changed attachments and deletes those no longer used.
	 *
	 * The hash of a remote file has to be computed from a download, because XWiki does
	 * not offer one. So the sizes are compared first.
	 */
	private void syncAttachments(final XWikiPageRef ref, final List<Attachment> attachments)
			throws IOException, InterruptedException {
		final Map<String, Path> local = new LinkedHashMap<>();
		for (final Attachment attachment : attachments) {
			final var previous = local.putIfAbsent(attachment.getFileName(), attachment.getSource());
			if (previous != null && !previous.equals(attachment.getSource())) {
				log.warn("Two different files named {} on page {}, using {}", attachment.getFileName(), ref, previous);
			}
		}
		final var remote = client.getAttachments(ref);
		for (final var file : local.entrySet()) {
			final var name = file.getKey();
			if (!remote.containsKey(name)) {
				log.info("Uploading new attachment {}", name);
			} else if (isChanged(ref, name, file.getValue(), remote.get(name))) {
				log.info("Attachment {} changed, uploading new version", name);
			} else {
				log.debug("Attachment {} is up-to-date, skipping upload", name);
				continue;
			}
			client.putAttachment(ref, name, file.getValue());
		}
		for (final String name : remote.keySet()) {
			if (!local.containsKey(name)) {
				log.info("Attachment {} no longer exists locally, moving to recycle bin", name);
				client.deleteAttachment(ref, name);
			}
		}
	}

	private boolean isChanged(final XWikiPageRef ref, final String name, final Path source, final long remoteSize)
			throws IOException, InterruptedException {
		if (Files.size(source) != remoteSize) {
			return true;
		}
		try (var in = Files.newInputStream(source)) {
			return !XWikiClient.sha256(in).equals(client.getAttachmentHash(ref, name));
		}
	}

	/**
	 * Moves pages below the root page that this run does not publish to the recycle
	 * bin, or only reports them if the mapper says so.
	 *
	 * Leaves alone what cannot stem from an earlier run: pages that are not the home
	 * page of their space, among them {@code WebPreferences}, which holds the access
	 * rights of a space. Pages of other mappers and the home pages of their spaces are
	 * left alone as well, also when their content could not be parsed this time.
	 */
	private void removeOrphans(final XWikiPageRef root, final Mapper mapper) throws IOException, InterruptedException {
		final var others = config.getMappers().stream().filter(other -> !other.equals(mapper))
				.map(other -> XWikiPageTree.of(wiki, other.getSpace(), other.getRoot(), Path.of(other.getPath()), List.of())
						.base())
				.filter(base -> base.isBelow(root)).toList();
		final var spaceHomes = config.getMappers().stream().map(any -> XWikiPageRef.ofSpace(wiki, any.getSpace()))
				.collect(Collectors.toSet());
		final var orphans = client.findPagesBelow(root).stream()
				.filter(page -> XWikiPageRef.HOME.equals(page.name()) && !published.contains(page))
				.filter(page -> !spaceHomes.contains(page))
				.filter(page -> others.stream().noneMatch(base -> page.equals(base) || page.isBelow(base))).toList();
		if (orphans.isEmpty()) {
			log.info("Page structure below {} is in sync", root);
		}
		for (final XWikiPageRef orphan : orphans) {
			if (!mapper.isDeleteOrphans()) {
				log.info("Would move to recycle bin: {}, set deleteOrphans to enable", orphan);
				continue;
			}
			log.info("Moving orphaned page to recycle bin: {}", orphan);
			try {
				client.deletePage(orphan);
			} catch (final XWikiException e) {
				// Deleting takes more rights than editing if someone else created the page.
				log.error("Failed to delete orphaned page {}: {}", orphan, e.getMessage());
			}
		}
	}
}
