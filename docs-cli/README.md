# Docs Publisher CLI

[![Maven Central](https://img.shields.io/maven-central/v/io.github.huber-and.docs/docs-cli?label=Maven%20Central)](https://mvnrepository.com/artifact/io.github.huber-and.docs/docs-cli)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](../LICENSE)

A standalone command-line tool, `docs-publisher`, for publishing documentation to a wiki —
Confluence by default — for Gradle projects, plain scripts, and CI pipelines that don't use Maven.
It is a thin wrapper around [`docs-publisher-core`](../docs-publisher-core) with the
[`antora`](../input-antora) input and the [`confluence`](../output-confluence) and
[`xwiki`](../output-xwiki) outputs: no
functionality lives here that isn't already in those libraries.

> Moved from `io.github.huber-and.atlassian:atlassian-cli` (atlassian-tools ≤ 0.3.x): the
> launcher is now `docs-publisher`, the jar `docs-cli-<version>-shaded.jar`, and `--space-key` is
> now `--space` (the old flag is still accepted). See
> [Moved from atlassian-tools](../README.md#moved-from-atlassian-tools).

> **Live example:** this tool's Maven counterpart publishes its own project's architecture documentation.
> Compare the [generated Antora site](https://huber-and.github.io/docs-publisher) with the
> [resulting Confluence pages](https://the-hubers.atlassian.net/wiki/spaces/DP/pages/117342209/Architecture) — same source, both targets, publicly readable.

## Features

- **Single self-contained executable**: a shaded jar with no runtime dependencies to resolve.
- **Single- or multi-mapper publishing**: flags for one space, or a YAML `--config` file for
  several.
- **No plaintext password flag**: credentials come from environment variables, a permission-checked
  file, or an interactive prompt — never from a command-line argument. See "Authentication" below.
- **Pluggable input and output**: `--input`/`--output` select them by name, exactly like the
  library and the Maven plugin, and a `--plugin-dir` option extends the shaded jar's otherwise
  closed classpath with your own inputs, outputs or parser classes.

## Requirements

- Java 21 or later.

## Installation

### Launcher script (recommended)

A small script that checks GitHub for the latest release every time it runs, downloads it into a
local cache if it is not already there or is out of date, and then runs it with whatever arguments
you gave the script. There is nothing to upgrade by hand.

**Linux / macOS** (needs `curl` and Java 21+ on `PATH`):

```bash
curl -fsSL https://raw.githubusercontent.com/huber-and/docs-publisher/main/docs-cli/scripts/docs-publisher -o docs-publisher
chmod +x docs-publisher
./docs-publisher --help
```

**Windows** (needs Java 21+ on `PATH`; PowerShell 5.1+ or PowerShell 7+):

```powershell
Invoke-WebRequest -Uri https://raw.githubusercontent.com/huber-and/docs-publisher/main/docs-cli/scripts/docs-publisher.ps1 -OutFile docs-publisher.ps1
powershell -ExecutionPolicy Bypass -File .\docs-publisher.ps1 --help
```

`-ExecutionPolicy Bypass` only applies to this one invocation; it does not change any system-wide
setting. Both scripts cache the jar under `~/.docs-publisher` (`$env:DOCS_PUBLISHER_HOME` /
`%USERPROFILE%\.docs-publisher` if `DOCS_PUBLISHER_HOME` is unset) and re-check the latest release on
every run — set `GITHUB_TOKEN` in the environment to avoid GitHub's low unauthenticated API rate
limit if you invoke the script often (e.g. from CI). The scripts themselves change rarely; there is
no versioned copy to keep in sync — re-downloading the one above always gets the current logic.

### Download the executable jar manually

Download `docs-cli-<version>-shaded.jar` from the project's
[GitHub Releases](https://github.com/huber-and/docs-publisher/releases) and run it directly:

```bash
java -jar docs-cli-<version>-shaded.jar --help
```

### As a library dependency

The plain (non-shaded) jar is published to Maven Central like the other modules:

```xml
<dependency>
    <groupId>io.github.huber-and.docs</groupId>
    <artifactId>docs-cli</artifactId>
    <version>0.4.0</version>
</dependency>
```

## Usage

Publish a single local site to one space:

```bash
java -jar docs-cli.jar \
  --url https://confluence.example.com \
  --space DOCS \
  --path build/site \
  --root "Architecture"
```

Publish to XWiki instead of Confluence:

```bash
export XWIKI_USERNAME=publisher
export XWIKI_PASSWORD=...
java -jar docs-cli.jar \
  --output xwiki \
  --url https://wiki.example.com/xwiki \
  --space DOCS \
  --path build/site \
  --root "Architecture"
```

Publish several mappers from one YAML file:

```bash
java -jar docs-cli.jar --url https://confluence.example.com --config publish.yaml
```

```yaml
# publish.yaml
input: antora                            # optional, the default
output: confluence                       # optional, the default
options:                                 # optional, input-/output-specific
  jira.url: https://example.atlassian.net  # needed for link rendering/detection
  jira.rendering: macro                  # macro (default), link or none
  jira.detectLinks: "true"               # also convert <jira.url>/browse/KEY links
mappers:
  - space: DOCS
    path: build/site
    root: Architecture
    deleteOrphans: true
  - space: API
    path: build/api-site
```

The Jira options can also be given as the top-level keys `jiraUrl`, `jiraRendering` and
`jiraDetectLinks`, and a parser class as `parserClass`; `spaceKey` is accepted in place of `space`.

`--config` and the single-mapper flags (`--space`/`--path`/`--root`/`--delete-orphans`) are
mutually exclusive. `--url`, `--input`, `--output`, `--option`, `--parser-class` and the `--jira-*`
options given on the command line override the corresponding value in the file.

## Options

| Option | Description |
| :--- | :--- |
| `--url <url>` | Base URL of the target wiki. Required. |
| `--space <space>` | Space to publish to (Confluence: the space key; XWiki: the space, with dots between nested ones). Single-mapper mode. `--space-key` is accepted as the former name. |
| `--path <path>` | Local directory to publish. Single-mapper mode. |
| `--root <title>` | Title of the root page to publish under. Optional. |
| `--delete-orphans` / `--no-delete-orphans` | Whether pages that no longer exist locally are moved to the trash. Defaults to `true`, matching the library. |
| `--config <file.yaml>` | Read one or more mappers from a YAML file. Cannot be combined with the single-mapper flags above. |
| `--input <name>` | Input that reads the local content. Default: `antora`. |
| `--output <name>` | Output the content is published to: `confluence` (default) or `xwiki`. |
| `--option <key>=<value>` | Input- or output-specific option, e.g. `jira.url=https://example.atlassian.net` or `xwiki.wiki=<name>`. Repeatable. |
| `--parser-class <fqcn>` | Fully qualified name of a `Parser` that is not registered as an input. Takes precedence over `--input`. |
| `--jira-url <url>` | Confluence output: Jira base URL. Required for `--jira-rendering link` and `--jira-detect-links`. |
| `--jira-rendering <mode>` | Confluence output: how Jira issue keys are rendered: `macro` (Jira macro with key and status, default), `link` (plain link to `<jira-url>/browse/KEY`) or `none`. |
| `--jira-detect-links` | Confluence output: also treat links to `<jira-url>/browse/KEY` whose text is the key itself as issue keys. Links with their own text stay links. |
| `--plugin-dir <dir>` | Directory of additional jars with inputs, outputs or parser classes. See "Custom Input, Output or Parser" below. |
| `--username <name>` | Account name. Not a secret — may be given on the command line. |
| `--credentials-file <file>` | File with `username`/`password` entries. Rejected unless it is readable/writable by its owner only (`chmod 600`). |
| `--debug` | Dry run: resolve everything, but do not write to the wiki. |
| `--verbose`, `-v` | Print stack traces on failure and enable debug logging. |
| `--help`, `-h` | Print usage and exit. |
| `--version` | Print the version and exit. |

## Authentication

There is deliberately no `--password` flag. A command-line argument is not the same threat as a
Maven `-D` property leaking into a CI log — the reason `docs-maven-plugin` gives `username`
and `password` no CLI property — because a standalone process's argument list is *also* visible
through shell history and through `ps`/`/proc/<pid>/cmdline` for as long as the process runs. Both
are worse than a scrubbed CI log.

Credentials are resolved in this order:

1. **Environment variables** — the CI-friendly path. They are named after the output, so a token
   meant for one wiki is never sent to another:
   - `confluence`: `CONFLUENCE_USERNAME` / `CONFLUENCE_API_TOKEN`
   - `xwiki`: `XWIKI_USERNAME` / `XWIKI_PASSWORD`
   - any other output: `<OUTPUT>_USERNAME` / `<OUTPUT>_PASSWORD`, in upper case
2. **`--credentials-file <file>`** — a small properties file:
   ```properties
   username=you@example.com
   password=your-api-token
   ```
   Rejected with a clear error unless its permissions are owner-only (`chmod 600 <file>`); the
   check is skipped, with a one-time notice, on file systems without POSIX permissions.
3. **An interactive prompt**, only when a real terminal is attached — never in a non-interactive
   environment, so the CLI fails fast instead of hanging.

`--username` may still be given on the command line in any of the three cases; only the password
or API token is never accepted that way.

## Custom Input, Output or Parser

`--input`/`--output` select an input or output by name, and `--parser-class` names a parser class
directly, exactly like in the library and the Maven plugin — see
[`docs-publisher-core`'s README](../docs-publisher-core/README.md#custom-input-or-output) for what
an implementation must provide. A jar contributes an input or output by registering it in
`META-INF/services/io.github.huber_and.docs.parser.Parser` or
`META-INF/services/io.github.huber_and.docs.target.Target`.

- **Plain jar**: put your jar on the classpath yourself, e.g.
  `java -cp docs-cli.jar:my-output.jar io.github.huber_and.docs.cli.Main --output my-wiki ...`.
- **Shaded jar**: its classpath is closed, so use `--plugin-dir <dir>` instead — every `*.jar`
  directly inside that directory is added to a class loader consulted before the shaded jar's own,
  the same class-loading order `Publisher` already uses for the Maven plugin's plugin realm. The
  services registered in those jars are found the same way, so `--plugin-dir plugins --output my-wiki`
  works without further configuration.

## License

This project is licensed under the Apache License 2.0 - see the [LICENSE](../LICENSE) file for details.
