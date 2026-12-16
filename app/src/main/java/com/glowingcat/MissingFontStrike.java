/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Highlighter;
import javax.swing.text.JTextComponent;
import javax.swing.text.View;
import java.awt.*;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Draws a strike-through over font names in {@code font-family} lists that are not installed
 * on this computer. The text itself is not changed.
 */
final class MissingFontStrike {

    /** Keywords that are always valid in a font-family list. */
    private static final Set<String> KEYWORDS = Set.of(
            "serif", "sans-serif", "monospace", "cursive", "fantasy", "system-ui", "ui-serif",
            "ui-sans-serif", "ui-monospace", "ui-rounded", "emoji", "math", "fangsong",
            "inherit", "initial", "unset", "revert", "revert-layer");

    /** Java's built-in logical font names, which are not real installed fonts. */
    private static final Set<String> LOGICAL = Set.of("dialog", "dialoginput", "monospaced", "sansserif", "serif");

    /** Installed font names (lower case), loaded once in the background. */
    private static final CompletableFuture<Set<String>> INSTALLED = CompletableFuture.supplyAsync(() -> {
        Set<String> names = new java.util.HashSet<>();
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        for (String family : ge.getAvailableFontFamilyNames(Locale.ROOT)) names.add(family.toLowerCase(Locale.ROOT));
        for (String family : ge.getAvailableFontFamilyNames()) names.add(family.toLowerCase(Locale.ROOT));
        for (Font f : ge.getAllFonts()) {
            names.add(f.getFontName(Locale.ROOT).toLowerCase(Locale.ROOT));
            names.add(f.getFamily(Locale.ROOT).toLowerCase(Locale.ROOT));
        }
        names.removeAll(LOGICAL);
        return names;
    });

    private static final boolean MAC = System.getProperty("os.name", "").toLowerCase().contains("mac");

    private MissingFontStrike() {}

    /**
     * Strikes missing fonts in the given editor, and keeps doing so as the text changes.
     * Fonts the project declares itself ({@code @font-face}, web font {@code @import}s) count
     * as available. Returns a callback that re-checks the editor, for when other files change.
     */
    static Runnable install(RSyntaxTextArea textArea, boolean html,
                            java.util.function.Supplier<Set<String>> declared) {
        List<Object> tags = new ArrayList<>();
        Timer timer = new Timer(250, e -> refresh(textArea, html, tags, declared.get()));
        timer.setRepeats(false);

        textArea.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { timer.restart(); }
            @Override public void removeUpdate(DocumentEvent e) { timer.restart(); }
            @Override public void changedUpdate(DocumentEvent e) { }
        });
        // Fonts load in the background; draw once they are known
        INSTALLED.thenRun(() -> SwingUtilities.invokeLater(timer::restart));
        return timer::restart;
    }

    private static void refresh(RSyntaxTextArea textArea, boolean html, List<Object> tags,
                                Set<String> declared) {
        Set<String> installed = INSTALLED.getNow(null);
        Highlighter highlighter = textArea.getHighlighter();
        for (Object tag : tags) highlighter.removeHighlight(tag);
        tags.clear();
        if (installed == null) return;

        String text = textArea.getText();
        for (int[] range : FontFamilyHelper.fontRanges(text, html)) {
            String name = text.substring(range[0], range[1]);
            if (isMissing(name, installed, declared)) {
                try {
                    tags.add(highlighter.addHighlight(range[0], range[1], STRIKE));
                } catch (BadLocationException ignored) {
                    // The text changed while we were working; the next refresh fixes it
                }
            }
        }
    }

    /** True if the font is installed or declared; also true while the font list is still loading. */
    static boolean isAvailable(String entry, Set<String> declared) {
        Set<String> installed = INSTALLED.getNow(null);
        return installed == null || !isMissing(entry, installed, declared);
    }

    static boolean isMissing(String entry, Set<String> installed) {
        return isMissing(entry, installed, Set.of());
    }

    static boolean isMissing(String entry, Set<String> installed, Set<String> declared) {
        String name = entry.strip();
        if (name.length() >= 2 && (name.startsWith("\"") || name.startsWith("'"))
                && name.charAt(name.length() - 1) == name.charAt(0)) {
            name = name.substring(1, name.length() - 1).strip();
        }
        if (name.isEmpty() || name.contains("(") || name.startsWith("--")) return false; // var(), etc.
        String lower = name.toLowerCase(Locale.ROOT);
        if (KEYWORDS.contains(lower)) return false;
        if (lower.equals("-apple-system") || lower.equals("blinkmacsystemfont")) return !MAC;
        String normalized = lower.replaceAll("\\s+", " ");
        return !installed.contains(normalized) && !declared.contains(normalized);
    }

    /** Draws a line through the middle of the highlighted text. */
    private static final Highlighter.HighlightPainter STRIKE = new DefaultHighlighter.DefaultHighlightPainter(null) {
        @Override
        public Shape paintLayer(Graphics g, int p0, int p1, Shape bounds, JTextComponent c, View view) {
            try {
                Rectangle2D a = c.modelToView2D(p0);
                Rectangle2D b = c.modelToView2D(p1);
                if (a == null || b == null || a.getY() != b.getY()) return null; // single lines only
                int y = (int) (a.getY() + a.getHeight() * 0.55);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setColor(c.getForeground());
                g2.setStroke(new BasicStroke(1.3f));
                g2.drawLine((int) a.getX(), y, (int) b.getX(), y);
                g2.dispose();
                return new Rectangle((int) a.getX(), (int) a.getY(), (int) (b.getX() - a.getX()), (int) a.getHeight());
            } catch (BadLocationException ignored) {
                return null;
            }
        }
    };
}
