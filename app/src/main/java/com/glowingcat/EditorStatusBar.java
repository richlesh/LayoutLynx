/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import com.glowingcat.html.HtmlDocument;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Path2D;
import java.nio.charset.Charset;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The strip under the editor tabs: caret position, syntax mode, character encoding, line
 * endings, document or selection counts, and when the file was last saved.
 */
class EditorStatusBar extends JPanel {

    /** What the window does when the user picks something from one of the pop-up menus. */
    interface Listener {
        void syntaxChosen(String syntaxStyle);
        void encodingChosen(Charset charset);
        void lineEndingChosen(String lineEnding);
    }

    static final Map<String, String> SYNTAXES = new LinkedHashMap<>();
    static final Map<String, String> LINE_ENDINGS = new LinkedHashMap<>();
    static {
        SYNTAXES.put(SyntaxConstants.SYNTAX_STYLE_HTML, "HTML");
        SYNTAXES.put(SyntaxConstants.SYNTAX_STYLE_CSS, "CSS");
        SYNTAXES.put(SyntaxConstants.SYNTAX_STYLE_JAVASCRIPT, "JavaScript");
        LINE_ENDINGS.put(FileText.LF, "Unix (LF)");
        LINE_ENDINGS.put(FileText.CR, "Legacy Mac (CR)");
        LINE_ENDINGS.put(FileText.CRLF, "Windows (CRLF)");
    }

    private static final DateTimeFormatter SAVED_FORMAT =
            DateTimeFormatter.ofPattern("yyyy/MM/dd hh:mm a", Locale.US);

    private final Listener listener;
    private final JLabel position = new JLabel();
    private final JButton syntaxButton = new JButton();
    private final JButton encodingButton = new JButton();
    private final JButton lineEndingButton = new JButton();
    private final JLabel counts = new JLabel();
    private final JLabel saved = new JLabel();
    private final JLabel languageServer = new JLabel();
    private JComponent languageServerSeparator;
    private final DocumentIcon icon = new DocumentIcon();
    private final java.util.List<JComponent> separators = new java.util.ArrayList<>();

    private String syntax;
    private Charset charset;
    private String lineEnding;
    private Color foreground = Color.DARK_GRAY;
    private Color border = Color.LIGHT_GRAY;

    EditorStatusBar(Listener listener) {
        super(new FlowLayout(FlowLayout.LEFT, 6, 2));
        this.listener = listener;
        setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, border));

        position.setPreferredSize(new Dimension(
                position.getFontMetrics(position.getFont()).stringWidth("L: 99999  C: 999") + 4, 18));
        position.setToolTipText("Line and character of the insertion point, or of the end of the selection");
        counts.setIcon(icon);
        counts.setIconTextGap(6);
        saved.setToolTipText("When this file was last saved");

        for (JButton b : new JButton[]{syntaxButton, encodingButton, lineEndingButton}) {
            b.setFocusable(false);
            b.setContentAreaFilled(false);
            b.setBorder(BorderFactory.createEmptyBorder(1, 6, 1, 6));
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
        syntaxButton.setToolTipText("Syntax highlighting mode");
        encodingButton.setToolTipText("Character encoding used when the file is saved");
        lineEndingButton.setToolTipText("Line endings used when the file is saved");
        syntaxButton.addActionListener(e -> showSyntaxMenu());
        encodingButton.addActionListener(e -> showEncodingMenu());
        lineEndingButton.addActionListener(e -> showLineEndingMenu());

        add(position);
        add(separator());
        add(syntaxButton);
        add(separator());
        add(encodingButton);
        add(separator());
        add(lineEndingButton);
        add(separator());
        add(counts);
        add(separator());
        add(saved);
        languageServerSeparator = separator();
        add(languageServerSeparator);
        add(languageServer);
        clear();
    }

    private JComponent separator() {
        JSeparator s = new JSeparator(SwingConstants.VERTICAL);
        s.setPreferredSize(new Dimension(2, 16));
        separators.add(s);
        return s;
    }

    // ---------------------------------------------------------------- values

    void setPosition(int line, int column) {
        position.setText("L: " + line + "  C: " + column);
    }

    void setSyntax(String syntaxStyle) {
        syntax = syntaxStyle;
        syntaxButton.setText(SYNTAXES.getOrDefault(syntaxStyle, "Text") + " \u25BE");
    }

    void setEncoding(Charset cs) {
        charset = cs;
        encodingButton.setText(cs.displayName() + " \u25BE");
    }

    void setLineEnding(String eol) {
        lineEnding = eol;
        lineEndingButton.setText(LINE_ENDINGS.getOrDefault(eol, "Unix (LF)") + " \u25BE");
    }

    /** Shows counts for the selection (reversed icon) or, when there is none, for the whole document. */
    void setCounts(boolean selection, long chars, long words, long lines) {
        icon.reversed = selection;
        counts.setText(String.format(Locale.US, "%,d chars  %,d words  %,d lines", chars, words, lines));
        counts.setToolTipText(selection ? "Counts for the selection" : "Counts for the whole document");
        counts.repaint();
    }

    /** The time the file was last saved, or null for a document that has not been saved. */
    void setSaved(Long millis) {
        if (millis == null || millis <= 0) {
            saved.setText("Saved: not yet");
            return;
        }
        String when = SAVED_FORMAT.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()));
        saved.setText("Saved: " + when.replace("AM", "am").replace("PM", "pm"));
    }

    /** Language server diagnostics or message for the tab; null or empty hides it. */
    void setLanguageServer(String text, String tooltip) {
        boolean show = text != null && !text.isEmpty();
        languageServer.setText(show ? text : "");
        languageServer.setToolTipText(tooltip != null && !tooltip.isEmpty() ? tooltip : null);
        languageServer.setVisible(show);
        languageServerSeparator.setVisible(show);
    }

    /** Blank display for a window with no tab open. */
    void clear() {
        setLanguageServer(null, null);
        position.setText("");
        syntaxButton.setText("");
        encodingButton.setText("");
        lineEndingButton.setText("");
        counts.setText("");
        saved.setText("");
        syntax = null;
        charset = null;
        lineEnding = null;
        syntaxButton.setEnabled(false);
        encodingButton.setEnabled(false);
        lineEndingButton.setEnabled(false);
    }

    void enableChoices() {
        syntaxButton.setEnabled(true);
        encodingButton.setEnabled(true);
        lineEndingButton.setEnabled(true);
    }

    void applyTheme(Color background, Color text, Color borderColor) {
        foreground = text;
        border = borderColor;
        setBackground(background);
        setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, borderColor));
        icon.color = text;
        icon.background = background;
        for (JComponent c : new JComponent[]{position, counts, saved, languageServer, syntaxButton, encodingButton, lineEndingButton}) {
            c.setForeground(text);
        }
        for (JComponent s : separators) s.setForeground(borderColor);
        repaint();
    }

    // ---------------------------------------------------------------- pop-up menus

    private void show(JPopupMenu menu, Component anchor) {
        menu.show(anchor, 0, -menu.getPreferredSize().height);
    }

    private void showSyntaxMenu() {
        JPopupMenu menu = new JPopupMenu();
        for (Map.Entry<String, String> e : SYNTAXES.entrySet()) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(e.getValue(), e.getKey().equals(syntax));
            item.addActionListener(a -> listener.syntaxChosen(e.getKey()));
            menu.add(item);
        }
        show(menu, syntaxButton);
    }

    private void showEncodingMenu() {
        JPopupMenu menu = new JPopupMenu();
        boolean found = false;
        for (HtmlDocument.Charset c : HtmlDocument.CHARSETS) {
            if (!Charset.isSupported(c.value())) continue;
            Charset cs = Charset.forName(c.value());
            boolean current = cs.equals(charset);
            found |= current;
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(c.label(), current);
            item.addActionListener(a -> listener.encodingChosen(cs));
            menu.add(item);
        }
        if (!found && charset != null) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(charset.displayName(), true);
            menu.insert(item, 0);
        }
        show(menu, encodingButton);
    }

    private void showLineEndingMenu() {
        JPopupMenu menu = new JPopupMenu();
        for (Map.Entry<String, String> e : LINE_ENDINGS.entrySet()) {
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(e.getValue(), e.getKey().equals(lineEnding));
            item.addActionListener(a -> listener.lineEndingChosen(e.getKey()));
            menu.add(item);
        }
        show(menu, lineEndingButton);
    }

    // ---------------------------------------------------------------- icon

    /**
     * A drawn document page. The plain version is an outline; the reversed one is a solid page with
     * the corner fold and text lines cut out, and stands for the selection.
     */
    private static class DocumentIcon implements Icon {
        boolean reversed;
        Color color = Color.DARK_GRAY;
        Color background = Color.WHITE;

        @Override public int getIconWidth() { return 13; }
        @Override public int getIconHeight() { return 16; }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.translate(x, y);
            Path2D page = new Path2D.Double();
            page.moveTo(1, 1);
            page.lineTo(8, 1);
            page.lineTo(12, 5);
            page.lineTo(12, 15);
            page.lineTo(1, 15);
            page.closePath();
            Path2D fold = new Path2D.Double();
            fold.moveTo(8, 1);
            fold.lineTo(8, 5);
            fold.lineTo(12, 5);
            g2.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            if (reversed) {
                g2.setColor(color);
                g2.fill(page);
                g2.setColor(background);
                g2.draw(fold);
            } else {
                g2.setColor(color);
                g2.draw(page);
                g2.draw(fold);
            }
            g2.setColor(reversed ? background : color);
            g2.setStroke(new BasicStroke(1.1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawLine(3, 8, 10, 8);
            g2.drawLine(3, 10, 10, 10);
            g2.drawLine(3, 12, 8, 12);
            g2.dispose();
        }
    }
}
