/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import javafx.application.Platform;
import javafx.embed.swing.JFXPanel;
import javafx.scene.Cursor;
import javafx.scene.Scene;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import netscape.javascript.JSObject;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Panel that renders an HTML/CSS preview using JavaFX WebView.
 * Text selection is disabled and clicking an element shows its computed styles.
 * <p>
 * Normal click: shows only non-default properties (diffed against an isolated iframe baseline).
 * Alt/Option click: shows the full computed property list.
 * <p>
 * Hovering over a property in the dialog shows a tooltip with the stylesheet filename
 * and selector that set that property.
 */
public class PreviewPanel extends JPanel {

    private final JFXPanel fxPanel;
    private WebView webView;
    private WebEngine webEngine;

    /** The currently active breakpoint width, or -1 for "auto" (fill available space). */
    private int activeBreakpoint = -1;

    /** Buttons for the breakpoint toolbar so we can update their selection state. */
    private final List<JToggleButton> breakpointButtons = new ArrayList<>();

    /** Remembered column widths for the computed styles table. */
    private int[] savedColumnWidths = {180, 200, 220};

    /** Remembered dialog size (width, height). */
    private Dimension savedDialogSize = null;

    /** Whether dark mode is active (affects injected scrollbar CSS). */
    private boolean darkMode = false;

    /** CSS injected into every page to disable text selection and style links as inert. */
    private static final String NO_SELECT_CSS =
        "* { -webkit-user-select: none !important; user-select: none !important; cursor: crosshair !important; }" +
        " a { pointer-events: auto !important; cursor: crosshair !important; }";

    private static final String SCROLLBAR_CSS_LIGHT =
        "::-webkit-scrollbar { width: 14px !important; height: 14px !important; }" +
        "::-webkit-scrollbar-track { background: #f0f0f0 !important; }" +
        "::-webkit-scrollbar-thumb { background: #c0c0c0 !important; border-radius: 7px !important; }" +
        "::-webkit-scrollbar-thumb:hover { background: #a0a0a0 !important; }";

    private static final String SCROLLBAR_CSS_DARK =
        "::-webkit-scrollbar { width: 14px !important; height: 14px !important; }" +
        "::-webkit-scrollbar-track { background: #1e1e1e !important; }" +
        "::-webkit-scrollbar-thumb { background: #555 !important; border-radius: 7px !important; }" +
        "::-webkit-scrollbar-thumb:hover { background: #777 !important; }" +
        "html { background: #1e1e1e !important; color-scheme: dark !important; }";

    /**
     * JavaScript helper function (as a string) that builds a sourceMap for an element
     * by walking all stylesheets and also checking ancestor elements for inherited properties.
     * Iterates rule.style directly (WebKit expands shorthands to longhands).
     * For the target element, later rules overwrite earlier ones (cascade order),
     * and inline styles have the highest priority.
     * For ancestors, the closest ancestor's rule takes priority.
     */
    private static final String BUILD_SOURCE_MAP_JS =
        // Polyfill for Element.matches in older WebKit
        "  var matchesFn = Element.prototype.matches || Element.prototype.webkitMatchesSelector || Element.prototype.msMatchesSelector;" +
        // declMap[prop] = declared value when it uses var(), e.g. "var(--muted)"
        "  var declMap = {};" +
        "  function fileOf(sheet) {" +
        "    return (sheet.ownerNode && sheet.ownerNode.getAttribute && sheet.ownerNode.getAttribute('data-href'))" +
        "      || (sheet.href ? sheet.href.replace(/[?#].*$/, '').replace(/.*\\//, '') : 'inline');" +
        "  }" +
        // Declared value of prop in a rule. WebKit lists a shorthand such as
        // 'border: 1px solid var(--x)' as longhands with empty values, so fall back to
        // the shorthand declaration found in cssText (longest matching name wins).
        "  function declaredValue(style, prop) {" +
        "    var v = style.getPropertyValue(prop);" +
        "    if (v) return v;" +
        "    var best = '', bestLen = 0;" +
        "    var decls = (style.cssText || '').split(';');" +
        "    for (var di = 0; di < decls.length; di++) {" +
        "      var c = decls[di].indexOf(':');" +
        "      if (c < 0) continue;" +
        "      var n = decls[di].substring(0, c).trim().toLowerCase();" +
        "      if ((prop === n || prop.indexOf(n + '-') === 0) && n.length > bestLen) {" +
        "        best = decls[di].substring(c + 1).trim(); bestLen = n.length;" +
        "      }" +
        "    }" +
        "    return best;" +
        "  }" +
        // buildSourceMap(el) returns an object mapping property -> "file : selector"
        "  function buildSourceMap(el) {" +
        "    var map = {};" +
        "    var current = el;" +
        // Walk a rule list in cascade order, descending into @import and matching @media/@supports
        "    function walk(rules, href) {" +
        "      if (!rules) return;" +
        "      for (var ri = 0; ri < rules.length; ri++) {" +
        "        var rule = rules[ri];" +
        "        if (rule.type === 3) {" +
        "          var sub = rule.styleSheet;" +
        "          if (sub) { var subRules; try { subRules = sub.cssRules; } catch(e) {} walk(subRules, fileOf(sub)); }" +
        "          continue;" +
        "        }" +
        "        if (!rule.selectorText) {" +
        "          if (rule.cssRules) {" +
        "            var ok = true;" +
        "            if (rule.media && rule.media.mediaText) { try { ok = window.matchMedia(rule.media.mediaText).matches; } catch(e) {} }" +
        "            if (ok) walk(rule.cssRules, href);" +
        "          }" +
        "          continue;" +
        "        }" +
        "        var doesMatch = false;" +
        "        try { doesMatch = matchesFn.call(current, rule.selectorText); } catch(e) {}" +
        "        if (!doesMatch) continue;" +
        "        var style = rule.style;" +
        "        var src = href + ' : ' + rule.selectorText;" +
        "        for (var pi = 0; pi < style.length; pi++) {" +
        "          var prop = style[pi];" +
        "          var dv = declaredValue(style, prop);" +
        "          var usesVar = dv.indexOf('var(') >= 0;" +
        "          if (current === el) {" +
        // For target element: later rules overwrite (cascade)
        "            map[prop] = src;" +
        "            if (usesVar) declMap[prop] = dv; else delete declMap[prop];" +
        "          } else if (!map[prop]) {" +
        // For ancestors: first (closest) ancestor wins
        "            map[prop] = src + ' (inherited)';" +
        "            if (usesVar) declMap[prop] = dv;" +
        "          }" +
        "        }" +
        "      }" +
        "    }" +
        "    while (current && current.nodeType === 1) {" +
        "      for (var si = 0; si < document.styleSheets.length; si++) {" +
        "        var sheet = document.styleSheets[si];" +
        "        var rules;" +
        "        try { rules = sheet.cssRules || sheet.rules; } catch(e) { continue; }" +
        "        walk(rules, fileOf(sheet));" +
        "      }" +
        // Check inline styles (highest priority for target, first-come for ancestors)
        "      if (current.style && current.style.length > 0) {" +
        "        for (var ii = 0; ii < current.style.length; ii++) {" +
        "          var ip = current.style[ii];" +
        "          var idv = declaredValue(current.style, ip);" +
        "          if (current === el) {" +
        "            map[ip] = 'inline style';" +
        "            if (idv.indexOf('var(') >= 0) declMap[ip] = idv; else delete declMap[ip];" +
        "          } else if (!map[ip]) {" +
        "            map[ip] = 'inline style (inherited)';" +
        "            if (idv.indexOf('var(') >= 0) declMap[ip] = idv;" +
        "          }" +
        "        }" +
        "      }" +
        "      current = current.parentElement;" +
        "    }" +
        "    return map;" +
        "  }" +
        // Computed value, followed by the declared var() expression when one was used
        "  function shown(name, val) { return declMap[name] ? val + '  \u2190 ' + declMap[name] : val; }";

    /**
     * JavaScript that retrieves ALL computed styles for the element at a given point,
     * along with the source (stylesheet href : selector) for each property.
     * Returns: selector\nname\tvalue\tsource\nname\tvalue\tsource\n...
     */
    private static final String FULL_COMPUTED_STYLES_JS =
        "(function(x, y) {" +
        "  var el = document.elementFromPoint(x, y);" +
        "  if (!el || el.nodeType !== 1) return '';" +
        "  var tag = el.tagName.toLowerCase();" +
        "  var id = el.id ? '#' + el.id : '';" +
        "  var cls = el.className && typeof el.className === 'string' ? '.' + el.className.trim().replace(/\\s+/g, '.') : '';" +
        "  var selector = tag + id + cls;" +
        BUILD_SOURCE_MAP_JS +
        "  var sourceMap = buildSourceMap(el);" +
        "  var cs = window.getComputedStyle(el);" +
        "  var props = [];" +
        "  for (var i = 0; i < cs.length; i++) {" +
        "    var name = cs[i];" +
        "    var val = cs.getPropertyValue(name);" +
        "    var src = sourceMap[name] || 'browser default';" +
        "    props.push(name + '\\t' + shown(name, val) + '\\t' + src);" +
        "  }" +
        "  return selector + '\\n' + props.join('\\n');" +
        "})(%d, %d)";

    /**
     * JavaScript that computes non-default styles by comparing the clicked element
     * against a baseline reference of the same tag inside a style-free iframe,
     * along with source information for each property.
     */
    private static final String DIFF_COMPUTED_STYLES_JS =
        "(function(x, y) {" +
        "  var el = document.elementFromPoint(x, y);" +
        "  if (!el || el.nodeType !== 1) return '';" +
        "  var tag = el.tagName.toLowerCase();" +
        "  var id = el.id ? '#' + el.id : '';" +
        "  var cls = el.className && typeof el.className === 'string' ? '.' + el.className.trim().replace(/\\s+/g, '.') : '';" +
        "  var selector = tag + id + cls;" +
        BUILD_SOURCE_MAP_JS +
        "  var sourceMap = buildSourceMap(el);" +
        "  var cs = window.getComputedStyle(el);" +
        "  var props = [];" +
        // Try iframe-based diff comparison
        "  try {" +
        "    var iframe = document.createElement('iframe');" +
        "    iframe.style.cssText = 'position:absolute;left:-9999px;top:-9999px;width:0;height:0;border:none;visibility:hidden;';" +
        "    document.body.appendChild(iframe);" +
        "    var iDoc = iframe.contentDocument || iframe.contentWindow.document;" +
        "    iDoc.open();" +
        "    iDoc.write('<html><body><' + tag + '></' + tag + '></body></html>');" +
        "    iDoc.close();" +
        "    var refEl = iDoc.body.firstChild;" +
        "    var refCs = iframe.contentWindow.getComputedStyle(refEl);" +
        "    for (var i = 0; i < cs.length; i++) {" +
        "      var name = cs[i];" +
        "      var val = cs.getPropertyValue(name);" +
        "      var refVal = refCs.getPropertyValue(name);" +
        "      if (val !== refVal) {" +
        "        var src = sourceMap[name] || 'inherited';" +
        "        props.push(name + '\\t' + shown(name, val) + '\\t' + src);" +
        "      }" +
        "    }" +
        "    document.body.removeChild(iframe);" +
        "  } catch(e) {" +
        // Fallback: show all non-trivial computed styles without diff
        "    props = [];" +
        "    for (var i = 0; i < cs.length; i++) {" +
        "      var name = cs[i];" +
        "      var val = cs.getPropertyValue(name);" +
        "      var src = sourceMap[name] || 'browser default';" +
        "      if (sourceMap[name]) {" +
        "        props.push(name + '\\t' + shown(name, val) + '\\t' + src);" +
        "      }" +
        "    }" +
        "  }" +
        "  return selector + '\\n' + props.join('\\n');" +
        "})(%d, %d)";

    public PreviewPanel() {
        setLayout(new BorderLayout());
        setMinimumSize(new Dimension(200, 100));

        // --- Responsive breakpoint toolbar ---
        JPanel breakpointBar = new JPanel(new FlowLayout(FlowLayout.CENTER, 2, 2));
        breakpointBar.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Color.LIGHT_GRAY));

        JLabel label = new JLabel("Responsive:");
        label.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        breakpointBar.add(label);

        int[] widths = {320, 768, 1024, 1440};
        String[] labels = {"320", "768", "1024", "1440"};
        String[] tooltips = {"Mobile (320px)", "Tablet (768px)", "Desktop (1024px)", "Wide (1440px)"};

        ButtonGroup breakpointGroup = new ButtonGroup();

        // "Auto" button — fill available space
        JToggleButton autoBtn = new JToggleButton("Auto", true);
        autoBtn.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        autoBtn.setMargin(new Insets(2, 6, 2, 6));
        autoBtn.setToolTipText("Fill available width");
        autoBtn.setFocusPainted(false);
        autoBtn.addActionListener(e -> setBreakpoint(-1));
        breakpointGroup.add(autoBtn);
        breakpointBar.add(autoBtn);
        breakpointButtons.add(autoBtn);

        for (int i = 0; i < widths.length; i++) {
            int width = widths[i];
            JToggleButton btn = new JToggleButton(labels[i]);
            btn.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            btn.setMargin(new Insets(2, 6, 2, 6));
            btn.setToolTipText(tooltips[i]);
            btn.setFocusPainted(false);
            btn.addActionListener(e -> setBreakpoint(width));
            breakpointGroup.add(btn);
            breakpointBar.add(btn);
            breakpointButtons.add(btn);
        }

        add(breakpointBar, BorderLayout.NORTH);

        // --- WebView panel ---
        fxPanel = new JFXPanel();
        add(fxPanel, BorderLayout.CENTER);

        Platform.runLater(() -> {
            webView = new WebView();
            webEngine = webView.getEngine();

            // Set crosshair cursor on the WebView
            webView.setCursor(Cursor.CROSSHAIR);

            // Click handler to show computed styles (use MOUSE_RELEASED which is
            // more reliable than MOUSE_CLICKED in WebView for all element types)
            webView.addEventFilter(MouseEvent.MOUSE_RELEASED, event -> {
                if (event.getButton() == javafx.scene.input.MouseButton.PRIMARY && event.isStillSincePress()) {
                    onPreviewClicked(event);
                }
            });

            // Inject no-select CSS and disable links after every page load
            webEngine.getLoadWorker().stateProperty().addListener((obs, oldState, newState) -> {
                if (newState == javafx.concurrent.Worker.State.SUCCEEDED) {
                    injectNoSelectStyle();
                    restoreScroll();
                }
            });

            Scene scene = new Scene(new StackPane(webView));
            fxPanel.setScene(scene);
        });
    }

    /**
     * Sets the preview viewport to a fixed width (simulating a responsive breakpoint),
     * or -1 to fill all available space.
     */
    private void setBreakpoint(int width) {
        activeBreakpoint = width;
        Platform.runLater(() -> {
            if (webView == null) return;
            if (width <= 0) {
                // Auto: let WebView fill its parent
                webView.setMaxWidth(Double.MAX_VALUE);
                webView.setMinWidth(0);
                webView.setPrefWidth(-1);
            } else {
                webView.setMinWidth(width);
                webView.setPrefWidth(width);
                webView.setMaxWidth(width);
            }
        });
    }

    /**
     * Injects a style element that disables text selection and sets crosshair cursor,
     * and disables all hyperlink navigation so clicks trigger the computed styles dialog.
     */
    private void injectNoSelectStyle() {
        String scrollbarCss = darkMode ? SCROLLBAR_CSS_DARK : SCROLLBAR_CSS_LIGHT;
        String script =
            "var s = document.createElement('style');" +
            "s.textContent = '" + NO_SELECT_CSS.replace("'", "\\'") + " " + scrollbarCss.replace("'", "\\'") + "';" +
            "document.head.appendChild(s);" +
            // Prevent all link clicks from navigating
            "document.addEventListener('click', function(e) {" +
            "  var target = e.target.closest('a');" +
            "  if (target) { e.preventDefault(); e.stopPropagation(); }" +
            "}, true);";
        webEngine.executeScript(script);
    }

    /** Set dark mode and re-inject scrollbar styles on next page load. */
    public void setDarkMode(boolean dark) {
        this.darkMode = dark;
        // Re-inject styles into the current page immediately
        javafx.application.Platform.runLater(() -> {
            if (webEngine != null) {
                try {
                    String scrollbarCss = dark ? SCROLLBAR_CSS_DARK : SCROLLBAR_CSS_LIGHT;
                    String script =
                        "var existing = document.getElementById('ll-scrollbar-css');" +
                        "if (existing) existing.remove();" +
                        "var s = document.createElement('style');" +
                        "s.id = 'll-scrollbar-css';" +
                        "s.textContent = '" + scrollbarCss.replace("'", "\\'") + "';" +
                        "document.head.appendChild(s);";
                    webEngine.executeScript(script);
                } catch (Exception e) {
                    // Page may not be loaded yet
                }
            }
        });
    }

    /**
     * Handles a click on the preview. Alt/Option-click shows full computed styles;
     * normal click shows only non-default properties (diffed against iframe baseline).
     */
    private void onPreviewClicked(MouseEvent event) {
        double x = event.getX();
        double y = event.getY();
        boolean showAll = event.isAltDown();

        String jsTemplate = showAll ? FULL_COMPUTED_STYLES_JS : DIFF_COMPUTED_STYLES_JS;
        String js = String.format(jsTemplate, (int) x, (int) y);
        Object result;
        try {
            result = webEngine.executeScript(js);
        } catch (Exception e) {
            return; // Click on non-element area (text node, etc.)
        }
        if (result == null || result.toString().isEmpty()) return;

        String text = result.toString();
        int newline = text.indexOf('\n');
        String selector = newline > 0 ? text.substring(0, newline) : text;
        String propertiesBlock = newline > 0 ? text.substring(newline + 1) : "";

        String title = showAll
            ? "All Computed Styles \u2014 " + selector
            : "Non-Default Styles \u2014 " + selector;

        // Parse into structured entries
        List<StyleEntry> entries = parseStyleEntries(propertiesBlock);

        // Show in a dialog on the Swing EDT
        SwingUtilities.invokeLater(() -> showComputedStylesDialog(title, entries));
    }

    /**
     * Parses tab-separated style entries (name\tvalue\tsource) into structured objects.
     */
    private List<StyleEntry> parseStyleEntries(String block) {
        List<StyleEntry> entries = new ArrayList<>();
        if (block == null || block.isEmpty()) return entries;
        String[] lines = block.split("\n");
        for (String line : lines) {
            String[] parts = line.split("\t", 3);
            if (parts.length >= 2) {
                String name = parts[0];
                String value = parts[1];
                String source = parts.length >= 3 ? parts[2] : "";
                entries.add(new StyleEntry(name, value, source));
            }
        }
        return entries;
    }

    /**
     * Displays a dialog with a table showing computed style properties.
     * Columns: Property | Value | Source
     * Column widths are remembered between invocations.
     */
    private void showComputedStylesDialog(String title, List<StyleEntry> entries) {
        String[] columns = {"Property", "Value", "Source"};
        String[][] data = new String[entries.size()][3];
        for (int i = 0; i < entries.size(); i++) {
            StyleEntry entry = entries.get(i);
            data[i][0] = entry.name();
            data[i][1] = entry.value();
            data[i][2] = entry.source();
        }

        JTable table = new JTable(data, columns) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        table.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.getTableHeader().setReorderingAllowed(false);
        table.setRowSelectionAllowed(true);
        table.setCellSelectionEnabled(false);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        // Restore saved column widths explicitly
        for (int i = 0; i < 3; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(savedColumnWidths[i]);
            table.getColumnModel().getColumn(i).setWidth(savedColumnWidths[i]);
        }

        // When a row is clicked, navigate to the source file and highlight the selector
        table.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            int row = table.getSelectedRow();
            if (row < 0 || row >= entries.size()) return;
            StyleEntry entry = entries.get(row);
            String source = entry.source();
            if (source == null || source.isEmpty()
                    || "browser default".equals(source)
                    || "inherited".equals(source)
                    || "inline style".equals(source)
                    || "inline style (inherited)".equals(source)) return;
            // Parse "filename : selector" or "filename : selector (inherited)"
            String cleanSource = source.replace(" (inherited)", "");
            int colonIdx = cleanSource.indexOf(" : ");
            if (colonIdx < 0) return;
            String fileName = cleanSource.substring(0, colonIdx).trim();
            String selector = cleanSource.substring(colonIdx + 3).trim();
            EditorWindow editor = null;
            // Find the EditorWindow that owns this preview panel (not just the active one)
            Frame ownerFrame = (Frame) SwingUtilities.getWindowAncestor(PreviewPanel.this);
            for (EditorWindow instance : EditorWindow.openInstances) {
                if (instance.getFrame() == ownerFrame) {
                    editor = instance;
                    break;
                }
            }
            if (editor == null) editor = EditorWindow.getActiveInstance();
            if (editor != null) {
                if ("inline".equals(fileName)) {
                    // "inline" means a <style> block in the HTML file
                    editor.navigateToSelector(null, selector);
                } else {
                    editor.navigateToSelector(fileName, selector);
                }
            }
        });

        JScrollPane scrollPane = new JScrollPane(table);

        JDialog dialog = new JDialog(
            (Frame) SwingUtilities.getWindowAncestor(this), title, false);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dialog.getContentPane().add(scrollPane, BorderLayout.CENTER);

        // Restore saved dialog size or use default
        if (savedDialogSize != null) {
            dialog.setSize(savedDialogSize);
        } else {
            int totalWidth = savedColumnWidths[0] + savedColumnWidths[1] + savedColumnWidths[2] + 50;
            dialog.setSize(new Dimension(totalWidth, 400));
        }
        dialog.setLocationRelativeTo(SwingUtilities.getWindowAncestor(this));

        // Save column widths and dialog size when dialog is closed
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                savedColumnWidths[0] = table.getColumnModel().getColumn(0).getWidth();
                savedColumnWidths[1] = table.getColumnModel().getColumn(1).getWidth();
                savedColumnWidths[2] = table.getColumnModel().getColumn(2).getWidth();
                savedDialogSize = dialog.getSize();
            }
        });

        dialog.setVisible(true);
    }

    /** Scroll position of the page being replaced, restored once the new page has loaded. */
    private boolean hasPendingScroll;
    private double pendingScrollX;
    private double pendingScrollY;

    /** Records the current scroll position before the page is reloaded (JavaFX thread). */
    private void rememberScroll() {
        // A load still in progress would report 0; keep the position captured before it started
        if (hasPendingScroll || webEngine.getDocument() == null) return;
        try {
            Object result = webEngine.executeScript("window.pageXOffset + ',' + window.pageYOffset");
            String[] parts = String.valueOf(result).split(",");
            pendingScrollX = Double.parseDouble(parts[0]);
            pendingScrollY = Double.parseDouble(parts[1]);
            hasPendingScroll = pendingScrollX > 0 || pendingScrollY > 0;
        } catch (RuntimeException e) {
            hasPendingScroll = false;
        }
    }

    /** Scrolls the freshly loaded page back to where it was (JavaFX thread). */
    private void restoreScroll() {
        if (!hasPendingScroll) return;
        final String script = "window.scrollTo(" + pendingScrollX + "," + pendingScrollY + ")";
        hasPendingScroll = false;
        try {
            webEngine.executeScript(script);
        } catch (RuntimeException ignored) {
            return;
        }
        // Layout (fonts, images) can still be settling; apply once more shortly after
        javafx.animation.PauseTransition again = new javafx.animation.PauseTransition(javafx.util.Duration.millis(150));
        again.setOnFinished(e -> {
            try {
                webEngine.executeScript(script);
            } catch (RuntimeException ignored) {
                // Page was replaced meanwhile
            }
        });
        again.play();
    }

    /** "Use this font" choices: font-family list text to the single font shown in the preview. */
    private final java.util.Map<String, String> fontOverrides = new java.util.LinkedHashMap<>();

    public void setFontOverride(String list, String font) { fontOverrides.put(list, font); }
    public void clearFontOverride(String list) { fontOverrides.remove(list); }
    public boolean hasFontOverride(String list) { return fontOverrides.containsKey(list); }

    /**
     * Updates the preview with HTML content. Inlines external CSS files as
     * &lt;style&gt; elements with a data-href attribute so that stylesheet rules
     * are accessible via document.styleSheets.cssRules without cross-origin issues.
     */
    public void updateContent(File htmlFile, String htmlContent) {
        // Snapshot UI state here (Swing thread); the heavy work runs on a background thread so
        // typing is never blocked by CSS inlining, image embedding or regex passes over the page.
        final boolean dark = darkMode;
        final java.util.Map<String, String> overrides = new java.util.LinkedHashMap<>(fontOverrides);
        final long seq = updateSeq.incrementAndGet();
        updateExecutor.execute(() -> {
            // A newer request is already queued: skip this one, only the latest page matters
            if (seq != updateSeq.get()) return;
            try {
                buildAndLoad(htmlFile, htmlContent, dark, overrides);
            } catch (RuntimeException e) {
                // Don't leave the preview empty: show the page without the processing step
                System.err.println("LayoutLynx: preview build failed: " + e);
                e.printStackTrace();
                Platform.runLater(() -> {
                    if (webEngine == null) return;
                    try {
                        if (htmlFile == null) throw new java.io.IOException("untitled");
                        // Same file:// location as a normal build, so relative links still resolve
                        File tempFile = new File(htmlFile.getParentFile(), ".layoutlynx-preview.html");
                        java.nio.file.Files.writeString(tempFile.toPath(), htmlContent);
                        webEngine.load(tempFile.toURI().toString());
                    } catch (java.io.IOException | RuntimeException ex) {
                        webEngine.loadContent(htmlContent, "text/html");
                    }
                });
            }
        });
    }

    private final java.util.concurrent.atomic.AtomicLong updateSeq = new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.ExecutorService updateExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "LayoutLynx-preview-build");
            t.setDaemon(true);
            return t;
        });

    private void buildAndLoad(File htmlFile, String htmlContent, boolean darkMode,
                              java.util.Map<String, String> fontOverrides) {
        // Perform all file I/O (CSS inlining, image embedding) here, BEFORE
        // dispatching to the JavaFX thread.
        String processed;
        java.net.URI remoteAddress = htmlFile != null && com.glowingcat.site.RemoteSite.isMirror(htmlFile)
                ? com.glowingcat.site.RemoteSite.sourceOf(htmlFile) : null;
        if (remoteAddress != null) {
            // A downloaded page: stylesheets come from the local copy; images, fonts, scripts
            // and anything else not downloaded load from the page's real address
            processed = withBase(inlineExternalStyles(htmlFile.getParentFile(), htmlContent), remoteAddress);
        } else if (htmlFile != null) {
            processed = inlineExternalStyles(htmlFile.getParentFile(), htmlContent);
            try {
                processed = embedImages(htmlFile.getParentFile(), processed);
            } catch (Exception e) {
                System.err.println("LayoutLynx: embedImages failed: " + e.getMessage());
            }
        } else {
            processed = htmlContent;
        }
        processed = FontFamilyHelper.applyOverrides(processed, fontOverrides);
        // Inject dark-mode scrollbar/background CSS directly into the HTML so the
        // page renders with a dark background immediately, without waiting for the
        // SUCCEEDED callback (which would cause a brief white flash).
        String htmlToLoad = processed;
        if (darkMode) {
            String darkStyle = "<style id=\"ll-scrollbar-css\">" + SCROLLBAR_CSS_DARK + "</style>";
            // Insert before </head> if present, otherwise prepend
            int headClose = htmlToLoad.toLowerCase().indexOf("</head>");
            if (headClose >= 0) {
                htmlToLoad = htmlToLoad.substring(0, headClose) + darkStyle + htmlToLoad.substring(headClose);
            } else {
                htmlToLoad = darkStyle + htmlToLoad;
            }
        }

        final String finalHtml = htmlToLoad;
        final File finalHtmlFile = htmlFile;

        Platform.runLater(() -> {
            if (webEngine == null) return;
            rememberScroll();
            if (finalHtmlFile != null) {
                try {
                    // Write to temp file — elementFromPoint and getComputedStyle
                    // work more reliably when loaded from a file:// URL than loadContent
                    File tempFile = new File(finalHtmlFile.getParentFile(), ".layoutlynx-preview.html");
                    java.nio.file.Files.writeString(tempFile.toPath(), finalHtml);
                    tempFile.deleteOnExit();
                    webEngine.load(tempFile.toURI().toString());
                } catch (java.io.IOException e) {
                    webEngine.loadContent(finalHtml, "text/html");
                }
            } else {
                webEngine.loadContent(finalHtml, "text/html");
            }
        });
    }

    private static final java.util.regex.Pattern BASE_TAG =
        java.util.regex.Pattern.compile("<base\\b[^>]*\\bhref\\s*=", java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern HEAD_OPEN =
        java.util.regex.Pattern.compile("<head\\b[^>]*>", java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * Adds {@code <base href>} with the page's address so relative references that were not
     * downloaded resolve against the web site. A page's own {@code <base>} is kept.
     */
    static String withBase(String html, java.net.URI address) {
        if (BASE_TAG.matcher(html).find()) return html;
        String tag = "<base href=\"" + address.toString().replace("&", "&amp;").replace("\"", "&quot;") + "\">";
        java.util.regex.Matcher head = HEAD_OPEN.matcher(html);
        if (head.find()) return html.substring(0, head.end()) + tag + html.substring(head.end());
        return tag + html;
    }

    /**
     * Finds img tags with relative src paths and embeds the image data as base64
     * data URIs. Only processes &lt;img src&gt; — strips &lt;source&gt; elements from
     * &lt;picture&gt; blocks so WebView is forced to use the embedded img fallback.
     */
    private String embedImages(File baseDir, String html) {
        // Strip <source> elements from <picture> blocks — WebView selects a source
        // based on media queries but can't load relative srcset paths from loadContent.
        // Removing them forces fallback to <img src> which we embed as base64.
        html = html.replaceAll("<source\\b[^>]*>", "");
        // Embed src="..." attributes as base64 data URIs
        html = embedAttribute(baseDir, html, "src");
        return html;
    }

    /**
     * Embeds images referenced by a given attribute (src) as base64 data URIs.
     */
    private String embedAttribute(File baseDir, String html, String attr) {
        // Match attr="value" (double quotes)
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
            "(\\b" + attr + "\\s*=\\s*\")([^\"]+)(\")",
            java.util.regex.Pattern.CASE_INSENSITIVE);
        java.util.regex.Matcher matcher = pattern.matcher(html);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String path = matcher.group(2);
            String resolved = embedSinglePath(baseDir, path);
            matcher.appendReplacement(sb,
                java.util.regex.Matcher.quoteReplacement(matcher.group(1) + resolved + matcher.group(3)));
        }
        matcher.appendTail(sb);

        // Match attr='value' (single quotes)
        pattern = java.util.regex.Pattern.compile(
            "(\\b" + attr + "\\s*=\\s*')([^']+)(')",
            java.util.regex.Pattern.CASE_INSENSITIVE);
        matcher = pattern.matcher(sb.toString());
        StringBuilder sb2 = new StringBuilder();
        while (matcher.find()) {
            String path = matcher.group(2);
            String resolved = embedSinglePath(baseDir, path);
            matcher.appendReplacement(sb2,
                java.util.regex.Matcher.quoteReplacement(matcher.group(1) + resolved + matcher.group(3)));
        }
        matcher.appendTail(sb2);

        return sb2.toString();
    }

    /**
     * Embeds images referenced by srcset attributes. srcset values are comma-separated
     * entries like "path/img.jpg 2x" or "path/img.jpg 300w".
     */
    private String embedSrcset(File baseDir, String html) {
        // Match srcset="value" (double quotes)
        java.util.regex.Pattern pattern = java.util.regex.Pattern.compile(
            "(\\bsrcset\\s*=\\s*\")([^\"]+)(\")",
            java.util.regex.Pattern.CASE_INSENSITIVE);
        java.util.regex.Matcher matcher = pattern.matcher(html);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String srcsetValue = matcher.group(2);
            try {
                String resolved = embedSrcsetValue(baseDir, srcsetValue);
                matcher.appendReplacement(sb,
                    java.util.regex.Matcher.quoteReplacement(matcher.group(1) + resolved + matcher.group(3)));
            } catch (Exception e) {
                matcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(matcher.group()));
            }
        }
        matcher.appendTail(sb);

        // Match srcset='value' (single quotes)
        pattern = java.util.regex.Pattern.compile(
            "(\\bsrcset\\s*=\\s*')([^']+)(')",
            java.util.regex.Pattern.CASE_INSENSITIVE);
        matcher = pattern.matcher(sb.toString());
        StringBuilder sb2 = new StringBuilder();
        while (matcher.find()) {
            String srcsetValue = matcher.group(2);
            try {
                String resolved = embedSrcsetValue(baseDir, srcsetValue);
                matcher.appendReplacement(sb2,
                    java.util.regex.Matcher.quoteReplacement(matcher.group(1) + resolved + matcher.group(3)));
            } catch (Exception e) {
                matcher.appendReplacement(sb2, java.util.regex.Matcher.quoteReplacement(matcher.group()));
            }
        }
        matcher.appendTail(sb2);

        return sb2.toString();
    }

    /**
     * Processes a srcset attribute value (comma-separated entries).
     * Each entry is "path descriptor" e.g. "images/img.webp 2x".
     */
    private String embedSrcsetValue(File baseDir, String srcsetValue) {
        String[] entries = srcsetValue.split(",");
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < entries.length; i++) {
            String entry = entries[i].trim();
            if (entry.isEmpty()) continue;
            // Split into path and descriptor (e.g. "2x" or "300w")
            int lastSpace = entry.lastIndexOf(' ');
            String path;
            String descriptor;
            if (lastSpace > 0) {
                path = entry.substring(0, lastSpace).trim();
                descriptor = entry.substring(lastSpace).trim();
            } else {
                path = entry;
                descriptor = "";
            }
            String resolvedPath = embedSinglePath(baseDir, path);
            if (result.length() > 0) result.append(", ");
            result.append(resolvedPath);
            if (!descriptor.isEmpty()) {
                result.append(' ').append(descriptor);
            }
        }
        return result.toString();
    }

    /**
     * Resolves a single image path: if it's a relative path pointing to an existing
     * file, returns a base64 data URI. Otherwise returns the path unchanged.
     */
    private String embedSinglePath(File baseDir, String path) {
        if (path.startsWith("http://") || path.startsWith("https://")
                || path.startsWith("data:") || path.startsWith("file://")
                || path.startsWith("#") || path.startsWith("//") || path.isEmpty()) {
            return path;
        }
        try {
            String decoded = path.replace("%20", " ");
            File imgFile = new File(baseDir, decoded);
            if (imgFile.isFile()) {
                String dataUri = toDataUri(imgFile);
                if (dataUri != null) {
                    return dataUri;
                }
            }
        } catch (Exception e) {
            // If anything fails for this image, keep the original path
        }
        return path;
    }

    /**
     * Reads a file and returns a base64 data URI, or null if unsupported type.
     */
    private String toDataUri(File file) {
        String mime = mimeForFile(file.getName());
        if (mime == null) return null;
        try {
            byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
            return "data:" + mime + ";base64," + java.util.Base64.getEncoder().encodeToString(bytes);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    /**
     * Returns MIME type for common image extensions, or null.
     */
    private String mimeForFile(String name) {
        String n = name.toLowerCase();
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".ico")) return "image/x-icon";
        if (n.endsWith(".bmp")) return "image/bmp";
        if (n.endsWith(".avif")) return "image/avif";
        return null;
    }
    /**
     * Replaces external &lt;link rel="stylesheet"&gt; references with inline
     * &lt;style data-href="filename"&gt; blocks so cssRules remains accessible.
     * Also recursively resolves @import directives within CSS files, giving each
     * imported file its own &lt;style&gt; block for accurate source attribution.
     * Falls back to keeping the link tag if the file can't be read.
     */
    private String inlineExternalStyles(File baseDir, String html) {
        // Match <link rel="stylesheet" href="..."> in various attribute orders
        java.util.regex.Pattern linkPattern = java.util.regex.Pattern.compile(
            "<link\\b[^>]*\\brel=[\"']stylesheet[\"'][^>]*>",
            java.util.regex.Pattern.CASE_INSENSITIVE);
        java.util.regex.Pattern hrefPattern = java.util.regex.Pattern.compile(
            "href=[\"']([^\"']+)[\"']",
            java.util.regex.Pattern.CASE_INSENSITIVE);

        java.util.regex.Matcher linkMatcher = linkPattern.matcher(html);
        StringBuilder sb = new StringBuilder();
        while (linkMatcher.find()) {
            String linkTag = linkMatcher.group();
            java.util.regex.Matcher hrefMatcher = hrefPattern.matcher(linkTag);
            if (hrefMatcher.find()) {
                String href = hrefMatcher.group(1);
                // Strip query strings (e.g. cache busters)
                String cleanHref = href.replaceAll("\\?.*$", "");
                // A downloaded page: any same-host address, relative or not, is in the local copy
                File cssFile = com.glowingcat.site.RemoteSite.isMirror(baseDir)
                    ? com.glowingcat.site.RemoteSite.resolve(baseDir, href, com.glowingcat.site.RemoteSite.Kind.CSS)
                    : new File(baseDir, cleanHref);
                if (cssFile != null && cssFile.isFile()) {
                    try {
                        // Flatten into multiple <style> blocks, one per file
                        List<CssFileContent> flattened = new ArrayList<>();
                        flattenImports(cssFile, baseDir, flattened, new java.util.HashSet<>());
                        StringBuilder replacement = new StringBuilder();
                        for (CssFileContent entry : flattened) {
                            for (String[] remote : entry.remoteImports()) {
                                replacement.append(nonBlockingLink(remote[0], remote[1]));
                            }
                            if (entry.content().trim().isEmpty()) continue;
                            replacement.append("<style data-href=\"")
                                .append(entry.relativePath()).append("\">\n")
                                .append(entry.content()).append("\n</style>\n");
                        }
                        linkMatcher.appendReplacement(sb,
                            java.util.regex.Matcher.quoteReplacement(replacement.toString()));
                        continue;
                    } catch (java.io.IOException e) {
                        // Fall through to keep original link
                    }
                }
            }
            linkMatcher.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(linkTag));
        }
        linkMatcher.appendTail(sb);
        return sb.toString();
    }

    /** Pattern matching @import url('...') or @import "..." */
    private static final java.util.regex.Pattern CSS_IMPORT_PATTERN = java.util.regex.Pattern.compile(
        "@import\\s+(?:url\\(\\s*[\"']?([^\"')]+)[\"']?\\s*\\)|[\"']([^\"']+)[\"'])\\s*;?",
        java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * Returns the index just past the ';' that ends the at-rule starting at {@code from},
     * skipping ';' inside quotes and parentheses. Stops before a '{' or at the end of the text.
     */
    private static int importStatementEnd(String css, int from) {
        char quote = 0;
        int depth = 0;
        for (int i = from; i < css.length(); i++) {
            char c = css.charAt(i);
            if (quote != 0) {
                if (c == '\\') i++;
                else if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                if (depth > 0) depth--;
            } else if (depth == 0 && c == ';') {
                return i + 1;
            } else if (depth == 0 && c == '{') {
                return i;
            }
        }
        return css.length();
    }

    private static boolean isRemoteUrl(String url) {
        String u = url.strip().toLowerCase();
        return u.startsWith("http:") || u.startsWith("https:") || u.startsWith("//");
    }

    private static final java.util.regex.Pattern CSS_URL_PATTERN = java.util.regex.Pattern.compile(
        "url\\(\\s*([\"']?)([^\"')]+?)\\1\\s*\\)", java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * Stylesheets are inlined into a page in the HTML file's folder, so a relative url(...)
     * (fonts in @font-face, background images) that was relative to the stylesheet's folder
     * must be rewritten to be relative to the HTML file's folder.
     */
    static String rewriteRelativeUrls(String css, File cssDir, File htmlBaseDir) {
        java.nio.file.Path cssPath = cssDir.toPath().toAbsolutePath().normalize();
        java.nio.file.Path basePath = htmlBaseDir.toPath().toAbsolutePath().normalize();
        if (cssPath.equals(basePath)) return css;
        java.util.regex.Matcher m = CSS_URL_PATTERN.matcher(css);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String quote = m.group(1);
            String url = m.group(2).strip();
            String replacement = m.group();
            // Leave absolute, protocol, root-relative, data: and fragment URLs alone
            if (!url.isEmpty() && !url.matches("(?i)^(?:[a-z][a-z0-9+.-]*:|//|/|#).*")) {
                int suffixAt = url.indexOf('?') >= 0 ? url.indexOf('?') : url.indexOf('#');
                String path = suffixAt >= 0 ? url.substring(0, suffixAt) : url;
                String suffix = suffixAt >= 0 ? url.substring(suffixAt) : "";
                try {
                    java.nio.file.Path rel = basePath.relativize(cssPath.resolve(path).normalize());
                    String relative = rel.toString().replace(File.separatorChar, '/') + suffix;
                    String q = quote.isEmpty() && relative.matches(".*[\\s()].*") ? "\"" : quote;
                    replacement = "url(" + q + relative + q + ")";
                } catch (IllegalArgumentException e) {
                    // Different roots (for example another drive): keep the original
                }
            }
            m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Holds a CSS file's content paired with its relative path for inlining. */
    private record CssFileContent(String relativePath, String content, List<String[]> remoteImports) {}

    /**
     * A stylesheet link that doesn't block rendering: it starts as media="print" (which the
     * engine doesn't wait for) and switches to the real media once loaded.
     */
    private static String nonBlockingLink(String url, String media) {
        String target = media.isEmpty() ? "all" : media;
        return "<link rel=\"stylesheet\" href=\"" + escapeAttribute(url) + "\" media=\"print\""
            + " onload=\"this.media='" + escapeAttribute(target).replace("'", "\\'") + "'\">\n";
    }

    private static String escapeAttribute(String s) {
        return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
    }

    /**
     * Recursively reads a CSS file and flattens @import directives. Each imported file
     * becomes a separate entry in the list (imports first, then the file's own rules).
     * This preserves correct source attribution per file.
     */
    private void flattenImports(File cssFile, File htmlBaseDir, List<CssFileContent> result, java.util.Set<String> visited)
            throws java.io.IOException {
        String canonicalPath = cssFile.getCanonicalPath();
        if (!visited.add(canonicalPath)) {
            return; // circular import
        }

        String content = java.nio.file.Files.readString(cssFile.toPath());
        File cssDir = cssFile.getParentFile();

        // Find and process @import statements (they must appear before other rules)
        java.util.regex.Matcher importMatcher = CSS_IMPORT_PATTERN.matcher(content);
        StringBuilder ownContent = new StringBuilder();
        List<String[]> remoteImports = new ArrayList<>();
        int lastEnd = 0;

        int pos = 0;
        while (importMatcher.find(pos)) {
            // Only process @imports that appear before non-whitespace/comment content
            String between = content.substring(lastEnd, importMatcher.start())
                .replaceAll("(?s)/\\*.*?\\*/", "")          // comments
                .replaceAll("(?i)@charset\\s+[^;]*;", "")      // @charset
                .trim();
            if (!between.isEmpty()) {
                // Past the @import section — stop processing imports
                break;
            }

            // Find where the statement really ends, as a browser would: the first ';' outside
            // strings and parentheses (a ';' inside a quoted url does not count)
            int statementEnd = importStatementEnd(content, importMatcher.start() + "@import".length());
            String importPath = importMatcher.group(1) != null ? importMatcher.group(1) : importMatcher.group(2);
            String rest = content.substring(Math.min(importMatcher.end(), statementEnd), statementEnd).strip();
            if (rest.endsWith(";")) rest = rest.substring(0, rest.length() - 1).strip();
            lastEnd = statementEnd;
            pos = statementEnd;

            if (rest.toLowerCase().contains("@import") || rest.contains("{")) {
                // Malformed, e.g. a missing ';' runs into the next @import. Browsers ignore
                // the whole statement, so the preview does too.
                System.err.println("LayoutLynx: ignoring malformed @import in " + cssFile.getName()
                    + " (missing ';'?): " + content.substring(importMatcher.start(), statementEnd).strip());
                continue;
            }

            File mirrored = com.glowingcat.site.RemoteSite.isMirror(cssDir)
                ? com.glowingcat.site.RemoteSite.resolve(cssDir, importPath, com.glowingcat.site.RemoteSite.Kind.CSS) : null;
            if (mirrored != null && mirrored.isFile()) {
                // A stylesheet of a downloaded page, from the same host
                flattenImports(mirrored, htmlBaseDir, result, visited);
                continue;
            }
            if (isRemoteUrl(importPath)) {
                // Web fonts and other remote stylesheets. They are loaded through a non-blocking
                // <link> (see inlineExternalStyles): a render-blocking @import would leave the
                // preview blank until the network answers, on every reload.
                remoteImports.add(new String[] {importPath.strip(), rest});
                continue;
            }
            importPath = importPath.replaceAll("\\?.*$", "");
            File importedFile = new File(cssDir, importPath);

            if (importedFile.isFile()) {
                // Recursively flatten the imported file (added before this file's rules)
                flattenImports(importedFile, htmlBaseDir, result, visited);
            }
        }

        // The remaining content (after @imports are stripped) is this file's own rules
        String ownRules = content.substring(lastEnd);
        // Also strip any remaining @import lines that we processed
        ownRules = CSS_IMPORT_PATTERN.matcher(ownRules).replaceAll("");
        ownRules = rewriteRelativeUrls(ownRules, cssDir, htmlBaseDir);
        if (!ownRules.trim().isEmpty() || !remoteImports.isEmpty()) {
            // Compute relative path from the HTML base directory
            String relativePath = htmlBaseDir.toPath().relativize(cssFile.toPath()).toString();
            result.add(new CssFileContent(relativePath, ownRules, remoteImports));
        }
    }

    /**
     * Validates CSS declarations and selectors against the preview's browser engine.
     * Runs asynchronously on the JavaFX thread and delivers the result on the Swing thread.
     * For each declaration the result holds 0 (valid), 1 (invalid value) or 2 (unknown property);
     * for each selector, 0 (valid) or 1 (invalid). The callback receives null if the engine
     * is unavailable.
     */
    public void validateCss(List<String[]> declarations, List<String> selectors,
                            java.util.function.BiConsumer<int[], int[]> callback) {
        StringBuilder js = new StringBuilder("(function(d,s){var r='';for(var i=0;i<d.length;i+=2){var v=0;"
            + "try{if(!CSS.supports(d[i],d[i+1])){v=CSS.supports(d[i],'inherit')?1:2;}}catch(e){}r+=v;}"
            + "r+='|';var f=document.createDocumentFragment();for(var j=0;j<s.length;j++){var ok=1;"
            + "try{f.querySelector(s[j]);}catch(e){ok=0;}r+=ok?'0':'1';}return r;})([");
        boolean first = true;
        for (String[] decl : declarations) {
            if (!first) js.append(',');
            js.append(jsString(decl[0])).append(',').append(jsString(decl[1]));
            first = false;
        }
        js.append("],[");
        first = true;
        for (String sel : selectors) {
            if (!first) js.append(',');
            js.append(jsString(sel));
            first = false;
        }
        js.append("])");
        String script = js.toString();

        Platform.runLater(() -> {
            int[] declResults = null, selResults = null;
            try {
                if (webEngine != null) {
                    Object out = webEngine.executeScript(script);
                    String[] parts = String.valueOf(out).split("\\|", -1);
                    if (parts.length == 2 && parts[0].length() == declarations.size()
                            && parts[1].length() == selectors.size()) {
                        declResults = new int[declarations.size()];
                        for (int k = 0; k < declResults.length; k++) declResults[k] = parts[0].charAt(k) - '0';
                        selResults = new int[selectors.size()];
                        for (int k = 0; k < selResults.length; k++) selResults[k] = parts[1].charAt(k) - '0';
                    }
                }
            } catch (Exception e) {
                declResults = null;
                selResults = null;
            }
            final int[] dr = declResults, sr = selResults;
            SwingUtilities.invokeLater(() -> callback.accept(dr, sr));
        });
    }

    /** Encodes a Java string as a JavaScript string literal. */
    private static String jsString(String value) {
        StringBuilder sb = new StringBuilder("'");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\'' -> sb.append("\\'");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\u2028' -> sb.append("\\u2028");
                case '\u2029' -> sb.append("\\u2029");
                case '<' -> sb.append("\\x3c");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\x%02x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.append('\'').toString();
    }

    /**
     * Loads a URL directly in the preview.
     */
    public void loadUrl(String url) {
        Platform.runLater(() -> {
            if (webEngine != null) {
                webEngine.load(url);
            }
        });
    }

    // ---- Inner types ----

    /** Holds a single style property with its value and source information. */
    private record StyleEntry(String name, String value, String source) {}
}
