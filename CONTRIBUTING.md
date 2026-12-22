# Contributing

Thanks for looking. Issues, questions and pull requests are all welcome — including "this does not
work for my Antora setup", which is the most useful kind of report for a project this young.

## Building

```bash
./mvnw clean install
```

Requirements: **JDK 21** and **Maven 3.9.2** or later (the Maven floor comes from the release
tooling, not from the code). Node and Antora are downloaded into the build by
`frontend-maven-plugin` where they are needed — no global installation required.

The reactor has seven modules, in dependency order:

| Module | What it knows about |
| :--- | :--- |
| `docs-publisher-core` | the page tree and the publishing workflow, nothing about a particular source format, wiki or Maven |
| `input-antora` | the structure of a generated Antora site, nothing about the wiki |
| `output-confluence` | Confluence: the storage format and, through `wiki-client`, the HTTP API |
| `output-xwiki` | XWiki: the `xwiki/2.1` syntax and the REST API |
| `docs-maven-plugin` | Maven parameters, `settings.xml`, the build lifecycle |
| `docs-cli` | argv parsing and credential resolution, nothing about Maven or the parser internals |
| `architecture-docs` | neither — it is the documentation and the end-to-end example |

The Confluence REST client `wiki-client` is not part of this reactor: it lives in
[atlassian-tools](https://github.com/huber-and/atlassian-tools), where this project started, and is
an ordinary dependency of `output-confluence`.

Please keep that separation: no Maven type may leak into the library modules, because that is what
keeps them usable outside a Maven build — the CLI module is the direct proof, depending on nothing
but the core, the input and the outputs. Likewise nothing specific to one wiki belongs in
`docs-publisher-core`: it goes into `output-confluence` or `output-xwiki`, reachable through the
`Target` interface and the free-form `options`.

## Tests

New functionality gets a test in the same pull request — a feature without one is not considered done. `parserClass`, `deleteOrphans` and the link resolver each landed with tests covering the new behaviour; that is the standard to match, not a discussion point.

`./mvnw test` runs the full suite. It needs no network and no wiki.

Tests whose name ends in `TestLocal` are integration tests against a live wiki or a
locally built Antora site. They are excluded from the repository via `.gitignore` and never run in
CI. If you write one, expect it to stay on your machine.

For XWiki, `output-xwiki/local/compose.yml` starts an instance in Docker. Create a file `.env` next to
it with `DB_PASSWORD` and `SUPERADMIN_PASSWORD` first; it is git-ignored.

There is a known gap: `updatePages` and `syncPageStructure` in `ConfluenceClient` have no covering
unit test. CI publishes this project's own documentation to a real space on every relevant push,
which exercises the API interaction — but nothing asserts the result. Tests that close that gap are
very welcome.

## Code style

* Tabs for indentation, matching the surrounding code.
* `final` on locals and parameters where it fits the existing style.
* Javadoc on every public type and method. Explain *why*, not *what* — the signature already says
  what.
* Apache 2.0 licence header in every new source file; copy it from a neighbouring file.
* SLF4J with parameterised messages, and the log levels carry meaning: `info` for what happened to
  the space, `debug` for diagnostic detail, `warn` for skipped-but-continued, `error` for a failed
  unit of work.
* Never log credentials, and do not add a CLI property to a parameter that carries one. See
  `SECURITY.md` for why.

## Two things that will surprise you

**The content hashes are a contract with already published spaces.** The Confluence output stores
the hash of each page in the `page-content-hash` page property and the hash of each attachment as
`sha256:<hex>` in its comment. Renaming either, or changing what goes into the hash, republishes
every page on the next run — so they stayed unchanged when the project moved from atlassian-tools,
and they should stay unchanged unless there is a very good reason.

**The documentation publishes itself.** `architecture-docs` holds this project's arc42
documentation, which is built with Antora and published by this very plugin. To see it locally:

```bash
./mvnw -pl architecture-docs clean compile
```

The site lands in `architecture-docs/target/docs`. If you change behaviour that shows up in the
published output, please update the corresponding chapter in the same pull request.

## Pull requests

`main` accepts direct pushes from the maintainer, but pull requests are the way to contribute.
Nothing fancy is required:

* one topic per pull request, so it can be reviewed and reverted on its own,
* `./mvnw clean install` green before you open it,
* commit messages in the imperative mood, first line under about 72 characters, and a body that
  explains the reasoning when the change is not obvious.

CI runs the build and CodeQL on every pull request. Force pushes to `main` and moving existing tags
are blocked by rulesets — released tags stay immutable, because they identify the code behind a
signed artifact on Maven Central.
