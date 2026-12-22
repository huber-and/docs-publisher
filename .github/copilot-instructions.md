# Copilot Instructions

## Build & Test

```bash
# Full build (all modules)
mvn clean install

# Single module
mvn -pl output-confluence clean install

# Tests only
mvn test

# Single test class
mvn -pl output-confluence test -Dtest=ConfluenceTransformerTest

# Release build (no SNAPSHOTs allowed)
mvn clean enforcer:enforce package -Prelease -Drevision=X.Y.Z -Dchangelist=
```

> **Note:** Tests whose name ends in `TestLocal` (e.g. an `AntoraParserTestLocal` or `ConfluenceApiTestLocal`) are integration tests that require a locally built Antora site or a live Confluence instance. They are git-ignored and not intended to run automatically in CI.

## Architecture

This is a multi-module Maven project (`groupId: io.github.huber-and.docs`). It was split out of
[atlassian-tools](https://github.com/huber-and/atlassian-tools), which keeps the Confluence REST
client `wiki-client` (`io.github.huber-and.atlassian:wiki-client`) — an external dependency here.
Modules depend on each other in this order:

```
                    ┌→  input-antora  ───────┐
docs-publisher-core ┤                        ├→  docs-maven-plugin, docs-cli
                    ├→  output-xwiki  ───────┤
                    └→  output-confluence  ──┘
                          ↑ wiki-client (external, from atlassian-tools)

architecture-docs (demo, published with docs-maven-plugin, excluded from Central publishing)
```

### `docs-publisher-core`
- Format-neutral publishing logic. Entry point is `Publisher`, which resolves the input (`Parser`) and the output (`Target`) by name via `java.util.ServiceLoader` (thread context class loader first, then the library's own) in its constructor, so an unknown name fails fast.
  - `Parser` (SPI, `io.github.huber_and.docs.parser`) — reads the local content and builds a `Page` tree; `default String name()`.
  - `Target` (SPI, `io.github.huber_and.docs.target`) — `name()`, `init(Configuration, Parser, LinkResolver)`, `publish(Mapper, List<Page>)`.
  - `Transformer` (interface) and `LinkResolver` (index over the page trees of all mappers, `LinkResolver.LinkTarget`).
- The publish runs in two phases: parse all mappers → build the `LinkResolver` → `target.init(...)` → `target.publish(mapper, pages)` per mapper.
- `Configuration.parserClass` (FQCN) still works and takes precedence over `input`; it is resolved without running static initializers and only instantiated after it is verified to implement `Parser`. The legacy name `io.github.huber_and.atlassian.wiki.parser.AntoraParser` maps to input `antora`.
- `Configuration` / `Configuration.Mapper` are plain Lombok `@Data` classes; `Configuration.debug = true` enables a **dry-run** that skips all actual writes. `Configuration.options` holds input/output-specific settings (e.g. `jira.url`). `Mapper.space` replaced `spaceKey`, which is still accepted as a deprecated alias.
- `Utils.retry(operation, maxRetries)` is used around every Confluence API call; always wrap new ones with it.

### `input-antora`
- `AntoraParser` (input `antora`, registered in `META-INF/services/io.github.huber_and.docs.parser.Parser`) — reads an Antora HTML site, parses the navigation menu from `index.html`, and builds a `Page` tree.

### `output-confluence`
- `ConfluenceTarget` (output `confluence`, registered in `META-INF/services/io.github.huber_and.docs.target.Target`).
- `ConfluenceTransformer` — converts Jsoup `Element` content into Confluence Storage Format (handles images→`ac:image`, code blocks→`ac:structured-macro`, CDATA wrapping, class attribute removal, Jira issue keys).
- `ConfluenceClient` — orchestrates REST calls using `wiki-client`; uses V2 for pages/spaces/properties/descendants/attachment deletion and V1 for attachment uploads (V2 has no endpoint for creating attachments).
- `JiraOptions.fromOptions(...)` reads the options `jira.url`, `jira.rendering` (`macro|link|none`), `jira.detectLinks`.
- Change detection is hash-based and split in two: the page body is compared against the `page-content-hash` page property, each attachment against the SHA-256 stored in its own `comment` field (`sha256:<hex>`). The two decisions are independent — a changed image is published even when the body is unchanged. **Do not rename the property key or the prefix** — that would republish every page on the next run.
- After every mapper run, `ConfluenceClient` reconciles the remote subtree below `<root>` with the local page tree: descendants not touched by the run are orphans and are moved to the trash unless `Mapper.deleteOrphans` is `false`, in which case they are only logged. Orphans are deleted deepest-first, because trashing a page takes its descendants with it.

### `output-xwiki`
- `XWikiTarget` (output `xwiki`, registered like the Confluence one; option `xwiki.wiki`). Pages are compared by title and content, attachments by size and SHA-256; no hash is stored. See ADR-10 in `architecture-docs`.
- `XWikiTransformer` — converts Jsoup `Element` content into `xwiki/2.1`. All text goes through `XWikiSyntax`; never pass source HTML or unescaped text through, because it could run a macro.
- `XWikiPageTree` / `XWikiPageRef` — page addresses, nested like the navigation and named after the source file.
- `XWikiClient` — REST calls with the JDK `HttpClient`; retries once itself.
- `local/compose.yml` starts a local XWiki for manual tests.

### `docs-maven-plugin`
- Single Mojo: `PagePublisherMojo` (goal `docs:publish`, default phase `NONE`). Properties use the `docs.` prefix (`docs.skip`, `docs.input`, `docs.output`, `docs.parserClass`, `docs.jira*`).
- Reads credentials from Maven `settings.xml` using the wiki host as server `<id>` when `username` is not set explicitly.

### `docs-cli`
- `Main` / `PublishCommand`; shaded jar `docs-cli-<version>-shaded.jar`, launcher scripts `scripts/docs-publisher` and `scripts/docs-publisher.ps1`. `--plugin-dir` jars are put on a class loader set as thread context class loader, so they can contribute inputs, outputs and parser classes.

## Key Conventions

### Package structure
| Module | Package |
|---|---|
| `docs-publisher-core` | `io.github.huber_and.docs` (+ `.parser`, `.target`, `.transformer`, `.util`) |
| `input-antora` | `io.github.huber_and.docs.antora` |
| `output-confluence` | `io.github.huber_and.docs.confluence` |
| `output-xwiki` | `io.github.huber_and.docs.xwiki` |
| `docs-maven-plugin` | `io.github.huber_and.docs.maven` |
| `docs-cli` | `io.github.huber_and.docs.cli` |
| `wiki-client` (external, generated) | `net.atlassian.wiki.rest` |

### Code style
- **Java 21**, **Jakarta EE** (not `javax`).
- **Lombok** is used throughout: `@Data`, `@Getter`, `@Slf4j`, `@NoArgsConstructor`, `@AllArgsConstructor`. Use Lombok annotations instead of manual boilerplate.
- Every public class and method has a **Javadoc comment**. Add Javadoc when creating new public API.
- Every source file carries the **Apache License 2.0** header (copy from any existing file).

### HTML parsing
- Jsoup is used for both parsing and producing output. Always use `org.jsoup.parser.Parser.xmlParser()` (not the HTML parser) to preserve XHTML validity.
- `doc.outputSettings().prettyPrint(false)` must be set to avoid whitespace mangling.

### Version management
- Version follows the Maven CI-friendly pattern: `${revision}${changelist}` in the root POM. The default is `0.4.0-SNAPSHOT`.
- The `architecture-docs` module is excluded from Maven Central publishing via `<excludeArtifacts>` in the `central-publishing-maven-plugin`.
