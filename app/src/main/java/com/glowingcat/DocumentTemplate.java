package com.glowingcat;

import org.fife.ui.rsyntaxtextarea.SyntaxConstants;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

/**
 * The starting documents offered by File &gt; New. Their text lives in the
 * {@code template.html}, {@code template.css} and {@code template.js} resources.
 * In a template, {@code ${author}} becomes the user's name and {@code ${date}}
 * becomes today's date (yyyy-MM-dd).
 */
enum DocumentTemplate {
    HTML("Untitled.html", SyntaxConstants.SYNTAX_STYLE_HTML, "template.html"),
    CSS("Untitled.css", SyntaxConstants.SYNTAX_STYLE_CSS, "template.css"),
    JAVASCRIPT("Untitled.js", SyntaxConstants.SYNTAX_STYLE_JAVASCRIPT, "template.js");

    final String title;
    final String syntax;
    private final String resource;

    DocumentTemplate(String title, String syntax, String resource) {
        this.title = title;
        this.syntax = syntax;
        this.resource = resource;
    }

    /** Reads the template resource and fills in its placeholders. Returns "" if it cannot be read. */
    String text() {
        try (InputStream in = DocumentTemplate.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) return "";
            String s = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            return s.replace("${author}", System.getProperty("user.name", ""))
                    .replace("${date}", LocalDate.now().toString());
        } catch (IOException e) {
            return "";
        }
    }
}
