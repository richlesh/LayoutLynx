/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.audit;

import com.glowingcat.html.HtmlScanner;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The per-rule CSS checks: unknown properties, invalid colors, missing units, duplicate
 * declarations, removed focus outlines and color contrast.
 * <p>
 * shortcut: contrast is checked only for a color and a background declared in the same rule (or
 * style attribute), because inheritance and cascade are not modelled. Upgrade by resolving the
 * cascade in the preview engine if false negatives matter.
 */
final class CssRules {

    private CssRules() {}

    private static int line(String text, int offset) {
        return HtmlScanner.lineOf(text, offset);
    }

    static boolean hasFocusStyle(List<CssModel.Rule> rules) {
        for (CssModel.Rule r : rules) {
            if (r.selector().contains(":focus") && providesIndicator(r)) return true;
        }
        return false;
    }

    private static boolean providesIndicator(CssModel.Rule r) {
        for (CssModel.Decl d : r.decls()) {
            String p = d.property(), v = d.value().toLowerCase(Locale.ROOT);
            if (p.equals("outline") || p.equals("outline-style") || p.equals("outline-width")) {
                if (!removesOutline(d)) return true;
            } else if (p.equals("box-shadow") && !v.equals("none")) {
                return true;
            } else if (p.startsWith("border") || p.startsWith("background") || p.equals("text-decoration")) {
                return true;
            }
        }
        return false;
    }

    private static boolean removesOutline(CssModel.Decl d) {
        String v = d.value().toLowerCase(Locale.ROOT).replace("!important", "").strip();
        return switch (d.property()) {
            case "outline" -> v.equals("none") || v.equals("0") || v.startsWith("0 ") || v.startsWith("none ") || v.equals("0px");
            case "outline-style" -> v.equals("none");
            case "outline-width" -> v.equals("0") || v.equals("0px");
            default -> false;
        };
    }

    static void check(File f, String text, CssModel.Rule r, Map<String, String> vars, boolean focusStyle, List<Finding> out) {
        Map<String, CssModel.Decl> seen = new HashMap<>();
        for (CssModel.Decl d : r.decls()) {
            int ln = line(text, d.offset());
            String p = d.property();
            if (!p.startsWith("-") && !p.contains("\\") && !CssProperties.KNOWN.contains(p)) {
                String near = nearest(p);
                out.add(new Finding(f, ln, near != null ? Severity.WARNING : Severity.INFO, "CSS", "unknown-property",
                        "Unknown property \"" + p + "\"" + (near != null ? "; did you mean \"" + near + "\"?" : "")));
            }
            Matcher hex = Pattern.compile("#[0-9A-Za-z]+").matcher(d.value());
            while (hex.find()) {
                String h = hex.group().substring(1);
                if (!h.matches("[0-9a-fA-F]{3}|[0-9a-fA-F]{4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8}") && isColorProperty(p)) {
                    out.add(new Finding(f, ln, Severity.ERROR, "CSS", "invalid-color", "\"" + hex.group() + "\" is not a valid hex color"));
                }
            }
            if (LENGTHS.contains(p) && d.value().matches("[+-]?\\d*\\.?\\d+") && Double.parseDouble(d.value()) != 0) {
                out.add(new Finding(f, ln, Severity.WARNING, "CSS", "missing-unit", p + ": " + d.value() + " needs a unit such as px or rem"));
            }
            CssModel.Decl prev = seen.put(p, d);
            if (prev != null && !p.startsWith("--")) {
                if (prev.value().equals(d.value())) {
                    out.add(new Finding(f, ln, Severity.WARNING, "CSS", "duplicate-declaration",
                            "\"" + p + ": " + d.value() + "\" is declared twice in this rule (first on line " + line(text, prev.offset()) + ")"));
                } else if (!d.value().contains("(") && !prev.value().contains("(")
                        && !d.value().startsWith("-") && !prev.value().startsWith("-")) {
                    out.add(new Finding(f, ln, Severity.INFO, "CSS", "overridden-declaration",
                            "\"" + p + "\" is set again in this rule; the value on line " + line(text, prev.offset()) + " has no effect"));
                }
            }
            if (removesOutline(d) && !providesIndicator(r) && !focusStyle) {
                out.add(new Finding(f, ln, Severity.WARNING, "Focus", "outline-removed",
                        "\"" + p + ": " + d.value() + "\" in \"" + r.selector()
                                + "\" removes the focus indicator and no :focus style replaces it"));
            }
        }
        contrast(f, text, r, vars, out);
    }

    private static boolean isColorProperty(String p) {
        return p.equals("color") || p.contains("background") || p.contains("border") || p.contains("outline")
                || p.equals("fill") || p.equals("stroke");
    }

    private static final Set<String> LENGTHS = Set.of("width", "height", "min-width", "min-height", "max-width", "max-height",
            "margin", "margin-top", "margin-right", "margin-bottom", "margin-left", "padding", "padding-top", "padding-right",
            "padding-bottom", "padding-left", "top", "right", "bottom", "left", "font-size", "border-width", "border-radius",
            "letter-spacing", "text-indent", "gap", "row-gap", "column-gap");

    /** The known property closest to {@code p} (edit distance 1 or 2), or null. */
    private static String nearest(String p) {
        String best = null;
        int bestD = 3;
        for (String k : CssProperties.KNOWN) {
            if (Math.abs(k.length() - p.length()) > 2) continue;
            int d = distance(p, k);
            if (d < bestD) { bestD = d; best = k; }
        }
        return best;
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                cur[j] = Math.min(Math.min(cur[j - 1], prev[j]) + 1, prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }

    private static final Pattern VAR = Pattern.compile("var\\(\\s*(--[\\w-]+)\\s*(?:,\\s*([^)]*))?\\)");

    private static String resolve(String value, Map<String, String> vars, int depth) {
        Matcher m = VAR.matcher(value);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String v = vars.get(m.group(1));
            if (v == null) v = m.group(2);
            if (v == null || depth > 5) return null;
            String r = resolve(v, vars, depth + 1);
            if (r == null) return null;
            m.appendReplacement(sb, Matcher.quoteReplacement(r));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** The first color found in a value (for the background shorthand), or -1. */
    private static int colorIn(String value, Map<String, String> vars) {
        String v = resolve(value.replaceAll("(?i)!important", "").strip(), vars, 0);
        if (v == null) return -1;
        int c = Contrast.parse(v);
        if (c >= 0) return c;
        Matcher m = Pattern.compile("#[0-9a-fA-F]+|(?:rgba?|hsla?)\\([^)]*\\)|[a-zA-Z]+").matcher(v);
        while (m.find()) {
            c = Contrast.parse(m.group());
            if (c >= 0) return c;
        }
        return -1;
    }

    private static void contrast(File f, String text, CssModel.Rule r, Map<String, String> vars, List<Finding> out) {
        CssModel.Decl fg = r.find("color");
        CssModel.Decl bg = r.find("background-color");
        if (bg == null) {
            bg = r.find("background");
            if (bg != null && bg.value().toLowerCase(Locale.ROOT).contains("gradient")) bg = null;
        }
        if (fg == null || bg == null) return;
        int fc = colorIn(fg.value(), vars), bc = colorIn(bg.value(), vars);
        if (fc < 0 || bc < 0) return;
        double ratio = Contrast.ratio(fc, bc);
        double need = isLargeText(r, vars) ? 3.0 : 4.5;
        if (ratio >= need) return;
        out.add(new Finding(f, line(text, fg.offset()), ratio < 3.0 ? Severity.ERROR : Severity.WARNING, "Contrast", "color-contrast",
                String.format(Locale.ROOT, "Contrast %.2f:1 between color %s and background %s in \"%s\" (needs %.1f:1)",
                        ratio, fg.value(), bg.value(), r.selector(), need)));
    }

    /** Large text (24px, or 18.66px bold) needs only 3:1. */
    private static boolean isLargeText(CssModel.Rule r, Map<String, String> vars) {
        CssModel.Decl fs = r.find("font-size");
        if (fs == null) return false;
        String v = resolve(fs.value(), vars, 0);
        if (v == null) return false;
        Matcher m = Pattern.compile("^([\\d.]+)(px|pt|rem|em)$").matcher(v.strip().toLowerCase(Locale.ROOT));
        if (!m.matches()) return false;
        double px;
        try {
            double n = Double.parseDouble(m.group(1));
            px = switch (m.group(2)) { case "pt" -> n * 4 / 3; case "px" -> n; default -> n * 16; };
        } catch (NumberFormatException e) {
            return false;
        }
        CssModel.Decl w = r.find("font-weight");
        boolean bold = w != null && (w.value().equals("bold") || w.value().matches("[7-9]00"));
        return px >= 24 || (bold && px >= 18.66);
    }

    private static final Pattern CLASS_OR_ID = Pattern.compile("([.#])(-?[A-Za-z_][\\w-]*)");

    /** Classes and ids in the selector that no checked HTML file uses. */
    static void unused(File f, String text, CssModel.Rule r, Set<String> classes, Set<String> ids,
                       Set<String> reported, List<Finding> out) {
        if (r.selector().startsWith("@")) return;
        for (String sel : r.selector().split(",")) {
            String s = sel.replaceAll("\\[[^\\]]*\\]", "").replaceAll(":(not|is|where|has)\\([^)]*\\)", "");
            Matcher m = CLASS_OR_ID.matcher(s);
            while (m.find()) {
                boolean cls = m.group(1).equals(".");
                String name = m.group(2);
                if ((cls ? classes : ids).contains(name) || !reported.add(m.group())) continue;
                out.add(new Finding(f, line(text, r.offset()), Severity.INFO, "CSS", "unused-selector",
                        (cls ? "Class ." : "Id #") + name + " is not used by any HTML file checked (a script may add it)"));
            }
        }
    }
}
