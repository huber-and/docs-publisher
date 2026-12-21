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
package io.github.huber_and.docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.jsoup.nodes.Element;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.huber_and.docs.Configuration.Mapper;
import io.github.huber_and.docs.parser.Parser;
import io.github.huber_and.docs.target.Target;
import io.github.huber_and.docs.transformer.LinkResolver;

/**
 * Tests the resolution of input (parser) and output (target), by service name and
 * by parser class.
 *
 * {@link RecordingParser} and {@link RecordingTarget} are registered as services in
 * {@code src/test/resources/META-INF/services}.
 *
 * @author Andreas Huber
 */
class PublisherParserResolutionTest {

	/** Set by {@link Detonator}'s static initializer if it is ever initialized. */
	static boolean detonated = false;

	/** A class that is not a {@link Parser} and must never be initialized. */
	static class Detonator {
		static {
			detonated = true;
		}
	}

	/** A minimal parser implementation recording that {@code init} was called. */
	public static class RecordingParser implements Parser {

		Configuration config;

		@Override
		public String name() {
			return "recording";
		}

		@Override
		public void init(final Configuration config) throws IOException {
			this.config = config;
		}

		@Override
		public List<Page> resolvePages(final Path root) throws IOException {
			return List.of();
		}

		@Override
		public Element loadContent(final Page page) throws IOException {
			return null;
		}
	}

	/** A minimal parser that is not registered as a service. */
	public static class UnregisteredParser extends RecordingParser {
		@Override
		public String name() {
			return "unregistered";
		}
	}

	/** A minimal target recording the mappers it published. */
	public static class RecordingTarget implements Target {

		LinkResolver resolver;

		final List<Mapper> published = new ArrayList<>();

		@Override
		public String name() {
			return "recording";
		}

		@Override
		public void init(final Configuration config, final Parser parser, final LinkResolver resolver) {
			this.resolver = resolver;
		}

		@Override
		public void publish(final Mapper mapper, final List<Page> pages) {
			published.add(mapper);
		}
	}

	private Configuration config;

	@BeforeEach
	void setUp() {
		detonated = false;
		config = new Configuration();
		config.setUrl("https://wiki.example.com");
		config.setInput("recording");
		config.setOutput("recording");
	}

	@Test
	void defaultsAreAntoraAndConfluence() {
		final var defaults = new Configuration();

		assertEquals("antora", defaults.getInput());
		assertEquals("confluence", defaults.getOutput());
	}

	@Test
	void inputAndOutputAreResolvedByName() {
		final var publisher = new Publisher(config);

		assertEquals(RecordingParser.class, publisher.getParser().getClass());
		assertEquals(config, ((RecordingParser) publisher.getParser()).config,
				"init() must receive the configuration");
		assertEquals(RecordingTarget.class, publisher.getTarget().getClass());
	}

	@Test
	void namesAreMatchedCaseInsensitively() {
		config.setInput(" Recording ");
		config.setOutput("RECORDING");

		assertEquals(RecordingParser.class, new Publisher(config).getParser().getClass());
	}

	@Test
	void unknownInputNamesTheAvailableOnes() {
		config.setInput("asciidoc");

		final var e = assertThrows(IllegalStateException.class, () -> new Publisher(config));

		assertTrue(e.getMessage().contains("'asciidoc'") && e.getMessage().contains("recording"),
				() -> "unexpected message: " + e.getMessage());
	}

	@Test
	void unknownOutputIsRejected() {
		config.setOutput("xwiki");

		final var e = assertThrows(IllegalStateException.class, () -> new Publisher(config));

		assertTrue(e.getMessage().contains("'xwiki'"), () -> "unexpected message: " + e.getMessage());
	}

	@Test
	void blankParserClassFallsBackToInput() {
		config.setParserClass("  ");

		assertEquals(RecordingParser.class, new Publisher(config).getParser().getClass());
	}

	@Test
	void parserClassTakesPrecedenceOverInput() {
		config.setParserClass(UnregisteredParser.class.getName());

		final var parser = new Publisher(config).getParser();

		assertEquals(UnregisteredParser.class, parser.getClass());
		assertEquals(config, ((RecordingParser) parser).config, "init() must receive the configuration");
	}

	@Test
	void legacyAntoraParserClassIsMappedToTheAntoraInput() {
		config.setParserClass("io.github.huber_and.atlassian.wiki.parser.AntoraParser");

		final var e = assertThrows(IllegalStateException.class, () -> new Publisher(config));

		// no Antora input in this module: the mapping is visible in the requested name
		assertTrue(e.getMessage().contains("'antora'"), () -> "unexpected message: " + e.getMessage());
	}

	@Test
	void unknownParserClassIsRejected() {
		config.setParserClass("com.example.DoesNotExist");

		final var e = assertThrows(IllegalStateException.class, () -> new Publisher(config));

		assertTrue(e.getMessage().contains("com.example.DoesNotExist"), () -> "unexpected message: " + e.getMessage());
	}

	@Test
	void classNotImplementingParserIsRejectedWithoutBeingInitialized() {
		config.setParserClass(Detonator.class.getName());

		final var e = assertThrows(IllegalStateException.class, () -> new Publisher(config));

		assertTrue(e.getMessage().contains("does not implement"), () -> "unexpected message: " + e.getMessage());
		assertFalse(detonated, "static initializer of a non-Parser class must not run");
	}

	@Test
	void publishInitializesTheTargetAndPublishesEveryMapper(@TempDir final Path tmp) {
		config.getMappers().add(new Mapper("DOCS", "Root", tmp.toString(), true));
		final var publisher = new Publisher(config);

		publisher.publish();

		final var target = (RecordingTarget) publisher.getTarget();
		assertTrue(target.resolver != null, "init() must receive the link resolver");
		assertEquals(List.of("DOCS"), target.published.stream().map(Mapper::getSpace).toList());
	}

	@Test
	@SuppressWarnings("deprecation")
	void spaceKeyIsAnAliasForSpace() {
		final var mapper = new Mapper();
		mapper.setSpaceKey("AT");

		assertEquals("AT", mapper.getSpace());
		assertEquals("AT", mapper.getSpaceKey());
	}
}
