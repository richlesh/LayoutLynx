/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Text to HTML and back, and the document clean-up tool. */
public final class HtmlText {

    private HtmlText() {}

    // ================================================================ text -> HTML

    /** Options for {@link #textToHtml}. */
    public record ToHtmlOptions(boolean paragraphs, boolean lineBreaks, boolean linkify,
                                boolean numericEntities, boolean xhtml) {}

    private static final Pattern URL = Pattern.compile("(https?://[^\\s<>\"]+)");

    public static String textToHtml(String text, ToHtmlOptions o) {
        String s = escape(text, o.numericEntities(), o.xhtml());
        if (o.linkify()) s = linkify(s);
        String br = o.xhtml() ? "<br />" : "<br>";
        String[] paras = o.paragraphs() ? s.strip().split("(?:\\R[ \\t]*){2,}") : new String[]{s};
        List<String> out = new ArrayList<>();
        for (String p : paras) {
            if (o.paragraphs() && p.isBlank()) continue;
            String body = o.paragraphs() ? p.strip() : p;
            if (o.lineBreaks()) body = body.replaceAll("[ \\t]*\\R", br + "\n");
            out.add(o.paragraphs() ? "<p>" + body + "</p>" : body);
        }
        return String.join("\n", out);
    }

    /** Named references (name to code point), read from the html-entities.txt resource. */
    private static final Map<Integer, String> NAME_OF = new java.util.HashMap<>();
    private static final Map<String, Integer> NAMED = loadNamedEntities();

    private static Map<String, Integer> loadNamedEntities() {
        Map<String, Integer> map = new java.util.LinkedHashMap<>();
        try (java.io.InputStream in = HtmlText.class.getClassLoader().getResourceAsStream("html-entities.txt")) {
            if (in != null) {
                for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\\R")) {
                    int eq = line.indexOf('=');
                    if (line.startsWith("#") || eq < 0) continue;
                    int cp = Integer.parseInt(line.substring(eq + 1).trim());
                    map.put(line.substring(0, eq).trim(), cp);
                    NAME_OF.putIfAbsent(cp, line.substring(0, eq).trim());
                }
            }
        } catch (java.io.IOException | NumberFormatException e) {
            // Without the table every character is written as a hex reference
        }
        return map;
    }

    /**
     * The named reference for a character when there is one (&amp;eacute;), otherwise a hex one
     * (&amp;#x1F600;). XHTML gets hex references only, because XML has no named references other
     * than amp, lt, gt, quot and apos unless a DTD is loaded.
     */
    public static String entityFor(int codePoint, boolean xhtml) {
        String name = xhtml ? null : NAME_OF.get(codePoint);
        return name != null ? "&" + name + ";" : "&#x" + Integer.toHexString(codePoint).toUpperCase(Locale.ROOT) + ";";
    }

    private static String escape(String text, boolean numeric, boolean xhtml) {
        StringBuilder sb = new StringBuilder();
        text.codePoints().forEach(cp -> {
            switch (cp) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                default -> {
                    if (numeric && cp > 126) sb.append(entityFor(cp, xhtml));
                    else sb.appendCodePoint(cp);
                }
            }
        });
        return sb.toString();
    }

    private static String linkify(String escaped) {
        Matcher m = URL.matcher(escaped);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String url = m.group(1);
            String tail = "";
            while (!url.isEmpty() && ".,;:!?)".indexOf(url.charAt(url.length() - 1)) >= 0) {
                tail = url.charAt(url.length() - 1) + tail;
                url = url.substring(0, url.length() - 1);
            }
            m.appendReplacement(sb, Matcher.quoteReplacement("<a href=\"" + url + "\">" + url + "</a>" + tail));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    // ================================================================ HTML -> text

    private static final Set<String> PARAGRAPH = Set.of("p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote",
            "ul", "ol", "dl", "table", "pre", "address", "center", "form", "fieldset", "section", "article",
            "header", "footer", "nav", "aside", "main");
    private static final Set<String> LINE = Set.of("br", "tr", "li", "dt", "dd", "caption", "legend");
    private static final Set<String> DROP = Set.of("script", "style", "head", "title");

    private static final Map<String, String> ENTITIES = Map.ofEntries(
            Map.entry("amp", "&"), Map.entry("lt", "<"), Map.entry("gt", ">"), Map.entry("quot", "\""),
            Map.entry("apos", "'"), Map.entry("nbsp", "\u00a0"), Map.entry("copy", "\u00a9"),
            Map.entry("reg", "\u00ae"), Map.entry("trade", "\u2122"), Map.entry("hellip", "\u2026"),
            Map.entry("mdash", "\u2014"), Map.entry("ndash", "\u2013"), Map.entry("lsquo", "\u2018"),
            Map.entry("rsquo", "\u2019"), Map.entry("ldquo", "\u201c"), Map.entry("rdquo", "\u201d"),
            Map.entry("euro", "\u20ac"), Map.entry("pound", "\u00a3"), Map.entry("yen", "\u00a5"),
            Map.entry("cent", "\u00a2"), Map.entry("deg", "\u00b0"), Map.entry("plusmn", "\u00b1"),
            Map.entry("times", "\u00d7"), Map.entry("divide", "\u00f7"), Map.entry("bull", "\u2022"),
            Map.entry("middot", "\u00b7"), Map.entry("laquo", "\u00ab"), Map.entry("raquo", "\u00bb"),
            Map.entry("sect", "\u00a7"), Map.entry("para", "\u00b6"));

    private static final Pattern ENTITY = Pattern.compile("&(#[xX][0-9a-fA-F]+|#[0-9]+|[A-Za-z][A-Za-z0-9]*);");

    public static String decodeEntities(String s) {
        Matcher m = ENTITY.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            String rep = null;
            try {
                if (name.startsWith("#x") || name.startsWith("#X")) rep = new String(Character.toChars(Integer.parseInt(name.substring(2), 16)));
                else if (name.startsWith("#")) rep = new String(Character.toChars(Integer.parseInt(name.substring(1))));
                else {
                    rep = ENTITIES.get(name);
                    if (rep == null && NAMED.containsKey(name)) rep = new String(Character.toChars(NAMED.get(name)));
                }
            } catch (IllegalArgumentException e) {
                rep = null;
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(rep != null ? rep : m.group()));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Plain text from HTML: tags are removed, entities decoded, blocks and line breaks kept as line breaks. */
    public static String htmlToText(String html, boolean keepLinkUrls) {
        List<HtmlScanner.Tag> tags = HtmlScanner.scan(html);
        StringBuilder out = new StringBuilder();
        int last = 0;
        int dropDepth = 0;
        int preDepth = 0;
        List<String> hrefs = new ArrayList<>();
        for (HtmlScanner.Tag t : tags) {
            String between = html.substring(last, t.start());
            if (dropDepth == 0) appendText(out, between, preDepth > 0);
            last = t.end();
            if (!t.isElementTag()) continue;
            String n = t.name();
            boolean open = t.kind() != HtmlScanner.Kind.CLOSE;
            if (DROP.contains(n)) {
                if (t.kind() == HtmlScanner.Kind.OPEN) dropDepth++;
                else if (t.kind() == HtmlScanner.Kind.CLOSE && dropDepth > 0) dropDepth--;
                continue;
            }
            if (dropDepth > 0) continue;
            if (n.equals("pre")) preDepth = open ? preDepth + 1 : Math.max(0, preDepth - 1);
            if (PARAGRAPH.contains(n)) {
                breakLines(out, 2);
            } else if (n.equals("hr")) {
                breakLines(out, 1);
                out.append("----");
                breakLines(out, 1);
            } else if (LINE.contains(n)) {
                if (n.equals("li") && open && t.kind() == HtmlScanner.Kind.OPEN) {
                    breakLines(out, 1);
                    out.append("* ");
                } else if (n.equals("br") || !open) {
                    breakLines(out, 1);
                } else {
                    breakLines(out, 1);
                }
            } else if ((n.equals("td") || n.equals("th")) && !open) {
                out.append('\t');
            } else if (n.equals("a") && keepLinkUrls) {
                if (t.kind() == HtmlScanner.Kind.OPEN) {
                    String href = HtmlScanner.attributes(html.substring(t.start(), t.end())).get("href");
                    hrefs.add(href == null ? "" : decodeEntities(href));
                } else if (t.kind() == HtmlScanner.Kind.CLOSE && !hrefs.isEmpty()) {
                    String href = hrefs.remove(hrefs.size() - 1);
                    if (!href.isEmpty() && !href.startsWith("#")) out.append(" (").append(href).append(')');
                }
            }
        }
        if (dropDepth == 0) appendText(out, html.substring(last), preDepth > 0);
        String result = out.toString().replace('\u00a0', ' ');
        result = result.replaceAll("[ \\t]+(\\r?\\n)", "$1").replaceAll("\\n{3,}", "\n\n");
        return result.strip();
    }

    private static void appendText(StringBuilder out, String raw, boolean preformatted) {
        String s = decodeEntities(raw);
        if (!preformatted) {
            s = s.replaceAll("[ \\t\\r\\n\\f]+", " ");
            if (s.equals(" ") && (out.length() == 0 || out.charAt(out.length() - 1) == '\n'
                    || out.charAt(out.length() - 1) == ' ' || out.charAt(out.length() - 1) == '\t')) return;
            if (s.startsWith(" ") && (out.length() == 0 || out.charAt(out.length() - 1) == '\n')) s = s.substring(1);
        }
        out.append(s);
    }

    private static void breakLines(StringBuilder out, int count) {
        if (out.length() == 0) return;
        int have = 0;
        for (int i = out.length() - 1; i >= 0 && out.charAt(i) == '\n'; i--) have++;
        for (int i = have; i < count; i++) out.append('\n');
    }

    // ================================================================ clean up

    /** Which clean-up steps to run. */
    public record CleanOptions(boolean lowercaseTags, boolean trimTrailing, boolean collapseBlankLines,
                               boolean removeEmpty, boolean removeComments, boolean removeFont,
                               boolean boldItalicToStrongEm) {}

    private static final Set<String> EMPTY_REMOVABLE = Set.of("p", "span", "b", "i", "em", "strong", "u");

    /** Cleans up markup. Text inside {@code <pre>}, {@code <textarea>}, {@code <script>} and {@code <style>} is left alone. */
    public static String clean(String text, CleanOptions o) {
        String s = text;
        if (o.removeComments()) s = removeComments(s);
        if (o.removeFont()) s = removeTags(s, Set.of("font"));
        if (o.boldItalicToStrongEm()) s = renameTags(s);
        if (o.removeEmpty()) s = removeEmptyElements(s);
        if (o.lowercaseTags()) s = HtmlEdit.convertTagCase(s, false);
        if (o.trimTrailing() || o.collapseBlankLines()) s = lineClean(s, o.trimTrailing(), o.collapseBlankLines());
        return s;
    }

    private static String removeComments(String s) {
        StringBuilder sb = new StringBuilder();
        int last = 0;
        for (HtmlScanner.Tag t : HtmlScanner.scan(s)) {
            if (t.kind() == HtmlScanner.Kind.COMMENT && !s.startsWith("<!--[if", t.start()) && !s.startsWith("<![endif", t.start())) {
                sb.append(s, last, t.start());
                last = t.end();
            }
        }
        return sb.append(s.substring(last)).toString();
    }

    private static String removeTags(String s, Set<String> names) {
        StringBuilder sb = new StringBuilder();
        int last = 0;
        for (HtmlScanner.Tag t : HtmlScanner.scan(s)) {
            if (t.isElementTag() && names.contains(t.name())) {
                sb.append(s, last, t.start());
                last = t.end();
            }
        }
        return sb.append(s.substring(last)).toString();
    }

    private static String renameTags(String s) {
        StringBuilder sb = new StringBuilder();
        int last = 0;
        for (HtmlScanner.Tag t : HtmlScanner.scan(s)) {
            if (t.kind() != HtmlScanner.Kind.OPEN && t.kind() != HtmlScanner.Kind.CLOSE) continue;
            if (!t.name().equals("b") && !t.name().equals("i")) continue;
            String to = t.name().equals("b") ? "strong" : "em";
            String tag = s.substring(t.start(), t.end());
            int nameStart = t.kind() == HtmlScanner.Kind.CLOSE ? 2 : 1;
            sb.append(s, last, t.start());
            sb.append(tag, 0, nameStart).append(to).append(tag.substring(nameStart + 1));
            last = t.end();
        }
        return sb.append(s.substring(last)).toString();
    }

    private static String removeEmptyElements(String s) {
        String current = s;
        for (int pass = 0; pass < 6; pass++) {
            List<int[]> ranges = new ArrayList<>();
            for (HtmlScanner.Element e : HtmlScanner.elements(HtmlScanner.scan(current))) {
                if (e.close() == null || !EMPTY_REMOVABLE.contains(e.open().name())) continue;
                boolean bare = e.open().end() - e.open().start() == e.open().name().length() + 2;
                String inner = current.substring(e.innerStart(), e.innerEnd());
                if (bare && inner.replace("&nbsp;", "").isBlank()) ranges.add(new int[]{e.start(), e.end()});
            }
            if (ranges.isEmpty()) break;
            StringBuilder sb = new StringBuilder();
            int last = 0;
            for (int[] r : ranges) {
                if (r[0] < last) continue;
                sb.append(current, last, r[0]);
                last = r[1];
            }
            current = sb.append(current.substring(last)).toString();
        }
        return current;
    }

    private static String lineClean(String s, boolean trim, boolean collapse) {
        List<int[]> keep = new ArrayList<>();
        for (HtmlScanner.Element e : HtmlScanner.elements(HtmlScanner.scan(s))) {
            String n = e.open().name();
            if (e.close() != null && (n.equals("pre") || n.equals("textarea") || n.equals("script") || n.equals("style"))) {
                keep.add(new int[]{e.innerStart(), e.innerEnd()});
            }
        }
        keep.sort((a, b) -> Integer.compare(a[0], b[0]));
        StringBuilder sb = new StringBuilder();
        int last = 0;
        for (int[] k : keep) {
            if (k[0] < last) continue;
            sb.append(lineClean1(s.substring(last, k[0]), trim, collapse));
            sb.append(s, k[0], k[1]);
            last = k[1];
        }
        sb.append(lineClean1(s.substring(last), trim, collapse));
        return sb.toString();
    }

    private static String lineClean1(String s, boolean trim, boolean collapse) {
        String r = s;
        if (trim) r = r.replaceAll("[ \\t]+(?=\\r?\\n)", "");
        if (collapse) r = r.replaceAll("(\\r?\\n){3,}", "\n\n");
        return r;
    }

    /** Lower-case name for display of a tag in messages. */
    static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }
}
