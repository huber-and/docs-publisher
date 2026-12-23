# Docs Publisher

[![Maven Central](https://img.shields.io/maven-central/v/io.github.huber-and.docs/docs-maven-plugin?label=Maven%20Central)](https://mvnrepository.com/artifact/io.github.huber-and.docs/docs-maven-plugin)
[![Build](https://img.shields.io/github/actions/workflow/status/huber-and/docs-publisher/build.yml?branch=main&label=build)](https://github.com/huber-and/docs-publisher/actions/workflows/build.yml)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-21%2B-orange)](https://adoptium.net/)
[![OpenSSF Scorecard](https://api.securityscorecards.dev/projects/github.com/huber-and/docs-publisher/badge)](https://scorecard.dev/viewer/?uri=github.com/huber-and/docs-publisher)

Publishes documentation written in AsciiDoc and built with Antora to a wiki — Confluence
or XWiki, the open-source EU alternative that openDesk uses as its wiki. Inputs and outputs are pluggable: a library, a Maven plugin and a standalone CLI share the
same publisher, which reads the local content with an *input* (`antora`) and writes it with an
*output* (`confluence` or `xwiki`), each selected by name and extensible with your own implementations.

## Same source, every target

This project's own architecture documentation is written once in AsciiDoc and published to three
places by the workflows in this repository. Chapter 5 in all of them, side by side:

| Antora site | Confluence | XWiki |
| :---: | :---: | :---: |
| [![Chapter 5 of the architecture documentation on the generated Antora site](.github/images/antora-site.png)](https://huber-and.github.io/docs-publisher) | [![The same chapter published as a Confluence page in the DP space, with the page tree in the sidebar](.github/images/confluence-space.png)](https://the-hubers.atlassian.net/wiki/spaces/DP/pages/117342209/Architecture) | [![The same chapter published as an XWiki page, with the page tree in the navigation panel](.github/images/xwiki.png)](https://huber-and.cloud.xwiki.com/xwiki/bin/view/docs-publisher/Architecture/) |
| **[Open the site →](https://huber-and.github.io/docs-publisher)** | **[Open it in Confluence →](https://the-hubers.atlassian.net/wiki/spaces/DP/pages/117342209/Architecture)** | **[Open it in XWiki →](https://huber-and.cloud.xwiki.com/xwiki/bin/view/docs-publisher/Architecture/)** |

In both wikis, navigation becomes a page tree, the diagram becomes an attachment, internal links keep working —
and pages whose content has not changed are left untouched, so the page history stays readable.

### Writing the documentation

Publishing to Confluence means the documentation lives in the wiki next to the manually written
pages, and the wiki search finds both. To read and correct the AsciiDoc source before it gets
there, without a site build for every review round, use
[Antora Studio](https://github.com/huber-and/antora-studio): a desktop app that opens the Antora
playbook and renders each page live as you edit it.

## Moved from atlassian-tools

The publisher, the Maven plugin and the CLI started out in
[atlassian-tools](https://github.com/huber-and/atlassian-tools) and were released there up to
0.3.x under the coordinates `io.github.huber-and.atlassian:*`. With a second output on the way they
no longer fit under "Atlassian", so they moved here; atlassian-tools keeps the Confluence REST
client `wiki-client`, which this project uses as an ordinary dependency. The history of the moved
modules is preserved in this repository.

Upgrading from atlassian-tools:

| Before (atlassian-tools ≤ 0.3.x) | Now (docs-publisher 0.4.0+) |
| :--- | :--- |
| `io.github.huber-and.atlassian:wiki-publisher` | `io.github.huber-and.docs:docs-publisher-core`, plus `input-antora` and `output-confluence` |
| `io.github.huber-and.atlassian:atlassian-maven-plugin` | `io.github.huber-and.docs:docs-maven-plugin` |
| `io.github.huber-and.atlassian:atlassian-cli` | `io.github.huber-and.docs:docs-cli` (launcher script `docs-publisher`) |
| goal `atlassian:publish` | goal `docs:publish` |
| `<spaceKey>` / `spaceKey:` / `--space-key` | `<space>` / `space:` / `--space` — the old names are still accepted |
| properties `atlassian.skip`, `atlassian.jiraUrl`, `atlassian.jiraRendering`, `atlassian.jiraDetectLinks`, `page.parser` | `docs.skip`, `docs.jiraUrl`, `docs.jiraRendering`, `docs.jiraDetectLinks`, `docs.parserClass` |
| Jira settings as typed fields of `Configuration` | Still available as `jira*` parameters and flags; internally the Confluence output's options `jira.url`, `jira.rendering`, `jira.detectLinks` |
| `parserClass` `io.github.huber_and.atlassian.wiki.parser.AntoraParser` | input `antora` (the default) — the old class name is still mapped to it, with a warning |
| Java packages `io.github.huber_and.atlassian.*` | `io.github.huber_and.docs.*` |

What a published page looks like does not change: the content hash stored on each Confluence page
and on each attachment is computed and stored exactly as before, so the first run after the
upgrade does not republish pages whose content is unchanged.

## Project Modules

This multi-module Maven project consists of the following components:

### 1. `docs-publisher-core`
**Publisher and extension points**
The format-neutral core: the `Page` tree, `Configuration`, the `Publisher` workflow, the link
resolver, and the two SPIs everything else plugs into.
- **Features**:
  - `Parser` SPI for inputs and `Target` SPI for outputs, both found by name via `java.util.ServiceLoader`.
  - Two-phase publish: all mappers are parsed first, so links across spaces resolve.
  - Input- and output-specific settings as plain key/value `options`.
- See [`docs-publisher-core/README.md`](docs-publisher-core/README.md).

### 2. `input-antora`
**Antora input** (`antora`, the default)
Reads a generated Antora HTML site and builds the page tree from its navigation.

### 3. `output-confluence`
**Confluence output** (`confluence`, the default)
Transforms the pages into Confluence Storage Format and publishes them.
- **Features**:
  - Preserves page hierarchy and structure; navigation becomes the page tree.
  - Handles attachments and images, internal links, admonitions and Jira issue keys.
  - Skips unchanged pages and attachments; moves orphaned pages to the trash.
  - Talks to Confluence through [`wiki-client`](https://github.com/huber-and/atlassian-tools/tree/main/wiki-client)
    (`io.github.huber-and.atlassian:wiki-client`), an external dependency from atlassian-tools.

### 4. `output-xwiki`
**XWiki output** (`xwiki`)
Converts the pages into XWiki's own syntax (`xwiki/2.1`) and publishes them over the XWiki REST API.
- **Features**:
  - Pages are addressed by file name, so a changed title keeps the address and the history.
  - Keeps the order of the navigation, which XWiki would otherwise sort by title.
  - Admonitions, code blocks, links and images become native macros, references and attachments.
  - Skips unchanged pages and attachments; moves orphaned pages to the recycle bin.

### 5. `docs-maven-plugin`
**Maven Integration**
A Maven plugin that brings the publisher directly into your build lifecycle.
- **Goal**: `docs:publish`
- **Features**:
  - Automate documentation publishing as part of `mvn site` or `mvn deploy`.
  - Flexible configuration for mapping local directories to wiki spaces.
  - Secure credential management via Maven `settings.xml`.
- See [`docs-maven-plugin/README.md`](docs-maven-plugin/README.md).

### 6. `docs-cli`
**Standalone CLI**
A dependency-free command-line tool for publishing documentation outside Maven — for Gradle
projects, plain scripts, and non-Maven CI pipelines. A thin wrapper around the publisher: no
functionality lives here that isn't already in the library modules.
- **Features**:
  - Single self-contained executable jar (no runtime dependencies to resolve).
  - Single- or multi-mapper publishing (a YAML `--config` file for several spaces at once).
  - No plaintext password flag — credentials come from environment variables, a
    permission-checked file, or an interactive prompt.
  - Inputs, outputs and parsers from additional jars via `--plugin-dir`.
- See [`docs-cli/README.md`](docs-cli/README.md) for the full option reference.

### 7. `architecture-docs`
**Architecture Documentation** — 📖 [read the site](https://huber-and.github.io/docs-publisher) · 🔗 [see it published in Confluence](https://the-hubers.atlassian.net/wiki/spaces/DP/pages/117342209/Architecture) · 🔗 [and in XWiki](https://huber-and.cloud.xwiki.com/xwiki/bin/view/docs-publisher/Architecture/)
The architecture documentation of this project, written in AsciiDoc following the
[arc42](https://arc42.org/) template, built into an Antora site and published to Confluence and XWiki by
`docs-maven-plugin` itself — so it doubles as the end-to-end example of how to use the plugin.
- Build the site: `mvn -pl architecture-docs clean compile`
- Publish to Confluence: `mvn -pl architecture-docs clean compile docs:publish`
- Published to GitHub Pages by `.github/workflows/pages.yml`, to Confluence by `.github/workflows/confluence.yml` and to XWiki by `.github/workflows/xwiki.yml`, all on push

## Requirements

- **Java**: JDK 21 or later
- **Maven**: 3.9 or later

## Installation & Usage

All artifacts are available via Maven.

### Using the Publisher Library

The core plus the input and output you want to use:

```xml
<dependency>
    <groupId>io.github.huber-and.docs</groupId>
    <artifactId>docs-publisher-core</artifactId>
    <version>0.4.0</version>
</dependency>
<dependency>
    <groupId>io.github.huber-and.docs</groupId>
    <artifactId>input-antora</artifactId>
    <version>0.4.0</version>
</dependency>
<dependency>
    <groupId>io.github.huber-and.docs</groupId>
    <artifactId>output-confluence</artifactId>
    <version>0.4.0</version>
</dependency>
```

### Using the Maven Plugin

Configure the plugin in your `pom.xml`:

```xml
<build>
    <plugins>
        <plugin>
            <groupId>io.github.huber-and.docs</groupId>
            <artifactId>docs-maven-plugin</artifactId>
            <version>0.4.0</version>
            <configuration>
                <url>https://your-domain.atlassian.net/wiki</url>
                <mappers>
                    <mapper>
                        <space>DOCS</space>
                        <root>Architecture</root>
                        <path>src/docs/site</path>
                    </mapper>
                </mappers>
            </configuration>
        </plugin>
    </plugins>
</build>
```

#### Mapper options

| Element | Default | Description |
|---|---|---|
| `space` | — | The space to publish into (Confluence: the space key; XWiki: the space, with dots between nested ones). Required. `spaceKey` is accepted as the former name. |
| `path` | — | Local directory containing the generated site. Required. |
| `root` | — | Title of the page all content is created under. Without it, pages are created at space level. |
| `deleteOrphans` | `true` | Move pages below `root` that no longer exist locally to the trash (XWiki: recycle bin). |

`deleteOrphans` is what keeps the space in sync when a page is deleted or renamed — without it, the previous page
stays behind. It only takes effect when `root` is set, because otherwise the scope would be the entire space.
Setting it to `false` does not disable the check: orphans are still reported in the build log as
`Would move to trash: …`, so you can preview exactly what enabling it would remove.

Pages are deleted into the trash, never purged, so anything removed by mistake can be restored in the wiki.

#### Publishing to XWiki

Select the output `xwiki` and point `url` at the wiki, including its context path (usually `/xwiki`):

```xml
<configuration>
    <output>xwiki</output>
    <url>https://wiki.example.com/xwiki</url>
    <mappers>
        <mapper>
            <space>DOCS</space>
            <root>Architecture</root>
            <path>src/docs/site</path>
        </mapper>
    </mappers>
</configuration>
```

`space` is the page at the top of the page tree and is created if it does not exist. In an installation with several
wikis, the option `xwiki.wiki` names the one to publish to. The account needs edit rights on the space. Developed and
tested against XWiki 18.10.1 and 18.4.8; keeping the page order needs 16.4.7, 16.10.5, 17.2 or later. XWiki locks a page while someone edits it: such a page is
left out, everything else is published, and the run then fails naming the page, so publish again later. Known differences to the
source: NOTE and TIP look alike, as do WARNING and CAUTION, collapsible blocks are always open, and nested ordered
lists count 1, 2, 3. The reasoning is in
[ADR-10](architecture-docs/src/main/docs/modules/ROOT/pages/09_10_xwiki_output.adoc).

#### Skipping the publish

```bash
mvn docs:publish -Ddocs.skip=true
```

### Using the CLI

No Maven required. Easiest via the launcher script, which always runs the latest release:

```bash
curl -fsSL https://raw.githubusercontent.com/huber-and/docs-publisher/main/docs-cli/scripts/docs-publisher -o docs-publisher
chmod +x docs-publisher
./docs-publisher --url https://your-domain.atlassian.net/wiki --space DOCS --path src/docs/site
```

A PowerShell equivalent is available for Windows. See [`docs-cli/README.md`](docs-cli/README.md) for the
full option reference, the Windows launcher, multi-space publishing via a YAML `--config` file,
and how credentials are resolved.

## Building from Source

To build the entire project locally:

```bash
mvn clean install
```

To build a specific module:

```bash
mvn -pl docs-publisher-core clean install
```

## Thanks

Many thanks to the companies that provide the wikis this project publishes its documentation to, free
of charge:

- [Atlassian](https://www.atlassian.com/) for the
  [Confluence site](https://the-hubers.atlassian.net/wiki/spaces/DP/pages/117342209/Architecture)
- [XWiki](https://www.xwiki.com/) for the
  [XWiki instance](https://huber-and.cloud.xwiki.com/xwiki/bin/view/docs-publisher/Architecture/)

## License

This project is licensed under the Apache License 2.0 - see the [LICENSE](LICENSE) file for details.
