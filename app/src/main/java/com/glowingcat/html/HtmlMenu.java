/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import com.glowingcat.JsBeautifyFormatter;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;

import javax.swing.*;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** The HTML menu: editing and inserting tags, document settings, checks, utilities, tidy and preview. */
public final class HtmlMenu {

    /** What the menu needs from the editor window. */
    public interface Host {
        /** The text area of the active tab, or null when there is none. */
        RSyntaxTextArea textArea();

        Frame frame();

        /** The file of the active tab, or null if it has not been saved. */
        File file();

        /** One level of indentation: spaces or a tab. */
        String indentUnit();

        /** Runs the editor's existing syntax check. */
        void checkSyntax();

        /** Runs the editor's existing Tidy dialog. */
        void format();

        /** Whether Check Syntax also flags end tags that HTML lets you leave out. */
        boolean isStrictSyntaxCheck();

        void setStrictSyntaxCheck(boolean strict);
    }

    private final Host host;
    private final JMenu menu = new JMenu("HTML");
    private final List<File> previewTempFiles = new ArrayList<>();

    public HtmlMenu(Host host) {
        this.host = host;
        build();
    }

    public JMenu menu() {
        return menu;
    }

    // ================================================================ construction

    /** Cmd on macOS, Ctrl elsewhere. */
    private static final int MASK = menuMask();
    /** Cmd+Option on macOS, Ctrl+Alt elsewhere. */
    private static final int ALT_MASK = MASK | InputEvent.ALT_DOWN_MASK;

    private static int menuMask() {
        try {
            return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        } catch (HeadlessException e) {
            return InputEvent.CTRL_DOWN_MASK; // tests run without a display
        }
    }

    /** Makes the menu's shortcuts work from the given editor even when the menu bar does not get the key. */
    public void bindShortcuts(JComponent editor) {
        InputMap in = editor.getInputMap(JComponent.WHEN_FOCUSED);
        ActionMap actions = editor.getActionMap();
        bindShortcuts(menu, in, actions);
    }

    private static void bindShortcuts(JMenu m, InputMap in, ActionMap actions) {
        for (int i = 0; i < m.getItemCount(); i++) {
            JMenuItem item = m.getItem(i);
            if (item == null) continue;
            if (item instanceof JMenu sub) {
                bindShortcuts(sub, in, actions);
            } else if (item.getAccelerator() != null) {
                String name = "html-menu-" + item.getAccelerator();
                actions.put(name, new AbstractAction() {
                    @Override public void actionPerformed(java.awt.event.ActionEvent e) { item.doClick(0); }
                });
                in.put(item.getAccelerator(), name);
            }
        }
    }

    private static void key(JMenuItem item, int keyCode, int modifiers) {
        item.setAccelerator(KeyStroke.getKeyStroke(keyCode, modifiers));
    }

    private void build() {
        add(menu, "Edit Tag...", this::editTag)
                .setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_E, MASK));
        add(menu, "Close Current Tag", this::closeCurrentTag)
                .setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_SLASH, MASK));
        add(menu, "Balance Tags", this::balanceTags)
                .setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_SLASH, ALT_MASK | InputEvent.SHIFT_DOWN_MASK));
        key(add(menu, "Remove Tag", this::removeTag), KeyEvent.VK_SLASH, ALT_MASK);
        menu.addSeparator();
        menu.add(docTypeMenu());
        menu.add(charsetMenu());
        menu.add(headMenu());
        menu.add(blockMenu());
        menu.add(listsMenu());
        menu.add(tablesMenu());
        menu.add(formsMenu());
        menu.add(inlineMenu());
        menu.add(phraseMenu());
        menu.add(fontStyleMenu());
        menu.add(framesMenu());
        menu.addSeparator();
        menu.add(checkMenu());
        menu.add(utilitiesMenu());
        menu.add(tidyMenu());
        menu.add(previewMenu());

        // The menu works on HTML documents only
        menu.addMenuListener(new MenuListener() {
            @Override
            public void menuSelected(MenuEvent e) {
                RSyntaxTextArea a = host.textArea();
                setEnabledDeep(menu, a != null && SyntaxConstants.SYNTAX_STYLE_HTML.equals(a.getSyntaxEditingStyle()));
            }

            @Override public void menuDeselected(MenuEvent e) {}
            @Override public void menuCanceled(MenuEvent e) {}
        });
    }

    private static void setEnabledDeep(JMenu m, boolean on) {
        for (int i = 0; i < m.getItemCount(); i++) {
            JMenuItem item = m.getItem(i);
            if (item == null) continue;
            item.setEnabled(on);
            if (item instanceof JMenu sub) setEnabledDeep(sub, on);
        }
    }

    private static JMenuItem add(JMenu parent, String label, Runnable action) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(e -> action.run());
        parent.add(item);
        return item;
    }

    /** A menu item that inserts an element; labels ending in "..." open the attribute dialog first. */
    private JMenuItem tag(JMenu parent, String label, String tag) {
        boolean dialog = label.endsWith("...") || label.endsWith("..");
        return add(parent, label, () -> insertTag(tag, dialog, false));
    }

    private void headTag(JMenu parent, String label, String tag) {
        boolean dialog = label.endsWith("...");
        add(parent, label, () -> insertTag(tag, dialog, true));
    }

    // ---------------------------------------------------------------- submenus

    private JMenu docTypeMenu() {
        JMenu m = new JMenu("Document Type");
        ButtonGroup group = new ButtonGroup();
        Map<HtmlDocument.DocType, JRadioButtonMenuItem> items = new LinkedHashMap<>();
        for (HtmlDocument.DocType t : HtmlDocument.DocType.values()) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(t.label);
            item.addActionListener(e -> setDocType(t));
            group.add(item);
            m.add(item);
            items.put(t, item);
        }
        m.addMenuListener(refresher(() -> {
            RSyntaxTextArea a = host.textArea();
            HtmlDocument.DocType current = a == null ? null : HtmlDocument.detectDocType(a.getText());
            group.clearSelection();
            if (current != null) items.get(current).setSelected(true);
        }));
        return m;
    }

    private JMenu charsetMenu() {
        JMenu m = new JMenu("Character Set");
        ButtonGroup group = new ButtonGroup();
        Map<String, JRadioButtonMenuItem> items = new LinkedHashMap<>();
        for (HtmlDocument.Charset c : HtmlDocument.CHARSETS) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(c.label());
            item.addActionListener(e -> setCharset(c));
            group.add(item);
            m.add(item);
            items.put(c.value().toLowerCase(java.util.Locale.ROOT), item);
        }
        m.addMenuListener(refresher(() -> {
            RSyntaxTextArea a = host.textArea();
            String current = a == null ? null : HtmlDocument.detectCharset(a.getText());
            group.clearSelection();
            if (current != null && items.containsKey(current.toLowerCase(java.util.Locale.ROOT))) {
                items.get(current.toLowerCase(java.util.Locale.ROOT)).setSelected(true);
            }
        }));
        return m;
    }

    private JMenu headMenu() {
        JMenu m = new JMenu("Head Elements");
        headTag(m, "Title...", "title");
        headTag(m, "Base...", "base");
        headTag(m, "Link...", "link");
        headTag(m, "Meta...", "meta");
        headTag(m, "Script...", "script");
        headTag(m, "NoScript", "noscript");
        headTag(m, "Style...", "style");
        return m;
    }

    private JMenu blockMenu() {
        JMenu m = new JMenu("Block Elements");
        key(tag(m, "Paragraph...", "p"), KeyEvent.VK_P, ALT_MASK);
        key(tag(m, "Div...", "div"), KeyEvent.VK_D, ALT_MASK);
        tag(m, "Horizontal Rule...", "hr");
        for (int h = 1; h <= 6; h++) key(tag(m, "H" + h, "h" + h), KeyEvent.VK_0 + h, ALT_MASK);
        tag(m, "Address...", "address");
        key(tag(m, "Blockquote", "blockquote"), KeyEvent.VK_B, ALT_MASK);
        key(tag(m, "Center", "center"), KeyEvent.VK_C, ALT_MASK);
        tag(m, "Deleted Text", "del");
        tag(m, "Inserted Text", "ins");
        key(tag(m, "Pre", "pre"), KeyEvent.VK_R, ALT_MASK);
        return m;
    }

    private JMenu listsMenu() {
        JMenu m = new JMenu("Lists");
        key(add(m, "Ordered", () -> insertList("ol")), KeyEvent.VK_O, ALT_MASK);
        key(add(m, "Unordered", () -> insertList("ul")), KeyEvent.VK_U, ALT_MASK);
        add(m, "Definition", () -> insertList("dl"));
        add(m, "Menu", () -> insertList("menu"));
        add(m, "Directory", () -> insertList("dir"));
        m.addSeparator();
        add(m, "List Item", () -> insertTag("li", false, false));
        key(add(m, "List Items", this::insertListItems), KeyEvent.VK_L, ALT_MASK);
        return m;
    }

    private JMenu tablesMenu() {
        JMenu m = new JMenu("Tables");
        tag(m, "Table...", "table");
        tag(m, "Row...", "tr");
        tag(m, "TD...", "td");
        tag(m, "TH...", "th");
        tag(m, "Caption...", "caption");
        tag(m, "ColGroup...", "colgroup");
        tag(m, "Col...", "col");
        tag(m, "THead...", "thead");
        tag(m, "TBody...", "tbody");
        tag(m, "TFoot...", "tfoot");
        m.addSeparator();
        add(m, "Create Table Shell...", this::createTableShell);
        add(m, "Convert to Table...", this::convertToTable);
        return m;
    }

    private JMenu formsMenu() {
        JMenu m = new JMenu("Forms");
        tag(m, "Form...", "form");
        tag(m, "Button...", "button");
        tag(m, "Field Set", "fieldset");
        tag(m, "Legend...", "legend");
        tag(m, "Label...", "label");
        tag(m, "Input...", "input");
        tag(m, "Select...", "select");
        tag(m, "Option Group...", "optgroup");
        tag(m, "Option...", "option");
        tag(m, "TextArea...", "textarea");
        return m;
    }

    private JMenu inlineMenu() {
        JMenu m = new JMenu("Inline");
        key(tag(m, "Anchor...", "a"), KeyEvent.VK_A, ALT_MASK);
        key(tag(m, "Image...", "img"), KeyEvent.VK_I, ALT_MASK);
        tag(m, "Object...", "object");
        tag(m, "Script...", "script");
        tag(m, "Map...", "map");
        tag(m, "Area...", "area");
        key(tag(m, "Break...", "br"), KeyEvent.VK_ENTER, ALT_MASK);
        tag(m, "Font...", "font");
        tag(m, "Base Font...", "basefont");
        tag(m, "Bidirectional Override...", "bdo");
        tag(m, "Quotation", "q");
        key(tag(m, "Span...", "span"), KeyEvent.VK_S, ALT_MASK);
        tag(m, "Superscript", "sup");
        tag(m, "Subscript", "sub");
        return m;
    }

    private JMenu phraseMenu() {
        JMenu m = new JMenu("Phrase Elements");
        tag(m, "Abbreviation", "abbr");
        tag(m, "Acronym", "acronym");
        tag(m, "Citation", "cite");
        key(tag(m, "Computer Code", "code"), KeyEvent.VK_C, ALT_MASK | InputEvent.SHIFT_DOWN_MASK);
        tag(m, "Defined Term", "dfn");
        tag(m, "Deleted Text...", "del");
        key(tag(m, "Emphasis", "em"), KeyEvent.VK_M, ALT_MASK);
        tag(m, "Inserted Text...", "ins");
        tag(m, "Input Text", "kbd");
        tag(m, "Sample Output", "samp");
        key(tag(m, "Strong Emphasis", "strong"), KeyEvent.VK_M, ALT_MASK | InputEvent.SHIFT_DOWN_MASK);
        tag(m, "Variable", "var");
        return m;
    }

    private JMenu fontStyleMenu() {
        JMenu m = new JMenu("Font Style Elements");
        tag(m, "Big", "big");
        tag(m, "Small", "small");
        tag(m, "Bold", "b");
        tag(m, "Italic", "i");
        add(m, "Strike-through", () -> {
            RSyntaxTextArea a = host.textArea();
            HtmlDocument.DocType t = a == null ? null : HtmlDocument.detectDocType(a.getText());
            // <strike> is the HTML 4 element; HTML 5 documents get <s>
            insertTag(t == null || t == HtmlDocument.DocType.HTML5 ? "s" : "strike", false, false);
        });
        tag(m, "Teletype Text", "tt");
        tag(m, "Underline", "u");
        return m;
    }

    private JMenu framesMenu() {
        JMenu m = new JMenu("Frames");
        tag(m, "Frameset...", "frameset");
        tag(m, "Frames...", "frame");
        tag(m, "No Frames", "noframes");
        return m;
    }

    private JMenu checkMenu() {
        JMenu m = new JMenu("Check");
        add(m, "Document Syntax", host::checkSyntax);
        add(m, "Document Links", this::checkLinks);
        add(m, "Check Accessibility", this::checkAccessibility);
        m.addSeparator();
        JCheckBoxMenuItem strict = new JCheckBoxMenuItem("Strict Check Syntax", host.isStrictSyntaxCheck());
        strict.setToolTipText("Also warn about end tags that HTML lets you leave out, such as </p> and </li>");
        strict.addActionListener(e -> host.setStrictSyntaxCheck(strict.isSelected()));
        m.add(strict);
        // Another window may have changed the setting
        m.addMenuListener(refresher(() -> strict.setSelected(host.isStrictSyntaxCheck())));
        return m;
    }

    private JMenu utilitiesMenu() {
        JMenu m = new JMenu("Utilities");
        add(m, "Convert Text to HTML...", this::convertTextToHtml);
        add(m, "Convert HTML to Text...", this::convertHtmlToText);
        add(m, "Convert tags to Uppercase", () -> convertTagCase(true));
        add(m, "Convert tags to Lowercase", () -> convertTagCase(false));
        return m;
    }

    private JMenu tidyMenu() {
        JMenu m = new JMenu("Tidy");
        add(m, "Clean Document...", this::cleanDocument);
        add(m, "Reflow Document...", host::format);
        return m;
    }

    private JMenu previewMenu() {
        JMenu m = new JMenu("Preview");
        m.addMenuListener(new MenuListener() {
            @Override
            public void menuSelected(MenuEvent e) {
                m.removeAll();
                List<Browsers.Browser> installed = Browsers.installed();
                List<Browsers.Browser> running = Browsers.running(installed);
                JMenuItem all = add(m, "All Running Browsers", () -> preview(running));
                all.setEnabled(!running.isEmpty());
                m.addSeparator();
                if (installed.isEmpty()) {
                    JMenuItem none = new JMenuItem("No browsers found");
                    none.setEnabled(false);
                    m.add(none);
                }
                for (Browsers.Browser b : installed) add(m, b.name(), () -> preview(List.of(b)));
            }

            @Override public void menuDeselected(MenuEvent e) {}
            @Override public void menuCanceled(MenuEvent e) {}
        });
        // Give the submenu something to show before it is first opened
        add(m, "All Running Browsers", () -> {});
        return m;
    }

    private static MenuListener refresher(Runnable r) {
        return new MenuListener() {
            @Override public void menuSelected(MenuEvent e) { r.run(); }
            @Override public void menuDeselected(MenuEvent e) {}
            @Override public void menuCanceled(MenuEvent e) {}
        };
    }

    // ================================================================ editing helpers

    /** The HTML text area to act on. A shortcut pressed in a CSS or JavaScript tab beeps and does nothing. */
    private RSyntaxTextArea area() {
        RSyntaxTextArea a = host.textArea();
        if (a == null || !SyntaxConstants.SYNTAX_STYLE_HTML.equals(a.getSyntaxEditingStyle())) {
            Toolkit.getDefaultToolkit().beep();
            return null;
        }
        return a;
    }

    private void info(String title, String message) {
        JOptionPane.showMessageDialog(host.frame(), message, title, JOptionPane.INFORMATION_MESSAGE);
    }

    private static String selected(RSyntaxTextArea a) {
        String s = a.getSelectedText();
        return s == null ? "" : s;
    }

    private File baseDir() {
        File f = host.file();
        return f == null ? null : f.getAbsoluteFile().getParentFile();
    }

    /** Applies an edit as one undoable change and puts the caret where the edit says. */
    private void apply(RSyntaxTextArea a, HtmlEdit.Edit e) {
        a.beginAtomicEdit();
        try {
            a.replaceRange(e.text(), e.offset(), e.offset() + e.length());
        } finally {
            a.endAtomicEdit();
        }
        a.setCaretPosition(e.offset() + e.caret());
        if (e.selectLength() > 0) a.moveCaretPosition(e.offset() + e.caret() + e.selectLength());
        a.requestFocusInWindow();
    }

    /** Replaces the whole text by changing only the part that differs, so undo and the caret stay sensible. */
    private void applyText(RSyntaxTextArea a, String newText) {
        String old = a.getText();
        if (old.equals(newText)) return;
        int prefix = 0;
        int max = Math.min(old.length(), newText.length());
        while (prefix < max && old.charAt(prefix) == newText.charAt(prefix)) prefix++;
        int suffix = 0;
        while (suffix < max - prefix && old.charAt(old.length() - 1 - suffix) == newText.charAt(newText.length() - 1 - suffix)) suffix++;
        int caret = a.getCaretPosition();
        a.beginAtomicEdit();
        try {
            a.replaceRange(newText.substring(prefix, newText.length() - suffix), prefix, old.length() - suffix);
        } finally {
            a.endAtomicEdit();
        }
        a.setCaretPosition(Math.min(caret, newText.length()));
        a.requestFocusInWindow();
    }

    // ================================================================ tag commands

    private void editTag() {
        RSyntaxTextArea a = area();
        if (a == null) return;
        String text = a.getText();
        HtmlScanner.Tag t = HtmlEdit.tagToEdit(text, a.getSelectionStart());
        if (t == null) {
            info("Edit Tag", "Put the caret inside a tag, or inside an element, to edit its start tag.");
            return;
        }
        String original = text.substring(t.start(), t.end());
        String rawName = original.substring(1, 1 + t.name().length());
        Map<String, String> attrs = HtmlScanner.attributes(original);
        HtmlScanner.Tag start = t;
        TagDialog.Result r = TagDialog.show(host.frame(), HtmlSpecs.get(t.name()), attrs, "", baseDir());
        if (r == null) return;
        String updated = HtmlEdit.openTag(rawName, r.attributes(), HtmlDocument.isXhtml(text));
        if (original.endsWith("/>") && !updated.endsWith("/>")) updated = updated.substring(0, updated.length() - 1) + " />";
        apply(a, new HtmlEdit.Edit(start.start(), start.end() - start.start(), updated, updated.length()));
    }

    private void closeCurrentTag() {
        RSyntaxTextArea a = area();
        if (a == null) return;
        String close = HtmlEdit.closeTagAt(a.getText(), a.getCaretPosition());
        if (close == null) {
            info("Close Current Tag", "No tag is open at the caret.");
            return;
        }
        apply(a, new HtmlEdit.Edit(a.getSelectionStart(), a.getSelectionEnd() - a.getSelectionStart(), close, close.length()));
    }

    private void removeTag() {
        RSyntaxTextArea a = area();
        if (a == null) return;
        HtmlEdit.Edit e = HtmlEdit.removeTag(a.getText(), a.getSelectionStart(), a.getSelectionEnd());
        if (e == null) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        apply(a, e);
    }

    private void balanceTags() {
        RSyntaxTextArea a = area();
        if (a == null) return;
        String text = a.getText();
        int[] r = HtmlEdit.balanceRange(text, a.getSelectionStart(), a.getSelectionEnd());
        if (r != null) {
            a.setCaretPosition(r[0]);
            a.moveCaretPosition(r[1]);
            a.requestFocusInWindow();
            return;
        }
        List<int[]> problems = HtmlEdit.unbalanced(text);
        if (problems.isEmpty()) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }
        List<HtmlChecks.Issue> issues = new ArrayList<>();
        for (int[] p : problems) {
            String tag = text.substring(p[0], p[1]);
            issues.add(new HtmlChecks.Issue(p[0], tag.startsWith("</") ? tag + " has no start tag" : tag + " has no end tag"));
        }
        issues.sort((x, y) -> Integer.compare(x.offset(), y.offset()));
        ReportDialog.show(host.frame(), "Balance Tags", "The tags are not balanced.", issues, text, a);
    }

    /** Inserts an element at the selection, asking for its attributes first when {@code dialog} is true. */
    private void insertTag(String tag, boolean dialog, boolean head) {
        RSyntaxTextArea a = area();
        if (a == null) return;
        String text = a.getText();
        int s = a.getSelectionStart();
        int e = a.getSelectionEnd();
        String sel = selected(a);
        boolean xhtml = HtmlDocument.isXhtml(text);
        HtmlSpecs.Spec spec = HtmlSpecs.get(tag);

        Map<String, String> attrs = new LinkedHashMap<>();
        String content = "";
        String wrapped = sel;
        if (dialog) {
            // With a selection the element wraps it exactly as it is: the text is not put in the
            // dialog, where it could be large and would lose its line breaks
            TagDialog.Result r = TagDialog.show(host.frame(), spec, null, sel.isEmpty() ? "" : null, baseDir());
            if (r == null) return;
            attrs = r.attributes();
            content = r.content();
        }
        HtmlEdit.Edit edit = HtmlEdit.element(tag, attrs, content, wrapped, s, e, xhtml);
        if (head && sel.isEmpty()) {
            HtmlEdit.Edit inHead = HtmlEdit.insertInHead(text, edit.text(), edit.caret(), host.indentUnit(), s);
            if (inHead != null) edit = inHead;
        }
        apply(a, edit);
    }

    private void insertList(String tag) {
        RSyntaxTextArea a = area();
        if (a == null) return;
        String text = a.getText();
        int s = a.getSelectionStart();
        String sel = selected(a);
        String unit = host.indentUnit();
        String block = tag.equals("dl") ? HtmlEdit.definitionList(sel, unit) : HtmlEdit.list(tag, sel, unit);
        String indent = HtmlEdit.lineIndent(text, s);
        String placed = HtmlEdit.indentFollowingLines(block, indent);
        int caret = placed.length();
        if (sel.isBlank()) {
            String firstItem = tag.equals("dl") ? "<dt>" : "<li>";
            caret = placed.indexOf(firstItem) + firstItem.length();
        }
        apply(a, new HtmlEdit.Edit(s, a.getSelectionEnd() - s, placed, caret));
    }

    private void insertListItems() {
        RSyntaxTextArea a = area();
        if (a == null) return;
        String text = a.getText();
        int s = a.getSelectionStart();
        String sel = selected(a);
        String placed = HtmlEdit.indentFollowingLines(HtmlEdit.listItems(sel), HtmlEdit.lineIndent(text, s));
        int caret = sel.isBlank() ? "<li>".length() : placed.length();
        apply(a, new HtmlEdit.Edit(s, a.getSelectionEnd() - s, placed, caret));
    }

    // ================================================================ tables

    private void createTableShell() {
        RSyntaxTextArea a = area();
        if (a == null) return;
        FormDialog d = new FormDialog(host.frame(), "Create Table Shell", "Insert");
        JSpinner rows = d.addNumber("Rows:", 3, 1, 200);
        JSpinner cols = d.addNumber("Columns:", 3, 1, 50);
        JCheckBox header = d.addCheck("Header row (thead with th cells)", true);
        JCheckBox footer = d.addCheck("Footer row (tfoot)", false);
        JTextField caption = d.addText("Caption:", "");
        JTextField border = d.addText("Border:", "");
        JTextField width = d.addText("Width:", "");
        JTextField cssClass = d.addText("Class:", "");
        JTextField id = d.addText("ID:", "");
        if (!d.showDialog()) return;
        String text = a.getText();
        HtmlTables.Options o = new HtmlTables.Options(header.isSelected(), footer.isSelected(), caption.getText(),
                border.getText(), width.getText(), cssClass.getText(), id.getText(), HtmlDocument.isXhtml(text));
        HtmlTables.Built b = HtmlTables.shell((Integer) rows.getValue(), (Integer) cols.getValue(), o, host.indentUnit());
        placeBlock(a, b);
    }

    private void convertToTable() {
        RSyntaxTextArea a = area();
        if (a == null) return;
        String sel = selected(a);
        if (sel.isBlank()) {
            info("Convert to Table", "Select the lines of text to convert. Each line becomes a row.");
            return;
        }
        FormDialog d = new FormDialog(host.frame(), "Convert to Table", "Convert");
        String[] names = {"Tab", "Comma", "Semicolon", "Vertical bar (|)", "Two or more spaces", "Other"};
        JComboBox<String> delimiter = d.addChoice("Columns separated by:", List.of(names),
                sel.contains("\t") ? names[0] : sel.contains(",") ? names[1] : sel.contains(";") ? names[2]
                        : sel.contains("|") ? names[3] : names[4], false);
        JTextField other = d.addText("Other separator:", "");
        JCheckBox header = d.addCheck("First row is a header", true);
        JTextField caption = d.addText("Caption:", "");
        JTextField border = d.addText("Border:", "");
        JTextField width = d.addText("Width:", "");
        JTextField cssClass = d.addText("Class:", "");
        if (!d.showDialog()) return;
        HtmlTables.Delimiter[] kinds = {HtmlTables.Delimiter.TAB, HtmlTables.Delimiter.COMMA, HtmlTables.Delimiter.SEMICOLON,
                HtmlTables.Delimiter.PIPE, HtmlTables.Delimiter.SPACES, HtmlTables.Delimiter.CUSTOM};
        HtmlTables.Options o = new HtmlTables.Options(false, false, caption.getText(), border.getText(), width.getText(),
                cssClass.getText(), "", HtmlDocument.isXhtml(a.getText()));
        HtmlTables.Built b = HtmlTables.fromText(sel, kinds[delimiter.getSelectedIndex()], other.getText(),
                header.isSelected(), o, host.indentUnit());
        placeBlock(a, b);
    }

    private void placeBlock(RSyntaxTextArea a, HtmlTables.Built b) {
        String text = a.getText();
        int s = a.getSelectionStart();
        String indent = HtmlEdit.lineIndent(text, s);
        String placed = HtmlEdit.indentFollowingLines(b.text(), indent);
        int caret = HtmlEdit.indentFollowingLines(b.text().substring(0, b.caret()), indent).length();
        apply(a, new HtmlEdit.Edit(s, a.getSelectionEnd() - s, placed, caret));
    }

    // ================================================================ document settings

    private void setDocType(HtmlDocument.DocType type) {
        RSyntaxTextArea a = area();
        if (a == null) return;
        applyText(a, HtmlDocument.setDocType(a.getText(), type));
    }

    private void setCharset(HtmlDocument.Charset charset) {
        RSyntaxTextArea a = area();
        if (a == null) return;
        String updated = HtmlDocument.setCharset(a.getText(), charset.value(), host.indentUnit());
        if (updated == null) {
            info("Character Set", "The document has no <head> element. Add one, then choose the character set again.");
            return;
        }
        applyText(a, updated);
    }

    // ================================================================ checks

    private void checkLinks() {
        RSyntaxTextArea a = area();
        if (a == null) return;
        String text = a.getText();
        List<HtmlChecks.Link> links = HtmlChecks.links(text);
        if (links.isEmpty()) {
            info("Check Links", "The document has no links.");
            return;
        }
        File base = baseDir();
        List<HtmlChecks.Issue> issues = new ArrayList<>(HtmlChecks.localLinkIssues(text, base));
        int remote = LinkChecker.remoteCount(links);
        String note = base == null ? " Relative file links were not checked because the document has not been saved." : "";
        if (remote == 0) {
            finishLinkCheck(a, text, links.size(), 0, issues, note);
            return;
        }
        int choice = JOptionPane.showConfirmDialog(host.frame(),
                "Check the " + remote + " web link" + (remote == 1 ? "" : "s") + " over the network too?\n"
                        + "Links to files and to places in this document are checked either way.",
                "Check Links", JOptionPane.YES_NO_OPTION);
        if (choice != JOptionPane.YES_OPTION) {
            finishLinkCheck(a, text, links.size(), 0, issues, note + " Web links were not checked.");
            return;
        }

        AtomicBoolean cancelled = new AtomicBoolean();
        JDialog progress = new JDialog(host.frame(), "Checking Links", false);
        JProgressBar bar = new JProgressBar(0, remote);
        bar.setStringPainted(true);
        JButton cancel = new JButton("Cancel");
        cancel.addActionListener(e -> cancelled.set(true));
        JPanel p = new JPanel(new BorderLayout(8, 8));
        p.setBorder(BorderFactory.createEmptyBorder(14, 14, 10, 14));
        p.add(new JLabel("Checking web links..."), BorderLayout.NORTH);
        p.add(bar, BorderLayout.CENTER);
        p.add(cancel, BorderLayout.SOUTH);
        progress.setContentPane(p);
        progress.setSize(340, 150);
        progress.setLocationRelativeTo(host.frame());
        progress.setVisible(true);

        new SwingWorker<List<HtmlChecks.Issue>, Void>() {
            @Override
            protected List<HtmlChecks.Issue> doInBackground() {
                return LinkChecker.checkAll(links, cancelled, n -> SwingUtilities.invokeLater(() -> bar.setValue(n)));
            }

            @Override
            protected void done() {
                progress.dispose();
                try {
                    issues.addAll(get());
                } catch (Exception ex) {
                    issues.add(new HtmlChecks.Issue(0, "The web link check failed: " + ex.getMessage()));
                }
                issues.sort((x, y) -> Integer.compare(x.offset(), y.offset()));
                finishLinkCheck(a, text, links.size(), cancelled.get() ? -1 : remote, issues, note);
            }
        }.execute();
    }

    private void finishLinkCheck(RSyntaxTextArea a, String text, int total, int remoteChecked, List<HtmlChecks.Issue> issues, String note) {
        issues.sort((x, y) -> Integer.compare(x.offset(), y.offset()));
        String scope = remoteChecked < 0 ? " (cancelled; web links may be incomplete)" : "";
        if (issues.isEmpty()) {
            info("Check Links", "No broken links found among " + total + " link" + (total == 1 ? "" : "s") + "." + scope + note);
            return;
        }
        ReportDialog.show(host.frame(), "Check Links", issues.size() + " problem" + (issues.size() == 1 ? "" : "s")
                + " in " + total + " links." + scope + note, issues, text, a);
    }

    private void checkAccessibility() {
        RSyntaxTextArea a = area();
        if (a == null) return;
        String text = a.getText();
        List<HtmlChecks.Issue> issues = HtmlChecks.accessibility(text);
        if (issues.isEmpty()) {
            info("Check Accessibility", "No problems found. These checks cover the common ones and do not replace testing with a screen reader.");
            return;
        }
        ReportDialog.show(host.frame(), "Check Accessibility", issues.size() + " possible problem" + (issues.size() == 1 ? "" : "s") + ".",
                issues, text, a);
    }

    // ================================================================ utilities

    private void convertTagCase(boolean upper) {
        RSyntaxTextArea a = area();
        if (a == null) return;
        String sel = selected(a);
        if (sel.isEmpty()) {
            applyText(a, HtmlEdit.convertTagCase(a.getText(), upper));
        } else {
            String converted = HtmlEdit.convertTagCase(sel, upper);
            apply(a, new HtmlEdit.Edit(a.getSelectionStart(), sel.length(), converted, converted.length(), 0));
        }
    }

    private void convertTextToHtml() {
        RSyntaxTextArea a = area();
        if (a == null) return;
        FormDialog d = new FormDialog(host.frame(), "Convert Text to HTML", "Convert");
        d.addNote("Converts the selection, or the whole document when nothing is selected.");
        JCheckBox paragraphs = d.addCheck("Blank lines separate paragraphs (<p>)", true);
        JCheckBox breaks = d.addCheck("Line breaks become <br>", true);
        JCheckBox links = d.addCheck("Make web addresses into links", false);
        JCheckBox numeric = d.addCheck("Write non-ASCII characters as entities (named when there is one, otherwise hex)", false);
        if (!d.showDialog()) return;
        String sel = selected(a);
        String source = sel.isEmpty() ? a.getText() : sel;
        String html = HtmlText.textToHtml(source, new HtmlText.ToHtmlOptions(paragraphs.isSelected(), breaks.isSelected(),
                links.isSelected(), numeric.isSelected(), HtmlDocument.isXhtml(a.getText())));
        if (sel.isEmpty()) applyText(a, html);
        else apply(a, new HtmlEdit.Edit(a.getSelectionStart(), sel.length(), html, html.length()));
    }

    private void convertHtmlToText() {
        RSyntaxTextArea a = area();
        if (a == null) return;
        FormDialog d = new FormDialog(host.frame(), "Convert HTML to Text", "Convert");
        d.addNote("Converts the selection, or the whole document when nothing is selected.");
        JCheckBox urls = d.addCheck("Keep link addresses, as: text (address)", true);
        JComboBox<String> result = d.addChoice("Result:", List.of("Replace the text", "Copy to the clipboard"), "Replace the text", false);
        if (!d.showDialog()) return;
        String sel = selected(a);
        String text = HtmlText.htmlToText(sel.isEmpty() ? a.getText() : sel, urls.isSelected());
        if (result.getSelectedIndex() == 1) {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
        } else if (sel.isEmpty()) {
            applyText(a, text);
        } else {
            apply(a, new HtmlEdit.Edit(a.getSelectionStart(), sel.length(), text, text.length()));
        }
    }

    // ================================================================ tidy

    private void cleanDocument() {
        RSyntaxTextArea a = area();
        if (a == null) return;
        FormDialog d = new FormDialog(host.frame(), "Clean Document", "Clean");
        JCheckBox lower = d.addCheck("Convert tag and attribute names to lowercase", true);
        JCheckBox strong = d.addCheck("Change <b> to <strong> and <i> to <em>", false);
        JCheckBox font = d.addCheck("Remove <font> tags (keeps their content)", false);
        JCheckBox empty = d.addCheck("Remove empty <p>, <span>, <b>, <i>, <em>, <strong> and <u>", true);
        JCheckBox comments = d.addCheck("Remove comments", false);
        JCheckBox trim = d.addCheck("Remove trailing spaces", true);
        JCheckBox blank = d.addCheck("Reduce runs of blank lines to one", true);
        d.addNote("Text inside <pre>, <textarea>, <script> and <style> is left alone. Elements that have attributes are never removed as empty.");
        if (!d.showDialog()) return;
        String cleaned = HtmlText.clean(a.getText(), new HtmlText.CleanOptions(lower.isSelected(), trim.isSelected(),
                blank.isSelected(), empty.isSelected(), comments.isSelected(), font.isSelected(), strong.isSelected()));
        applyText(a, cleaned);
    }

    // ================================================================ preview

    private void preview(List<Browsers.Browser> browsers) {
        RSyntaxTextArea a = area();
        if (a == null) return;
        if (browsers.isEmpty()) {
            info("Preview", "No browser is running.");
            return;
        }
        File file;
        try {
            file = previewFile(a);
        } catch (IOException e) {
            info("Preview", "Could not prepare the preview: " + e.getMessage());
            return;
        }
        List<String> failed = new ArrayList<>();
        for (Browsers.Browser b : browsers) {
            try {
                Browsers.open(b, file);
            } catch (IOException e) {
                failed.add(b.name() + ": " + e.getMessage());
            }
        }
        if (!failed.isEmpty()) info("Preview", "Could not open:\n" + String.join("\n", failed));
    }

    /**
     * The file to show in a browser. A saved document with no unsaved changes is used as it is. Otherwise the current
     * text goes to a temporary file in the same folder, so relative links and style sheets still work.
     */
    private File previewFile(RSyntaxTextArea a) throws IOException {
        File f = host.file();
        String text = a.getText();
        if (f != null && f.isFile() && Files.readString(f.toPath(), StandardCharsets.UTF_8).replace("\r\n", "\n").equals(text)) {
            return f;
        }
        File dir = f != null ? f.getAbsoluteFile().getParentFile() : null;
        File temp = dir != null && dir.canWrite()
                ? File.createTempFile(".layoutlynx-preview-", ".html", dir)
                : File.createTempFile("layoutlynx-preview-", ".html");
        Files.writeString(temp.toPath(), text, StandardCharsets.UTF_8);
        temp.deleteOnExit();
        previewTempFiles.add(temp);
        return temp;
    }
}
