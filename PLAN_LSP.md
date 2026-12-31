# PLAN_LSP: Language Server Protocol for Glowing Cat editors

## Goal and exact requirements (from Rich)
1. NEW project `$GC/LSP` (Java "LSP version 1.0", Maven module, local `git init`, no remote; Java baseline matches LayoutLynx and OcelotEdit). Reusable Java LSP client library:
   - JSON-RPC over stdio (own minimal implementation, or lsp4j if the repos' dependency policy allows; justify).
   - Server lifecycle: start / initialize / shutdown.
   - Document sync: didOpen / didChange / didSave / didClose.
   - Features: completion, diagnostics, go-to-definition, find references, rename symbol, hover, signature help, code actions, formatting (incl. organize imports, format on save).
   - Swing/JavaFX-neutral core API plus listener interfaces so any editor can bind it.
   - Settings dialog (same toolkit as the editors) to manage downloadable language servers: registry/catalog (JSON, bundled default) of rust-analyzer, clangd, pyright, typescript-language-server, vscode-html/css/json-languageserver, jdtls, gopls, lua-language-server, etc. with language/extension mapping, install method (npm / pip / GitHub release download / system PATH), per-server enable/args/env, install/update/remove, shared install location `~/.config/glowingcat/lsp_servers` (plus Windows/macOS equivalents).
   - Test the core against a real server if quickly installable (npm vscode-langservers-extracted, typescript-language-server); else a scripted mock server.
   - `mvn install` into the local Maven repo so the other two repos can depend on it.
2. `$GC/LayoutLynx`: branch `2.1.0-lsp` off main (worktree `ll-lsp`): LSP for HTML, CSS, JavaScript using the module, menu/settings entry; bump version to 2.1.0 as a separate small commit (another worker bumps on branch 2.1.0; a coordinator merges). Plan copy in the repo.
3. `$GC/OcelotEdit`: branch `1.3.0` off main (worktree `oe-130`): LSP for any language with an available server, chosen by file language/type; bump version 1.1.0 -> 1.3.0. Plan copy in the repo. Another worker does `Feature_Collapse` (gutter folding): keep editor-pane changes localized.

Hard rules (scratch_brief_common.md): never push, no remotes; main checkouts untouched except this PLAN file; work in worktrees; small commits; docs (README + UserGuide where present); tests; do not claim untested things work.

## Current state found
- LayoutLynx 2.0.0: Maven parent (modules `aichat`, `app`), Java release 21, Swing + FlatLaf 3.5.4 + RSyntaxTextArea 3.5.3 + autocomplete 3.3.3 (editor is Swing; JavaFX only for preview), Gson 2.10.1. Package `com.glowingcat`. Tests JUnit 4.13.2. Main checkout has an untracked `UserGuide copy.textbundle/` (leave alone).
- OcelotEdit 1.1.0: Maven parent + `app`, Java 21, Swing + FlatLaf + RSyntaxTextArea 3.5.3, Gson 2.10.1, JUnit 4.13.2, package `com.glowingcat.ocelotedit`. No autocomplete lib. Version appears in pom.xml, app/pom.xml, README, packaging docs.
- Toolchain here: JDK 25 (Temurin), Maven 3.9, node 26, npm 11.

## Design decisions
- **Own minimal JSON-RPC + Gson, not lsp4j.** Both apps already ship Gson 2.10.1; lsp4j adds ~3 jars (lsp4j, jsonrpc, plus gson version coupling), grows the shaded jars and needs JPMS-aware shading. We need ~20 methods; hand-written typed models are small. Trade-off: we maintain the protocol model ourselves (only the subset we use).
- Module: `com.glowingcat:LSP:1.0.0`, jar, `maven.compiler.release` 21, only runtime dep Gson; JUnit 4 for tests. Core packages `com.glowingcat.lsp` (client, protocol, documents, listeners) have no javax.swing imports. `com.glowingcat.lsp.swing` holds the settings dialog and Swing helpers (UI toolkit for both editors is Swing).
- Positions: LSP uses UTF-16 offsets = Java String offsets, so line/character <-> offset conversion is direct.
- Threading: reader thread per server; requests return `CompletableFuture`; listeners are called on the reader thread, UI bindings hop to the EDT.
- Document sync: full-document sync by default; incremental when the server advertises it (we compute a single minimal replace range from old/new text diff, so editors only pass new text).
- Server catalog `servers.json` bundled; user override/additions in `<install root>/catalog.json`; per-server user settings (enabled, args, env, custom command) in `<install root>/settings.json`. Install root: Linux/other `~/.config/glowingcat/lsp_servers` (honors `XDG_CONFIG_HOME`), macOS the same `~/.config/glowingcat/lsp_servers` as the user suggested, Windows `%APPDATA%\glowingcat\lsp_servers`.
- Install methods: `path` (system PATH lookup, no install), `npm` (`npm install --prefix <dir> pkg`), `pip` (venv in `<dir>` then pip install), `github` (release asset download, pattern per OS/arch, extract zip/tar.gz/gz), `manual`. Install runs the external tool via ProcessBuilder; no shell string interpolation.
- **Shared RSyntaxTextArea binding in the module.** Both editors use RSyntaxTextArea 3.5.3, so diagnostics (parser notices), hover, completion popup, signature help, navigation, rename, code actions and format-on-save are written once in `RstaLspBinding` (RSTA is an optional dependency, so the core stays toolkit-neutral). Each app only adds a small per-editor hook, a menu and settings.
- TypeScript is pinned to 6.x for typescript-language-server: TypeScript 7 (npm `latest`) is the native Go port and ships no tsserver.js.
- Editors: LayoutLynx wires HTML/CSS/JS (menu "Language Server" + settings entry). OcelotEdit wires every language in the catalog by file extension/syntax, with a status-bar/menu toggle.

## Task checklist
- [x] LSP: Maven project, git init, plan commit
- [x] JSON-RPC transport (Content-Length framing, request/response/notification, cancel, server->client requests)
- [x] Protocol model subset + Gson
- [x] Client lifecycle (initialize, capabilities, shutdown/exit, crash handling)
- [x] Document sync (open/change/save/close, versions)
- [x] Features: completion, diagnostics, definition, references, rename, hover, signatureHelp, codeAction, formatting (+organize imports, format on save), workspace edit application helper
- [x] Listener interfaces (diagnostics, log/show message, server state)
- [x] Catalog model + bundled `servers.json` + install location + installers (path/npm/pip/github) + settings store
- [x] Swing settings dialog
- [x] Tests: framing, client against scripted mock server, catalog, installer paths; real-server smoke test (vscode-langservers-extracted / typescript-language-server) if installable
- [x] README; `mvn install`
- [x] RSyntaxTextArea binding shared by both apps (`com.glowingcat.lsp.swing.RstaLspBinding`, RSTA optional dep)
- [x] LayoutLynx worktree: plan commit, dependency, integration (HTML/CSS/JS), menu + settings, tests, docs, version 2.1.0 commit
- [x] OcelotEdit worktree: plan commit, dependency, integration, menu + settings, tests, docs, version 1.3.0 commit
- [x] Copy final PLAN back to the three main checkouts, remove worktrees, verify

## Verification
JUnit for framing, client with a Java mock server process, catalog parsing, install-path logic, edit application. Real-server smoke test with npm. Editors: `mvn -q test` in each worktree plus headless-safe unit tests of the bindings. No GUI is left running; interactive GUI behavior is untested unless stated.

## Risks
- Real servers vary; only HTML/CSS/JSON and TypeScript are exercised here. Others are catalog entries, untested.
- GitHub-release asset names change; catalog patterns may need updates.
- OcelotEdit editor pane is being changed by Feature_Collapse; merge conflicts if I touch the same lines (keep a separate `LspBinding` class and 1-2 line hooks).
- LayoutLynx also gets a version bump on another branch; bump kept in its own commit.

## Progress log
- 2026-12-31: module done; 21 unit tests (mock server) pass; RealServerIT passes against vscode-langservers-extracted (HTML, CSS) and typescript-language-server 6.1 + TypeScript 6 (JS definition, references, rename, hover, signature, format). Installed to ~/.m2 as com.glowingcat:LSP:1.0.0.

- 2026-12-31 LayoutLynx (helper, then parent): LSP 1.0.0 dependency (shaded jar has com/glowingcat/lsp/** and servers.json); `LspSupport` glue (HTML/CSS/JS by extension, servers vscode-html / vscode-css / typescript-language-server only); per-tab `RstaLspBinding` attached on open, re-attached on Save As, beforeSave/afterSave around the save, detached on tab/window close, shutdownAll in a JVM shutdown hook; top-level Language Server menu (library default keys, no clashes; also bound on the editor so F2 beats RSTA's bookmark key); Settings: Enable language servers (on), Format on save (off), Organize imports on save (off), Manage Language Servers...; status bar shows error/warning counts or the server's last message. Ctrl+Space uses LayoutLynx's CSS completion where it has suggestions, else the server; CSS tabs turn off the server's typing triggers (`setAutoComplete(false)`). 62 tests pass, 1 opt-in real-server test skipped by default.
- Library fixes found by the LayoutLynx run: vscode-css only advertises completion with snippetSupport, so the client now accepts snippets and inserts them as plain text (caret at the first tab stop); vscode-css crashed on `null` workspace/configuration answers, so unknown sections now answer `{}` and catalog entries can carry `settings`. RealServerIT now also checks CSS diagnostics and completion.
- 2026-12-31 OcelotEdit (parent): `LspSupport` (one binding per text document, server chosen by the document's syntax via `Host.lookupPath()`, falling back to the extension; untitled and hex documents get none), small hooks in OcelotWindow (newDocument, disposeContent, write, setSyntaxOfSelected, menu, preferencesChanged), a status-bar label (server name, error/warning counts, or a "not installed" hint), Settings section with a Manage button, README + UserGuide section. 526 tests pass (3 new in LspWindowTest with real windows and MockServer). OcelotWindowTest's menu list now includes "Language Server"; Feature_Collapse changes the same line to add "Fold", so a merge needs both names on that line.
- Branch note: the LayoutLynx helper could not open `$KIROCREW_SCRATCH/ll-lsp` from its sandbox and committed on `2.1.0-lsp-work` (worktree under scratch 64108832); `2.1.0-lsp` was fast-forwarded to it, so `2.1.0-lsp-work` is now a leftover pointer at an older commit of the same history and can be deleted.

## Not done / untested
- GUI not exercised by hand: completion popup, hover tooltips, signature window, dialogs, real key presses (OcelotEdit's window tests do open real windows; LayoutLynx tests are headless).
- Only vscode-html, vscode-css and typescript-language-server were run for real; the other catalog servers (rust-analyzer, clangd, pyright, gopls, lua-language-server, jdtls, pip/go/github install paths) are untested.
- The GitHub release workflows of LayoutLynx and OcelotEdit cannot resolve com.glowingcat:LSP (it is only in the local ~/.m2). Before a release build, publish the library (GitHub Packages or a vendored jar) or build it in the workflow.
- Format on save blocks the UI thread up to 3 s.

## Restart notes
- LSP project: `/Users/rich/Development/Glowing Cat Projects/LSP`; `mvn -q install`.
- LayoutLynx worktree: `$KIROCREW_SCRATCH/ll-lsp` branch `2.1.0-lsp`. OcelotEdit worktree: `$KIROCREW_SCRATCH/oe-130` branch `1.3.0`. (Scratch dir is /Users/rich/.kiro/crew/scratch/8c91e018.)
- Build: `mvn -q -pl app -am test` in each worktree (LSP must be installed first).
