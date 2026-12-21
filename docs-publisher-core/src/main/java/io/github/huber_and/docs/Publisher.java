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

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.TreeSet;
import java.util.function.Function;

import org.apache.commons.lang3.StringUtils;

import io.github.huber_and.docs.Configuration.Mapper;
import io.github.huber_and.docs.parser.Parser;
import io.github.huber_and.docs.target.Target;
import io.github.huber_and.docs.transformer.LinkResolver;
import io.github.huber_and.docs.transformer.LinkResolver.MapperPages;
import lombok.extern.slf4j.Slf4j;

/**
 * Main publisher class: reads the local content with the configured input and
 * publishes it to the configured output.
 *
 * This class orchestrates the entire publishing process, coordinating between
 * the {@link Parser} (input), the {@link LinkResolver} and the {@link Target}
 * (output). It processes all configured mappers and publishes content to their
 * respective spaces.
 *
 * @author Andreas Huber
 */
@Slf4j
public class Publisher {

	/**
	 * Class names of parsers that moved when the publisher left atlassian-tools,
	 * mapped to the input name that replaces them, so that existing configurations
	 * keep working.
	 */
	private static final Map<String, String> LEGACY_PARSER_CLASSES = Map.of(
			"io.github.huber_and.atlassian.wiki.parser.AntoraParser", Configuration.DEFAULT_INPUT);

	/** The configuration containing space mappings and authentication details. */
	private final Configuration config;

	/** The parser for extracting page content from source files. */
	private final Parser parser;

	/** The output the content is published to. */
	private final Target target;

	/**
	 * Constructs a Publisher with the given configuration.
	 *
	 * Input and output are resolved right away, so that a misconfigured name fails
	 * before any content is read.
	 *
	 * @param config the publisher configuration
	 * @throws IllegalStateException if the input or output cannot be resolved
	 */
	public Publisher(final Configuration config) {
		this.config = config;
		this.parser = createParser(config);
		this.target = createTarget(config);
	}

	/**
	 * Returns the parser resolved from the configuration.
	 *
	 * @return the parser used to read the local content
	 */
	protected Parser getParser() {
		return parser;
	}

	/**
	 * Returns the output resolved from the configuration.
	 *
	 * @return the target the content is published to
	 */
	protected Target getTarget() {
		return target;
	}

	/**
	 * Resolves and initializes the {@link Parser}: by class name if
	 * {@code Configuration.parserClass} is set, otherwise by
	 * {@code Configuration.input} among the registered parsers.
	 *
	 * @param config the publisher configuration
	 * @return the initialized parser
	 * @throws IllegalStateException if the parser cannot be resolved or initialized
	 */
	private static Parser createParser(final Configuration config) {
		final var className = StringUtils.trimToNull(config.getParserClass());
		final Parser parser;
		if (className != null && !LEGACY_PARSER_CLASSES.containsKey(className)) {
			parser = instantiateParser(className);
		} else {
			if (className != null) {
				log.warn("Parser class {} has moved; using input '{}' instead. Configure the input by name.",
						className, LEGACY_PARSER_CLASSES.get(className));
			}
			final var name = className != null ? LEGACY_PARSER_CLASSES.get(className)
					: StringUtils.defaultIfBlank(config.getInput(), Configuration.DEFAULT_INPUT);
			parser = findService(Parser.class, Parser::name, name);
		}
		try {
			parser.init(config);
		} catch (final IOException | RuntimeException e) {
			throw new IllegalStateException("Failed to initialize parser " + parser.getClass().getName(), e);
		}
		log.info("Using input {} ({})", parser.name(), parser.getClass().getName());
		return parser;
	}

	/**
	 * Instantiates a parser by class name.
	 *
	 * The class is resolved without running its static initializers and is only
	 * instantiated after it has been verified to implement {@link Parser}, so that
	 * a misconfigured class name cannot execute arbitrary code.
	 *
	 * @param className the fully qualified class name
	 * @return the new, uninitialized parser
	 * @throws IllegalStateException if the class cannot be resolved, does not
	 *                               implement {@link Parser}, or cannot be
	 *                               instantiated
	 */
	private static Parser instantiateParser(final String className) {
		final Class<?> type;
		try {
			type = loadClass(className);
		} catch (final ClassNotFoundException | LinkageError e) {
			throw new IllegalStateException("Parser class not found on the classpath: " + className, e);
		}
		if (!Parser.class.isAssignableFrom(type)) {
			throw new IllegalStateException(
					"Parser class " + type.getName() + " does not implement " + Parser.class.getName());
		}
		try {
			return type.asSubclass(Parser.class).getDeclaredConstructor().newInstance();
		} catch (final ReflectiveOperationException e) {
			throw new IllegalStateException("Failed to instantiate parser class: " + type.getName(), e);
		}
	}

	/**
	 * Resolves the {@link Target} named by {@code Configuration.output}.
	 *
	 * @param config the publisher configuration
	 * @return the target, not yet initialized
	 * @throws IllegalStateException if no target of that name is registered
	 */
	private static Target createTarget(final Configuration config) {
		final var name = StringUtils.defaultIfBlank(config.getOutput(), Configuration.DEFAULT_OUTPUT);
		final var target = findService(Target.class, Target::name, name);
		log.info("Using output {} ({})", target.name(), target.getClass().getName());
		return target;
	}

	/**
	 * Finds the registered service implementation with the given name.
	 *
	 * The thread context class loader is searched first so that an implementation
	 * supplied by the surrounding build — a Maven plugin class realm or the CLI's
	 * plugin directory, for instance — is found; the class loader of this library
	 * is searched as a fallback.
	 *
	 * @param <T>    the service type
	 * @param type   the service interface
	 * @param naming extracts the name of an implementation
	 * @param name   the requested name, compared case-insensitively
	 * @return a new instance of the matching implementation
	 * @throws IllegalStateException if no implementation has that name
	 */
	static <T> T findService(final Class<T> type, final Function<T, String> naming,
			final String name) {
		final var available = new TreeSet<String>();
		for (final var loader : classLoaders(type)) {
			final Optional<T> match = ServiceLoader.load(type, loader).stream().map(ServiceLoader.Provider::get)
					.peek(s -> available.add(naming.apply(s)))
					.filter(s -> naming.apply(s).equalsIgnoreCase(name.strip())).findFirst();
			if (match.isPresent()) {
				return match.get();
			}
		}
		throw new IllegalStateException("No " + type.getSimpleName().toLowerCase(Locale.ROOT)
				+ " named '" + name + "' found; available: " + available);
	}

	private static List<ClassLoader> classLoaders(final Class<?> type) {
		final var loaders = new ArrayList<ClassLoader>();
		final var contextLoader = Thread.currentThread().getContextClassLoader();
		if (contextLoader != null) {
			loaders.add(contextLoader);
		}
		if (!loaders.contains(type.getClassLoader())) {
			loaders.add(type.getClassLoader());
		}
		return loaders;
	}

	/**
	 * Loads the given class without initializing it, from the thread context class
	 * loader first and from the class loader of this library as a fallback.
	 *
	 * @param className the fully qualified class name to load
	 * @return the loaded, uninitialized class
	 * @throws ClassNotFoundException if no class loader can resolve the name
	 */
	private static Class<?> loadClass(final String className) throws ClassNotFoundException {
		final var contextLoader = Thread.currentThread().getContextClassLoader();
		if (contextLoader != null) {
			try {
				return Class.forName(className, false, contextLoader);
			} catch (final ClassNotFoundException e) {
				log.debug("Parser class {} not visible to the context class loader, falling back", className);
			}
		}
		return Class.forName(className, false, Parser.class.getClassLoader());
	}

	/**
	 * Publishes content to all configured spaces.
	 *
	 * Runs in two phases: every mapper is parsed first, then the resulting page
	 * trees are combined into a single link index and the content is published. The
	 * order matters for cross-space links — a page can only be linked by title and
	 * space once the page trees of all mappers are known.
	 *
	 * A mapper that fails to parse is reported and skipped; the remaining mappers
	 * are still published, but without its pages in the index.
	 */
	public void publish() {
		final List<String> failed = new ArrayList<>();
		final Map<Mapper, List<Page>> parsed = new LinkedHashMap<>();
		for (final Mapper mapper : config.getMappers()) {
			try {
				final var pages = parser.resolvePages(Path.of(mapper.getPath()));
				pages.forEach(p -> dump(p, 1));
				parsed.put(mapper, pages);
			} catch (final Exception e) {
				log.error("Failed to parse content for space {}", mapper.getSpace(), e);
				failed.add(mapper.getSpace());
			}
		}

		final var resolver = LinkResolver
				.of(parsed.entrySet().stream().map(e -> new MapperPages(e.getKey().getSpace(),
						Path.of(e.getKey().getPath()), e.getKey().getRoot(), e.getValue())).toList());
		try {
			target.init(config, parser, resolver);
		} catch (final Exception e) {
			throw new IllegalStateException("Failed to initialize output " + target.name() + ": " + e.getMessage(),
					e);
		}

		for (final var entry : parsed.entrySet()) {
			if (!publish(entry.getKey(), entry.getValue())) {
				failed.add(entry.getKey().getSpace());
			}
		}
		if (!failed.isEmpty()) {
			throw new IllegalStateException("Failed to publish to spaces: " + failed);
		}
	}

	/**
	 * Publishes already parsed content to a specific space.
	 *
	 * Errors are logged and reported via the return value so the surrounding loop
	 * can continue with the remaining mappers.
	 *
	 * @param mapper the space mapper defining the target space and source path
	 * @param pages  the page tree parsed for this mapper
	 * @return {@code true} on success, {@code false} if publishing this mapper
	 *         failed
	 */
	protected boolean publish(final Mapper mapper, final List<Page> pages) {
		try {
			target.publish(mapper, pages);
			return true;
		} catch (final Exception e) {
			log.error("Failed to publish to space {}", mapper.getSpace(), e);
			return false;
		}
	}

	/**
	 * Logs the page hierarchy for debugging purposes.
	 *
	 * @param page  the page to log
	 * @param depth the current depth in the hierarchy
	 */
	private void dump(final Page page, final int depth) {
		log.info("{}> {}", StringUtils.repeat('-', depth), page.getTitle());
		page.getChildren().forEach(p -> dump(p, depth + 1));
	}
}
