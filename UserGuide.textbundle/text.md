<div style="float: left;margin-right:10pt;">

![](assets/app_icon_256.png){width=256}

</div>

# LayoutLynx User Guide

**Version 2.3.0**

LayoutLynx is a lightweight HTML and CSS editor with a live preview pane, built for rapid front-end prototyping and learning. It runs on macOS, Windows, and Linux. Edit a page and its stylesheets side by side, watch the result update, click any element in the preview to see which CSS rules style it, check your syntax, tidy your code, and ask an AI assistant for help.

---

<div style="clear: left;">

## Table of Contents

- [Getting Started](#getting-started)
- [The Main Window](#the-main-window)
- [Menus](#menus)
- [Features](#features)
- [AI Assistant](#ai-assistant)
- [File Locations](#file-locations)
- [Platform Support](#platform-support)
- [Troubleshooting](#troubleshooting)
- [License Key](#license-key)
- [License](#license)

---

## Getting Started

### Installing and Starting LayoutLynx

Install LayoutLynx from the installer for your system and start it like any other application. LayoutLynx needs no extra software: Java and the preview engine are included.

When you start LayoutLynx it opens one empty window containing a single blank CSS tab named **Untitled.css**. If you have not entered a license key, a registration splash screen is shown first. It closes when you click it, or by itself after 20 seconds; see [License Key](#license-key).

### Opening Your First Page

1. Choose **File > Open...** (**Cmd+O** on macOS, **Ctrl+O** on Windows and Linux).
2. Pick an HTML file (`.html`, `.htm`, or `.shtml`).

LayoutLynx then:

- Opens the HTML file in an editor tab.
- Opens **every stylesheet the page uses** in its own tab. That includes stylesheets named in `<link rel="stylesheet">` tags, stylesheets named by `@import` rules inside those CSS files, and stylesheets imported from `<style>` blocks inside the HTML.
- Fills the **file tree** on the left with the HTML file and its stylesheets.
- Renders the page in the **preview** pane on the right.

You can also open files from outside LayoutLynx:

- **Open With and default app.** The installers register LayoutLynx for `.html`, `.htm`, `.shtml` and `.css` files. It appears in **Open With** in Finder, File Explorer and Linux file managers, and you can choose it as the default app for those types. On Windows, LayoutLynx is offered in **Open With** and **Default apps**, and your current default stays until you change it.
- **Drop on the app icon.** Drag HTML or CSS files, or a folder, onto the LayoutLynx icon (Dock, Finder, desktop or taskbar shortcut). Each HTML file opens as a page, in the current window if it is empty and in a new window otherwise. Each CSS file opens as a tab. A folder opens as a website, as with **File > Open Folder...**: the file tree shows the folder and its pages, and its `index.html` (else its first page) opens. A folder with no HTML files is not opened, and you are told so.
- **Drop on the file tree.** Drag HTML or CSS files, or a folder, from the file manager onto the file tree in a window, anywhere in its pane. They open as they do when dropped on the app icon. Other file types are ignored.
- **Command line.** Pass one or more file or folder paths when you start LayoutLynx.

### Trying the Sample Project

A sample project ships in the `demo` folder of the LayoutLynx source. Open `demo/index.html` to follow along with this guide. The page, "Solar System Explorer", links two stylesheets (`styles1.css` and `styles2.css`), each of which imports a second file (`styles1-1.css` and `styles2-1.css`), and it also has an inline `<style>` block. That makes it a good example of how LayoutLynx handles several layers of CSS.

![LayoutLynx with the demo project open: file tree, editor tabs, preview, and AI panel](assets/main_window.png)

---

## The Main Window

The window is split into up to four panes, with a toolbar across the top.

![Main window with the toolbar, file tree, editor tabs, preview, and AI chat panes labeled](assets/main_window_panes.png)

| Pane | Where | What it does |
|------|-------|--------------|
| Toolbar | Top | Shows the full path of the open HTML file on the left and six toggle buttons on the right. |
| File tree | Left | Lists the HTML file and the stylesheets it uses. |
| Editor tabs | Center | One tab per open file, with syntax highlighting, color swatches, and a minimap. |
| Preview | Right of the editor | Shows the rendered page and a **Responsive** width bar. |
| AI chat | Far right | The AI assistant. |

Drag the dividers between panes to resize them. LayoutLynx remembers the window size, the divider positions, and whether the preview and AI panels are shown. The default window is 1400 by 800 pixels. The window title names the current tab, the file that Save, Save As, Close and Print act on, followed by the open page in parentheses when that is a different file, for example **styles.css - LayoutLynx (index.html)**. A bullet (**•**) starts the title while the current tab has unsaved changes.

### The Toolbar

The path of the open HTML file appears at the left of the toolbar. The buttons at the right, from left to right:

| Button | Tooltip | What it does |
|--------|---------|--------------|
| Lines with a return arrow | **Word Wrap** | Wraps long lines at word boundaries in every editor tab. Highlighted when on. Off by default. |
| Paragraph mark | **Show/Hide Invisible Characters** | Shows spaces, tabs, and line-end markers in every editor tab. Highlighted when on. Off by default. |
| Eye | **Show/Hide Preview** | Shows or hides the preview pane. On by default. |
| Circular arrow | **Reload All Documents** | Re-reads every project file from disk and refreshes the preview. See [Reload All Documents](#reload-all-documents). |
| AI icon | **Show/Hide AI Assistant** | Shows or hides the AI chat panel. On by default. |
| Moon or sun | **Toggle Dark Mode** | Switches between the light and dark themes. The icon is a moon in light mode and a sun in dark mode. |

A highlighted toggle uses the **Button Highlight** color from [Settings](#settings). The default is a golden yellow.

![Toolbar buttons with Word Wrap, Invisible Characters, Preview, and AI turned on](assets/toolbar.png)

### The File Tree

The file tree shows how the open page is built from files. The first line is the HTML file itself. Beneath it:

1. **Local (inline styles)** comes first. It stands for the `<style>` blocks and `style` attributes in the HTML file. Any stylesheet that those blocks `@import` is listed under it.
2. Everything else follows, sorted by name ignoring case, with **stylesheets first, then scripts, then HTML pages**. The same order is used at every level.
3. A stylesheet's own `@import`ed files are nested beneath it. Click the small triangle to the left of a file to show or hide the files under it. If a file imports one of its own ancestors, that file is listed again, **grayed out**, with no triangle. It cannot be selected or opened, and its tooltip says it is a circular `@import`.
4. Scripts the page loads from local files with `<script src="...">` are listed. Web addresses are not listed.
5. Other HTML pages that the page links to with `<a href="...">` are listed if they are in the same folder as the first page or a folder below it. Each linked page has its own stylesheets, scripts and links under it, filled in when you expand it. A page that links back to one of its own ancestors is shown grayed out, as for `@import`.

When you save an HTML file, the tree is rebuilt, keeping the lines you had expanded, so newly linked stylesheets and scripts appear and removed ones disappear.

Double-click any line (or select it and press **Enter**) to open that file in a tab, or to switch to its tab if it is already open. This also reopens a tab you closed. Choosing **Local (inline styles)** switches to the HTML file. A bullet (**•**) appears before the name of any file that has unsaved changes, in the tree and on its editor tab.

![File tree for the demo project, fully expanded](assets/file_tree.png)

### Editor Tabs

Each open file has a tab. Drag a tab left or right to change the order. Click the **X** on a tab to close it. If the file has unsaved changes, LayoutLynx asks **Save changes to *filename*?** with **Yes**, **No**, and **Cancel**. **Cancel**, or a cancelled Save As, keeps the tab open. To bring a closed tab back, double-click its file in the [file tree](#the-file-tree). The editor provides:

- **Syntax highlighting** and **code folding** (fold markers in the left margin) for HTML and CSS.
- **Line numbers** in the left margin.
- **Color swatches** in a narrow gutter at the left of the text, see [Color Swatches](#color-swatches).
- A **minimap**, a zoomed-out view of the whole file along the right edge, with a rectangle for the part you can see. Click or drag it to scroll.
- **Property and value completion** in CSS files, see [CSS Auto-Completion](#css-auto-completion).
- **Selector specificity tooltips** in CSS files, see [Specificity Tooltips](#specificity-tooltips).

Tabs are marked **•** when modified. Files are edited with plain line feeds and saved with the encoding and line endings shown in the [status bar](#the-status-bar), which start as the file's own.

### The Status Bar

A strip under the editor tabs describes the current tab. From left to right:

| Item | What it shows |
|------|---------------|
| **L: 12  C: 5** | The line and character of the insertion point. When text is selected, it is the end of the selection. |
| **HTML**, **CSS** or **JavaScript** | The syntax highlighting mode. Click it to choose another. This changes the colors only. |
| **Encoding** (for example **UTF-8**) | The character encoding the file is saved in. Click it to choose another, such as UTF-16, ISO Latin-1 or Windows Latin-1. Choosing one marks the file as changed, and the next save writes it in that encoding. If the text has characters the encoding cannot hold, you are asked before they are saved as `?`. |
| **Unix (LF)**, **Legacy Mac (CR)** or **Windows (CRLF)** | The line endings written when the file is saved. Click to choose another. Choosing one marks the file as changed. |
| Document icon with counts | Characters, words and lines of the whole document, shown with an outlined page icon. With text selected, the counts are for the selection and the icon is solid. |
| **Saved:** | When the file was last saved, as `yyyy/MM/dd hh:mm am/pm`. A new file that has not been saved shows **not yet**. |
| Language server | For HTML, CSS and JavaScript files: the number of errors and warnings the [language server](#language-servers) found, or its last message. Hidden when there is nothing to show. |

When LayoutLynx opens a file, it reads a byte order mark if there is one. Otherwise it uses UTF-8 if the bytes are valid UTF-8, and Windows Latin-1 if not. It keeps the line endings the file used.

### The Preview Pane

The preview renders the page with an embedded web browser engine (JavaFX WebView). Notes on how it behaves:

- It shows the **text in your HTML tab as you type**, including changes you have not saved. HTML edits update the preview immediately.
- Stylesheets come from **disk**. After you edit a CSS file, press **Save** (**Cmd+S** / **Ctrl+S**) to see the change in the preview. Saving a CSS file reloads the preview with fresh copies of all stylesheets.
- Images with relative paths (`src` and `srcset` attributes) are read from disk and embedded, so local pictures appear. Common formats are supported: PNG, JPEG, GIF, SVG, WebP, ICO, BMP, and AVIF. Absolute web addresses are left alone and load from the web.
- The preview is for inspecting, not interacting. Text selection is turned off, the pointer is a crosshair, and links do not navigate. Clicking an element opens the [Computed Styles Inspector](#the-computed-styles-inspector).
- JavaScript in the page runs inside the preview engine.
- Hiding the preview with the eye button stops preview updates until you show it again.

#### The Responsive Bar

A row of buttons across the top of the preview, labeled **Responsive:**, lets you see how the page behaves at fixed screen widths:

| Button | Width | Tooltip |
|--------|-------|---------|
| **Auto** | Fills the available width | Fill available width |
| **320** | 320 px | Mobile (320px) |
| **768** | 768 px | Tablet (768px) |
| **1024** | 1024 px | Desktop (1024px) |
| **1440** | 1440 px | Wide (1440px) |

Choose a width to make the preview exactly that wide, so `@media` queries respond as they would on a phone, tablet, or desktop. If the preview pane is narrower than the chosen width, scroll to see the rest. **Auto** is the default.

![Responsive bar with 320 selected and the preview collapsed to one column](assets/responsive_bar.png)

---

## Menus

LayoutLynx uses the system menu bar on macOS. On Windows and Linux the menus appear in the window's menu bar, with an extra **LayoutLynx** menu at the left. In the tables below **Cmd** is the Command key on macOS and the **Ctrl** key on Windows and Linux.

### LayoutLynx Menu

On macOS these items appear in the application menu next to the Apple menu (About LayoutLynx, Settings or Preferences, and Quit, in the standard places). On Windows and Linux the menu is the first item in the menu bar.

| Item | Shortcut | What it does |
|------|----------|--------------|
| **About LayoutLynx** | | Shows the version, copyright, links to Glowing Cat Software and the GitHub issue page, and a thank-you note if the app is licensed. |
| **Settings...** | | Opens the [Settings](#settings) dialog. |
| **Quit LayoutLynx** | **Cmd+Q** (Windows and Linux: **Ctrl+Q**) | Quits after asking about unsaved changes in each window. |

### File Menu

| Item | Shortcut | What it does |
|------|----------|--------------|
| **New > HTML** | **Cmd+N** | Adds an **Untitled.html** tab holding a skeleton HTML5 document with `html`, `head` and `body` elements. |
| **New > CSS** | | Adds an **Untitled.css** tab holding a simple stylesheet with an `html` selector and a `font-family`. |
| **New > JavaScript** | | Adds an **Untitled.js** tab that starts with a comment giving a description, your user name as author, and today's date. |
| **Open...** | **Cmd+O** | Opens an HTML or CSS file (see below). |
| **Open Folder...** | **Cmd+Shift+O** | Opens a whole website folder. The [file tree](#the-file-tree) shows the folder as its root with its HTML files beneath it, and each subfolder that holds HTML files (at any depth) as a sub-node. The folder's `index.html`, or else its first page, opens first. Double-click a page to open it in a tab. Hidden folders, `node_modules`, `target`, `build` and `dist` are left out. **Refresh TOC** rescans the folder. |
| **Open URL...** | **Cmd+Shift+U** | Downloads a web page and opens it read-only, with the stylesheets and scripts it uses from the same site. See [Opening a Web Page](#opening-a-web-page). |
| **Close** | **Cmd+W** | Closes the current tab. Asks to save it first if it has changes. |
| **Close Window** | **Cmd+Shift+W** | Closes this window. Asks to save each file with changes. |
| **Save** | **Cmd+S** | Saves the current tab. A new file asks for a name first. |
| **Save As...** | **Cmd+Shift+S** | Saves the current tab under a new name or location. |
| **Refresh TOC** | | Rebuilds the [file tree](#the-file-tree) from the saved files. If any open file has unsaved changes, asks whether to save them first: **Yes** saves them, **No** builds the tree from what is on disk, and **Cancel** stops. |
| **Page Setup...** | | Opens the system page setup dialog to choose the paper size, orientation and scale used by **Print**. The choice lasts until you quit. |
| **Print...** | **Cmd+P** | Prints the text of the current tab from the system print dialog, with the file name at the top of each page and the page number at the bottom. Choose a printer, or on macOS use the **PDF** menu in the dialog to save a PDF. |

**How Open works.**

- A **CSS file** opens as a new tab in the current window.
- An **HTML file** opens in the current window if the window has no page open yet. If the window already has a page, the new page opens in **another window**, so each window always shows one page and its stylesheets.
- The file chooser shows only `.html`, `.htm`, `.shtml`, and `.css` files.

**Closing and unsaved changes.** If any tab has changes, LayoutLynx asks **Save changes to *filename*?** with **Yes**, **No**, and **Cancel**. **Cancel** stops the close. When the last window closes, LayoutLynx quits.

### Edit Menu

| Item | Shortcut | What it does |
|------|----------|--------------|
| **Undo** | **Cmd+Z** | Undoes the last change in the current tab. Each tab has its own undo history. |
| **Redo** | **Cmd+Y** | Redoes an undone change. |
| **Cut** | **Cmd+X** | Cuts the selection. |
| **Copy** | **Cmd+C** | Copies the selection. |
| **Paste** | **Cmd+V** | Pastes the clipboard. |
| **Select All** | **Cmd+A** | Selects the whole file. |
| **Convert Tabs to Spaces** | | Replaces every tab character in the file with spaces. The number of spaces is the **Spaces for tab** value in Settings. |
| **Convert Spaces to Tabs** | | Replaces each run of the tab width in spaces at the **start of a line** with a tab character. Spaces in the middle of a line are left alone. |

### Search Menu

| Item | Shortcut | What it does |
|------|----------|--------------|
| **Find...** | **Cmd+F** | Opens the [Find dialog](#find). |
| **Replace...** | **Cmd+R** | Opens the [Replace dialog](#replace). |

### CSS Menu

The CSS menu inserts code at the caret in the current tab. It is meant for CSS files, but it also works in an HTML tab. Each item replaces the current selection, if there is one.

![The CSS menu with the Flexbox submenu open](assets/css_menu.png)

**Selector items** insert a rule skeleton:

| Item | Inserts |
|------|---------|
| **Universal (\*)** | `* { }` |
| **Element** | `element { }` |
| **Class (.)** | `.classname { }` |
| **ID (#)** | `#idname { }` |
| **Attribute ([])** | `[attribute] { }` |
| **Descendant (A B)** | `parent child { }` |
| **Child (A > B)** | `parent > child { }` |
| **Adjacent Sibling (A + B)** | `element + sibling { }` |
| **General Sibling (A ~ B)** | `element ~ sibling { }` |
| **Pseudo-class (:)** | `element:hover { }` |
| **Pseudo-element (::)** | `element::before { content: ""; }` |
| **@media Query** | `@media (max-width: 768px) { }` |
| **@keyframes** | `@keyframes animationName { from { } to { } }` |

The rules are inserted with a blank, indented line inside the braces, ready to fill in.

**Property submenus** insert one declaration, indented four spaces, on a new line at the caret. Place the caret on an empty line inside a rule first.

| Submenu | Properties (inserted value) |
|---------|-----------------------------|
| **Layout** | `display` (flex), `position` (relative), `float` (left), `clear` (both), `overflow` (hidden), `z-index` (1) |
| **Box Model** | `width` (100%), `height` (auto), `margin` (0), `padding` (0), `border` (1px solid #000), `border-radius` (4px), `box-sizing` (border-box) |
| **Flexbox** | `flex-direction` (row), `flex-wrap` (wrap), `justify-content` (center), `align-items` (center), `align-self` (flex-start), `flex` (1), `gap` (8px) |
| **Grid** | `grid-template-columns` (1fr 1fr), `grid-template-rows` (auto), `grid-gap` (16px), `grid-column` (1 / 3), `grid-row` (1 / 2) |
| **Typography** | `font-family` (sans-serif), `font-size` (16px), `font-weight` (bold), `font-style` (italic), `line-height` (1.5), `letter-spacing` (0.5px), `text-align` (center), `text-decoration` (none), `text-transform` (uppercase) |
| **Colors & Backgrounds** | `color` (#333), `background-color` (#fff), `background-image` (url('')), `background-size` (cover), `background-position` (center), `opacity` (1) |
| **Transforms & Transitions** | `transform` (translateX(0)), `transition` (all 0.3s ease), `animation` (name 1s ease infinite) |

**Toggle !important** (**Cmd+Shift+1**) adds or removes `!important`. See [Toggle !important](#toggle-important).

### HTML Menu

The HTML menu edits and inserts tags without typing them. It is enabled only when the current tab is an HTML file. Items insert at the caret. When text is selected, most items wrap the selection in the tag. An item that ends in `...` opens a form of the tag's attributes first.

| Item | What it does |
|------|--------------|
| **Edit Tag...** (**Cmd+E**) | Opens the tag at the caret in a form listing its attributes. Change them and click the button to rewrite the tag. |
| **Close Current Tag** (**Cmd+/**) | Inserts the end tag for the nearest open element at the caret. |
| **Balance Tags** (**Cmd+Option+Shift+/**) | Selects the content of the element around the caret. Choose it again to select the whole element, and again to select its parent. |
| **Remove Tag** (**Cmd+Option+/**) | Removes a tag and its matching start or end tag, keeping everything between them. With the insertion point inside a tag, that tag goes. Otherwise the innermost element around the selection or insertion point loses its tags. A tag alone on its line takes the line with it. If no tag fits, the computer beeps. |
| **Document Type** | Changes the declaration at the top of the file: HTML5, HTML 4.01 (Strict, Transitional, Frameset), or XHTML 1.0 (Strict, Transitional, Frameset) or 1.1. The current type is checked. For XHTML the `xmlns` attribute is added to `<html>`, and for the others it is removed. |
| **Character Set** | Changes the `<meta>` character set, for example UTF-8, ISO-8859-1, or Shift_JIS. The current one is checked. |
| **Head Elements** | `title`, `base`, `link`, `meta`, `script`, `noscript`, `style`. |
| **Block Elements** | Paragraph, Div, Horizontal Rule, H1 to H6, Address, Blockquote, Center, Deleted Text, Inserted Text, Pre. |
| **Lists** | Ordered, Unordered, Definition, Menu, and Directory lists, plus **List Item** and **List Items**. |
| **Tables** | Table, Row, TD, TH, Caption, ColGroup, Col, THead, TBody, TFoot. **Create Table Shell...** builds a table with the rows and columns you choose. **Convert to Table...** turns the selected text into a table. |
| **Forms** | Form, Button, Field Set, Legend, Label, Input, Select, Option Group, Option, TextArea. |
| **Inline** | Anchor, Image, Object, Script, Map, Area, Break, Font, Base Font, Bidirectional Override, Quotation, Span, Superscript, Subscript. |
| **Phrase Elements** | Abbreviation, Acronym, Citation, Computer Code, Defined Term, Deleted Text, Emphasis, Inserted Text, Input Text, Sample Output, Strong Emphasis, Variable. |
| **Font Style Elements** | Big, Small, Bold, Italic, Strike-through, Teletype Text, Underline. |
| **Frames** | Frameset, Frames, No Frames. |
| **Check** | **Document Syntax** runs [Check Syntax](#check-syntax). **Document Links** checks links to files and anchors, and optionally web links. **Check Accessibility** reports missing alt text, form labels, page language and title, table headers, and skipped heading levels. Each report is a window; click a problem to jump to it. **Strict Check Syntax**, a check mark, makes Document Syntax also warn about end tags HTML lets you leave out; it is remembered between runs. |
| **Utilities** | **Convert Text to HTML...** and **Convert HTML to Text...** convert the selection, or the whole file if nothing is selected, in place or to the clipboard. **Convert tags to Uppercase** and **Convert tags to Lowercase** change the case of tag names. |
| **Tidy** | **Clean Document...** lowercases tags and attributes, removes trailing spaces and extra blank lines and empty elements, and can change `<b>` and `<i>` to `<strong>` and `<em>`, remove `<font>` tags, and remove comments. Text inside `pre`, `textarea`, `script` and `style` is left alone. **Reflow Document...** reformats the whole file and asks for the same options as [Tidy Document](#tidy-document). |
| **Preview** | Opens the saved page in other browsers: **All Running Browsers**, or one of the installed browsers listed. |

Each change is a single step that **Undo** can reverse.

**Shortcuts for inserting elements.** On Windows and Linux use **Ctrl+Alt** in place of **Cmd+Option**.

| Element | Shortcut | Element | Shortcut |
|---------|----------|---------|----------|
| Paragraph | **Cmd+Option+P** | Ordered list | **Cmd+Option+O** |
| Div | **Cmd+Option+D** | Unordered list | **Cmd+Option+U** |
| Horizontal Rule | | List Items | **Cmd+Option+L** |
| H1 to H6 | **Cmd+Option+1** to **6** | Anchor | **Cmd+Option+A** |
| Blockquote | **Cmd+Option+B** | Image | **Cmd+Option+I** |
| Center | **Cmd+Option+C** | Span | **Cmd+Option+S** |
| Computer Code | **Cmd+Option+Shift+C** | Emphasis | **Cmd+Option+M** |
| Strong Emphasis | **Cmd+Option+Shift+M** | Pre | **Cmd+Option+R** |
| Break | **Cmd+Option+Return** | | |

### Language Server Menu

These items work in an HTML, CSS or JavaScript tab whose [language server](#language-servers) is running. Otherwise they beep.

| Item | Shortcut | What it does |
|------|----------|--------------|
| **Complete** | **Ctrl+Space** | Shows the server's completions at the caret. In a CSS rule or an HTML `<style>` block, LayoutLynx's own [CSS completion](#css-auto-completion) is used when it has suggestions. |
| **Show Signature** | **Ctrl+Shift+Space** | Shows the parameters of the JavaScript function call at the caret. |
| **Go to Definition** | **F12** | Moves to where the name at the caret is defined, opening the file in a tab if needed. |
| **Find References** | **Shift+F12** | Lists every use of the name at the caret. Choose one to go there. |
| **Rename Symbol...** | **F2** | Renames the name at the caret everywhere the server knows. Files open in tabs are changed in the tab, so you can undo it. |
| **Code Actions...** | **Option+Return** | Lists the server's quick fixes for the caret position. |
| **Format Document** | **Option+Shift+F** | Formats the document, or the selection, with the server's formatter. |
| **Organize Imports** | **Option+Shift+O** | Sorts and cleans up JavaScript imports. |
| **Language Servers...** | | Opens the [Language Servers](#language-servers) dialog. |

On macOS, Ctrl+Space may switch the keyboard input source; turn that shortcut off in System Settings > Keyboard > Keyboard Shortcuts > Input Sources to use it here. On Windows and Linux, use Alt where macOS uses Option.

### Window Menu

| Item | Shortcut | What it does |
|------|----------|--------------|
| **Minimize** | **Cmd+M** | Minimizes the window. |
| **Zoom** | | Maximizes the window, or restores it if it is already maximized. |
| **Previous** | **Cmd+Shift+\`** | Switches to the previous LayoutLynx window. Needs two or more windows. |
| **Next** | **Cmd+\`** | Switches to the next LayoutLynx window. Needs two or more windows. |
| **Cascade All** | | Stacks all windows in a cascade, each offset 25 pixels, at three quarters of the screen size. Needs two or more windows. |
| **Tile All** | | Arranges all windows in a grid that fills the screen. Needs two or more windows. |
| A list of window titles | | Choose a window to bring it to the front. The window you are in is checked. |

The Window menu has the same items on every system.

### Help Menu

| Item | What it does |
|------|--------------|
| **Online Documentation** | Opens this guide on the web. |
| **Contact Support...** | Opens the support form. |
| **Submit a Bug Report...** | Opens the LayoutLynx issue tracker on GitHub. |
| **Submit Feature Request...** | Opens the same issue tracker. |
| **Purchase License Key...** | Opens the purchase page. |
| **License Key...** | Opens the [License Key](#license-key) dialog. |
| **Check for Updates...** | Compares your version with the latest release on GitHub. If a newer one exists, your browser opens the releases page. Otherwise a message says **You have the latest release.** If the check fails, a warning says **Unable to check for updates. Please try again later.** |
| **AI Settings...** | Opens the AI settings, see [AI Assistant](#ai-assistant). |
| **AI Assistant** | Shows or hides the AI chat panel, like the toolbar button. |

---

## Features

### Opening a Page with All Its Stylesheets

LayoutLynx reads the HTML file you open and finds its stylesheets, so you do not open them one by one. It follows:

- `<link rel="stylesheet" href="...">` tags in the HTML.
- `@import` rules inside those CSS files, to any depth. A file is opened only once, even if several files import it.
- `@import` rules inside `<style>` blocks in the HTML.

Files that are missing on disk are skipped. If you edit the HTML to add a new `<link>`, choose **Reload All Documents** to pick it up.

### Opening a Web Page

**File > Open URL...** (**Cmd+Shift+U** / **Ctrl+Shift+U**) opens a page from a web site. Type or paste its address; if the clipboard holds an `http` or `https` address, it is filled in for you. If you leave out `https://`, it is added. A small window with a **Cancel** button appears while the page downloads.

LayoutLynx downloads the page and, from the same host (the same scheme, host and port as the page):

- the stylesheets it links with `<link rel="stylesheet">`, and the files they `@import`, to any depth, plus `@import`s in `<style>` blocks;
- the scripts it loads with `<script src="...">`.

A link counts as the same host whether it is written as a relative path (`css/site.css`, `../about/`, `/contact`) or as a full address (`https://example.com/css/site.css`). Files from other hosts, such as font services and script CDNs, are not downloaded or listed; the preview still loads them.

The file tree shows the page's address as its first line, with its stylesheets and scripts beneath it. The pages it links to on the same host follow, listed by their path on the server (for example `/about/`). A link is listed as a page when its address ends in `.html`, `.htm` or `.shtml`, or when the server reports it as HTML, so links such as `/about/` and `/blog/post` are included and links to images, PDFs and other files are not. LayoutLynx asks the server about at most 200 links per page.

A linked page is downloaded only when you expand it or double-click it. Expanding it lists its own stylesheets, scripts and linked pages. If the download fails, the reason appears in place of its contents. Hover over a line to see the address the file came from.

Downloaded files open **read-only**: typing does nothing, and the path bar shows the address followed by *read-only: use Save As to keep a copy*. **Save** (**Cmd+S**) and **Save As...** both ask where to save a copy. Saving a copy makes that tab editable, and the copy is yours to change like any other file. To work on the whole site, save each file you need into one folder, keeping the site's folder structure, and open it with **File > Open Folder...**.

In the preview, the stylesheets come from the downloaded files. Images, fonts, and any other files the page uses load from the page's real address, so the preview needs a network connection to show them.

**Reload All Documents** downloads the page and its open files again. Downloads are kept in a `LayoutLynx-web` folder in your system's temporary folder.

### Reload All Documents

Click the circular-arrow toolbar button to re-read every project file from disk. Use it after an outside tool changes a file, or after you add a `<link>` or `@import`. The preview is redrawn with fresh copies of the stylesheets.

If any file has unsaved changes, a warning lists them and asks **Are you sure you want to reload? Your unsaved changes will be lost.** Choose **Yes** to reload, or **No** to cancel. After a reload, any extra tabs you had open and your active tab are restored.

### The Computed Styles Inspector

Click any element in the preview to see how it is styled.

- **Click** shows only the **non-default** properties: the ones that differ from what the browser would apply to a plain element of that kind.
- **Alt-click** (**Option-click** on macOS) shows **all** computed properties.

The result opens in a window titled **Non-Default Styles - *selector*** or **All Computed Styles - *selector***, where *selector* describes the element you clicked (for example `p.intro`). The window is a table with three columns:

| Column | Meaning |
|--------|---------|
| **Property** | The CSS property name. |
| **Value** | The value the browser computed, for example `rgb(51, 51, 51)`. |
| **Source** | Where the value came from. |

The **Source** column says which rule set the value:

| Source | Meaning |
|--------|---------|
| *filename* : *selector* | A rule in that stylesheet, for example `styles2.css : h1`. This includes `@import`ed stylesheets and matching `@media` blocks. |
| *filename* : *selector* (inherited) | The value is inherited from an ancestor element whose rule is shown. |
| **inline style** | A `style="..."` attribute on the element. |
| **inline style (inherited)** | A `style` attribute on an ancestor. |
| **inline** : *selector* | A rule in a `<style>` block in the HTML file. |
| **inherited** | Inherited from an ancestor, with no single rule identified. |
| **browser default** | The browser's built-in style. |

When a value comes from a CSS variable, the value shows the variable too, for example `rgb(183, 199, 234) ← var(--muted)`.

**Click a row** to jump to the source. LayoutLynx opens the file that holds the rule, switches to its tab, and selects the selector. Rows whose source is "browser default", "inherited", or "inline style" do not jump.

The inspector window stays open while you edit, so you can leave it beside the editor. Several windows can be open at once. LayoutLynx remembers the column widths and window size until you quit.

![Non-Default Styles window for the h1 heading](assets/computed_styles.png)

![All Computed Styles window for the h1 heading (Option-click)](assets/computed_styles_all.png)

### Color Swatches

In CSS and HTML tabs, a small colored square appears in the gutter to the left of any line that contains a color. LayoutLynx recognizes hexadecimal colors (`#rgb`, `#rrggbb`, `#rgba`, `#rrggbbaa`) and `rgb()` and `rgba()` colors. A line shows up to two swatches, left to right in the order the colors appear (for example, the first two stops of a gradient).

Click a swatch to open a color chooser titled **Edit Color**. When you confirm a color, the text in the editor changes in place:

- A `#` color is written as `#rrggbb`.
- An `rgb()` color is written as `rgb(r, g, b)`.
- An `rgba()` color keeps its original opacity and is written as `rgba(r, g, b, a)`.

Named colors such as `gold` and `hsl()` colors do not get swatches.

![Color swatches in the gutter and the Edit Color chooser](assets/color_swatch.png)

### CSS Auto-Completion

In a CSS file, while the caret is inside a rule's braces, LayoutLynx offers a pop-up list of completions about 0.3 seconds after you stop typing:

- Before the colon, it suggests **property names** (for example `display`, `flex-direction`, `justify-content`).
- After the colon, it suggests **common values** for the current property (for example `flex`, `grid`, `none` for `display`).

Use the arrow keys to move through the list, **Enter** to accept, and **Esc** to dismiss it. A single remaining choice is not inserted automatically. Completion is off outside a rule's braces, and it is not available in HTML tabs.

![CSS completion pop-up offering justify-content](assets/css_completion.png)

### Specificity Tooltips

In a CSS file, hover the mouse over a selector line to see its specificity. The tooltip shows three numbers, **(a, b, c)**:

| Number | Counts |
|--------|--------|
| **a** | ID selectors (`#id`) |
| **b** | Class selectors (`.class`), attribute selectors (`[attr]`), and pseudo-classes (`:hover`, `:nth-child()`, and so on) |
| **c** | Element selectors (`div`) and pseudo-elements (`::before`) |

For a list of selectors separated by commas, the tooltip shows the highest one. `:where()` counts as zero, and `:is()`, `:not()`, and `:has()` take the highest specificity among their arguments. A higher **a** beats any **b** or **c**, a higher **b** beats any **c**, and ties go to the rule that comes later.

![Specificity tooltip for the thead th selector](assets/specificity_tooltip.png)

### Check Syntax

Choose **HTML > Check > Document Syntax** to check the current HTML tab.

If no problems are found, a message says **No syntax problems found in *filename*.** Otherwise a window titled **Check Syntax — *filename* (*n* errors, *n* warnings)** lists the problems as `Line N, Col N   Error: ...` or `Warning: ...`, errors in red. Click a problem to select that line in the editor. The window stays open while you fix things.

**CSS checks** cover: unclosed or unmatched braces, brackets, and parentheses; unclosed comments and strings; a missing selector before `{`; at-rules that do not end properly; a missing `:` in a declaration; invalid property names; a missing value; a missing `;` between declarations. Property names, values, and selectors are then also **validated against the preview's browser engine**, which reports warnings for **Unknown property**, **Invalid value**, and **Invalid selector**. If that validation cannot run, the window says **Property and selector validation was unavailable.**

**HTML checks** cover: unclosed comments, tags, and quoted attribute values; end tags with no matching start tag; end tags on void elements such as `<br>`; improper nesting, where an outer end tag closes an element that is still open inside it, as in `<b><i>text</b></i>` (reported at both `<i>` and the late `</i>`); duplicate attributes; attributes with no value after `=`; stray `<` characters (a warning); self-closing syntax on non-void elements (a warning); and duplicate `id` values (a warning).

**Strict mode.** HTML lets you leave out some end tags, such as `</p>`, `</li>`, `</td>`, `</tr>`, `</head>` and `</body>`. Check **HTML > Check > Strict Check Syntax** to get a warning for each one that is missing, for example `Missing </p>: <p> is closed implicitly by <p> on line 12`. The setting is remembered, and it applies only to HTML.

![Check Syntax window listing an unclosed brace and an unknown property](assets/check_syntax.png)

### Audit

The **Audit** menu checks your files for accessibility and stylesheet problems. **Audit Current File...** checks the active tab. **Audit Whole Folder...** checks every HTML and CSS file in the website folder (or the folder of the open page).

The results window lists each finding with its severity (Error, Warning or Info), file, line, rule and message. Click a row to open the file at that line. Click a column title to sort. Choose **Export...** to save the list; the extension decides the format: `.html`, `.csv` or `.txt`.

The audit covers:

- **Accessibility:** images without `alt`, form fields without labels, `label for` and `aria-labelledby`/`aria-describedby` pointing at missing ids, buttons and links with no name, skipped heading levels, empty headings, missing or empty `lang`, missing `<title>`, duplicate ids, positive `tabindex`, `aria-hidden` on focusable elements, and tables without header cells.
- **Contrast:** the WCAG ratio of `color` against the background in the same rule or `style` attribute, with `var()` values resolved. Normal text needs 4.5:1 and large text 3:1. Colors set in different rules are not compared.
- **Focus:** `outline: none` (or `0`) with no `:focus` style that shows focus another way.
- **CSS:** syntax errors, unknown or misspelled properties, invalid hex colors, numbers with no unit, duplicate declarations and selectors, and class or id selectors that no HTML file uses. The unused-selector result is informational, because scripts can add classes.

These checks cover common problems and do not replace testing with a screen reader.

### Editing HTML Tags

The [HTML menu](#html-menu) builds markup for you. Put the caret in a tag and choose **HTML > Edit Tag...** to change its attributes in a form. Select some text and choose an element from a submenu to wrap the text in it. **Close Current Tag** and **Balance Tags** help you find where an element ends. **HTML > Check** adds a link checker and an accessibility check to [Check Syntax](#check-syntax), and **HTML > Tidy** cleans or reflows the whole document.

### Toggle !important

**CSS > Toggle !important** (**Cmd+Shift+1**) adds `!important` to every selected declaration that lacks it, and removes it from every selected one that has it. With nothing selected it acts on the declaration at the caret. It works in CSS files and, in HTML files, inside `<style>` blocks and `style="..."` attributes. A single **Undo** reverses the whole change. If no declaration is found, the computer beeps.

This is handy for testing: select a few declarations, press the shortcut to force them to win, and press it again to put things back.

### Tidy Document

**HTML > Tidy > Reflow Document...** reformats the whole current file using the js-beautify engine. A CSS file gets the CSS options and any other tab gets the HTML options. A dialog appears first; click **Tidy** to proceed or **Cancel**.

| Option | Applies to | Meaning |
|--------|------------|---------|
| **Indent size** | CSS and HTML | Spaces per indent level, 1 to 8. Default 4. |
| **Use tabs** | CSS and HTML | Indent with tab characters instead of spaces. |
| **Each selector on new line** | CSS | Put each selector of a comma-separated list on its own line. On by default. |
| **Blank line between rules** | CSS | Insert a blank line between rules. On by default. |
| **Wrap line length (0=no wrap)** | HTML | Wrap lines longer than this many characters, 0 to 300. Default 0, no wrapping. |
| **Preserve existing newlines** | HTML | Keep your blank lines. On by default. |
| **Max consecutive blank lines** | HTML | The most blank lines to keep in a row, 0 to 10. Default 2. |
| **Indent \<head\> and \<body\> contents** | HTML | Indent what is inside head and body. On by default. |
| **Indent \<head\> and \<body\> tags** | HTML | Indent the head and body tags themselves. Off by default. |

Your choices are remembered for next time. Tidy replaces the file's text and is a single change that **Undo** can reverse.

![Tidy Options dialog for a CSS file](assets/tidy_options.png)

### Find

**Search > Find...** (**Cmd+F**) opens a small window that stays open while you work. It searches the current tab.

| Control | What it does |
|---------|--------------|
| **Find:** | The text to look for. |
| **Find in selection** | Limit the search to the text that is selected when you tick the box. If nothing is selected, a message asks you to select text first. |
| **Search Backwards** | Search toward the start of the file. |
| **Match Case** | Case-sensitive search. |
| **Wrap Around** | Continue from the other end of the file (on by default). |
| **Regular Expression** | Treat the search text as a regular expression. A bad expression shows a **Regex Error** message. |
| **Interpret Escapes** | Read `\t`, `\n`, `\r`, `\\`, and `\uXXXX` in the find and replace text as the characters they stand for. |
| **Find Next** | Select the next match. If there is none, a message says **Text not found.** |
| **Find All** | Open a results window listing every matching line with the matches highlighted. Click a match to select it in the editor and bring the main window forward. |
| **Count** | Report how many matches there are. |

![Find All Results window beside the Find window](assets/find_dialog.png)

### Replace

**Search > Replace...** (**Cmd+R**) adds a **Replace:** field and the same options as Find.

| Button | What it does |
|--------|--------------|
| **Find** | Select the next match. |
| **Replace** | Replace the selected match. |
| **Replace and Find** | Replace the selected match, then select the next one. |
| **Replace All** | Replace every match (within the selection if **Find in selection** is on). |

### Word Wrap, Invisible Characters, and Dark Mode

- **Word Wrap** wraps lines at word boundaries instead of scrolling sideways. It applies to every tab and is not remembered between sessions.
- **Invisible Characters** shows spaces, tabs, and line-end markers so you can spot stray whitespace and mixed tabs and spaces. It applies to every tab and is not remembered between sessions.
- **Dark Mode** changes the whole interface, the editor colors, and the preview's scrollbars and page background to a dark scheme. The setting is remembered. You can also choose the theme in [Settings](#settings).

![Dark mode with invisible characters showing](assets/dark_mode.png)

### Language Servers

A language server is a separate program that understands one language. With one installed, an HTML, CSS or JavaScript tab underlines errors and warnings as you type (hover over the underline to read it), shows help when you hover over a name, and offers the commands in the [Language Server menu](#language-server-menu). Other files, such as JSON or Markdown, never use one.

To install servers, choose **Language Server > Language Servers...** (or **Manage Language Servers...** in [Settings](#settings)). The dialog lists the available servers. Select one and click **Install**; this needs Node.js (`npm`) on your computer. LayoutLynx uses:

- **HTML** and **CSS/SCSS/Less**: from the `vscode-langservers-extracted` package.
- **JavaScript**: `typescript-language-server`.

The same dialog turns a server on or off and sets its arguments and environment. Servers are shared with other Glowing Cat applications. A server starts when you open a file it handles and stops when you quit LayoutLynx. If a file's server is not installed, the status bar says so, for example **No CSS language server installed: Language Server > Language Servers...**

LayoutLynx's own features keep working beside the server: CSS completion, color swatches, specificity tooltips, Check Syntax and Tidy Document.

### Settings

Open **Settings...** (**LayoutLynx > Settings...** on Windows and Linux, or **LayoutLynx > Settings...** or Preferences in the application menu on macOS). On macOS the dialog window is titled **Preferences**. The dialog has **OK** and **Cancel** buttons. Changes apply to all open windows.

| Section | Setting | Meaning |
|---------|---------|---------|
| **Editor Source** | **Font**, **Size** | Font family and size for the code editor. Default Monospaced, 14. |
| **Preview Text** | **Font**, **Size** | Font family and size for normal text in the preview. Default SansSerif, 14. |
| **Preview Code** | **Font**, **Size** | Font family and size for code in the preview. Default Monospaced, 13. |
| **Editor** | **Highlight Color** | Color of selected text in the editor. Click the swatch to change it. |
| **Editor** | **Use Tabs** | Press the Tab key to insert real tab characters instead of spaces. |
| **Editor** | **Spaces for tab** | Width of a tab, 1 to 8. Default 4. Also used by the two Convert commands. |
| **Language Servers** | **Enable language servers** | Use a [language server](#language-servers) for HTML, CSS and JavaScript tabs when one is installed. On by default. |
| **Language Servers** | **Format on save** | Format the document with the language server each time it is saved. Off by default. |
| **Language Servers** | **Organize imports on save** | Organize JavaScript imports each time the file is saved. Off by default. |
| **Language Servers** | **Manage Language Servers...** | Opens the [Language Servers](#language-servers) dialog. |
| **Appearance** | **Theme** | **Light** or **Dark**. |
| **Appearance** | **Button Highlight** | Color of toggled-on toolbar buttons. |

![Preferences dialog with default values](assets/settings_dialog.png)

AI settings (vendor, model, API key, chat appearance) are separate; see [AI Assistant](#ai-assistant).

### Working with Several Windows

Each window holds one page. **File > New** opens another window, and opening a second HTML file from a window that already has a page opens it in a new window. Use the **Window** menu to move between windows, **Cascade All** or **Tile All** to arrange them, and **Quit** to close them all. Closing the last window quits LayoutLynx.

---


## AI Assistant

LayoutLynx includes an AI chat panel. You connect it to a large language model (LLM) service of your choice, and it can read your current document, suggest changes you can review, search the web, and work with files in a folder you choose. LayoutLynx does not include an AI service of its own: you supply an account and an API key with a vendor (or run a local model with Ollama).

### Opening the Chat Panel

Show or hide the chat panel with the **AI** toggle (the **AI** toolbar button, or **Help > AI Assistant**). The panel sits at the right edge of the window and has three parts:

- The **conversation** at the top.
- The **input box** at the bottom, with **Send** and **Clear** buttons.
- A **status area** under the input box that shows how much text is being sent and the folder the AI may use.

![AI Assistant panel with the input box, Send and Clear buttons, and status area](assets/aichat_panel.png)

### Setting Up a Vendor and API Key

Open **AI Settings...** (**Help > AI Settings...**). The **AI Settings** dialog has an **LLM Connection** section:

| Field | What to enter |
|-------|---------------|
| **Vendor** | The company or service that provides the model. |
| **Model** | The model to use. After you pick a vendor and enter an API key, the list is filled in from the vendor automatically. You can also type a model name. |
| **API Key** | The secret key from your vendor account. It is shown as dots. |
| **Endpoint** | Shown only for the **Generic OpenAI API** vendor. The base URL of an OpenAI-compatible server, for example `http://myserver:8000/v1`. |
| **Kiro CLI path** | Shown only for the **Kiro CLI** vendor. Leave it empty to find `kiro-cli` automatically. See [Using Kiro CLI](#using-kiro-cli). |
| **Tools Kiro may use without asking** | Shown only for the **Kiro CLI** vendor. A comma-separated list of Kiro's tool names, `read_file,grep_search` by default. |
| **Get API key...** | A link that opens the vendor's page for creating a key. Not shown for Generic and Generic OpenAI API. |
| **Configure...** | Shown only for the **Generic** vendor. Opens the YAML editor described under [Generic (YAML) Vendor](#generic-yaml-vendor). |

Steps:

1. Choose a **Vendor**. Changing the vendor clears the API Key field and the model list.
2. Click **Get API key...** if you need a key, sign in at the vendor's site, create a key, and copy it.
3. Paste the key into **API Key**. Half a second after you stop typing, LayoutLynx asks the vendor for its list of models and fills in **Model**.
4. Choose a **Model** and click **OK**.

![AI Settings dialog](assets/aichat_settings.png)

The model list is only fetched when an API key is present. The exceptions are **Ollama**, **Generic OpenAI API** and **Kiro CLI**, which are fetched without a key. If the list stays empty, check the key, the endpoint, and your network connection; you can still type a model name into the **Model** field by hand.

Clicking **OK** saves your settings and the next message you send uses the new vendor, model, and key. **Cancel** discards the changes.

### Supported Vendors

| Vendor | How it connects | Notes |
|--------|-----------------|-------|
| Alibaba | OpenAI-compatible | |
| Amazon Bedrock | OpenAI-compatible | |
| Anthropic | Native Anthropic API | |
| Cerebras | OpenAI-compatible | |
| DeepSeek | OpenAI-compatible | |
| Generic | YAML-configured | For custom or corporate APIs. See below. |
| Generic OpenAI API | OpenAI-compatible, custom endpoint | Enter the **Endpoint**. |
| Google | OpenAI-compatible | |
| Groq | OpenAI-compatible | |
| IBM watsonx | OpenAI-compatible | |
| Kiro CLI | Runs the `kiro-cli` program on your computer | Uses your `kiro-cli` login, or an API key. Kiro uses its own tools. See below. |
| Meta | OpenAI-compatible | |
| Microsoft Azure | OpenAI-compatible | The built-in address contains the placeholder `YOUR_RESOURCE_NAME`. Use **Generic** or **Generic OpenAI API** with your own resource address. |
| Mistral | OpenAI-compatible | |
| Moonshot AI | OpenAI-compatible | |
| Ollama (local) | OpenAI-compatible | Talks to `http://localhost:11434/v1`. Runs models on your own computer; no API key is needed. |
| OpenAI | OpenAI-compatible | |
| Perplexity | OpenAI-compatible | |
| xAI | OpenAI-compatible | |

The default vendor and model for a new installation are **OpenAI** and `gpt-4o`.

### Using a Local Model with Ollama

1. Install and start [Ollama](https://ollama.com) and download a model (for example `ollama pull qwen3`).
2. In **AI Settings...**, choose **Ollama (local)**. Leave **API Key** empty.
3. Choose one of your installed models in **Model**.

If an app indexes its own documentation, also run `ollama pull nomic-embed-text` for better results. Models that do not support tool calls (for example some small models) answer without web search, files, or commands.

### Using Kiro CLI

The **Kiro CLI** vendor runs the [Kiro CLI](https://kiro.dev/docs/cli/) installed on your computer, with no window of its own, once for each message you send.

1. Install Kiro CLI and sign in once in a terminal with `kiro-cli login`.
2. In **AI Settings...**, choose **Kiro CLI**. Leave **API Key** empty to use that login. The **Model** list is filled in from `kiro-cli` (for example `auto` and the Claude models); leave it empty to use Kiro's default.
3. Click **OK**.

Instead of signing in, you can paste a Kiro API key (see [Kiro headless mode](https://kiro.dev/docs/cli/headless/)). It is passed to `kiro-cli` as the `KIRO_API_KEY` environment variable, never on its command line. If `kiro-cli` is already signed in, it uses that login and ignores the key; AI Settings warns you when that happens. Run `kiro-cli logout` to use the key.

LayoutLynx looks for `kiro-cli` in `~/.local/bin`, `/opt/homebrew/bin`, `/usr/local/bin` and the folders on your `PATH`, or in the `KIRO_CHAT_CLI_BIN` environment variable. If it is somewhere else, enter its full path in **Kiro CLI path**.

**Tools.** Kiro is an agent with its own tools, so the [agent tools](#agent-tools) described below, and their **Allow** and **Deny** buttons, are not used. Kiro runs in the chat's working folder (the open document's folder, or the one chosen with **Set Directory...**), or in an empty folder when there is none. Because nobody is there to approve a request, Kiro can only use the tools listed in **Tools Kiro may use without asking**; it is refused anything else. The default, `read_file,grep_search`, lets it read and search files but not change them or run commands. Add `fs_write` to let it edit files, or enter `*` to allow every tool, including running commands. Leave the field empty to allow no tools.

**Conversation.** The first message of a chat sends the instructions and your message. Each later message is sent on its own and continues the same Kiro session, so Kiro remembers the conversation. After **Clear**, a cancelled request or an error, the next message starts a new session with the whole conversation so far. A request stops after 30 minutes. Kiro CLI sends text only.

### Generic (YAML) Vendor

Choose **Generic** and click **Configure...** to open the **Generic Vendor Configuration** window, a text editor holding a YAML description of your service's HTTP API. Use it for custom, corporate, or non-OpenAI APIs.

- **URI, Method, Headers, Body** describe the request. Variables you can use are `${AUTH_TOKEN}` (your API key, or the token fetched by the optional `Auth` section), `${MODEL}`, `${PROMPT}` (the current message), `${MESSAGES}` (the whole conversation as a JSON list), `${MESSAGES_NO_SYSTEM}`, `${SYSTEM_PROMPT}`, and `${GUID}` (a conversation ID that is renewed when you click **Clear**).
- **ConversationMode** is `single-shot` (the server keeps the history; only the current prompt is sent with the GUID) or `multi-turn` (the whole history is sent each time).
- **Response: ContentPath** says where the answer is in the reply, for example `choices[0].message.content`.
- **Models** describes how to list models. **Embedding** optionally names an embedding endpoint.
- **Auth** optionally exchanges your API key for a temporary access token (OAuth or IBM IAM style) and caches it until it expires.
- **TrustStore** optionally names a certificate store for corporate proxies or self-signed certificates.

Click **OK** to save, **Cancel** to discard, or **Reset to Defaults** to restore the template. The configuration is stored in `~/.config/glowingcat/generic.yml`. The first time the chat panel runs, it also copies example configurations for Amazon Bedrock, Anthropic, IBM watsonx, Microsoft Azure, and OpenAI into a folder named **AI Config Examples** on your Desktop (if you have a Desktop folder and the folder does not already exist).

With the Generic vendor the AI answers in plain chat only; the agent tools listed below are not used.

### Web Search (Optional)

The AI can search the web only after you set up a search provider. In **AI Settings...** under **Web Search**:

1. Choose a **Provider**: **Brave Search** or **Tavily**.
2. Click **Get API key...** to open the provider's key page, then paste the key into **API Key**.

Until a key is entered, web search is off for the AI. Each provider keeps its own key.

### Appearance

The **Appearance** section of the dialog controls **Font** and **Size** for the conversation, **Code Font** and **Code Size** for code blocks, and the colors of the **User Bubble** and **AI Bubble** with their **Text** colors. Click a color swatch to open a color chooser. In some apps the colors are shared with the app's own settings; see [LayoutLynx-specific notes](#layoutlynx-specific-notes).

### Talking to the AI

Type in the input box and press **Enter** to send. Press **Shift+Enter** to start a new line. **Clear** erases the conversation (and starts a new conversation ID for Generic vendors). While the AI is working, a **Thinking...** indicator with a cancel button (✕) appears; click it to stop the request.

Each message you send also carries, for that one request only:

- The current date and time.
- The current document's path and text (see [limits](#limits)).
- Extra context the app provides (for example, console output in some apps).
- Relevant passages of the app's built-in documentation, if the app supplies any.

The conversation history keeps only your own words and the AI's answers, not this extra context.

Responses are formatted for reading:

- Markdown, including headings, lists, tables, task lists, strikethrough, and links.
- Syntax-highlighted code blocks. Blocks longer than 15 lines start collapsed, with a **Show** / **Hide** control.
- Math written between `$...$`, `$$...$$`, `\(...\)` or `\[...\]`, rendered with MathJax.
- Mermaid diagrams written in a code block labeled `mermaid`.
- Emoji shortcodes such as `:tada:`, subscript `~x~`, superscript `^x^`, and GitHub-style callouts such as `> [!NOTE]`.
- A **copy** button on each answer that copies the raw Markdown. Code blocks have their own copy button.
- Images and diagrams can be opened in a lightbox viewer.
- Light and dark themes follow the app's theme.

Select text in the conversation and use the app's Copy command (**Cmd+C** / **Ctrl+C**) to copy it. If the chat view cannot start its embedded browser component, a basic text view is used instead and code blocks have no highlighting, copy buttons, or Show/Hide.

The language of the AI's replies follows the app's display language (AI Chat includes English, German, French, Italian, Japanese, Spanish, and Chinese).

### Changing Your Document

The AI can propose edits to the open document in two ways.

- **Reviewable changes.** For most edits the AI returns a unified diff. The chat shows each changed region as a preview (added lines are marked, with counts such as *Change 1 (+3/-1)*) and **Accept** and **Reject** buttons. **Accept** applies the changes to the document; **Reject** discards them. If a diff cannot be applied cleanly, you see a **Diff Error** message; ask the AI to regenerate the changes.
- **Full replacement.** When the AI answers with a complete new version of the text, it is applied to the document immediately, with no Accept/Reject step, and the chat shows the AI's explanation (or "Updated the source code."). Use the app's **Undo** to go back.

![Proposed change with Accept and Reject - suggested file: assets/aichat_accept_reject.png](assets/aichat_accept_reject.png)

### Agent Tools

When the vendor and model support tool calls (OpenAI-compatible vendors and Anthropic), the AI can use these tools. **Kiro CLI** uses its own tools instead; see [Using Kiro CLI](#using-kiro-cli). Each call appears in the chat as a card showing what was requested and the result.

| Tool | What it does | Asks first? |
|------|--------------|-------------|
| Web search | Searches the web with Brave Search or Tavily (needs a key). Returns titles, links, and snippets. | No |
| Web fetch | Downloads an `http` or `https` page and returns its text (first 30,000 characters). | No |
| List directory | Lists files and folders in the working folder (up to 500 entries). | No |
| Read file | Reads a text file in the working folder (first 60,000 characters). | No |
| Write file | Creates or overwrites a text file in the working folder. | **Yes** |
| Run command | Runs a shell command in the working folder, with a 120-second time limit. Output is cut at 20,000 characters. | **Yes** |

When approval is needed, the card offers three buttons:

- **Allow** - allow this one call.
- **Always** - allow this tool for the rest of the current session.
- **Deny** - refuse the call. The AI is told it was denied.

![Tool approval card - suggested file: assets/aichat_tool_card.png](assets/aichat_tool_card.png)

**Working folder.** File tools and commands work only inside one folder, shown in the status area as **Folder: ...**. It starts as the folder of the open document. If nothing is saved yet it shows *Folder: none (save the document or click Set Directory)*. Click **Set Directory...** to choose another folder; that choice lasts for the session. Paths that lead outside the folder, including through `..` or symbolic links, are refused. These locations are always refused: `~/.config/glowingcat`, `~/.ssh`, `~/.aws`, `~/.gnupg`, and `~/Library/Keychains`. If no folder is available, the file tools and commands are unavailable, but web fetch still works.

A single request stops after 25 rounds of tool calls ("Stopped after 25 tool steps without a final answer."). If the model rejects tool calls, the chat shows "This model doesn't support tools, so it is answering without web search, files or commands." and later requests skip tools.

### Document Context and the Local Index

An app can optionally give the AI a library of its own documentation. LayoutLynx does not currently do this, so you can skip this section. In an app that does, the first time you send a message the app indexes that documentation (an **Indexing** window appears briefly), then sends the most relevant passages with each request.

- If the vendor offers an embedding model, the index is built with embeddings (semantic search). Default embedding models are listed per vendor (for example `text-embedding-3-small` for OpenAI-style vendors, `nomic-embed-text` on Ollama). If the server does not have the configured model, LayoutLynx looks for another embedding model on the same server and uses it.
- Otherwise, or if embedding fails, it falls back to keyword (BM25) search. You then see a one-time message such as *Embedding Indexing Failed* or, for Ollama, instructions to run `ollama pull nomic-embed-text`. The AI still works; its documentation context is just less precise.
- The index is cached on your computer and rebuilt when the application is updated.

Your own document is not indexed; it is sent in full (up to the limit below) with each request.

### Limits

- The status line shows `Document: N bytes` and `System: N bytes  RAG: N bytes`, so you can see how much is being sent. When a document is over 20,000 characters it shows `(truncated to 20,000 for LLM)`. Whether the text is actually shortened depends on the app (see [LayoutLynx-specific notes](#layoutlynx-specific-notes)).
- The Anthropic client asks for up to 128,000 output tokens.
- Tool limits are listed in the table above.
- You are responsible for any usage charges from your vendor. A long conversation is resent each turn, so costs grow as the conversation does; use **Clear** to start fresh.

### Privacy and What Is Sent

- Your messages, the current document text, any extra context from the app, and your conversation are sent to the vendor you selected (or to your own server for Ollama and custom endpoints). Check your vendor's privacy and retention terms before sending confidential material.
- Embedding indexing (not used by LayoutLynx at present) sends an app's built-in documentation, never your document, to the configured endpoint and to no other server.
- The **Web fetch** tool contacts whatever site the AI asks for, and **Web search** sends the search text to Brave Search or Tavily.
- API keys are stored in `~/.config/glowingcat/ai-settings.json`. The folder and the files in it are readable only by your user account (on systems that support file permissions), and the AI's file tools can never read that folder. The keys are stored as plain text, so do not copy or share the file.
- For troubleshooting, the app writes the most recent system prompt, request, and response as plain-text files named `glowingcat-ai-system-prompt.md`, `glowingcat-ai-prompt.md`, and `glowingcat-ai-response.md` in `~/.config/glowingcat`. They stay on your computer, can contain your document text, and are overwritten by the next request.
- With **Kiro CLI**, the same information goes to Kiro's service through the `kiro-cli` program, and Kiro can read the files in the chat's working folder with the tools you allow.
- If you use a corporate or self-hosted model, the Generic vendor lets you send data only to your own server.

### Troubleshooting AI Chat

| Symptom | What to try |
|---------|-------------|
| Model list is empty | Check the API key and, for Generic OpenAI API, the Endpoint. Check that you are online. You can type a model name by hand. |
| *Error (...)* shown in the chat | The vendor rejected the request. The message includes the error type and text, for example an invalid key, an unknown model, or an exhausted quota. |
| *Embedding Indexing Failed* | Check your API key and network. The AI continues with keyword search. |
| *Ollama Embedding Model Not Available* | Run `ollama pull nomic-embed-text`. |
| *Failed to apply diff* | Ask the AI to regenerate the change. |
| Code blocks have no colors or buttons | The embedded browser component could not start, so the basic renderer is in use. The console shows the reason. |
| The AI cannot search the web | Choose a provider and enter its API key under **Web Search** in AI Settings. |
| *kiro-cli was not found* | Install Kiro CLI, or enter its full path in **Kiro CLI path** in AI Settings. |
| *kiro-cli failed (exit ...)* | The message includes Kiro's own error. Run `kiro-cli whoami` in a terminal to check that you are signed in, or check the API key. |
| The AI cannot read or write files | Save the document or click **Set Directory...** to choose a working folder, and check that the model supports tool calls. |

### LayoutLynx-specific notes

- **AI Settings...** is in the **Help** menu, which also has **AI Assistant** (show or hide the panel). The **AI** toolbar button does the same.
- The AI works on the document in the **active editor tab** (HTML or CSS). Its working folder follows that tab's file. A new `Untitled.css` tab has no folder until you save it or click **Set Directory...**.
- A full-replacement answer replaces the text of the active tab and moves the caret to the top. Use **Edit > Undo** (**Cmd+Z** / **Ctrl+Z**) to go back.
- Chat colors (User Bubble, AI Bubble and their text colors) are saved in LayoutLynx's own settings file, `layoutlynx-settings.json`. All other AI settings are in `ai-settings.json`, which other Glowing Cat apps share.
- LayoutLynx does not shorten large documents before sending them, although the status line may still show the "truncated" label.
- Until a license is entered, the registration splash screen can appear after every 10th message you send; see [License Key](#license-key).
- Whether the panel is visible is remembered between sessions, and the panel starts at about 380 pixels wide.


---

## File Locations

LayoutLynx keeps its settings in a folder named `glowingcat` inside the `.config` folder of your home folder. The folder is shared with other Glowing Cat applications. It is readable only by your user account, and each file in it is too, because AI settings can contain API keys.

| File | Location | Purpose |
|------|----------|---------|
| `layoutlynx-settings.json` | `~/.config/glowingcat/` | Editor fonts and sizes, theme, colors, tab settings, Tidy options, window size and divider positions, whether the preview and AI panels are shown, AI chat colors, and your license email and key. |
| `ai-settings.json` | `~/.config/glowingcat/` | AI vendor, model, API key, web search provider and keys, and AI chat fonts. Shared with other Glowing Cat apps. |
| `generic.yml` | `~/.config/glowingcat/` | The **Generic** AI vendor configuration. |
| `glowingcat-ai-system-prompt.md`, `glowingcat-ai-prompt.md`, `glowingcat-ai-response.md` | `~/.config/glowingcat/` | The most recent AI system prompt, request, and response, kept for troubleshooting. Overwritten by the next request. |
| `lsp_servers` | `~/.config/glowingcat/` (`%APPDATA%\glowingcat\` on Windows) | Installed [language servers](#language-servers) and their settings. Shared with other Glowing Cat apps. |
| AI Config Examples | Desktop | Example Generic vendor configurations, copied the first time the AI chat runs, if you have a Desktop folder. |
| `LayoutLynx-web` | The system temporary folder | Pages downloaded with [**Open URL...**](#opening-a-web-page) and their stylesheets and scripts, in folders named after the scheme, host and path. Safe to delete when LayoutLynx is not running. |
| Your HTML and CSS files | Wherever you saved them | LayoutLynx never moves or copies your files. |

On Windows, `~` is your user folder (`C:\Users\<you>`), so the settings are in `C:\Users\<you>\.config\glowingcat`.

Older versions of LayoutLynx kept these files directly in the home folder (`.layoutlynx-settings.json`, `.glowingcat-ai-settings.json`, and `.glowingcat-generic.yml`). They are moved into `.config/glowingcat` the first time they are used. Older versions cannot see them after the move.

To reset LayoutLynx to its defaults, quit it and delete `layoutlynx-settings.json`. This also removes your license entry; enter it again afterwards.

---

## Platform Support

| Platform | Status |
|----------|--------|
| macOS | Full support |
| Windows | Full support |
| Linux | Full support |

LayoutLynx is written in Java 21. It uses Swing for the editor and dialogs, JavaFX WebView for the preview, and RSyntaxTextArea for the code editor. A Java runtime is included with the installed application.

### Platform-Specific Notes

**macOS:**
- The menu bar is the system menu bar. **About LayoutLynx**, **Settings**, and **Quit** are in the **LayoutLynx** application menu.
- Menu shortcuts use the **Cmd** key.
- Opening a document from Finder sends it to LayoutLynx as an open-file request.
- Dropping files or folders on the Dock icon works once LayoutLynx is installed from the disk image. LayoutLynx is also listed in **Open With** for folders.

**Windows and Linux:**
- An extra **LayoutLynx** menu at the left of the menu bar holds **About LayoutLynx**, **Settings...**, and **Quit LayoutLynx**.
- Menu shortcuts use the **Ctrl** key.
- On Windows, **Alt-click** in the preview shows all computed styles. On macOS, use **Option-click**.

---

## Troubleshooting

| Problem | What to do |
|---------|-----------|
| The preview does not show my CSS change | The preview reads stylesheets from disk. Save the CSS file (**Cmd+S** / **Ctrl+S**). Changes to the HTML tab show immediately without saving. |
| The preview is blank or missing | Click the eye button in the toolbar to show it, and make sure an HTML file is open. A window with only **Untitled.css** has nothing to preview. |
| A stylesheet I just linked is not in the file tree | Save the HTML file, or click **Reload All Documents** (the circular arrow), to rebuild the tree. |
| I want to see how the page looks on a phone | Use the **Responsive** bar above the preview and choose **320**. |
| Clicking an element opens no window | Click directly on an element with content. Clicks on empty space or plain text nodes may return nothing. |
| Clicking a row in the style inspector does not jump to the code | Rows with the Source **browser default**, **inherited**, or **inline style** have no rule to jump to. Rules from a stylesheet that is not in the project folder next to the HTML file cannot be found either. |
| No completion list appears | Completion works only in CSS tabs, inside a rule's braces. Wait about a third of a second after typing. |
| **Check Syntax** says property and selector validation was unavailable | The preview engine was not ready. Make sure the preview is shown, then try again. The structural checks still ran. |
| **Page Setup...** does nothing | Page Setup is not available in this version. Use **Print...**, which opens the system print dialog. |
| The wrong stylesheet comes first in the file tree | The tree lists stylesheets in reverse order of the `<link>` tags, so the one linked last, which wins ties, is at the top. |
| Save As seems to save a copy under the old name | Save As renames the current tab to the new file. The old file stays as it was on disk. |
| The AI does not answer or shows an error | See [Troubleshooting AI Chat](#troubleshooting-ai-chat). |
| The registration splash screen keeps appearing | Enter your license key; see [License Key](#license-key). |
| A file looks wrong after I opened it | LayoutLynx reads and writes UTF-8. A file in another encoding may show odd characters; convert it to UTF-8 in another tool first. |
| Everything is too small or too large | Change the **Editor Source** and **Preview Text** sizes in **Settings**. |

### Feature Requests and Bug Reporting

You may report issues and request new features using our [GitHub issue tracker](https://github.com/richlesh/LayoutLynx/issues). The **Help** menu also has **Contact Support...**, **Submit a Bug Report...**, and **Submit Feature Request...** items.


---

## License Key

LayoutLynx is free and open source software (GNU General Public License v3.0). A license key is optional. It supports the continued development of the software, and entering one removes the registration reminders: the splash screen shown when the app starts and the reminder that appears periodically (every 10th time you use certain features, such as sending an AI chat message) while the app is unlicensed.

### How to Obtain a License Key

1. Open the purchase page in your web browser. You can reach it from the **License Key** dialog (click the link **Donate at Glowing Cat Software to get a license key.**) or, in apps that have it, from **Help > Purchase License Key...**.
2. Complete the purchase using **the email address you want the key tied to**. The key is generated from that address, so use one you can still find later.
3. Keep the license key you receive and the email address you used. Together they are your license.

The key is **16 characters** (letters and digits), usually written in four groups of four: `XXXX-XXXX-XXXX-XXXX`.

### Entering Your License Key

1. Open the **License Key** dialog from the menu (see [Where to Find the License Key Dialog](#where-to-find-the-license-key-dialog)).
2. Type or paste the **email address** you used for the purchase into the first field. (In a few apps this field is labeled **User Name**; enter the same email address there.)
3. Type or paste the **16-character license key** into the second field. You can paste it with or without dashes, in upper or lower case. The dialog adds the dashes and capital letters for you.
4. When the email and key match, the **Save** button becomes active. Click **Save**.
5. A confirmation appears in some apps ("License saved. Thank you!"), and the dialog closes. The registration reminder is gone from now on, and **About** shows that the app is licensed.

![License Key dialog](assets/LicenseKeyDialog.png)

Use **Cancel** (or the **Esc** key in apps that support it) to close the dialog without saving. In several apps, **Enter** in either field also saves once the key is valid.

The email address is not case-sensitive and extra spaces before or after it are ignored. Your license key is checked on your own computer, so no internet connection is needed to enter it.

### Where Your License Is Stored

Your email address and license key are saved in the app's settings file, in a folder named `glowingcat` inside the `.config` folder of your home folder:

| System | Location |
|--------|----------|
| macOS and Linux | `~/.config/glowingcat/layoutlynx-settings.json` |
| Windows | `.config\glowingcat\layoutlynx-settings.json` in your user folder (`C:\Users\<you>`) |

LayoutLynx uses `layoutlynx-settings.json`. The key is remembered between sessions. To move a license to another computer, enter the same email and key there. To remove a license from this computer, delete the license entries from the settings file while the app is closed (or delete the settings file, which also resets your other settings).

### Where to Find the License Key Dialog

The menu location depends on the app:

| App | Menu path |
|-----|-----------|
| LayoutLynx | **Help > License Key...** on macOS, Windows, and Linux. **Help > Purchase License Key...** opens the purchase page. |

In LayoutLynx the **License Key...** item is only in the **Help** menu. The **LayoutLynx** menu (Windows and Linux) holds About, Settings, and Quit.

### License Troubleshooting

| Problem | What to do |
|---------|-----------|
| **Save** stays gray | The email and key do not match. Check that the email is exactly the address used for the purchase (watch for typos and for a different address than the one you expected), and that the key has 16 characters. |
| The key field is outlined in red (some apps) | The key does not yet have 16 letters and digits. The dialog accepts at most 16, so extra characters are dropped; copy the key again without surrounding text. |
| Pasted key looks different | That is normal: the dialog removes characters that are not letters or digits, makes letters uppercase, and adds a dash after every fourth character. |
| "The license key is not valid for this user name." (ArchiveSphynx, Joshua) | Enter the purchase email address in the **User Name** field and re-check the key. |
| The reminder still appears after saving | Close and reopen the app, then open **About** to confirm it says the app is licensed. Re-enter the email and key if it does not. |
| The license is gone after reinstalling or on a new computer | Settings live in your home folder, not in the app. Enter the same email and key again. |
| You cannot find your key | Search your mailbox for the purchase receipt. If it is not there, contact Glowing Cat Software at [glowingcatsoftware.com](https://glowingcatsoftware.com) or through the app's GitHub issue tracker. |

### Why Support Open Source?

LayoutLynx is released under the GNU General Public License v3.0, which means it is free to use, study, modify, and share. Open source software like this is often maintained by small teams or individuals who rely on community support to keep improving it.

Purchasing a license key, even though the software is free, directly funds:

- **Ongoing development**: new features, platform support, and other enhancements
- **Bug fixes and maintenance**: keeping the app stable across macOS, Windows, and Linux
- **Long-term sustainability**: ensuring the project remains actively maintained

If LayoutLynx is useful to you, considering a license purchase is a meaningful way to help sustain the open source ecosystem.

---

## License

LayoutLynx is © 2026 Glowing Cat Software, released under the GNU General Public License v3.0.
