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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.github.huber_and.docs.antora.AntoraParser;
import io.github.huber_and.docs.confluence.ConfluenceTarget;
import io.github.huber_and.docs.xwiki.XWikiTarget;

/**
 * Checks, on the classpath of the CLI (which bundles {@code input-antora},
 * {@code output-confluence} and {@code output-xwiki}), that they are found through the {@link java.util.ServiceLoader} registrations of those modules.
 *
 * Lives in the CLI module because it is the first one that sees both registrations.
 *
 * @author Andreas Huber
 */
class BundledServicesTest {

	@Test
	void defaultsResolveToAntoraAndConfluence() {
		final var publisher = new Publisher(new Configuration());

		assertEquals(AntoraParser.class, publisher.getParser().getClass());
		assertEquals(ConfluenceTarget.class, publisher.getTarget().getClass());
	}

	@Test
	void legacyParserClassStillSelectsAntora() {
		final var config = new Configuration();
		config.setParserClass("io.github.huber_and.atlassian.wiki.parser.AntoraParser");

		assertEquals(AntoraParser.class, new Publisher(config).getParser().getClass());
	}

	@Test
	void xwikiOutputIsBundled() {
		final var config = new Configuration();
		config.setOutput("xwiki");

		assertEquals(XWikiTarget.class, new Publisher(config).getTarget().getClass());
	}

	@Test
	void unknownOutputListsTheBundledOnes() {
		final var config = new Configuration();
		config.setOutput("nowiki");

		final var e = assertThrows(IllegalStateException.class, () -> new Publisher(config));

		assertTrue(e.getMessage().contains("[confluence, xwiki]"), () -> "unexpected message: " + e.getMessage());
	}
}
