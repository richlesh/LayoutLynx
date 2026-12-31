/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.audit;

import com.glowingcat.html.HtmlChecks;
import com.glowingcat.html.HtmlScanner;
import com.glowingcat.html.HtmlText;
import com.glowingcat.site.SiteScanner;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Audits HTML and CSS files for accessibility, contrast, focus and stylesheet problems. */
public final class Auditor {

    /** Supplies a file's text, so unsaved editor contents can be audited instead of the disk copy. */
    public interface TextSource {
        String read(File file) throws IOException;
    }

    private final TextSource source;

    public Auditor(TextSource source) {
        this.source = source;
    }

    public static boolean isCss(File f) {
        return f.getName().toLowerCase(Locale.ROOT).endsWith(".css");
    }

    /** The HTML and CSS files of a folder tree, skipping hidden and dependency folders. */
    public static List<File> filesIn(File folder) {
        List<File> out = new ArrayList<>();
        walk(folder, out);
        out.sort(Comparator.comparing(File::getPath, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    private static void walk(File dir, List<File> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (!n.equals("node_modules") && !n.equals("target") && !n.equals("build") && !n.equals("dist")
                        && !java.nio.file.Files.isSymbolicLink(f.toPath())) walk(f, out);
            } else if (f.isFile() && (isCss(f) || SiteScanner.isHtml(n))) {
                out.add(f);
            }
        }
    }

    private record Part(CssModel model, boolean inline) {}

    /**
     * Audits the files. {@code corpus} lists the HTML pages that decide whether a CSS class or id
     * is used; when it is empty the unused-selector check is skipped.
     */
    public List<Finding> audit(List<File> files, List<File> corpus) {
        Map<File, String> texts = new HashMap<>();
        List<File> all = new ArrayList<>(files);
        for (File f : corpus) if (!all.contains(f)) all.add(f);
        for (File f : all) {
            try {
                texts.put(f, source.read(f));
            } catch (IOException e) {
                // Reported below for the files that were asked for
            }
        }
        List<Finding> out = new ArrayList<>();
        Set<String> classes = new HashSet<>(), ids = new HashSet<>();
        boolean haveCorpus = false;
        for (File f : corpus) {
            String t = texts.get(f);
            if (t == null) continue;
            haveCorpus = true;
            collectNames(t, classes, ids);
        }
        // Parse everything first: custom properties may be defined in another file
        Map<File, List<Part>> parts = new HashMap<>();
        Map<String, String> vars = new HashMap<>();
        for (File f : files) {
            String t = texts.get(f);
            if (t == null) {
                out.add(new Finding(f, 1, Severity.ERROR, "File", "unreadable", "The file could not be read"));
                continue;
            }
            List<Part> ps = isCss(f) ? List.of(new Part(CssModel.parse(t, 0), false)) : htmlParts(t);
            parts.put(f, ps);
            for (Part p : ps) for (CssModel.Rule r : p.model().rules) {
                for (CssModel.Decl d : r.decls()) if (d.property().startsWith("--")) vars.putIfAbsent(d.property(), d.value());
            }
        }
        for (File f : files) {
            String t = texts.get(f);
            if (t == null) continue;
            if (!isCss(f)) htmlFindings(f, t, out);
            List<CssModel.Rule> sheetRules = new ArrayList<>();
            for (Part p : parts.get(f)) sheetRules.addAll(p.model().rules);
            boolean focusStyle = CssRules.hasFocusStyle(sheetRules);
            Map<String, Integer> seenSelectors = new HashMap<>();
            Set<String> reportedUnused = new HashSet<>();
            for (Part p : parts.get(f)) {
                for (CssModel.Problem pr : p.model().problems) {
                    out.add(new Finding(f, line(t, pr.offset()), Severity.ERROR, "CSS", "css-syntax", pr.message()));
                }
                for (CssModel.Rule r : p.model().rules) {
                    CssRules.check(f, t, r, vars, focusStyle, out);
                    if (p.inline()) continue;
                    Integer first = seenSelectors.putIfAbsent(r.context() + "|" + r.selector(), line(t, r.offset()));
                    if (first != null && !r.selector().startsWith("@")) {
                        out.add(new Finding(f, line(t, r.offset()), Severity.INFO, "CSS", "duplicate-selector",
                                "Selector \"" + r.selector() + "\" is also defined on line " + first));
                    }
                    if (haveCorpus) CssRules.unused(f, t, r, classes, ids, reportedUnused, out);
                }
            }
        }
        out.sort(Comparator.comparing((Finding x) -> x.file().getPath(), String.CASE_INSENSITIVE_ORDER)
                .thenComparingInt(Finding::line).thenComparing(Finding::severity));
        return out;
    }

    private static int line(String text, int offset) {
        return HtmlScanner.lineOf(text, offset);
    }

    /** The CSS in an HTML file: style blocks and style attributes. */
    private static List<Part> htmlParts(String text) {
        List<Part> parts = new ArrayList<>();
        List<HtmlScanner.Tag> tags = HtmlScanner.scan(text);
        for (HtmlScanner.Element e : HtmlScanner.elements(tags)) {
            if (e.open().name().equals("style") && e.close() != null) {
                parts.add(new Part(CssModel.parse(text.substring(e.innerStart(), e.innerEnd()), e.innerStart()), false));
            }
        }
        for (HtmlScanner.Tag t : tags) {
            if (t.kind() != HtmlScanner.Kind.OPEN && t.kind() != HtmlScanner.Kind.SELF) continue;
            String tag = text.substring(t.start(), t.end());
            String style = attr(HtmlScanner.attributes(tag), "style");
            if (style != null && !style.isBlank()) {
                int at = tag.toLowerCase(Locale.ROOT).indexOf("style");
                int v = at < 0 ? -1 : tag.indexOf(style, at);
                parts.add(new Part(CssModel.parseInline(style, t.start() + Math.max(v, 0)), true));
            }
        }
        return parts;
    }

    private static String attr(Map<String, String> attrs, String name) {
        for (Map.Entry<String, String> e : attrs.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) return e.getValue() == null ? "" : e.getValue();
        }
        return null;
    }

    private static void collectNames(String html, Set<String> classes, Set<String> ids) {
        for (HtmlScanner.Tag t : HtmlScanner.scan(html)) {
            if (t.kind() != HtmlScanner.Kind.OPEN && t.kind() != HtmlScanner.Kind.SELF) continue;
            Map<String, String> a = HtmlScanner.attributes(html.substring(t.start(), t.end()));
            String c = attr(a, "class");
            if (c != null) for (String s : c.trim().split("\\s+")) if (!s.isEmpty()) classes.add(s);
            String id = attr(a, "id");
            if (id != null && !id.isBlank()) ids.add(id.trim());
        }
    }

    private static void htmlFindings(File f, String text, List<Finding> out) {
        for (HtmlChecks.Issue i : HtmlChecks.accessibility(text)) {
            out.add(mapAccessibility(f, line(text, i.offset()), i.message()));
        }
        List<HtmlScanner.Tag> tags = HtmlScanner.scan(text);
        List<HtmlScanner.Element> elements = HtmlScanner.elements(tags);
        Map<String, Integer> idLines = new HashMap<>();
        Set<String> allIds = new HashSet<>();
        for (HtmlScanner.Tag t : tags) {
            if (t.kind() != HtmlScanner.Kind.OPEN && t.kind() != HtmlScanner.Kind.SELF) continue;
            String id = attr(HtmlScanner.attributes(text.substring(t.start(), t.end())), "id");
            if (id != null && !id.isBlank()) allIds.add(id.trim());
        }
        int h1 = 0;
        for (HtmlScanner.Element e : elements) {
            HtmlScanner.Tag t = e.open();
            String n = t.name();
            Map<String, String> a = HtmlScanner.attributes(text.substring(t.start(), t.end()));
            int ln = line(text, t.start());
            String id = attr(a, "id");
            if (id != null && !id.isBlank()) {
                Integer first = idLines.putIfAbsent(id.trim(), ln);
                if (first != null) {
                    out.add(new Finding(f, ln, Severity.ERROR, "Accessibility", "duplicate-id",
                            "The id \"" + id.trim() + "\" is already used on line " + first));
                }
            }
            for (String ref : new String[]{"aria-labelledby", "aria-describedby", "aria-controls", "aria-owns"}) {
                String v = attr(a, ref);
                if (v == null) continue;
                for (String target : v.trim().split("\\s+")) {
                    if (!target.isEmpty() && !allIds.contains(target)) {
                        out.add(new Finding(f, ln, Severity.ERROR, "Accessibility", "aria-ref",
                                ref + " refers to \"" + target + "\", which no element in this file has as its id"));
                    }
                }
            }
            if (n.equals("label")) {
                String target = attr(a, "for");
                if (target != null && !target.isBlank() && !allIds.contains(target.trim())) {
                    out.add(new Finding(f, ln, Severity.WARNING, "Accessibility", "label-for",
                            "label for=\"" + target.trim() + "\" matches no element id in this file"));
                }
            }
            if (n.equals("html")) {
                String lang = attr(a, "lang");
                if (lang != null && lang.isBlank()) {
                    out.add(new Finding(f, ln, Severity.ERROR, "Accessibility", "html-lang", "The lang attribute is empty"));
                }
            }
            if (n.equals("button") && e.close() != null && attr(a, "aria-label") == null && attr(a, "aria-labelledby") == null
                    && attr(a, "title") == null && !hasContent(text, e)) {
                out.add(new Finding(f, ln, Severity.ERROR, "Accessibility", "button-name", "Button has no text or accessible name"));
            }
            if (n.length() == 2 && n.charAt(0) == 'h' && n.charAt(1) >= '1' && n.charAt(1) <= '6') {
                if (e.close() != null && !hasContent(text, e)) {
                    out.add(new Finding(f, ln, Severity.WARNING, "Accessibility", "empty-heading", "Empty <" + n + "> heading"));
                }
                if (n.equals("h1") && ++h1 == 2) {
                    out.add(new Finding(f, ln, Severity.INFO, "Accessibility", "multiple-h1", "The page has more than one <h1>"));
                }
            }
            String tab = attr(a, "tabindex");
            if (tab != null && tab.trim().matches("[1-9]\\d*")) {
                out.add(new Finding(f, ln, Severity.WARNING, "Accessibility", "tabindex", "tabindex=\"" + tab.trim()
                        + "\" overrides the natural tab order; use 0 or -1"));
            }
            if ("true".equalsIgnoreCase(attr(a, "aria-hidden")) && (n.equals("button") || n.equals("input") || n.equals("select")
                    || n.equals("textarea") || (n.equals("a") && attr(a, "href") != null))) {
                out.add(new Finding(f, ln, Severity.ERROR, "Accessibility", "aria-hidden-focusable",
                        "<" + n + "> is focusable but hidden from assistive technology with aria-hidden"));
            }
        }
    }

    /** Whether an element has text, or an image/svg/input inside it (other rules check those). */
    private static boolean hasContent(String text, HtmlScanner.Element e) {
        String inner = text.substring(e.innerStart(), e.innerEnd());
        return !HtmlText.htmlToText(inner, false).isBlank()
                || inner.toLowerCase(Locale.ROOT).matches("(?s).*<(img|svg|input)\\b.*");
    }

    /** Gives an existing accessibility message a rule id and severity. */
    static Finding mapAccessibility(File f, int line, String m) {
        Severity s = Severity.WARNING;
        String rule = "a11y";
        if (m.contains("no alt")) { s = Severity.ERROR; rule = "img-alt"; }
        else if (m.contains("no lang")) { s = Severity.ERROR; rule = "html-lang"; }
        else if (m.contains("no <title>")) { s = Severity.ERROR; rule = "doc-title"; }
        else if (m.contains("has no label")) { s = Severity.ERROR; rule = "form-label"; }
        else if (m.startsWith("Heading level")) rule = "heading-order";
        else if (m.equals("Link has no text")) { s = Severity.ERROR; rule = "link-name"; }
        else if (m.startsWith("Link text")) rule = "link-text";
        else if (m.contains("header cells")) rule = "table-header";
        else if (m.contains("title attribute")) rule = "frame-title";
        else if (m.contains("moving content")) rule = "moving-content";
        return new Finding(f, line, s, "Accessibility", rule, m);
    }
}
