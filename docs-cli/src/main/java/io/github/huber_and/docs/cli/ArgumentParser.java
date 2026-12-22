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
package io.github.huber_and.docs.cli;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;

/**
 * Hand-written command-line parser: turns {@code argv} into a
 * {@link CliOptions}.
 *
 * <p>
 * Written by hand rather than via a parsing library, consistent with the
 * project's otherwise minimal dependency footprint; see
 * {@code architecture-docs} ADR-8 for the reasoning.
 *
 * @author Andreas Huber
 */
public final class ArgumentParser {

	/** Printed on {@code --help} and prefixed to every usage error. */
	public static final String USAGE = """
			Usage: docs-publisher --url <url> [--space <space> --path <path> [--root <title>] [--no-delete-orphans] | --config <file.yaml>]
			                      [--input <name>] [--output <name>] [--option <key>=<value>]... [--parser-class <fqcn>] [--plugin-dir <dir>]
			                      [--jira-url <url>] [--jira-rendering macro|link|none] [--jira-detect-links] [--username <name>] [--credentials-file <file>]
			                      [--debug] [--verbose|-v] [--help|-h] [--version]

			  --url <url>              Base URL of the target wiki. Required.
			  --space <space>          Space to publish to (Confluence: the space key;
			                           XWiki: the space, dots between nested ones). Single-mapper mode.
			                           --space-key is accepted as the former name.
			  --path <path>            Local directory to publish. Single-mapper mode.
			  --root <title>           Title of the root page to publish under. Optional.
			  --delete-orphans         Remove pages that no longer exist locally (to the trash; default).
			  --no-delete-orphans      Only report orphaned pages, do not remove them.
			  --config <file.yaml>     Read one or more mappers from a YAML file. Cannot be combined
			                           with --space/--path/--root/--delete-orphans.
			  --input <name>           Input that reads the local content. Default: antora.
			  --output <name>          Output the content is published to. confluence (default) or xwiki.
			  --option <key>=<value>   Input- or output-specific option, e.g. jira.url=https://... or
			                           xwiki.wiki=<name>. Repeatable.
			  --parser-class <fqcn>    Fully qualified name of a Parser not registered as an input.
			  --plugin-dir <dir>       Directory of additional jars with inputs, outputs or parser classes.
			  --jira-url <url>         Confluence: Jira base URL. Needed for --jira-rendering link and --jira-detect-links.
			  --jira-rendering <mode>  Confluence: Jira issue keys as 'macro' (key and status, default), 'link' or 'none'.
			  --jira-detect-links      Confluence: also treat links to <jira-url>/browse/KEY with the key as text as issue keys.
			  --username <name>        Account name. Not required with an env-var token.
			  --credentials-file <file> File with 'username'/'password' entries; must be chmod 600.
			  --debug                  Dry run: resolve everything, but do not write to the wiki.
			  --verbose, -v            Print stack traces and enable debug logging.
			  --help, -h               Print this message and exit.
			  --version                Print the version and exit.

			Credentials are never accepted as a command-line flag. In order of precedence:
			  1. Environment variables: CONFLUENCE_USERNAME / CONFLUENCE_API_TOKEN, or with
			     --output xwiki XWIKI_USERNAME / XWIKI_PASSWORD.
			  2. --credentials-file (rejected unless it is readable/writable by its owner only).
			  3. An interactive prompt, only when a terminal is attached.
			""";

	private ArgumentParser() {
	}

	/**
	 * Parses the given arguments.
	 *
	 * @param args the raw command-line arguments
	 * @return the parsed options
	 * @throws ArgumentParseException if the arguments are invalid
	 */
	public static CliOptions parse(final String[] args) throws ArgumentParseException {
		final var options = new CliOptions();
		final Iterator<String> it = Arrays.asList(args).iterator();
		while (it.hasNext()) {
			final var arg = it.next();
			switch (arg) {
				case "--help", "-h" -> options.setHelp(true);
				case "--version" -> options.setVersion(true);
				case "--debug" -> options.setDebug(true);
				case "--verbose", "-v" -> options.setVerbose(true);
				case "--delete-orphans" -> options.setDeleteOrphans(true);
				case "--no-delete-orphans" -> options.setDeleteOrphans(false);
				case "--url" -> options.setUrl(nextValue(it, arg));
				case "--space", "--space-key" -> options.setSpace(nextValue(it, arg));
				case "--input" -> options.setInput(nextValue(it, arg));
				case "--output" -> options.setOutput(nextValue(it, arg));
				case "--option" -> option(options, nextValue(it, arg));
				case "--path" -> options.setPath(nextValue(it, arg));
				case "--root" -> options.setRoot(nextValue(it, arg));
				case "--parser-class" -> options.setParserClass(nextValue(it, arg));
				case "--jira-url" -> options.setJiraUrl(nextValue(it, arg));
				case "--jira-rendering" -> options.setJiraRendering(jiraRendering(nextValue(it, arg)));
				case "--jira-detect-links" -> options.setJiraDetectLinks(true);
				case "--username" -> options.setUsername(nextValue(it, arg));
				case "--config" -> options.setConfigFile(Path.of(nextValue(it, arg)));
				case "--plugin-dir" -> options.setPluginDir(Path.of(nextValue(it, arg)));
				case "--credentials-file" -> options.setCredentialsFile(Path.of(nextValue(it, arg)));
				default -> throw usageError("Unknown option: " + arg);
			}
		}
		if (!options.isHelp() && !options.isVersion()) {
			validate(options);
		}
		return options;
	}

	private static void option(final CliOptions options, final String value) throws ArgumentParseException {
		final var separator = value.indexOf('=');
		if (separator <= 0) {
			throw usageError("--option must be given as <key>=<value>, not: " + value);
		}
		options.getOptions().put(value.substring(0, separator).strip(), value.substring(separator + 1));
	}

	private static String jiraRendering(final String value) throws ArgumentParseException {
		if (!Set.of("macro", "link", "none").contains(value.toLowerCase(Locale.ROOT))) {
			throw usageError("--jira-rendering must be macro, link or none, not: " + value);
		}
		return value;
	}

	private static String nextValue(final Iterator<String> it, final String flag) throws ArgumentParseException {
		if (!it.hasNext()) {
			throw usageError(flag + " requires a value");
		}
		return it.next();
	}

	private static void validate(final CliOptions options) throws ArgumentParseException {
		if (StringUtils.isBlank(options.getUrl())) {
			throw usageError("--url is required");
		}
		final var singleMapperFlagsSet = options.getSpace() != null || options.getPath() != null
				|| options.getRoot() != null || options.getDeleteOrphans() != null;
		if (options.getConfigFile() != null) {
			if (singleMapperFlagsSet) {
				throw usageError(
						"--config cannot be combined with --space/--path/--root/--delete-orphans");
			}
		} else if (StringUtils.isBlank(options.getSpace()) || StringUtils.isBlank(options.getPath())) {
			throw usageError("--space and --path are required unless --config is given");
		}
	}

	private static ArgumentParseException usageError(final String message) {
		return new ArgumentParseException(message + "\n\n" + USAGE);
	}
}
