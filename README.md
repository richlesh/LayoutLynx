![app_icon_256](app/src/main/resources/app_icon_256.png)

# LayoutLynx 2.3.0

A lightweight HTML/CSS editor with a live preview pane, built for rapid front-end prototyping and learning.

## Features

- **Tabbed Editor** — Edit HTML (`.html`, `.htm`, `.shtml`) and CSS files side-by-side with syntax highlighting powered by RSyntaxTextArea. Opening an HTML file also opens every stylesheet it uses, from `<link>` tags and from `@import` rules in CSS files and `<style>` blocks.
- **New Documents** — **File ▸ New** offers HTML, CSS and JavaScript. Each starts from a template (`template.html`, `template.css`, `template.js` in the app resources): an HTML5 skeleton, a stylesheet with an `html` selector and `font-family`, and a JavaScript header comment with author and date. The new document opens as a tab. The preview shows the HTML tab you selected, and keeps showing it while you work in a CSS or JavaScript tab
- **Unsaved-Change Markers** — A bullet (•) appears before the name of each modified, unsaved file in the editor tabs and the project list, and the window title, which names the current tab, starts with • while that tab has unsaved changes (on macOS the close button also shows the unsaved dot). Save, Save As, Close (⌘W) and Print act on the current tab; Close Window (⌘⇧W) closes the window
- **Status Bar** — Under the editor: line and character of the insertion point, a pop-up to set the syntax highlighting mode (HTML, CSS, JavaScript), the character encoding the file is saved in (UTF-8, UTF-16, ISO Latin-1 and others), and the line endings (Unix LF, Legacy Mac CR, Windows CRLF), the characters, words and lines of the document or the selection, and when the file was last saved
- **Open Recent** — **File ▸ Open Recent** lists the last 10 files you opened, shared across windows
- **External Change Detection** — When you return to the editor, any open HTML or CSS file that changed on disk is flagged and you are asked whether to reload it, with a warning if you have unsaved edits
- **Live Preview** — Real-time HTML/CSS rendering via JavaFX WebView, updating as you type without slowing the editor. The preview keeps its scroll position when it redraws. Web fonts load too: Google Fonts (and other remote stylesheets) from `@import` or `<link>`, and `@font-face` fonts, including relative font paths in stylesheets in other folders. Remote imports don't hold up drawing, so the page appears even while fonts download or when you are offline. An `@import` missing its `;` is ignored, as a browser would
- **Reload** — A toolbar button re-reads every project file from disk and refreshes the preview, asking first if any files have unsaved changes
- **Computed Styles Inspector** — Click any element in the preview to see its non-default CSS properties; Alt/Option-click for the full computed style list. Each property shows the source file and selector that set it, including rules from `@import`ed stylesheets and matching `@media` blocks. Values set through CSS variables also show the declaration, e.g. `rgb(183, 199, 234) ← var(--muted)`.
- **Preview this Font** — Right-click a font in a `font-family` list and choose **Preview this Font** to open a sample: the font name as a heading, the alphabet, and Lorem Ipsum at 12, 14, 16, 18, 24 and 36pt. Web fonts from your files are loaded too
- **Use this font** — Right-click a font in a `font-family` list and choose **Use this font** to make the preview show only that font instead of the whole list. **Restore font list** undoes it. Your files are not changed, and the choice lasts until the window closes
- **CSS Auto-Completion** — While you type inside a rule in a CSS file or an HTML `<style>` block, the editor suggests matching property names. As soon as you type the `:`, it lists example values for that property, and keeps narrowing them as you type
- **Missing Font Strike-Through** — Fonts in a `font-family` list that are not installed on your computer are drawn with a line through them in the editor. Generic names such as `sans-serif` and `system-ui` are never struck, and neither are fonts your files declare with `@font-face` or load from a web font `@import` or `<link>`
- **Color Swatch Gutter** — Visual color swatches appear next to CSS color values; click to open a color picker and edit inline
- **CSS Specificity Tooltips** — Hover over selectors in CSS files to see their computed specificity
- **Check Syntax** — **HTML ▸ Check ▸ Document Syntax** checks the current HTML tab: unclosed braces, strings, comments and tags, mismatched end tags, missing semicolons and colons, duplicate attributes and ids. Property names, values and selectors are also validated against the preview's browser engine. A strict option (**HTML ▸ Check ▸ Strict Check Syntax**) also warns about end tags that HTML lets you omit, such as `</p>` and `</li>`. Click a problem to jump to it.
- **Open Folder** — **File ▸ Open Folder...** (⌘⇧O / Ctrl+Shift+O) opens a whole website. The file tree (TOC) shows the folder as its root, the folder's HTML files as children, and subfolders that contain HTML files, at any depth, as sub-nodes. The folder's `index.html` (else its first page) opens first; double-click any page to open it. Hidden folders, `node_modules`, `target`, `build` and `dist` are skipped
- **Audit** — The **Audit** menu checks the current file or the whole folder (HTML, CSS, `<style>` blocks and `style` attributes) and lists findings with file, line, severity, rule and message. Click a row to jump to the line. Checks: color contrast (WCAG ratios for a color and background declared together, `var()` resolved), missing alt text, form labels and `aria-*` references, heading order and empty headings, missing `lang` and `<title>`, duplicate ids, positive `tabindex`, removed focus outlines, unknown or misspelled properties, invalid hex colors, missing units, duplicate declarations and selectors, CSS syntax errors, and class or id selectors no page uses (informational, since scripts can add classes). **Export...** saves the list as HTML, CSV or text, chosen by the file extension
- **Toggle !important** — **CSS ▸ Toggle !important** (⌘⇧1 / Ctrl+Shift+1) adds `!important` to each selected declaration that lacks it and removes it from each one that has it, in CSS files, `<style>` blocks and `style` attributes
- **HTML Menu** — Edit and insert tags without typing them. **Edit Tag...** (⌘E) opens the tag at the caret in a form of its attributes, **Close Current Tag** (⌘/) and **Balance Tags** (⌘⌥⇧/) (select the content, then the element, then its parent) and **Remove Tag** (removes a tag and its partner, or the innermost element around the selection, keeping the content) work from the caret. Submenus insert head, block, list, table, form, inline, phrase, font-style and frame elements, wrapping the selection when there is one; items ending in `...` ask for attributes first. **Document Type** and **Character Set** change the declaration and `<meta>`; **Create Table Shell...** and **Convert to Table...** build tables; **Check** runs the syntax checker, a link checker (files, anchors and optionally web links) and an accessibility check; **Utilities** convert text to HTML and back and change tag case; **Tidy** cleans the document or reflows it with the same options as Tidy Document; **Preview** opens the page in running or installed browsers
- **Language Servers** — HTML, CSS and JavaScript tabs can use a language server for error and warning squiggles, hover help, completion, go to definition, find references, rename, code actions and formatting. See [Language Servers](#language-servers)
- **Word Wrap** — Toolbar toggle to wrap long lines in all editor tabs
- **Code Formatting** — Tidy HTML, CSS, and JavaScript using js-beautify (via GraalVM Polyglot)
- **Find & Replace** — Full-featured find/replace with regex support and find-all results
- **AI Chat Panel** — Integrated LLM assistant for code help (configurable vendor/model, including the Kiro CLI installed on your computer)
- **AI Agent Tools** — The AI can search the web (Brave Search or Tavily), fetch web pages, read and write files, and run shell commands in a working folder you control, asking you before every write and command
- **Help Menu** — Online documentation, support, bug and feature request links, license purchase and entry, Check for Updates, AI Settings, and an AI Assistant toggle
- **macOS Integration** — Native menu bar, file associations, About/Preferences handlers
- **Open URL** — **File ▸ Open URL...** (⌘⇧U / Ctrl+Shift+U) downloads a web page and shows it in the file tree (TOC) with the stylesheets (and their `@import`s) and scripts it uses from the same host, whether the links are relative or full addresses. Same-host links to other pages are listed under it: links ending in `.html`, `.htm` or `.shtml`, and other links the server reports as HTML. A linked page is downloaded when you expand or open it. Downloaded files are read-only; **Save As** keeps a copy that you can edit. The preview loads images, fonts and other files from the original address. **Reload** downloads the page again
- **Open With and Drag and Drop** — The installers register LayoutLynx for `.html`, `.htm`, `.shtml` and `.css` files, so it appears in Open With and can be chosen as the default app. Drop those files, or a website folder, on the app icon or on the file tree (TOC) in a window to open them. A folder opens as with **Open Folder**
- **Cross-Platform** — Runs on macOS, Windows, and Linux

## AI Assistant

The built-in AI chat panel provides context-aware coding assistance directly alongside your editor:

- **Draft HTML** — Generate sections, components, layouts, lists, tables, and semantic structures
- **Write & improve CSS** — Create selectors, properties, responsive designs, animations, flexbox/grid layouts
- **Fix & explain** — Troubleshoot styling issues, explain CSS behavior, and suggest best practices
- **Accessibility** — Get guidance on HTML and CSS construction

The AI always sees your current document content, so its suggestions are contextual. When it proposes a full document update, the response includes **Allow/Reject** buttons — click Allow to replace your document, or Reject to discard.

### Supported Providers

Configure your LLM provider via **AI Settings...** (in the Help menu):

Alibaba, Amazon Bedrock, Anthropic, Cerebras, DeepSeek, Generic (YAML-configured), Generic OpenAI API, Google, Groq, IBM watsonx, Kiro CLI, Meta, Microsoft Azure, Mistral, Moonshot AI, Ollama (local), OpenAI, Perplexity, xAI

Set the vendor, model name, and API key. For Ollama, no API key is needed (runs locally on port 11434).

**Kiro CLI** runs the [Kiro CLI](https://kiro.dev/docs/cli/) installed on your computer in headless mode, using your `kiro-cli` login or an optional API key (passed as `KIRO_API_KEY`). Kiro works as its own agent with its own tools, in the AI chat's working folder, so the agent tools below are not used. It can only use the tools listed in AI Settings, `read_file,grep_search` (read-only) by default. Follow-up messages continue the same Kiro session. Text only.

AI connection settings are stored in `~/.config/glowingcat/ai-settings.json` and shared across Glowing Cat applications.

### Agent Tools

The AI can use tools to answer a request:

- **Web search and web pages** — Search the web and fetch a page's text. Web search is set up in **AI Settings > Web Search**: choose Brave Search or Tavily, enter an API key, or click **Get API key...** to get one. Web search stays off until a key is entered. The providers are defined in the `searchProviders` section of `ai_vendors.yml`.
- **Files** — List, read, and write files in the working folder.
- **Shell commands** — Run a command in the working folder (120-second timeout).

Writing a file and running a command always ask first, with a green **Allow**, a blue **Always** (allows that tool for the rest of the session), and a red **Deny** button. Each tool call appears in the chat as a card showing its arguments and result. Searching, fetching pages, and listing or reading files don't ask.

The status pane at the bottom of the AI chat shows the **working folder** the tools are limited to. It starts as the open document's folder; click **Set Directory...** to choose another one for the session. Paths outside the folder are refused, including through `..` or symbolic links, and `~/.config/glowingcat`, `~/.ssh`, `~/.aws`, `~/.gnupg`, and keychains are always refused.

Tools work with OpenAI-compatible vendors (including Ollama models that support tools, such as `gpt-oss` and `qwen3`) and Anthropic. For OpenAI, requests that may use tools go through the Responses API (`/v1/responses`), since OpenAI's reasoning models only accept tools there; another OpenAI-compatible vendor that rejects tools on Chat Completions the same way is switched to it automatically. With the Generic (YAML) vendor, or a model that doesn't support tools, the AI answers without them. A prompt stops after 25 tool rounds. The chat updates messages in place as the agent works, so the view doesn't flash or jump.

## Language Servers

LayoutLynx talks to [Language Server Protocol](https://microsoft.github.io/language-server-protocol/) servers through the shared Glowing Cat LSP library (`com.glowingcat:LSP`). Only HTML (`.html`, `.htm`, `.xhtml`), CSS (`.css`, `.scss`, `.less`) and JavaScript (`.js`, `.mjs`, `.cjs`) files use one:

| Files | Server |
|-------|--------|
| HTML | `vscode-html-language-server` (npm `vscode-langservers-extracted`) |
| CSS, SCSS, Less | `vscode-css-language-server` (same package) |
| JavaScript | `typescript-language-server` with TypeScript 6 |

- **Language Server ▸ Language Servers...** (or **Manage Language Servers...** in Settings) lists the servers, installs, updates and removes them, and sets per-server enable, arguments and environment. Installing needs `npm` on your `PATH`. Servers are installed in `~/.config/glowingcat/lsp_servers` (`%APPDATA%\glowingcat\lsp_servers` on Windows), shared by all Glowing Cat apps
- A server starts in the background when you open a file it handles, one process per server and project folder, and stops when LayoutLynx quits
- **Language Server** menu: Complete (Ctrl+Space), Show Signature (Ctrl+Shift+Space), Go to Definition (F12), Find References (Shift+F12), Rename Symbol... (F2), Code Actions... (Alt/Option+Enter), Format Document (Alt/Option+Shift+F), Organize Imports (Alt/Option+Shift+O). These keys apply in a tab while its server runs; elsewhere F2 keeps its bookmark meaning
- In CSS rules and HTML `<style>` blocks, Ctrl+Space keeps LayoutLynx's own CSS completion when it has suggestions, and asks the server otherwise. The CSS server's own pop-up on typing is turned off so two lists never show at once. Tidy Document (js-beautify), Check Syntax, color swatches and specificity tooltips are unchanged
- The status bar shows the server's error and warning counts for the current tab, or its last message (for example *No CSS language server installed: Language Server > Language Servers...*)
- **Settings ▸ Language Servers**: *Enable language servers* (on by default), *Format on save* and *Organize imports on save* (off by default). Format on save waits at most 3 seconds for the server

## Settings Files

All settings are stored in `~/.config/glowingcat/`, shared with other Glowing Cat applications. The folder is readable only by your user account (`700`) and each file is `600`, because the AI settings and Generic vendor configuration can contain API keys.

| File | Purpose |
|------|---------|
| `layoutlynx-settings.json` | Editor settings, fonts, appearance, window state, recent files |
| `ai-settings.json` | LLM vendor, model, API key, web search provider and API keys, AI fonts, chat colors |
| `generic.yml` | Generic LLM vendor configuration |
| `glowingcat-ai-*.md` | Last AI system prompt, prompt, and response, rewritten after every AI request |
| `lsp_servers/` | Installed language servers, `catalog.json` (your own server entries) and `settings.json` (per-server enable, arguments, environment), shared with other Glowing Cat applications |

Older versions kept these files directly in the home folder (`~/.layoutlynx-settings.json`, `~/.glowingcat-ai-settings.json`, `~/.glowingcat-generic.yml`). They are moved to `~/.config/glowingcat/` automatically the first time they are used. Older builds will no longer see them after the move.

## Project Structure

This is a multi-module Maven project:

```
LayoutLynx/
├── pom.xml              (parent POM)
├── aichat/              (reusable AI chat module)
│   ├── pom.xml
│   └── src/main/java/com/glowingcat/aichat/
└── app/                 (main application)
    ├── pom.xml
    └── src/main/java/com/glowingcat/
```

- **aichat** — Standalone AI chat panel with LLM integration, WebView-based markdown rendering, and preferences dialog. Reusable across Glowing Cat apps.
- **app** — The LayoutLynx editor application (editor, preview, file tree, formatting, etc.)

## Requirements

- Java 21+
- Maven 3.8+

## Building

```bash
mvn clean package
```

## Running

```bash
cd app
mvn exec:java
```

Or run the shaded JAR directly:

```bash
java --enable-native-access=ALL-UNNAMED \
     --add-modules=javafx.controls,javafx.web,javafx.swing \
     -jar app/target/LayoutLynx-2.3.0.jar
```

## Demo

A sample project is included in the `demo/` directory with an `index.html` and multiple CSS files demonstrating `@import` and multi-file styling.

## Tech Stack

- **Java 21** — Application language
- **JavaFX 21** — WebView for live preview, embedded browser engine
- **Swing** — Primary UI framework (editor, dialogs, panels)
- **RSyntaxTextArea 3.5** — Syntax highlighting, code folding, editor component
- **GraalVM Polyglot 24.2** — JavaScript runtime for js-beautify code formatting
- **CommonMark 0.24** — Markdown rendering in the AI chat panel
- **Gson 2.10** — JSON parsing for preferences and AI API communication
- **SnakeYAML 2.2** — YAML parsing for generic vendor configuration
- **Maven** — Multi-module build with shade plugin for fat JAR packaging

----
 
## License

GNU General Public License v3.0 — see [LICENSE](LICENSE) for details.

© 2026 Richard Lesh
