# Docs Publisher Core

[![Maven Central](https://img.shields.io/maven-central/v/io.github.huber-and.docs/docs-publisher-core?label=Maven%20Central)](https://mvnrepository.com/artifact/io.github.huber-and.docs/docs-publisher-core)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](../LICENSE)

**Docs Publisher Core** is a Java library that automates publishing documentation to a wiki. It
holds the format-neutral part — the page tree, the configuration, the publishing workflow and the
link resolver — and two extension points: an *input* (`Parser`) reads the local content, an
*output* (`Target`) writes it to the wiki. The built-in ones live in their own modules:
[`input-antora`](../input-antora) (input `antora`), [`output-confluence`](../output-confluence)
(output `confluence`) and [`output-xwiki`](../output-xwiki) (output `xwiki`).

> **Live example:** this library publishes its own project's architecture documentation.
> Compare the [generated Antora site](https://huber-and.github.io/docs-publisher) with the
> [resulting Confluence pages](https://the-hubers.atlassian.net/wiki/spaces/DP/pages/117342209/Architecture) — same source, both targets, publicly readable.

## Features

- **Automated Publishing:** seamless integration to publish local documentation to a wiki.
- **Pluggable Input and Output:** inputs and outputs are selected by name and discovered via `java.util.ServiceLoader`; add your own by putting a jar on the classpath.
- **Antora Support:** the `antora` input (`input-antora`) handles Antora-generated content structures.
- **Confluence Support:** the `confluence` output (`output-confluence`) transforms the content into the Confluence Storage Format, including internal links, attachments, admonitions and Jira issue keys (`<span class="jira">KEY-1</span>`, and optionally links to Jira issues, become the Jira issue macro showing key and status, or a plain link).
- **XWiki Support:** the `xwiki` output (`output-xwiki`) converts the content into `xwiki/2.1` and publishes it over the XWiki REST API.
- **Multi-Space Mapping:** Configure multiple mappings to publish different documentation sets to different spaces.
- **Hierarchy Preservation:** Maintains the page hierarchy from your local documentation when publishing.
- **Cross-Space Links:** all mappers are parsed before anything is published, so links between spaces resolve.
- **Orphan Cleanup:** Optionally moves pages that no longer exist locally to the trash.

## Installation

Add the core and the input and output you want to use to your `pom.xml`:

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

## Usage

The core entry point is the `Publisher` class, which requires a `Configuration` object.

### 1. Configure the Publisher

Create a `Configuration` object and set your wiki credentials and the `Mapper`s that define where your content lives and where it should go.

```java
import io.github.huber_and.docs.Configuration;
import io.github.huber_and.docs.Configuration.Mapper;
import io.github.huber_and.docs.Publisher;
import java.util.Set;

public class DocPublisher {
    public static void main(String[] args) {
        // 1. Setup Configuration
        Configuration config = new Configuration();
        config.setUrl("https://confluence.example.com");
        config.setUsername("your-username");
        config.setPassword("your-password-or-api-token");

        // Optional: input and output, these are the defaults
        // config.setInput("antora");
        // config.setOutput("confluence");

        // Optional: input- or output-specific options
        // config.getOptions().put("jira.url", "https://example.atlassian.net");

        // Optional: Enable debug mode for dry-runs
        // config.setDebug(true);

        // 2. Define Mappings
        Mapper mainDocs = new Mapper();
        mainDocs.setSpace("DOCS");         // Target space (Confluence: the space key)
        mainDocs.setPath("build/site");    // Local path to Antora output or docs
        // mainDocs.setRoot("Home");       // Optional: Root page to publish under

        config.setMappers(Set.of(mainDocs));

        // 3. Run Publisher
        Publisher publisher = new Publisher(config);
        publisher.publish();
    }
}
```

`new Publisher(config)` already resolves the input and output, so a misspelled name fails right
there, e.g. `No target named 'my-wiki' found; available: [confluence, xwiki]`.

### Configuration Options

| Option | Type | Description |
| :--- | :--- | :--- |
| `url` | `String` | Base URL of your wiki instance. |
| `username` | `String` | Username for authentication. Excluded from `toString()` so it cannot end up in a log. |
| `password` | `String` | Password or API Token. Excluded from `toString()`, `equals()` and `hashCode()`. |
| `debug` | `boolean` | If `true`, performs a dry-run without making changes to the wiki. |
| `mappers` | `Set<Mapper>` | Set of mapping rules for publishing. |
| `input` | `String` | Name of the input that reads the local content. Defaults to `antora`. |
| `output` | `String` | Name of the output the content is published to. Defaults to `confluence`. |
| `parserClass` | `String` | Optional. Fully qualified class name of a `Parser` that is not registered as an input. Takes precedence over `input`. |
| `options` | `Map<String, String>` | Input- and output-specific settings, see below. |

#### Options of the Confluence output

| Option | Description |
| :--- | :--- |
| `jira.url` | Jira base URL, e.g. `https://example.atlassian.net`. Required for `jira.rendering=link` and `jira.detectLinks`. |
| `jira.rendering` | How Jira issue keys are rendered: `macro` (Jira macro with key and status, default), `link` (plain link to `<jira.url>/browse/KEY`) or `none` (unchanged). |
| `jira.detectLinks` | `true` to also treat links to `<jira.url>/browse/KEY` whose text is the key itself as issue keys. Links with their own text stay links. Default `false`. |

#### Options of the XWiki output

| Option | Description |
| :--- | :--- |
| `xwiki.wiki` | Name of the wiki in an installation with several. Default `xwiki`, the main wiki. |

### Mapper Options

| Option | Type | Description |
| :--- | :--- | :--- |
| `space` | `String` | **Required.** The space to publish to (Confluence: the space key; XWiki: the space, with dots between nested ones). `spaceKey` is accepted as the former name. |
| `path` | `String` | **Required.** Local filesystem path to the documentation root. |
| `root` | `String` | Optional. The title of a root page in the space to publish under. |
| `deleteOrphans` | `boolean` | Defaults to `true`: pages below `root` that no longer exist locally are moved to the trash. With `false` they are only reported in the log. Requires `root`. |

### Custom Input or Output

An input implements `io.github.huber_and.docs.parser.Parser`, an output
`io.github.huber_and.docs.target.Target`. Both need a public no-argument constructor and a
`name()` they are selected by, and are registered in the usual `ServiceLoader` way — a file
`META-INF/services/io.github.huber_and.docs.parser.Parser` or
`META-INF/services/io.github.huber_and.docs.target.Target` in the jar, listing the implementation
class. Put the jar on the classpath and select it by name:

```java
config.setInput("my-input");
config.setOutput("my-wiki");
```

The services are looked up via the thread context class loader first — so an implementation
supplied by the surrounding build is found — and fall back to this library's own class loader.
`Publisher` calls `Parser.init(Configuration)` once before parsing, and `Target.init(...)` once
after all mappers are parsed and the link index is built, followed by `Target.publish(...)` per
mapper.

### Custom Parser by Class Name

Alternatively, set `parserClass` to use a parser that is not registered as a service. The class
must implement `io.github.huber_and.docs.parser.Parser` and provide a public no-argument constructor.

```java
config.setParserClass("com.example.docs.MyParser");
```

The name is resolved with the same class-loader order as above. Resolution happens without
running the class's static initializers, and the class is only instantiated after it has been
verified to implement `Parser`; anything else fails with an `IllegalStateException`. The former
class name `io.github.huber_and.atlassian.wiki.parser.AntoraParser` is mapped to the `antora`
input, with a warning.

## Architecture

- **Parser (input):** Reads local files and constructs a page hierarchy. `AntoraParser` (`input-antora`) is the built-in implementation, selected via `input` or `parserClass`.
- **LinkResolver:** Builds an index over the page trees of all mappers so internal and cross-space links can be resolved by title and space.
- **Target (output):** Publishes the page tree of each mapper. `ConfluenceTarget` (`output-confluence`) and `XWikiTarget` (`output-xwiki`) are the built-in implementations, selected via `output`.
- **Transformer:** Converts HTML content into the wiki's format (`ConfluenceTransformer` for Confluence Storage Format, `XWikiTransformer` for `xwiki/2.1`).

## License

This project is licensed under the Apache License 2.0 - see the [LICENSE](../LICENSE) file for details.
