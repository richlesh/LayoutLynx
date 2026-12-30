/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A small, forgiving HTML tag scanner. It finds tags with their offsets, pairs start and end
 * tags, and parses attributes. It does not build a DOM and never throws on bad markup.
 */
public final class HtmlScanner {

    private HtmlScanner() {}

    public enum Kind { OPEN, CLOSE, SELF, COMMENT, DECL }

    /** A tag or comment. {@code name} is lower case; {@code start} is inclusive, {@code end} exclusive. */
    public record Tag(Kind kind, String name, int start, int end) {
        public boolean isElementTag() {
            return kind == Kind.OPEN || kind == Kind.CLOSE || kind == Kind.SELF;
        }
    }

    /** A start tag with the matching end tag, or {@code close == null} when it has none. */
    public record Element(Tag open, Tag close) {
        public int start() { return open.start(); }
        public int end() { return close != null ? close.end() : open.end(); }
        public int innerStart() { return open.end(); }
        public int innerEnd() { return close != null ? close.start() : open.end(); }
    }

    public static final Set<String> VOID = Set.of(
            "area", "base", "basefont", "br", "col", "embed", "frame", "hr", "img", "input",
            "isindex", "link", "meta", "param", "source", "track", "wbr");

    /** Elements whose content is raw text, not markup. */
    private static final Set<String> RAW = Set.of("script", "style", "textarea", "title");

    public static boolean isVoid(String name) {
        return VOID.contains(name.toLowerCase(Locale.ROOT));
    }

    /** Finds every tag, comment and declaration in {@code text}, in document order. */
    public static List<Tag> scan(String text) {
        List<Tag> tags = new ArrayList<>();
        int n = text.length();
        int i = 0;
        while (i < n) {
            int lt = text.indexOf('<', i);
            if (lt < 0 || lt + 1 >= n) break;
            char c = text.charAt(lt + 1);
            if (text.startsWith("<!--", lt)) {
                int close = text.indexOf("-->", lt + 4);
                int end = close < 0 ? n : close + 3;
                tags.add(new Tag(Kind.COMMENT, "", lt, end));
                i = end;
            } else if (c == '!' || c == '?') {
                int end = tagEnd(text, lt + 2);
                tags.add(new Tag(Kind.DECL, "", lt, end));
                i = end;
            } else if (c == '/' && lt + 2 < n && Character.isLetter(text.charAt(lt + 2))) {
                int nameEnd = nameEnd(text, lt + 2);
                int end = tagEnd(text, nameEnd);
                tags.add(new Tag(Kind.CLOSE, text.substring(lt + 2, nameEnd).toLowerCase(Locale.ROOT), lt, end));
                i = end;
            } else if (Character.isLetter(c)) {
                int nameEnd = nameEnd(text, lt + 1);
                String name = text.substring(lt + 1, nameEnd).toLowerCase(Locale.ROOT);
                int end = tagEnd(text, nameEnd);
                boolean selfClosed = end - 2 > lt && text.charAt(end - 2) == '/';
                Kind kind = selfClosed || VOID.contains(name) ? Kind.SELF : Kind.OPEN;
                tags.add(new Tag(kind, name, lt, end));
                i = end;
                if (kind == Kind.OPEN && RAW.contains(name)) {
                    int rawEnd = indexOfIgnoreCase(text, "</" + name, i);
                    i = rawEnd < 0 ? n : rawEnd;
                }
            } else {
                i = lt + 1;
            }
        }
        return tags;
    }

    private static int nameEnd(String text, int from) {
        int i = from;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c) || c == '-' || c == ':' || c == '_' || c == '.') i++;
            else break;
        }
        return i;
    }

    /** Index just after the '>' that closes the tag, skipping quoted attribute values. */
    private static int tagEnd(String text, int from) {
        int i = from;
        char quote = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i + 1;
            }
            i++;
        }
        return text.length();
    }

    static int indexOfIgnoreCase(String text, String what, int from) {
        int max = text.length() - what.length();
        for (int i = Math.max(from, 0); i <= max; i++) {
            if (text.regionMatches(true, i, what, 0, what.length())) return i;
        }
        return -1;
    }

    /** Pairs start and end tags. A start tag with no end tag gets {@code close == null}. */
    public static List<Element> elements(List<Tag> tags) {
        List<Element> result = new ArrayList<>();
        List<Tag> stack = new ArrayList<>();
        Map<Tag, Tag> closes = new LinkedHashMap<>();
        for (Tag t : tags) {
            if (t.kind() == Kind.OPEN) {
                stack.add(t);
            } else if (t.kind() == Kind.CLOSE) {
                for (int k = stack.size() - 1; k >= 0; k--) {
                    if (stack.get(k).name().equals(t.name())) {
                        closes.put(stack.get(k), t);
                        while (stack.size() > k) stack.remove(stack.size() - 1);
                        break;
                    }
                }
            }
        }
        for (Tag t : tags) {
            if (t.kind() == Kind.OPEN) result.add(new Element(t, closes.get(t)));
            else if (t.kind() == Kind.SELF) result.add(new Element(t, null));
        }
        return result;
    }

    /**
     * The innermost start tag that is still open at {@code offset}, or null. End tags before the
     * offset close the elements they match, so {@code <p><b>x</b>|} gives {@code <p>}.
     */
    public static Tag openTagAt(String text, int offset) {
        List<Tag> stack = new ArrayList<>();
        for (Tag t : scan(text)) {
            if (t.end() > offset) break;
            if (t.kind() == Kind.OPEN) {
                stack.add(t);
            } else if (t.kind() == Kind.CLOSE) {
                for (int k = stack.size() - 1; k >= 0; k--) {
                    if (stack.get(k).name().equals(t.name())) {
                        while (stack.size() > k) stack.remove(stack.size() - 1);
                        break;
                    }
                }
            }
        }
        return stack.isEmpty() ? null : stack.get(stack.size() - 1);
    }

    /** The tag the caret is in or touching, or null. */
    public static Tag tagContaining(String text, int offset) {
        for (Tag t : scan(text)) {
            if (t.start() > offset) break;
            if (t.isElementTag() && offset >= t.start() && offset <= t.end()
                    && !(offset == t.end() && offset == t.start())) {
                if (offset < t.end() || text.charAt(t.end() - 1) == '>') return t;
            }
        }
        return null;
    }

    /** Attributes of a start tag in source order. A bare attribute has a null value. */
    public static Map<String, String> attributes(String tagText) {
        Map<String, String> attrs = new LinkedHashMap<>();
        int n = tagText.length();
        int i = 1;
        while (i < n && !Character.isWhitespace(tagText.charAt(i)) && tagText.charAt(i) != '>') i++;
        while (i < n) {
            while (i < n && (Character.isWhitespace(tagText.charAt(i)) || tagText.charAt(i) == '/')) i++;
            if (i >= n || tagText.charAt(i) == '>') break;
            int s = i;
            while (i < n && !Character.isWhitespace(tagText.charAt(i)) && "=>/".indexOf(tagText.charAt(i)) < 0) i++;
            if (i == s) { i++; continue; }
            String name = tagText.substring(s, i);
            int save = i;
            while (i < n && Character.isWhitespace(tagText.charAt(i))) i++;
            if (i < n && tagText.charAt(i) == '=') {
                i++;
                while (i < n && Character.isWhitespace(tagText.charAt(i))) i++;
                String value;
                if (i < n && (tagText.charAt(i) == '"' || tagText.charAt(i) == '\'')) {
                    char q = tagText.charAt(i);
                    int e = tagText.indexOf(q, i + 1);
                    if (e < 0) e = n;
                    value = tagText.substring(i + 1, e);
                    i = Math.min(e + 1, n);
                } else {
                    int e = i;
                    while (e < n && !Character.isWhitespace(tagText.charAt(e)) && tagText.charAt(e) != '>') e++;
                    if (e > i && tagText.charAt(e - 1) == '/' && e < n && tagText.charAt(e) == '>') e--;
                    value = tagText.substring(i, e);
                    i = e;
                }
                attrs.put(name, value);
            } else {
                i = save;
                attrs.put(name, null);
            }
        }
        return attrs;
    }

    public static int lineOf(String text, int offset) {
        int line = 1;
        int end = Math.min(offset, text.length());
        for (int i = 0; i < end; i++) if (text.charAt(i) == '\n') line++;
        return line;
    }
}
