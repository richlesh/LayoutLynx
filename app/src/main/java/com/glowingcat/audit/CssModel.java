/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.audit;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * A small, forgiving CSS reader for the audit. It finds style rules and their declarations with
 * their offsets, and notes structural problems. It does not validate values.
 */
public final class CssModel {

    /** A declaration. {@code offset} is where the property name starts. */
    public record Decl(String property, String value, int offset) {}

    /** A style rule. {@code context} is the enclosing at-rule text ("" at top level). */
    public record Rule(String selector, int offset, String context, List<Decl> decls) {
        public Decl find(String property) {
            Decl last = null;
            for (Decl d : decls) if (d.property().equals(property)) last = d;
            return last;
        }
    }

    public record Problem(int offset, String message) {}

    public final List<Rule> rules = new ArrayList<>();
    public final List<Problem> problems = new ArrayList<>();

    private final String css;
    private final int base;

    private CssModel(String css, int base) {
        this.css = blank(css);
        this.base = base;
    }

    /** Parses {@code css}; reported offsets are shifted by {@code baseOffset} (where the text sits in its file). */
    public static CssModel parse(String css, int baseOffset) {
        CssModel m = new CssModel(css, baseOffset);
        int end = m.block(0, "", true);
        if (end < m.css.length()) m.problems.add(new Problem(baseOffset + end, "Unmatched }"));
        return m;
    }

    /** Parses the declarations of a style="..." attribute. */
    public static CssModel parseInline(String declarations, int baseOffset) {
        CssModel m = new CssModel(declarations + "}", baseOffset);
        List<Decl> decls = new ArrayList<>();
        m.declarations(0, decls);
        m.rules.add(new Rule("style attribute", baseOffset, "", decls));
        return m;
    }

    /** Replaces comments by spaces, keeping newlines and offsets. */
    private static String blank(String s) {
        StringBuilder b = new StringBuilder(s);
        int i = 0;
        while (i < b.length()) {
            char c = b.charAt(i);
            if (c == '"' || c == '\'') {
                i = skipString(b, i);
            } else if (c == '/' && i + 1 < b.length() && b.charAt(i + 1) == '*') {
                int e = b.indexOf("*/", i + 2);
                int stop = e < 0 ? b.length() : e + 2;
                for (int k = i; k < stop; k++) if (b.charAt(k) != '\n') b.setCharAt(k, ' ');
                i = stop;
            } else {
                i++;
            }
        }
        return b.toString();
    }

    private static int skipString(CharSequence s, int i) {
        char q = s.charAt(i++);
        while (i < s.length() && s.charAt(i) != q && s.charAt(i) != '\n') i += s.charAt(i) == '\\' ? 2 : 1;
        return Math.min(i + 1, s.length());
    }

    private static final Set<String> NESTING = Set.of("@media", "@supports", "@layer", "@container", "@document", "@scope");

    /** Reads rules until a closing brace or the end. Returns the index of that brace (or the length). */
    private int block(int i, String context, boolean top) {
        int n = css.length();
        while (true) {
            while (i < n && Character.isWhitespace(css.charAt(i))) i++;
            if (i >= n) return n;
            if (css.charAt(i) == '}') return i;
            int start = i;
            i = scanTo(i, "{;}");
            if (i >= n || css.charAt(i) == '}') {
                if (!css.substring(start, Math.min(i, n)).isBlank()) {
                    problems.add(new Problem(base + start, "Selector with no declaration block"));
                }
                if (i < n && !top) return i;
                if (i < n) { i++; problems.add(new Problem(base + i - 1, "Unmatched }")); }
                continue;
            }
            if (css.charAt(i) == ';') { i++; continue; }
            String prelude = css.substring(start, i).strip();
            int open = i++;
            if (prelude.startsWith("@")) {
                String name = prelude.split("[\\s(]", 2)[0].toLowerCase();
                if (NESTING.contains(name)) {
                    i = block(i, (context + " " + prelude).strip(), false);
                } else if (name.equals("@font-face") || name.equals("@page") || name.equals("@property")) {
                    List<Decl> decls = new ArrayList<>();
                    i = declarations(i, decls);
                    rules.add(new Rule(name, base + start, context, decls));
                } else {
                    i = skipBlock(i);
                }
            } else {
                List<Decl> decls = new ArrayList<>();
                i = declarations(i, decls);
                rules.add(new Rule(prelude.replaceAll("\\s+", " "), base + start, context, decls));
            }
            if (i >= n) {
                problems.add(new Problem(base + open, "Missing closing brace for this block"));
                return n;
            }
            i++; // the closing brace
        }
    }

    /** Index of the first top-level character of {@code stops} at or after i (outside strings and parentheses), or length. */
    private int scanTo(int i, String stops) {
        int depth = 0;
        while (i < css.length()) {
            char c = css.charAt(i);
            if (c == '"' || c == '\'') { i = skipString(css, i); continue; }
            if (c == '(') depth++;
            else if (c == ')') depth = Math.max(0, depth - 1);
            else if (depth == 0 && stops.indexOf(c) >= 0) return i;
            i++;
        }
        return i;
    }

    /** Skips a block whose opening brace was just read. Returns the index of its closing brace. */
    private int skipBlock(int i) {
        int depth = 1;
        while (i < css.length()) {
            char c = css.charAt(i);
            if (c == '"' || c == '\'') { i = skipString(css, i); continue; }
            if (c == '{') depth++;
            else if (c == '}' && --depth == 0) return i;
            i++;
        }
        return i;
    }

    /** Reads declarations up to the closing brace. Returns its index (or the length). */
    private int declarations(int i, List<Decl> out) {
        int n = css.length();
        while (true) {
            while (i < n && (Character.isWhitespace(css.charAt(i)) || css.charAt(i) == ';')) i++;
            if (i >= n || css.charAt(i) == '}') return i;
            int start = i;
            i = scanTo(i, ";{}");
            if (i < n && css.charAt(i) == '{') { // nested rule: not audited
                i = skipBlock(i + 1) + 1;
                continue;
            }
            String text = css.substring(start, Math.min(i, n));
            int colon = text.indexOf(':');
            if (colon < 0) {
                problems.add(new Problem(base + start, "Declaration \"" + abbreviate(text.strip()) + "\" has no colon"));
            } else {
                String prop = text.substring(0, colon).strip();
                String value = text.substring(colon + 1).strip();
                if (value.isEmpty()) {
                    problems.add(new Problem(base + start, "Property " + prop + " has no value"));
                } else {
                    out.add(new Decl(prop.toLowerCase(), value, base + start));
                }
            }
        }
    }

    private static String abbreviate(String s) {
        return s.length() > 30 ? s.substring(0, 30) + "..." : s;
    }
}
