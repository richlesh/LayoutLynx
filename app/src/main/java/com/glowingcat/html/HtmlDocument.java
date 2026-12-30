/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Document-level settings: the document type declaration and the character set. */
public final class HtmlDocument {

    private HtmlDocument() {}

    public enum DocType {
        HTML5("HTML 5", "<!DOCTYPE html>"),
        HTML401_STRICT("HTML 4.01 Strict",
                "<!DOCTYPE HTML PUBLIC \"-//W3C//DTD HTML 4.01//EN\" \"http://www.w3.org/TR/html4/strict.dtd\">"),
        HTML401_TRANSITIONAL("HTML 4.01 Transitional",
                "<!DOCTYPE HTML PUBLIC \"-//W3C//DTD HTML 4.01 Transitional//EN\" \"http://www.w3.org/TR/html4/loose.dtd\">"),
        HTML401_FRAMESET("HTML 4.01 Frameset",
                "<!DOCTYPE HTML PUBLIC \"-//W3C//DTD HTML 4.01 Frameset//EN\" \"http://www.w3.org/TR/html4/frameset.dtd\">"),
        XHTML10_STRICT("XHTML 1.0 Strict",
                "<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Strict//EN\" \"http://www.w3.org/TR/xhtml1/DTD/xhtml1-strict.dtd\">"),
        XHTML10_TRANSITIONAL("XHTML 1.0 Transitional",
                "<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Transitional//EN\" \"http://www.w3.org/TR/xhtml1/DTD/xhtml1-transitional.dtd\">"),
        XHTML10_FRAMESET("XHTML 1.0 Frameset",
                "<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Frameset//EN\" \"http://www.w3.org/TR/xhtml1/DTD/xhtml1-frameset.dtd\">"),
        XHTML11("XHTML 1.1",
                "<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.1//EN\" \"http://www.w3.org/TR/xhtml11/DTD/xhtml11.dtd\">");

        public final String label;
        public final String declaration;

        DocType(String label, String declaration) {
            this.label = label;
            this.declaration = declaration;
        }

        public boolean isXhtml() {
            return name().startsWith("XHTML");
        }
    }

    /** A character set with the name shown in the menu and the name written into the document. */
    public record Charset(String label, String value) {}

    public static final List<Charset> CHARSETS = List.of(
            new Charset("UTF-8", "UTF-8"),
            new Charset("UTF-16", "UTF-16"),
            new Charset("ISO Latin-1 (ISO-8859-1)", "ISO-8859-1"),
            new Charset("ISO Latin-2 (ISO-8859-2)", "ISO-8859-2"),
            new Charset("ISO Latin-9 (ISO-8859-15)", "ISO-8859-15"),
            new Charset("Windows Latin-1 (Windows-1252)", "windows-1252"),
            new Charset("Windows Cyrillic (Windows-1251)", "windows-1251"),
            new Charset("US-ASCII", "US-ASCII"),
            new Charset("Cyrillic (KOI8-R)", "KOI8-R"),
            new Charset("Japanese (Shift_JIS)", "Shift_JIS"),
            new Charset("Japanese (EUC-JP)", "EUC-JP"),
            new Charset("Japanese (ISO-2022-JP)", "ISO-2022-JP"),
            new Charset("Chinese Simplified (GB2312)", "GB2312"),
            new Charset("Chinese Simplified (GBK)", "GBK"),
            new Charset("Chinese Traditional (Big5)", "Big5"),
            new Charset("Korean (EUC-KR)", "EUC-KR"));

    private static final Pattern DOCTYPE = Pattern.compile("<!DOCTYPE[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHARSET = Pattern.compile("charset\\s*=\\s*[\"']?([A-Za-z0-9_\\-:.]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern XMLNS = Pattern.compile("\\s+xmlns\\s*=\\s*(\"[^\"]*\"|'[^']*')", Pattern.CASE_INSENSITIVE);
    private static final String XHTML_NS = "http://www.w3.org/1999/xhtml";

    // ---------------------------------------------------------------- doctype

    /** The document type declared in {@code text}, or null when there is none or it is not one of ours. */
    public static DocType detectDocType(String text) {
        Matcher m = DOCTYPE.matcher(text);
        if (!m.find()) return null;
        String d = m.group().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        if (d.matches("<!doctype html ?>")) return DocType.HTML5;
        if (d.contains("xhtml 1.1")) return DocType.XHTML11;
        if (d.contains("xhtml 1.0 strict")) return DocType.XHTML10_STRICT;
        if (d.contains("xhtml 1.0 transitional")) return DocType.XHTML10_TRANSITIONAL;
        if (d.contains("xhtml 1.0 frameset")) return DocType.XHTML10_FRAMESET;
        if (d.contains("html 4.01 transitional")) return DocType.HTML401_TRANSITIONAL;
        if (d.contains("html 4.01 frameset")) return DocType.HTML401_FRAMESET;
        if (d.contains("html 4.01")) return DocType.HTML401_STRICT;
        return null;
    }

    /** True when the document declares an XHTML type, or has an XML declaration. */
    public static boolean isXhtml(String text) {
        DocType t = detectDocType(text);
        if (t != null) return t.isXhtml();
        Matcher m = DOCTYPE.matcher(text);
        return m.find() ? m.group().toLowerCase(Locale.ROOT).contains("xhtml") : false;
    }

    /**
     * Replaces the document type declaration, or adds one at the top. The {@code xmlns} attribute
     * on {@code <html>} is added for XHTML types and removed for the others.
     */
    public static String setDocType(String text, DocType type) {
        Matcher m = DOCTYPE.matcher(text);
        String result;
        if (m.find()) {
            result = text.substring(0, m.start()) + type.declaration + text.substring(m.end());
        } else {
            result = type.declaration + "\n" + text;
        }
        for (HtmlScanner.Tag t : HtmlScanner.scan(result)) {
            if (t.kind() == HtmlScanner.Kind.OPEN && t.name().equals("html")) {
                String tag = result.substring(t.start(), t.end());
                String updated = tag;
                boolean has = XMLNS.matcher(tag).find();
                if (type.isXhtml() && !has) {
                    updated = tag.substring(0, 5) + " xmlns=\"" + XHTML_NS + "\"" + tag.substring(5);
                } else if (!type.isXhtml() && has) {
                    updated = XMLNS.matcher(tag).replaceFirst("");
                }
                result = result.substring(0, t.start()) + updated + result.substring(t.end());
                break;
            }
        }
        return result;
    }

    // ---------------------------------------------------------------- charset

    /** The character set named by a {@code <meta>} tag, or null. */
    public static String detectCharset(String text) {
        for (HtmlScanner.Tag t : HtmlScanner.scan(text)) {
            if (t.kind() != HtmlScanner.Kind.SELF && t.kind() != HtmlScanner.Kind.OPEN) continue;
            if (!t.name().equals("meta")) continue;
            Matcher m = CHARSET.matcher(text.substring(t.start(), t.end()));
            if (m.find()) return m.group(1);
        }
        return null;
    }

    /**
     * Sets the character set in the {@code <head>}: replaces an existing {@code <meta>} that names one,
     * or adds one after {@code <head>}. Returns null when the document has no {@code <head>}.
     */
    public static String setCharset(String text, String charset, String indentUnit) {
        boolean xhtml = isXhtml(text);
        DocType type = detectDocType(text);
        boolean html5Style = type == null || type == DocType.HTML5;
        Map<String, String> attrs = new LinkedHashMap<>();
        if (html5Style) {
            attrs.put("charset", charset);
        } else {
            attrs.put("http-equiv", "Content-Type");
            attrs.put("content", "text/html; charset=" + charset);
        }
        String meta = HtmlEdit.openTag("meta", attrs, xhtml);

        for (HtmlScanner.Tag t : HtmlScanner.scan(text)) {
            if (t.name().equals("meta") && (t.kind() == HtmlScanner.Kind.SELF || t.kind() == HtmlScanner.Kind.OPEN)
                    && CHARSET.matcher(text.substring(t.start(), t.end())).find()) {
                return text.substring(0, t.start()) + meta + text.substring(t.end());
            }
        }
        for (HtmlScanner.Tag t : HtmlScanner.scan(text)) {
            if (t.kind() == HtmlScanner.Kind.OPEN && t.name().equals("head")) {
                String indent = HtmlEdit.lineIndent(text, t.start()) + indentUnit;
                return text.substring(0, t.end()) + "\n" + indent + meta + text.substring(t.end());
            }
        }
        return null;
    }
}
