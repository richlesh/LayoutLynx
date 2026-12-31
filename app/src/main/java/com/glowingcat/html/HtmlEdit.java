/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Pure text edits behind the HTML menu: build tags, close and balance tags, lists, tag case. */
public final class HtmlEdit {

    private HtmlEdit() {}

    /**
     * Replace {@code length} characters at {@code offset} with {@code text}; the caret goes to
     * {@code offset + caret}. When {@code selectLength > 0}, that many characters starting at the caret are selected.
     */
    public record Edit(int offset, int length, String text, int caret, int selectLength) {
        public Edit(int offset, int length, String text, int caret) {
            this(offset, length, text, caret, 0);
        }

        /** Applies the edit to a string, for tests. */
        public String applyTo(String source) {
            return source.substring(0, offset) + text + source.substring(offset + length);
        }
    }

    // ---------------------------------------------------------------- tags

    /** Builds a start tag. A null value is a bare attribute; empty values are written as {@code name=""}. */
    public static String openTag(String tag, Map<String, String> attrs, boolean xhtml) {
        StringBuilder sb = new StringBuilder("<").append(tag);
        for (Map.Entry<String, String> a : attrs.entrySet()) {
            sb.append(' ').append(a.getKey());
            String v = a.getValue();
            if (v == null) {
                if (xhtml) sb.append("=\"").append(a.getKey()).append('"');
            } else {
                sb.append("=\"").append(escapeAttribute(v)).append('"');
            }
        }
        if (xhtml && HtmlScanner.isVoid(tag)) sb.append(" /");
        return sb.append('>').toString();
    }

    /** Escapes quotes, and ampersands that do not already start an entity, so editing a tag never double-escapes. */
    static String escapeAttribute(String v) {
        return v.replaceAll("&(?!#?[A-Za-z0-9]+;)", "&amp;").replace("\"", "&quot;");
    }

    /**
     * An element at the selection. A container wraps the selected text; with no selection it holds
     * {@code content}. A void element is inserted after the selection.
     */
    public static Edit element(String tag, Map<String, String> attrs, String content, String selected,
                               int selStart, int selEnd, boolean xhtml) {
        String open = openTag(tag, attrs, xhtml);
        if (HtmlScanner.isVoid(tag)) {
            return new Edit(selEnd, 0, open, open.length());
        }
        String close = "</" + tag + ">";
        if (!selected.isEmpty()) {
            return new Edit(selStart, selEnd - selStart, open + selected + close, open.length() + selected.length() + close.length());
        }
        String inner = content == null ? "" : content;
        int caret = inner.isEmpty() ? open.length() : open.length() + inner.length() + close.length();
        return new Edit(selStart, selEnd - selStart, open + inner + close, caret);
    }

    // ---------------------------------------------------------------- tag lookup

    /** The tag the caret is inside or next to, or null. Strictly inside wins, then a tag ending here, then one starting here. */
    public static HtmlScanner.Tag tagAt(String text, int offset) {
        HtmlScanner.Tag ending = null;
        HtmlScanner.Tag starting = null;
        for (HtmlScanner.Tag t : HtmlScanner.scan(text)) {
            if (t.start() > offset) break;
            if (!t.isElementTag()) continue;
            if (offset > t.start() && offset < t.end()) return t;
            if (t.end() == offset) ending = t;
            if (t.start() == offset) starting = t;
        }
        return ending != null ? ending : starting;
    }

    /** The start tag to edit for a caret: the tag at the caret, its start tag if it is an end tag, or the enclosing element's. */
    public static HtmlScanner.Tag tagToEdit(String text, int offset) {
        HtmlScanner.Tag t = tagAt(text, offset);
        if (t != null && t.kind() == HtmlScanner.Kind.CLOSE) {
            for (HtmlScanner.Element e : HtmlScanner.elements(HtmlScanner.scan(text))) {
                if (e.close() != null && e.close().start() == t.start()) return e.open();
            }
            return null;
        }
        if (t != null) return t;
        return HtmlScanner.openTagAt(text, offset);
    }

    /** The end tag that closes the innermost open element at the caret, or null when none is open. */
    public static String closeTagAt(String text, int caret) {
        int offset = caret;
        HtmlScanner.Tag inside = null;
        for (HtmlScanner.Tag t : HtmlScanner.scan(text)) {
            if (t.start() >= caret) break;
            if (t.end() > caret) inside = t;
        }
        if (inside != null) offset = inside.start();
        HtmlScanner.Tag open = HtmlScanner.openTagAt(text, offset);
        if (open == null) return null;
        return "</" + text.substring(open.start() + 1, open.start() + 1 + open.name().length()) + ">";
    }

    /**
     * The next larger range to select around a selection: the content of the enclosing element,
     * then the element with its tags, then the parent's content, and so on. Null when there is none.
     */
    public static int[] balanceRange(String text, int selStart, int selEnd) {
        int[] best = null;
        for (HtmlScanner.Element e : HtmlScanner.elements(HtmlScanner.scan(text))) {
            if (e.close() == null) continue;
            int[][] candidates = {{e.innerStart(), e.innerEnd()}, {e.start(), e.end()}};
            for (int[] c : candidates) {
                if (c[0] <= selStart && selEnd <= c[1] && !(c[0] == selStart && c[1] == selEnd)) {
                    if (best == null || c[1] - c[0] < best[1] - best[0]) best = c;
                }
            }
        }
        return best;
    }

    /**
     * Remove Tag. With the insertion point strictly inside a tag's text, that tag goes, with its
     * matching start or end tag if it has one. Otherwise the innermost element that has both tags
     * and contains the selection (or insertion point) loses its two tags. The content between them
     * is kept exactly. A tag that is alone on its line takes the whole line with it.
     *
     * @return the edit, or null when no tag fits
     */
    public static Edit removeTag(String text, int selStart, int selEnd) {
        List<HtmlScanner.Tag> tags = HtmlScanner.scan(text);
        List<HtmlScanner.Element> elements = HtmlScanner.elements(tags);
        HtmlScanner.Tag open = null;
        HtmlScanner.Tag close = null;

        if (selStart == selEnd) {
            for (HtmlScanner.Tag t : tags) {
                if (t.start() >= selStart) break;
                if (t.isElementTag() && selStart > t.start() && selStart < t.end()) {
                    open = t;
                    for (HtmlScanner.Element e : elements) {
                        if (e.open() == t) { close = e.close(); break; }
                        if (e.close() == t) { open = e.open(); close = t; break; }
                    }
                    break;
                }
            }
        }
        if (open == null) {
            HtmlScanner.Element best = null;
            for (HtmlScanner.Element e : elements) {
                if (e.close() == null || e.start() > selStart || selEnd > e.end()) continue;
                if (best == null || e.end() - e.start() < best.end() - best.start()) best = e;
            }
            if (best == null) return null;
            open = best.open();
            close = best.close();
        }

        int[] o = wholeLine(text, open.start(), open.end());
        if (close == null) {
            return new Edit(o[0], o[1] - o[0], "", 0);
        }
        int[] c = wholeLine(text, close.start(), close.end());
        if (c[0] < o[1]) c[0] = o[1]; // both tags on one line: keep what is between them
        String inner = text.substring(o[1], c[0]);
        // Keep the selection on the same text, now that the start tag is gone
        int a = Math.max(o[1], Math.min(selStart, c[0])) - o[1];
        int b = Math.max(o[1], Math.min(selEnd, c[0])) - o[1];
        return new Edit(o[0], c[1] - o[0], inner, a, b - a);
    }

    /** The range to delete for a tag: its own text, or its whole line when nothing else is on the line. */
    private static int[] wholeLine(String text, int start, int end) {
        int lineStart = start;
        while (lineStart > 0 && (text.charAt(lineStart - 1) == ' ' || text.charAt(lineStart - 1) == '\t')) lineStart--;
        int lineEnd = end;
        while (lineEnd < text.length() && (text.charAt(lineEnd) == ' ' || text.charAt(lineEnd) == '\t')) lineEnd++;
        boolean aloneAtStart = lineStart == 0 || text.charAt(lineStart - 1) == '\n';
        boolean aloneAtEnd = lineEnd == text.length() || text.charAt(lineEnd) == '\n';
        if (aloneAtStart && aloneAtEnd) {
            if (lineEnd < text.length()) lineEnd++; // the line break too
            return new int[]{lineStart, lineEnd};
        }
        return new int[]{start, end};
    }

    /** Start tags with no end tag, and end tags with no start tag, as human-readable problems with offsets. */
    public static List<int[]> unbalanced(String text) {
        List<int[]> problems = new java.util.ArrayList<>();
        List<HtmlScanner.Tag> stack = new java.util.ArrayList<>();
        for (HtmlScanner.Tag t : HtmlScanner.scan(text)) {
            if (t.kind() == HtmlScanner.Kind.OPEN) {
                stack.add(t);
            } else if (t.kind() == HtmlScanner.Kind.CLOSE) {
                int found = -1;
                for (int k = stack.size() - 1; k >= 0; k--) {
                    if (stack.get(k).name().equals(t.name())) { found = k; break; }
                }
                if (found < 0) {
                    problems.add(new int[]{t.start(), t.end()});
                } else {
                    for (int k = stack.size() - 1; k > found; k--) problems.add(new int[]{stack.get(k).start(), stack.get(k).end()});
                    while (stack.size() > found) stack.remove(stack.size() - 1);
                }
            }
        }
        for (HtmlScanner.Tag t : stack) problems.add(new int[]{t.start(), t.end()});
        return problems;
    }

    // ---------------------------------------------------------------- tag case

    /** Converts element and attribute names to upper or lower case in every tag of {@code text}. */
    public static String convertTagCase(String text, boolean upper) {
        StringBuilder sb = new StringBuilder();
        int last = 0;
        for (HtmlScanner.Tag t : HtmlScanner.scan(text)) {
            if (!t.isElementTag()) continue;
            sb.append(text, last, t.start());
            sb.append(convertOneTag(text.substring(t.start(), t.end()), upper));
            last = t.end();
        }
        return sb.append(text.substring(last)).toString();
    }

    private static String convertOneTag(String tag, boolean upper) {
        StringBuilder sb = new StringBuilder();
        int n = tag.length();
        int i = 1;
        sb.append('<');
        if (i < n && tag.charAt(i) == '/') { sb.append('/'); i++; }
        int s = i;
        while (i < n && !Character.isWhitespace(tag.charAt(i)) && tag.charAt(i) != '>' && tag.charAt(i) != '/') i++;
        sb.append(caseOf(tag.substring(s, i), upper));
        while (i < n) {
            char c = tag.charAt(i);
            if (Character.isWhitespace(c) || c == '/' || c == '>') {
                sb.append(c);
                i++;
            } else {
                int a = i;
                while (i < n && !Character.isWhitespace(tag.charAt(i)) && "=>/".indexOf(tag.charAt(i)) < 0) i++;
                sb.append(caseOf(tag.substring(a, i), upper));
                int ws = i;
                while (ws < n && Character.isWhitespace(tag.charAt(ws))) ws++;
                if (ws < n && tag.charAt(ws) == '=') {
                    sb.append(tag, i, ws + 1);
                    i = ws + 1;
                    while (i < n && Character.isWhitespace(tag.charAt(i))) { sb.append(tag.charAt(i)); i++; }
                    if (i < n && (tag.charAt(i) == '"' || tag.charAt(i) == '\'')) {
                        char q = tag.charAt(i);
                        int e = tag.indexOf(q, i + 1);
                        e = e < 0 ? n : e + 1;
                        sb.append(tag, i, e);
                        i = e;
                    } else {
                        int e = i;
                        while (e < n && !Character.isWhitespace(tag.charAt(e)) && tag.charAt(e) != '>') e++;
                        sb.append(tag, i, e);
                        i = e;
                    }
                }
            }
        }
        return sb.toString();
    }

    private static String caseOf(String s, boolean upper) {
        return upper ? s.toUpperCase(Locale.ROOT) : s.toLowerCase(Locale.ROOT);
    }

    // ---------------------------------------------------------------- lists

    /** An ordered, unordered, menu or directory list. Selected lines become items. */
    public static String list(String tag, String selected, String indent) {
        StringBuilder sb = new StringBuilder("<").append(tag).append(">\n");
        List<String> lines = nonBlankLines(selected);
        if (lines.isEmpty()) lines = List.of("");
        for (String line : lines) sb.append(indent).append("<li>").append(line.strip()).append("</li>\n");
        return sb.append("</").append(tag).append(">").toString();
    }

    /** A definition list. Selected lines alternate term and definition. */
    public static String definitionList(String selected, String indent) {
        StringBuilder sb = new StringBuilder("<dl>\n");
        List<String> lines = nonBlankLines(selected);
        if (lines.isEmpty()) lines = List.of("", "");
        for (int i = 0; i < lines.size(); i += 2) {
            sb.append(indent).append("<dt>").append(lines.get(i).strip()).append("</dt>\n");
            sb.append(indent).append("<dd>").append(i + 1 < lines.size() ? lines.get(i + 1).strip() : "").append("</dd>\n");
        }
        return sb.append("</dl>").toString();
    }

    /** One {@code <li>} per non-blank line, with no list around them. */
    public static String listItems(String selected) {
        List<String> lines = nonBlankLines(selected);
        if (lines.isEmpty()) lines = List.of("");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append("<li>").append(lines.get(i).strip()).append("</li>");
        }
        return sb.toString();
    }

    private static List<String> nonBlankLines(String s) {
        List<String> out = new java.util.ArrayList<>();
        for (String line : s.split("\\R")) if (!line.isBlank()) out.add(line);
        return out;
    }

    // ---------------------------------------------------------------- layout helpers

    /** The whitespace at the start of the line that contains {@code offset}. */
    public static String lineIndent(String text, int offset) {
        int start = text.lastIndexOf('\n', Math.max(offset - 1, 0));
        start = (offset == 0 || start < 0) ? 0 : start + 1;
        int i = start;
        while (i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) i++;
        return text.substring(start, i);
    }

    /** Indents every line after the first by {@code indent}, so a block inserted mid-line lines up. */
    public static String indentFollowingLines(String block, String indent) {
        if (indent.isEmpty()) return block;
        return block.replace("\n", "\n" + indent);
    }

    /** Where a head element goes: just before the line holding {@code </head>}, when the caret is outside the head. */
    public static Edit insertInHead(String text, String tagText, int tagCaret, String indentUnit, int caretOffset) {
        int close = HtmlScanner.indexOfIgnoreCase(text, "</head", 0);
        if (close < 0) return null;
        int open = HtmlScanner.indexOfIgnoreCase(text, "<head", 0);
        if (open >= 0 && caretOffset > open && caretOffset <= close) return null;
        int lineStart = text.lastIndexOf('\n', close - 1) + 1;
        String before = text.substring(lineStart, close);
        String line = indentUnit + tagText + "\n";
        if (before.isBlank()) {
            return new Edit(lineStart, 0, line, indentUnit.length() + tagCaret);
        }
        return new Edit(close, 0, "\n" + line, 1 + indentUnit.length() + tagCaret);
    }
}
