# Docs Publisher - PlantUML Diagrams

This directory contains PlantUML diagrams documenting the architecture, design, and behavior of Docs Publisher.

## Diagrams Overview

### 1. **architecture.puml** - Architecture Overview
Provides a high-level view of the modules and their components:

- **Adapters**: `docs-maven-plugin` (goal `docs:publish`), `docs-cli` (command `docs-publisher`)
- **docs-publisher-core**: Publisher, Configuration, LinkResolver, Page, Attachment and the interfaces Parser, Target, Transformer
- **input-antora**: AntoraParser (input `antora`)
- **output-confluence**: ConfluenceTarget (output `confluence`), ConfluenceClient, ConfluenceTransformer, JiraOptions
- **output-xwiki**: XWikiTarget (output `xwiki`), XWikiClient, XWikiTransformer
- **wiki-client (atlassian-tools)**: PageApi, SpaceApi, ContentAttachmentsApi, ContentPropertiesApi

**Key Relationships**:
- Publisher orchestrates the publishing process
- Publisher resolves the Parser and the Target by name through `java.util.ServiceLoader`; a Parser can also be named by `Configuration.parserClass`
- Parser converts source content to Page hierarchy
- LinkResolver indexes the page trees of all mappers so internal links can be resolved
- ConfluenceTarget creates the ConfluenceTransformer and the ConfluenceClient, which delegates API interactions to `wiki-client`

### 2. **class_diagram.puml** - Class Diagram
Detailed class structure showing attributes, methods, and relationships, grouped by module:

**Key Classes**:
- **Publisher**: Main entry point, orchestrates the publishing workflow and resolves input and output
- **Configuration**: Holds credentials, `input`, `output`, `parserClass`, `options` and the space mappings
- **Configuration.Mapper**: Maps local paths to a `space` (`spaceKey` is a deprecated alias)
- **Parser & AntoraParser**: Extracts page hierarchies from Antora documentation. Selected by `name()` via ServiceLoader, or via `Configuration.parserClass`; needs a public no-argument constructor plus `init(Configuration)`
- **Target & ConfluenceTarget**: The output SPI and its Confluence implementation
- **XWikiTarget, XWikiPageTree, XWikiPageRef, XWikiTransformer, XWikiClient**: The XWiki implementation
- **ConfluenceClient**: Manages Confluence API interactions and the orphan cleanup
- **LinkResolver & LinkTarget & Kind**: Resolves an href to a page, anchor, attachment, external or unresolved target
- **Transformer & ConfluenceTransformer**: Converts content to Confluence format; Jira rendering from `JiraOptions` (options `jira.*`)
- **Page**: Represents wiki pages with hierarchical structure
- **Attachment**: Represents file attachments for pages

### 3. **sequence_diagram.puml** - Publishing Flow Sequence
Shows the detailed sequence of operations when publishing content:

1. **Initialization**: Publisher resolves the parser — by class without initializing it and verifying it implements `Parser`, or by name via ServiceLoader — calls `init(config)`, and resolves the target by name
2. **Configuration Loading**: Retrieves configured space mappers
3. **Phase 1 — parse every mapper**: Parse documentation structure and log the page hierarchy
4. **Link Index**: Combine the page trees of all mappers, then `target.init(config, parser, resolver)`. Cross-space links can only be resolved once all page trees are known
5. **Phase 2 — publish every mapper** via `target.publish(mapper, pages)`; for Confluence:
   - Look up the space
   - Process root page (if configured)
   - For each page recursively:
     - Load content from source
     - Resolve internal links and transform to Confluence format
     - Update page in Confluence and its `page-content-hash` property, unless the hash is unchanged
     - Upload changed attachments
   - Report orphaned pages and — unless `deleteOrphans` is disabled — move them to the trash

### 4. **use_cases.puml** - Use Cases Diagram
Captures the main use cases and user interactions:

**Primary Use Cases**:
- Configure Publisher (URL, credentials, input, output, mappers)
- Plug In Custom Parser (replace the built-in Antora input)
- Plug In Custom Output (replace the built-in outputs)
- Parse Documentation (extract Antora pages)
- Resolve Internal Links (rewrite hrefs across mappers and spaces)
- Transform Content (convert HTML to the wiki's format)
- Connect to the Wiki (Confluence or XWiki)
- Create/Update Pages
- Upload Attachments (attach files to pages)
- Set Page Properties
- Remove Orphaned Pages (trash pages that no longer exist locally)
- Handle Errors (error handling and logging)

### 5. **data_model.puml** - Data Model Diagram
Shows the data entities and their relationships:

**Key Entities**:
- **Configuration**: Contains URL, credentials, debug flag, input, output, parser class name, options, and mappers
- **Mapper**: Maps local paths to wiki spaces
- **MapperPages**: A parsed mapper — its space, source path, root title and page tree
- **LinkTarget**: A resolved link target with its kind, title, space, anchor or file
- **Page**: Hierarchical page structure with parent-child relationships
- **Attachment**: Files attached to pages
- **TransformResult**: Output of content transformation
- **PageBulk**: Confluence API representation of pages
- **Version**: Page version tracking

### 6. **process_flow.puml** - Processing Flow Diagram
Activity diagram showing the step-by-step workflow:

1. Load and initialize configuration
2. Create Publisher instance, resolving input and output
3. Phase 1 — for every space mapper: parse source documentation and resolve the page hierarchy
4. Build the link index from all page trees, then initialize the target
5. Phase 2 — for every space mapper, for each page (recursively), in the Confluence output:
   - Get or create page in Confluence
   - Load and transform content, resolving internal links
   - Update page body unless the content hash is unchanged
   - Upload attachments
   - Process child pages
6. Clean up orphaned pages per mapper
7. Handle any errors and continue

## Usage

These diagrams can be rendered using:
- **PlantUML Editor**: http://www.plantuml.com/plantuml/uml/
- **VS Code Extensions**: PlantUML extension
- **Command Line**: `plantuml *.puml`
- **CI/CD Pipelines**: Generate SVG/PNG during build

### Example: Regenerate the PNGs used by the Antora pages
```bash
plantuml -tpng -o ../docs/modules/ROOT/images architecture.puml class_diagram.puml sequence_diagram.puml process_flow.puml
```

`use_cases.puml` and `data_model.puml` are kept as sources only; no page embeds them.

### Example: Generate specific diagram as SVG
```bash
plantuml -tsvg architecture.puml
```

## Architecture Summary

**Docs Publisher** is a Java application that:

1. **Parses** documentation through a pluggable input — Antora-generated HTML today
2. **Transforms** HTML content into the format of the target wiki
3. **Publishes** pages and attachments through a pluggable output — Confluence or XWiki
4. **Manages** page hierarchies and properties

**Key Design Patterns**:
- **Strategy Pattern**: Parser, Target and Transformer interfaces allow pluggable implementations; Parser and Target are selected at runtime by name via `ServiceLoader`, the Parser alternatively via `Configuration.parserClass`
- **Composite Pattern**: Page hierarchy uses parent-child relationships
- **Adapter Pattern**: Maven plugin and CLI adapt their inputs onto one `Configuration`
- **Template Method**: Standard publishing workflow with configurable behavior

## Configuration Flow

```
Configuration
  ├── URL: Wiki instance URL
  ├── Credentials: Username/Password
  ├── Debug: Dry-run mode flag
  ├── Input: Input name (default "antora")
  ├── Output: Output name (default "confluence")
  ├── ParserClass: Optional parser class name, takes precedence over Input
  ├── Options: Input/output-specific settings (e.g. jira.url, jira.rendering, jira.detectLinks, xwiki.wiki)
  └── Mappers: List of space mappings
      ├── space: Target space (spaceKey: deprecated alias)
      ├── root: Optional root page
      ├── path: Local source directory
      └── deleteOrphans: Trash pages that no longer exist locally
```

## Page Hierarchy

```
Root Pages
  ├── Child Page 1
  │   ├── Grandchild 1
  │   └── Grandchild 2
  └── Child Page 2
      └── Attachments
```

## API Integration

The Confluence output's ConfluenceClient integrates with the Confluence REST APIs through `wiki-client` (from atlassian-tools):
- **v1 API**: ContentAttachmentsApi (for file uploads)
- **v2 API**: PageApi, SpaceApi, ContentPropertiesApi

The XWiki output's XWikiClient calls the XWiki REST API directly with the HTTP client of the JDK.

## Error Handling

Errors are logged and do not stop the publishing process:
- Configuration errors (unknown input or output names fail immediately)
- Parsing errors
- Transformation errors
- API communication errors
- Attachment upload failures

Each mapper is processed independently to ensure partial failures don't block other spaces.
