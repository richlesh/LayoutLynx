# PLAN: LayoutLynx 2.1.0 - Folder TOC and Audit

## Goal (user's exact requirements)
Branch `2.1.0` off main (worktree `ll-210`).
(a) The TOC can open an entire folder (a website): the folder name is the root node of the TOC tree, all HTML files in it are children, and subfolders containing HTML files (recursively) appear as sub-nodes.
(b) Add a CSS/accessibility audit function (an Audit menu/panel: contrast ratios, missing alt text, heading order, label/aria problems, missing lang/title, unused/duplicate/invalid CSS, focus/outline issues; report list with file, line, severity, click to jump; whole-folder or current file; exportable report).
Bump version to 2.1.0 (pom.xml says 2.0.0, plus packaging/about).
Constraint: another worker (P6) builds LSP on branch `2.1.0-lsp`, to be merged into 2.1.0 later. Keep changes localized (new classes), no LSP. Leave the user's untracked `UserGuide copy.textbundle` alone. Never push.

## Current state
- Java 17+/Maven multi-module (`pom.xml`, `app/pom.xml`, `aichat` submodule). Swing + RSyntaxTextArea + JavaFX WebView. JUnit 4 tests in `app/src/test`.
- Version: `pom.xml` (`<version>` and `<app.version>`), `app/pom.xml` parent version, README title and jar name, `.github/workflows/package.yml` example text. `AppVersion` reads filtered `version.properties` (About dialog follows). No other packaging file holds the version (CI runs `versions:set`).
- `EditorWindow.java` (3500 lines) owns the TOC (`fileTree`, `buildFileTree`, `refreshFileTree`, File > Refresh TOC). Today the TOC root is one HTML page, with CSS/JS and linked pages beneath.
- `html/HtmlChecks.accessibility` already reports alt/label/lang/title/table/heading problems (offset based); `HtmlScanner` tokenizes HTML. `HtmlMenu.Host` pattern is how menus talk to the window.

## Design
Folder TOC
- New `com.glowingcat.site.SiteScanner`: pure file-system scan returning a tree (folder -> HTML files + subfolders that contain HTML anywhere below). Skips hidden dirs and `node_modules`; no symlink loops (canonical-path guard).
- `EditorWindow`: `File siteFolder`; **File > Open Folder...** picks a folder, opens its index.html (else first page) as the active page, and `buildFileTree` finishes by swapping the tree for the folder tree. Folder nodes use folder icons and are not openable; HTML nodes open in tabs (double-click/Enter, existing behaviour). Refresh TOC rebuilds from disk.
- Alternative rejected: replacing the page-centric TOC entirely. Existing behaviour stays when a single file is opened.

Audit
- New package `com.glowingcat.audit`: `Finding`, `Severity`, `CssModel` (small tolerant CSS parser with line numbers), `Contrast` (WCAG ratio, color parsing), `Auditor` (rules over HTML, CSS, `<style>` and `style=""`), `AuditReport` (text, CSV, HTML export), `AuditDialog` (table, scope selector, Run, Export, click to jump), `AuditMenu` (Audit menu). `EditorWindow` gets only a Host implementation and one `menuBar.add`.
- Reuse `HtmlChecks.accessibility` for the existing accessibility rules (mapped to rule ids) and add: duplicate ids, aria-labelledby/describedby and label-for to missing ids, buttons with no name, empty headings, multiple h1, positive tabindex, lang empty, `outline:none` without replacement, low contrast.
- Limits (documented): contrast only for color/background pairs declared together in one rule (var() resolved from `:root`); unused-selector check is informational because scripts add classes.

## Tasks
- [x] Plan, worktree, first commit
- [x] SiteScanner + tests
- [x] EditorWindow: Open Folder, folder tree, icons, refresh
- [x] CssModel, Contrast + tests
- [x] Auditor rules + tests
- [x] AuditReport exports + test
- [x] AuditDialog + AuditMenu + EditorWindow hook
- [x] README and UserGuide text.md sections
- [x] Version bump to 2.1.0 (own commit)
- [x] mvn clean verify; headless smoke of scanner/auditor on `demo/`
- [x] Copy PLAN back, remove worktree

## Verification
`mvn -q clean verify` (unit tests for scanner, contrast, rules, report); run Auditor over `demo/` via a test. GUI not launched (untested interactively).

## Risks
- EditorWindow edits collide with the LSP branch: kept to small hunks (menu line, helper methods near the tree code, one Host class at the end of file).
- iCloud conflict copies under target/: use `mvn clean`.

## Restart notes
- Worktree: `$KIROCREW_SCRATCH/ll-210` (/Users/rich/.kiro/crew/scratch/8c91e018/ll-210), branch `2.1.0`, repo `/Users/rich/Development/Glowing Cat Projects/LayoutLynx`.
- Build: `mvn -q clean verify` in the worktree (aichat submodule must be present; see below). Run: `java -jar app/target/LayoutLynx-2.1.0.jar`.

## Result
- `mvn -q -o clean verify` passes (existing tests plus SiteScannerTest, AuditorTest). Jar: `app/target/LayoutLynx-2.1.0.jar`.
- Smoke: Auditor run over `demo/` (clean) and a scratch site with deliberate faults (findings as expected).
- Not run: the GUI (Open Folder dialog, folder icons in the TOC, Audit panel, click-to-jump, export dialog) is untested interactively.
- Build note: the worktree needs the gitignored `app/src/main/java/com/glowingcat/License.java` copied from the main checkout and the `aichat` submodule initialized (`git submodule update --init`, pointing at the local aichat checkout).
- EditorWindow changes: File > Open Folder item, `siteFolder` + `openFolder/openSite/showSiteTree/siteNode` next to `buildFileTree`, folder icon in the tree renderer, Audit menu line, `AuditHost` inner class. Everything else is in new packages `site` and `audit`.
- Decision to review: Open Folder shortcut Cmd+Shift+O; Audit menu sits after CSS; unused-selector is Info only; README title already says 2.1.0 (in docs commit).
