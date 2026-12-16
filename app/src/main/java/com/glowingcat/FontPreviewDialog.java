/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import javafx.application.Platform;
import javafx.embed.swing.JFXPanel;
import javafx.scene.Scene;
import javafx.scene.web.WebView;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Modal dialog that shows a sample of one font: its name as a heading, the alphabet, and
 * Lorem Ipsum at 12, 14, 16, 18, 24 and 36pt. It renders in a WebView so web fonts (Google Fonts,
 * {@code @font-face}) declared by the open files are shown, not only installed fonts.
 */
final class FontPreviewDialog {

    private static final String SAMPLE_CHARS =
            "@ABCDEFGHIJKLMNOPQRSTUVWXYZ[\\]^_" +
            "`abcdefghijklmnopqrstuvwxyz{|}~ " +
            "0123456789!\"#$%&'()*+,-./:;<-=>?";
    private static final int CHARS_PER_LINE = 32;
    private static final String LOREM =
            "Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor incididunt ut labore.";
    private static final int[] SIZES_PT = {12, 14, 16, 18, 24, 36};

    private static final Pattern FONT_FACE = Pattern.compile("@font-face\\s*\\{[^}]*\\}",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern REMOTE_IMPORT = Pattern.compile(
            "@import\\s+(?:url\\(\\s*[\"']?|[\"'])((?:https?:)?//[^\"')\\s]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern REMOTE_LINK = Pattern.compile(
            "<link\\b[^>]*\\bhref\\s*=\\s*[\"']((?:https?:)?//[^\"']+)[\"'][^>]*>", Pattern.CASE_INSENSITIVE);

    private FontPreviewDialog() {}

    /**
     * Shows the dialog.
     *
     * @param font      the font-family entry as written, possibly quoted
     * @param sources   open files and their text, used to find @font-face rules and web font links
     * @param baseDir   folder the sample page is written to (relative font URLs resolve from here)
     * @param available false to add a note that the font is not installed or declared
     */
    static void show(Window owner, String font, Map<File, String> sources, File baseDir, boolean available) {
        String name = unquote(font);
        String page = buildPage(font, name, sources, baseDir, available);

        JDialog dialog = new JDialog(owner, "Preview Font: " + name, Dialog.ModalityType.APPLICATION_MODAL);
        JFXPanel fxPanel = new JFXPanel();
        fxPanel.setPreferredSize(new Dimension(760, 680));

        File tempFile = baseDir != null ? new File(baseDir, ".layoutlynx-fontpreview.html") : null;
        Platform.runLater(() -> {
            WebView view = new WebView();
            view.setContextMenuEnabled(false);
            if (tempFile != null) {
                try {
                    // A file:// page so relative @font-face URLs resolve, like the main preview
                    Files.writeString(tempFile.toPath(), page, StandardCharsets.UTF_8);
                    tempFile.deleteOnExit();
                    view.getEngine().load(tempFile.toURI().toString());
                } catch (IOException e) {
                    view.getEngine().loadContent(page, "text/html");
                }
            } else {
                view.getEngine().loadContent(page, "text/html");
            }
            fxPanel.setScene(new Scene(view));
        });

        JButton close = new JButton("Close");
        close.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(close);

        dialog.getContentPane().setLayout(new BorderLayout());
        dialog.getContentPane().add(fxPanel, BorderLayout.CENTER);
        dialog.getContentPane().add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(close);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
                KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }

    static String buildPage(String font, String name, Map<File, String> sources, File baseDir, boolean available) {
        StringBuilder head = new StringBuilder();
        StringBuilder faces = new StringBuilder();
        java.util.Set<String> links = new java.util.LinkedHashSet<>();
        for (Map.Entry<File, String> source : sources.entrySet()) {
            String text = source.getValue();
            Matcher m = REMOTE_IMPORT.matcher(text);
            while (m.find()) links.add(m.group(1));
            m = REMOTE_LINK.matcher(text);
            while (m.find()) {
                String href = m.group(1).replace("&amp;", "&");
                if (m.group().toLowerCase().contains("stylesheet")) links.add(href);
            }
            m = FONT_FACE.matcher(text);
            File dir = source.getKey() != null ? source.getKey().getParentFile() : null;
            while (m.find()) {
                String rule = m.group();
                if (dir != null && baseDir != null) rule = PreviewPanel.rewriteRelativeUrls(rule, dir, baseDir);
                faces.append(rule).append('\n');
            }
        }
        for (String href : links) {
            head.append("<link rel=\"stylesheet\" href=\"").append(escape(href)).append("\">\n");
        }

        // Keep the entry exactly as written (quoted or not); fall back to the generic family
        String family = font.strip().replace("<", "");
        StringBuilder body = new StringBuilder();
        body.append("<h1>").append(escape(name)).append("</h1>\n");
        if (!available) {
            body.append("<div class=\"note\">This font is not installed and no open file declares it, ")
                .append("so a fallback font is shown.</div>\n");
        }
        body.append("<p class=\"alphabet\">");
        for (int i = 0; i < SAMPLE_CHARS.length(); i += CHARS_PER_LINE) {
            if (i > 0) body.append("<br>");
            body.append(escape(SAMPLE_CHARS.substring(i, Math.min(i + CHARS_PER_LINE, SAMPLE_CHARS.length()))));
        }
        body.append("</p>\n<p class=\"sizes\">");
        for (int size : SIZES_PT) {
            body.append("<span class=\"line\" style=\"font-size:").append(size).append("pt\">")
                .append("<span class=\"label\">").append(size).append("pt</span>")
                .append(escape(LOREM)).append("</span>");
        }
        body.append("</p>\n");

        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">\n" + head
            + "<style>\n" + faces
            + ".sample { font-family: " + family + ", serif; }\n"
            + "body { margin: 24px 28px; background: #fff; color: #222; }\n"
            + "h1 { margin: 0 0 16px; font-size: 32pt; font-weight: normal; }\n"
            + ".alphabet { font-size: 20pt; line-height: 1.4; margin: 0 0 24px; }\n"
            + ".sizes .line { display: block; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;"
            + " margin-bottom: 0.4em; }\n"
            + ".label { display: inline-block; width: 44px; font: 9pt sans-serif; color: #888; }\n"
            + ".note { font: 10pt sans-serif; color: #a33; margin: -8px 0 16px; }\n"
            + "</style></head><body><div class=\"sample\">\n" + body + "</div></body></html>";
    }

    private static String unquote(String font) {
        String s = font.strip();
        if (s.length() >= 2 && (s.startsWith("\"") || s.startsWith("'")) && s.charAt(s.length() - 1) == s.charAt(0)) {
            s = s.substring(1, s.length() - 1);
        }
        return s.strip();
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** For tests: the lines of the alphabet paragraph. */
    static List<String> alphabetLines() {
        List<String> lines = new java.util.ArrayList<>();
        for (int i = 0; i < SAMPLE_CHARS.length(); i += CHARS_PER_LINE) {
            lines.add(SAMPLE_CHARS.substring(i, Math.min(i + CHARS_PER_LINE, SAMPLE_CHARS.length())));
        }
        return lines;
    }
}
