/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import java.io.File;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Document checks: links and accessibility. */
public final class HtmlChecks {

    private HtmlChecks() {}

    /** A problem at a place in the document. */
    public record Issue(int offset, String message) {}

    /** A link found in the document. {@code offset} is where its tag starts. */
    public record Link(int offset, String attribute, String url) {}

    private static final String[] LINK_ATTRIBUTES = {"href", "src", "action", "data", "poster", "background"};
    private static final Pattern SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*:.*");

    /** Every link in the document, in order. */
    public static List<Link> links(String text) {
        List<Link> links = new ArrayList<>();
        for (HtmlScanner.Tag t : HtmlScanner.scan(text)) {
            if (t.kind() != HtmlScanner.Kind.OPEN && t.kind() != HtmlScanner.Kind.SELF) continue;
            Map<String, String> attrs = HtmlScanner.attributes(text.substring(t.start(), t.end()));
            for (String a : LINK_ATTRIBUTES) {
                String v = valueIgnoreCase(attrs, a);
                if (v != null && !v.isBlank()) links.add(new Link(t.start(), a, HtmlText.decodeEntities(v.strip())));
            }
        }
        return links;
    }

    public static boolean isRemote(String url) {
        String u = url.toLowerCase(Locale.ROOT);
        return u.startsWith("http://") || u.startsWith("https://") || u.startsWith("//");
    }

    /**
     * Checks links that point at local files and at places in this document. Remote links are not
     * checked here. {@code baseDir} is the folder of the document; null when it has not been saved.
     */
    public static List<Issue> localLinkIssues(String text, File baseDir) {
        Set<String> anchors = anchors(text);
        List<Issue> issues = new ArrayList<>();
        for (Link link : links(text)) {
            String url = link.url();
            if (isRemote(url)) continue;
            if (url.startsWith("#")) {
                String id = url.substring(1);
                if (!id.isEmpty() && !id.equalsIgnoreCase("top") && !anchors.contains(id)) {
                    issues.add(new Issue(link.offset(), "No element has the id or name '" + id + "' (" + url + ")"));
                }
                continue;
            }
            if (SCHEME.matcher(url).matches() || url.startsWith("/")) continue;
            if (baseDir == null) continue;
            String path = url;
            int cut = path.indexOf('#');
            if (cut >= 0) path = path.substring(0, cut);
            cut = path.indexOf('?');
            if (cut >= 0) path = path.substring(0, cut);
            if (path.isEmpty()) continue;
            try {
                path = URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                issues.add(new Issue(link.offset(), "Malformed link: " + url));
                continue;
            }
            if (!new File(baseDir, path).exists()) {
                issues.add(new Issue(link.offset(), "File not found: " + url));
            }
        }
        return issues;
    }

    private static Set<String> anchors(String text) {
        Set<String> ids = new HashSet<>();
        for (HtmlScanner.Tag t : HtmlScanner.scan(text)) {
            if (t.kind() != HtmlScanner.Kind.OPEN && t.kind() != HtmlScanner.Kind.SELF) continue;
            Map<String, String> attrs = HtmlScanner.attributes(text.substring(t.start(), t.end()));
            String id = valueIgnoreCase(attrs, "id");
            if (id != null) ids.add(id);
            if (t.name().equals("a")) {
                String name = valueIgnoreCase(attrs, "name");
                if (name != null) ids.add(name);
            }
        }
        return ids;
    }

    private static String valueIgnoreCase(Map<String, String> attrs, String name) {
        for (Map.Entry<String, String> e : attrs.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) return e.getValue() == null ? "" : e.getValue();
        }
        return null;
    }

    private static boolean has(Map<String, String> attrs, String name) {
        for (String k : attrs.keySet()) if (k.equalsIgnoreCase(name)) return true;
        return false;
    }

    // ---------------------------------------------------------------- accessibility

    private static final Set<String> VAGUE_LINK_TEXT = Set.of("click here", "here", "more", "read more", "link", "this link", "click");
    private static final Set<String> UNLABELLED_OK = Set.of("hidden", "submit", "reset", "button", "image");

    /** Common accessibility problems: missing alt text, labels, language, title, table headers, skipped headings. */
    public static List<Issue> accessibility(String text) {
        List<Issue> issues = new ArrayList<>();
        List<HtmlScanner.Tag> tags = HtmlScanner.scan(text);
        List<HtmlScanner.Element> elements = HtmlScanner.elements(tags);

        boolean fullDocument = false;
        for (HtmlScanner.Tag t : tags) {
            if (t.kind() == HtmlScanner.Kind.OPEN && (t.name().equals("html") || t.name().equals("head"))) fullDocument = true;
        }
        if (fullDocument) {
            for (HtmlScanner.Tag t : tags) {
                if (t.kind() == HtmlScanner.Kind.OPEN && t.name().equals("html")) {
                    Map<String, String> a = HtmlScanner.attributes(text.substring(t.start(), t.end()));
                    if (!has(a, "lang") && !has(a, "xml:lang")) {
                        issues.add(new Issue(t.start(), "The <html> element has no lang attribute, so screen readers cannot pick a language"));
                    }
                }
            }
            boolean titled = false;
            for (HtmlScanner.Element e : elements) {
                if (e.open().name().equals("title") && e.close() != null
                        && !text.substring(e.innerStart(), e.innerEnd()).isBlank()) titled = true;
            }
            if (!titled) issues.add(new Issue(0, "The document has no <title>, or it is empty"));
        }

        Set<String> labelFor = new HashSet<>();
        List<int[]> labelRanges = new ArrayList<>();
        for (HtmlScanner.Element e : elements) {
            if (e.open().name().equals("label")) {
                Map<String, String> a = HtmlScanner.attributes(text.substring(e.open().start(), e.open().end()));
                String f = valueIgnoreCase(a, "for");
                if (f != null) labelFor.add(f);
                labelRanges.add(new int[]{e.start(), e.end()});
            }
        }

        int previousHeading = 0;
        for (HtmlScanner.Element e : elements) {
            HtmlScanner.Tag t = e.open();
            String n = t.name();
            Map<String, String> a = HtmlScanner.attributes(text.substring(t.start(), t.end()));
            switch (n) {
                case "img" -> {
                    if (!has(a, "alt")) issues.add(new Issue(t.start(), "Image has no alt attribute"));
                }
                case "area" -> {
                    if (!has(a, "alt")) issues.add(new Issue(t.start(), "Image map area has no alt attribute"));
                }
                case "input", "select", "textarea" -> {
                    String type = n.equals("input") ? String.valueOf(valueIgnoreCase(a, "type")).toLowerCase(Locale.ROOT) : "";
                    if (n.equals("input") && type.equals("image") && !has(a, "alt")) {
                        issues.add(new Issue(t.start(), "Image button has no alt attribute"));
                    }
                    if (!UNLABELLED_OK.contains(type)) {
                        String id = valueIgnoreCase(a, "id");
                        boolean labelled = has(a, "aria-label") || has(a, "aria-labelledby") || has(a, "title")
                                || (id != null && labelFor.contains(id));
                        for (int[] r : labelRanges) if (t.start() > r[0] && t.start() < r[1]) labelled = true;
                        if (!labelled) issues.add(new Issue(t.start(), "Form field <" + n + "> has no label"));
                    }
                }
                case "a" -> {
                    if (has(a, "href") && e.close() != null) linkText(text, e, a, issues);
                }
                case "table" -> {
                    if (e.close() != null && !"presentation".equalsIgnoreCase(valueIgnoreCase(a, "role"))) {
                        boolean header = false;
                        for (HtmlScanner.Tag inner : tags) {
                            if (inner.start() > t.start() && inner.start() < e.end() && inner.kind() == HtmlScanner.Kind.OPEN
                                    && inner.name().equals("th")) header = true;
                        }
                        if (!header) issues.add(new Issue(t.start(), "Table has no header cells (<th>)"));
                    }
                }
                case "iframe", "frame" -> {
                    if (!has(a, "title")) issues.add(new Issue(t.start(), "<" + n + "> has no title attribute"));
                }
                case "blink", "marquee" -> issues.add(new Issue(t.start(), "<" + n + "> moving content is hard to read and cannot be paused"));
                default -> {
                    if (n.length() == 2 && n.charAt(0) == 'h' && n.charAt(1) >= '1' && n.charAt(1) <= '6') {
                        int level = n.charAt(1) - '0';
                        if (previousHeading != 0 && level > previousHeading + 1) {
                            issues.add(new Issue(t.start(), "Heading level skips from h" + previousHeading + " to h" + level));
                        }
                        previousHeading = level;
                    }
                }
            }
        }
        issues.sort((x, y) -> Integer.compare(x.offset(), y.offset()));
        return issues;
    }

    private static void linkText(String text, HtmlScanner.Element e, Map<String, String> attrs, List<Issue> issues) {
        if (has(attrs, "aria-label") || has(attrs, "title")) return;
        String inner = text.substring(e.innerStart(), e.innerEnd());
        boolean imageWithAlt = false;
        for (HtmlScanner.Tag t : HtmlScanner.scan(inner)) {
            if (t.name().equals("img")) {
                String alt = valueIgnoreCase(HtmlScanner.attributes(inner.substring(t.start(), t.end())), "alt");
                if (alt != null && !alt.isBlank()) imageWithAlt = true;
            }
        }
        String visible = HtmlText.htmlToText(inner, false).strip();
        if (visible.isEmpty() && !imageWithAlt) {
            issues.add(new Issue(e.start(), "Link has no text"));
        } else if (VAGUE_LINK_TEXT.contains(visible.toLowerCase(Locale.ROOT))) {
            issues.add(new Issue(e.start(), "Link text \"" + visible + "\" does not say where the link goes"));
        }
    }
}
