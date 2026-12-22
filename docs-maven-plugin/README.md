# Docs Publisher Maven Plugin

[![Maven Central](https://img.shields.io/maven-central/v/io.github.huber-and.docs/docs-maven-plugin?label=Maven%20Central)](https://mvnrepository.com/artifact/io.github.huber-and.docs/docs-maven-plugin)
[![License](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](../LICENSE)

The **Docs Publisher Maven Plugin** integrates wiki page publishing directly into your Maven build lifecycle. It allows you to automate the process of publishing documentation — by default an Antora site to Confluence — based on your project's content.

> Moved from `io.github.huber-and.atlassian:atlassian-maven-plugin` (atlassian-tools ≤ 0.3.x): the goal is now `docs:publish`, `<spaceKey>` is now `<space>` (the old element is still accepted), and the `atlassian.*` properties are now `docs.*`. See [Moved from atlassian-tools](../README.md#moved-from-atlassian-tools).

> **Live example:** this plugin publishes its own project's architecture documentation.
> Compare the [generated Antora site](https://huber-and.github.io/docs-publisher) with the
> [resulting Confluence pages](https://the-hubers.atlassian.net/wiki/spaces/DP/pages/117342209/Architecture) — same source, both targets, publicly readable.

## Features

- **Automated Publishing:** Publish documentation to Confluence or XWiki as part of your build.
- **Flexible Mapping:** Map different local paths to specific wiki spaces using `mappers`.
- **Secure Authentication:** Supports credential management via Maven `settings.xml` or direct configuration.
- **Orphan Cleanup:** Optionally move wiki pages that no longer exist locally to the trash.
- **Pluggable Input and Output:** Select the input (default `antora`) and output (`confluence` by default, or `xwiki`) by name, or add your own as a plugin dependency.

## Requirements

- Java 21 or later
- Maven 3.9.2 or later

## Usage

Add the plugin to your `pom.xml` build section. You can configure it to run during a specific phase or execute it manually.

```xml
<build>
    <plugins>
        <plugin>
            <groupId>io.github.huber-and.docs</groupId>
            <artifactId>docs-maven-plugin</artifactId>
            <version>0.4.0</version>
            <configuration>
                <url>https://confluence.example.com</url>
                <mappers>
                    <mapper>
                        <!-- The space to publish to (Confluence: the space key) -->
                        <space>MYSPACE</space>
                        <!-- The local directory path containing the documentation -->
                        <path>src/docs</path>
                    </mapper>
                </mappers>
            </configuration>
            <executions>
                <execution>
                    <id>publish-docs</id>
                    <phase>site</phase> <!-- or any other phase like deploy -->
                    <goals>
                        <goal>publish</goal>
                    </goals>
                </execution>
            </executions>
        </plugin>
    </plugins>
</build>
```

## Goals

### `publish`

The main goal of this plugin is `docs:publish`. It reads the configured local documentation with the configured input and publishes it with the configured output to the specified wiki instance.

## Configuration Parameters

| Parameter | Type | Required | CLI property | Description |
| :--- | :--- | :--- | :--- | :--- |
| `url` | `String` | **Yes** | `url` | The base URL of your wiki instance (e.g., `https://confluence.example.com`). |
| `mappers` | `Set<Mapper>` | **Yes** | – | A list of mappings defining which local content goes to which space. |
| `username` | `String` | No | – | The username for authentication. If omitted, the plugin looks up credentials in Maven settings. Deliberately has no CLI property so credentials cannot leak into build logs. |
| `password` | `String` | No | – | The password or API token for authentication. Deliberately has no CLI property. |
| `serverId` | `String` | No | `serverId` | ID of the `<server>` entry in `settings.xml` to read credentials from. Defaults to the host part of `url`. |
| `skip` | `boolean` | No | `docs.skip` | If `true`, the goal does nothing. Defaults to `false`. |
| `input` | `String` | No | `docs.input` | Name of the input that reads the local content. Defaults to `antora`. |
| `output` | `String` | No | `docs.output` | Name of the output the content is published to: `confluence` (default) or `xwiki`. |
| `parserClass` | `String` | No | `docs.parserClass` | Fully qualified class name of a parser that is not registered as an input. Takes precedence over `input`. The former `io.github.huber_and.atlassian.wiki.parser.AntoraParser` is mapped to input `antora`. |
| `options` | `Map<String,String>` | No | – | Input- and output-specific options, e.g. `<jira.url>` for the Confluence output or `<xwiki.wiki>` (name of the wiki, default `xwiki`) for the XWiki output. The dedicated `jira*` parameters below take precedence. |
| `jiraUrl` | `String` | No | `docs.jiraUrl` | Jira base URL, e.g. `https://example.atlassian.net`. Required for `jiraRendering=LINK` and `jiraDetectLinks`. |
| `jiraRendering` | `String` | No | `docs.jiraRendering` | How Jira issue keys (`span.jira`) are rendered: `MACRO` (Jira macro with key and status, default), `LINK` (plain link to `<jiraUrl>/browse/KEY`) or `NONE` (unchanged). |
| `jiraDetectLinks` | `boolean` | No | `docs.jiraDetectLinks` | Also treat links to `<jiraUrl>/browse/KEY` whose text is the key itself as issue keys. Links with their own text stay links. Default `false`. |

The three `jira*` parameters are shorthands for the Confluence output's options `jira.url`, `jira.rendering` and `jira.detectLinks`.

### Mapper Configuration

Each `mapper` element inside `mappers` supports:

| Option | Type | Required | Description |
| :--- | :--- | :--- | :--- |
| `space` | `String` | **Yes** | The space where pages will be published (Confluence: the space key; XWiki: the space, with dots between nested ones). `spaceKey` is accepted as the former name. |
| `path` | `String` | **Yes** | The path to the local directory containing the content to publish. |
| `root` | `String` | No | Title of an existing page in the space to publish the content under. |
| `deleteOrphans` | `boolean` | No | If `true` (the default), pages below `root` that no longer exist locally are moved to the trash (XWiki: recycle bin). If `false`, they are only reported in the build log, which lets you preview the effect first. Requires `root` to be set — without it the scope would be the whole space. |

### Custom Input, Output or Parser

Your own input or output is a jar that registers an implementation of
`io.github.huber_and.docs.parser.Parser` or `io.github.huber_and.docs.target.Target` in
`META-INF/services/io.github.huber_and.docs.parser.Parser` or
`META-INF/services/io.github.huber_and.docs.target.Target` (see
[`docs-publisher-core`](../docs-publisher-core/README.md#custom-input-or-output)). Add it as a
`<dependency>` of the plugin declaration and select it by name with `input` or `output`.
Alternatively, `parserClass` names a parser class directly; it must implement
`io.github.huber_and.docs.parser.Parser`, provide a public no-argument constructor, and be visible
on the plugin's classpath in the same way:

```xml
<plugin>
    <groupId>io.github.huber-and.docs</groupId>
    <artifactId>docs-maven-plugin</artifactId>
    <version>0.4.0</version>
    <configuration>
        <input>my-input</input>
        <!-- or: <parserClass>com.example.docs.MyParser</parserClass> -->
    </configuration>
    <dependencies>
        <dependency>
            <groupId>com.example</groupId>
            <artifactId>my-input</artifactId>
            <version>1.0.0</version>
        </dependency>
    </dependencies>
</plugin>
```

A `parserClass` is resolved without running its static initializers and is only instantiated after it
has been verified to implement `Parser`, so a typo in the name fails the build instead of
executing unrelated code.

## Authentication

You can provide credentials in two ways:

### 1. Maven Settings (Recommended)

Configure your credentials in your `~/.m2/settings.xml`. The `<id>` of the server must match the **host** part of the wiki URL configured in the plugin.

**Example `settings.xml`:**

```xml
<settings>
  <servers>
    <server>
      <id>confluence.example.com</id>
      <username>my-username</username>
      <password>my-secret-password-or-token</password>
    </server>
  </servers>
</settings>
```

**Plugin Config:**
```xml
<configuration>
    <url>https://confluence.example.com</url>
    <!-- username and password omitted here -->
    ...
</configuration>
```

### 2. Direct Configuration (Not Recommended for CI/CD)

You can specify the `username` and `password` directly in the plugin configuration.

```xml
<configuration>
    <url>https://confluence.example.com</url>
    <username>my-username</username>
    <password>my-secret-password-or-token</password>
    ...
</configuration>
```

## License

This project is licensed under the Apache License 2.0 - see the [LICENSE](../LICENSE) file for details.
