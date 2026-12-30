/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Structural syntax checker for CSS and HTML documents.
 * <p>
 * CSS: unclosed comments, strings, braces, parentheses and brackets; stray
 * semicolons and braces; declarations without a colon or value; likely missing
 * semicolons. HTML: unclosed and mismatched tags (respecting void elements and
 * elements whose end tags are optional), unclosed comments, attribute quotes and
 * tags, duplicate attributes and ids, and the CSS inside &lt;style&gt; blocks and
 * style attributes.
 * <p>
 * The checker also collects every CSS declaration and selector it finds so the
 * caller can validate property names, values and selectors against the preview's
 * browser engine (see {@link PreviewPanel#validateCss}).
 */
final class SyntaxChecker {

    enum Severity { ERROR, WARNING }

    /** A reported problem. {@code offset} is a character offset into the checked text. */
    record Issue(int offset, Severity severity, String message) {}

    /** A CSS declaration found while checking, for engine validation. */
    record Declaration(int offset, String property, String value) {}

    /** A CSS selector found while checking, for engine validation. */
    record Selector(int offset, String text) {}

    /** Everything a check produces. */
    static final class Result {
        final List<Issue> issues = new ArrayList<>();
        final List<Declaration> declarations = new ArrayList<>();
        final List<Selector> selectors = new ArrayList<>();

        void error(int offset, String message) { issues.add(new Issue(offset, Severity.ERROR, message)); }
        void warning(int offset, String message) { issues.add(new Issue(offset, Severity.WARNING, message)); }

        List<Issue> sortedIssues() {
            List<Issue> sorted = new ArrayList<>(issues);
            sorted.sort(Comparator.comparingInt(Issue::offset));
            return sorted;
        }
    }

    private SyntaxChecker() {}

    // =========================================================================
    // CSS
    // =========================================================================

    /** Kinds of CSS block, which decide what may appear inside. */
    private enum BlockKind {
        /** Top level of a stylesheet, or the body of @media/@supports and similar: rules only. */
        RULES,
        /** Body of @keyframes: keyframe selectors (from, to, 50%) followed by declaration blocks. */
        KEYFRAMES,
        /** Body of a style rule: declarations (and nested rules). */
        DECLARATIONS,
        /** Body of @font-face, @page, @property, etc.: descriptors, which are not CSS properties. */
        DESCRIPTORS
    }

    /** At-rules whose block contains declarations rather than rules. */
    private static final Set<String> DECLARATION_AT_RULES = Set.of(
        "@font-face", "@page", "@property", "@counter-style", "@font-palette-values",
        "@viewport", "@-ms-viewport", "@top-left", "@top-center", "@top-right",
        "@bottom-left", "@bottom-center", "@bottom-right");

    private static final Pattern PROPERTY_NAME = Pattern.compile("--[\\w-]*|-?[a-zA-Z_][\\w-]*");
    private static final Pattern LINE_STARTS_DECLARATION = Pattern.compile("\\n[ \\t]*(-?[a-zA-Z][\\w-]*)[ \\t]*:(?!:)");

    /** Checks a complete stylesheet. */
    static Result checkCss(String css) {
        Result result = new Result();
        new CssScanner(css, 0, css.length(), result).parseBlock(BlockKind.RULES, -1);
        return result;
    }

    /** Checks a stylesheet embedded in a larger document between {@code start} and {@code end}. */
    private static void checkCssRegion(String text, int start, int end, Result result) {
        new CssScanner(text, start, end, result).parseBlock(BlockKind.RULES, -1);
    }

    /** Checks a style attribute value (a declaration list without braces). */
    private static void checkDeclarationList(String text, int start, int end, Result result) {
        new CssScanner(text, start, end, result).parseBlock(BlockKind.DECLARATIONS, -2);
    }

    /**
     * Recursive scanner over one region of CSS text. Comments and strings are
     * skipped; parentheses/brackets are tracked per segment so that ';' and ':'
     * inside url(...) or [attr] don't split declarations.
     */
    private static final class CssScanner {
        private final String s;
        private final int end;
        private final Result result;
        private int i;

        CssScanner(String text, int start, int end, Result result) {
            this.s = text;
            this.i = start;
            this.end = end;
            this.result = result;
        }

        /**
         * Parses the contents of a block until its closing '}' (consumed) or the end of the region.
         *
         * @param openOffset offset of the opening '{'; -1 for the top level of a stylesheet,
         *                   -2 for a style attribute (no braces at all)
         */
        void parseBlock(BlockKind kind, int openOffset) {
            boolean topLevel = openOffset < 0;
            int segStart = i;
            Deque<int[]> parens = new ArrayDeque<>(); // {char, offset}

            while (i < end) {
                char c = s.charAt(i);
                if (c == '/' && i + 1 < end && s.charAt(i + 1) == '*') {
                    int close = s.indexOf("*/", i + 2);
                    if (close < 0 || close + 2 > end) {
                        result.error(i, "Unclosed comment: '/*' has no matching '*/'");
                        i = end;
                        break;
                    }
                    i = close + 2;
                    continue;
                }
                if (c == '"' || c == '\'') {
                    skipString(c);
                    continue;
                }
                if (c == '\\') { i += 2; continue; }
                if (c == '(' || c == '[') {
                    parens.push(new int[]{c, i});
                    i++;
                    continue;
                }
                if (c == ')' || c == ']') {
                    char expected = c == ')' ? '(' : '[';
                    if (parens.isEmpty()) {
                        result.error(i, "Unmatched '" + c + "'");
                    } else if (parens.peek()[0] != expected) {
                        int[] open = parens.pop();
                        result.error(i, "'" + c + "' does not match '" + (char) open[0] + "' opened on line " + lineOf(open[1]));
                    } else {
                        parens.pop();
                    }
                    i++;
                    continue;
                }
                if (!parens.isEmpty() && c != '{' && c != '}') { i++; continue; }

                if (c == '{') {
                    reportUnclosedParens(parens);
                    String prelude = clean(segStart, i).trim();
                    int preludeOffset = firstNonSpace(segStart, i);
                    int open = i;
                    i++;
                    BlockKind child = childKind(kind, prelude, preludeOffset, open);
                    parseBlock(child, open);
                    segStart = i;
                    continue;
                }
                if (c == ';') {
                    reportUnclosedParens(parens);
                    handleSegment(kind, segStart, i, true);
                    i++;
                    segStart = i;
                    continue;
                }
                if (c == '}') {
                    reportUnclosedParens(parens);
                    if (topLevel) {
                        handleSegment(kind, segStart, i, false);
                        result.error(i, "Unmatched '}'");
                        i++;
                        segStart = i;
                        continue;
                    }
                    handleSegment(kind, segStart, i, false);
                    i++;
                    return;
                }
                i++;
            }

            reportUnclosedParens(parens);
            handleSegment(kind, segStart, Math.min(i, end), false);
            if (openOffset >= 0) {
                result.error(openOffset, "Unclosed '{': block is missing its closing '}'");
            }
        }

        private BlockKind childKind(BlockKind parent, String prelude, int preludeOffset, int braceOffset) {
            if (prelude.isEmpty()) {
                result.error(braceOffset, "Missing selector before '{'");
                return BlockKind.DECLARATIONS;
            }
            if (prelude.startsWith("@")) {
                String name = prelude.split("[\\s({]", 2)[0].toLowerCase(Locale.ROOT);
                if (DECLARATION_AT_RULES.contains(name)) return BlockKind.DESCRIPTORS;
                if (name.endsWith("keyframes")) return BlockKind.KEYFRAMES;
                return parent == BlockKind.DECLARATIONS || parent == BlockKind.DESCRIPTORS ? parent : BlockKind.RULES;
            }
            if (parent != BlockKind.KEYFRAMES) {
                result.selectors.add(new Selector(preludeOffset, prelude.replaceAll("\\s+", " ")));
            }
            return BlockKind.DECLARATIONS;
        }

        /** Handles the text between separators: a declaration, an at-statement, or stray text. */
        private void handleSegment(BlockKind kind, int from, int to, boolean endedBySemicolon) {
            String text = clean(from, to);
            String trimmed = text.trim();
            if (trimmed.isEmpty()) {
                return;
            }
            int offset = firstNonSpace(from, to);

            if (kind != BlockKind.DECLARATIONS && kind != BlockKind.DESCRIPTORS) {
                if (trimmed.startsWith("@")) {
                    if (!endedBySemicolon) {
                        result.error(offset, "At-rule '" + firstWord(trimmed) + "' must end with ';' or have a '{' block");
                    }
                } else if (endedBySemicolon) {
                    result.error(offset, "Unexpected ';': '" + abbreviate(trimmed) + "' is not inside a rule block");
                } else {
                    result.error(offset, "Expected '{' after selector '" + abbreviate(trimmed) + "'");
                }
                return;
            }

            if (trimmed.startsWith("@")) return; // e.g. @apply or @include inside a block

            int colon = trimmed.indexOf(':');
            if (colon < 0) {
                result.error(offset, "Expected ':' in declaration '" + abbreviate(trimmed) + "'");
                return;
            }
            String name = trimmed.substring(0, colon).trim();
            String value = trimmed.substring(colon + 1).trim();
            if (!PROPERTY_NAME.matcher(name).matches()) {
                result.error(offset, "Invalid property name '" + abbreviate(name) + "'");
                return;
            }
            if (value.isEmpty() && !name.startsWith("--")) {
                result.error(offset, "Missing value for '" + name + "'");
                return;
            }

            // A line inside the value that starts like "name:" usually means a missing ';'
            Matcher m = LINE_STARTS_DECLARATION.matcher(text);
            int colonInText = text.indexOf(':');
            while (m.find()) {
                if (m.start() > colonInText) {
                    result.error(from + m.start(1), "Missing ';' before '" + m.group(1) + "' (previous declaration is not terminated)");
                    value = text.substring(colonInText + 1, m.start()).trim();
                    break;
                }
            }

            String checkValue = value.replaceAll("(?i)\\s*!\\s*important\\s*$", "").trim();
            String lowerName = name.toLowerCase(Locale.ROOT);
            boolean skipEngineCheck = kind == BlockKind.DESCRIPTORS || name.startsWith("--")
                || lowerName.startsWith("-moz-") || lowerName.startsWith("-ms-") || lowerName.startsWith("-o-")
                || checkValue.contains("var(") || checkValue.contains("env(") || checkValue.contains("attr(")
                || checkValue.isEmpty();
            if (!skipEngineCheck) {
                result.declarations.add(new Declaration(offset, lowerName, checkValue));
            }
        }

        private void skipString(char quote) {
            int start = i;
            i++;
            while (i < end) {
                char c = s.charAt(i);
                if (c == '\\') { i += 2; continue; }
                if (c == quote) { i++; return; }
                if (c == '\n') {
                    result.error(start, "Unterminated string: missing closing " + quote);
                    return;
                }
                i++;
            }
            result.error(start, "Unterminated string: missing closing " + quote);
        }

        private void reportUnclosedParens(Deque<int[]> parens) {
            while (!parens.isEmpty()) {
                int[] open = parens.removeLast();
                result.error(open[1], "Unclosed '" + (char) open[0] + "'");
            }
        }

        /** Returns the text between offsets with comments replaced by spaces (offsets preserved). */
        private String clean(int from, int to) {
            StringBuilder sb = new StringBuilder(s.substring(from, to));
            int k = 0;
            while ((k = sb.indexOf("/*", k)) >= 0) {
                int close = sb.indexOf("*/", k + 2);
                int stop = close < 0 ? sb.length() : close + 2;
                for (int j = k; j < stop; j++) {
                    if (sb.charAt(j) != '\n') sb.setCharAt(j, ' ');
                }
                k = stop;
            }
            return sb.toString();
        }

        private int firstNonSpace(int from, int to) {
            String text = clean(from, to);
            for (int k = 0; k < text.length(); k++) {
                if (!Character.isWhitespace(text.charAt(k))) return from + k;
            }
            return from;
        }

        private int lineOf(int offset) {
            int line = 1;
            for (int k = 0; k < offset && k < s.length(); k++) {
                if (s.charAt(k) == '\n') line++;
            }
            return line;
        }
    }

    // =========================================================================
    // HTML
    // =========================================================================

    private static final Set<String> VOID_ELEMENTS = Set.of(
        "area", "base", "br", "col", "embed", "hr", "img", "input", "keygen",
        "link", "meta", "param", "source", "track", "wbr");

    /** Elements whose end tag may be omitted; never reported as unclosed. */
    private static final Set<String> OPTIONAL_END = Set.of(
        "html", "head", "body", "p", "li", "dt", "dd", "option", "optgroup",
        "tr", "td", "th", "thead", "tbody", "tfoot", "colgroup", "caption", "rb", "rt", "rtc", "rp");

    private static final Set<String> STRUCTURE_ELEMENTS = Set.of("html", "head", "body");

    /** Elements whose content is raw text (not parsed for tags). */
    private static final Set<String> RAW_TEXT = Set.of("script", "style", "textarea", "title", "xmp");

    /** Start tags that implicitly close an open &lt;p&gt;. */
    private static final Set<String> CLOSES_P = Set.of(
        "address", "article", "aside", "blockquote", "details", "dialog", "div", "dl", "fieldset",
        "figcaption", "figure", "footer", "form", "h1", "h2", "h3", "h4", "h5", "h6", "header",
        "hgroup", "hr", "main", "menu", "nav", "ol", "p", "pre", "section", "table", "ul");

    private static final Map<String, Set<String>> IMPLICITLY_CLOSED_BY = new HashMap<>();
    static {
        IMPLICITLY_CLOSED_BY.put("li", Set.of("li"));
        IMPLICITLY_CLOSED_BY.put("dt", Set.of("dt", "dd"));
        IMPLICITLY_CLOSED_BY.put("dd", Set.of("dt", "dd"));
        IMPLICITLY_CLOSED_BY.put("td", Set.of("td", "th", "tr", "tbody", "thead", "tfoot"));
        IMPLICITLY_CLOSED_BY.put("th", Set.of("td", "th", "tr", "tbody", "thead", "tfoot"));
        IMPLICITLY_CLOSED_BY.put("tr", Set.of("tr", "tbody", "thead", "tfoot"));
        IMPLICITLY_CLOSED_BY.put("thead", Set.of("tbody", "tfoot"));
        IMPLICITLY_CLOSED_BY.put("tbody", Set.of("tbody", "tfoot"));
        IMPLICITLY_CLOSED_BY.put("option", Set.of("option", "optgroup"));
        IMPLICITLY_CLOSED_BY.put("optgroup", Set.of("optgroup"));
        IMPLICITLY_CLOSED_BY.put("rt", Set.of("rt", "rp"));
        IMPLICITLY_CLOSED_BY.put("rp", Set.of("rt", "rp"));
        IMPLICITLY_CLOSED_BY.put("head", Set.of("body"));
    }

    private static final Pattern TAG_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9:_.-]*");

    private record OpenElement(String name, int offset) {}

    /** Checks an HTML document, including CSS in &lt;style&gt; blocks and style attributes. */
    static Result checkHtml(String html) {
        return checkHtml(html, false);
    }

    /**
     * Checks HTML. In strict mode every element that has an end tag in the source must have one,
     * so the end tags HTML lets you leave out (p, li, td, tr, head, body and so on) are flagged
     * as warnings when they are missing.
     */
    static Result checkHtml(String html, boolean strict) {
        Result result = new Result();
        Deque<OpenElement> stack = new ArrayDeque<>();
        Map<String, Integer> ids = new HashMap<>();
        Map<String, Integer> misnested = new HashMap<>(); // elements closed too early by an outer end tag
        int n = html.length();
        int i = 0;

        while (i < n) {
            int lt = html.indexOf('<', i);
            if (lt < 0) break;
            i = lt;

            if (html.startsWith("<!--", i)) {
                int close = html.indexOf("-->", i + 4);
                if (close < 0) {
                    result.error(i, "Unclosed comment: '<!--' has no matching '-->'");
                    break;
                }
                i = close + 3;
                continue;
            }
            if (html.startsWith("<![CDATA[", i)) {
                int close = html.indexOf("]]>", i);
                i = close < 0 ? n : close + 3;
                continue;
            }
            if (html.startsWith("<!", i) || html.startsWith("<?", i)) {
                int close = html.indexOf('>', i);
                if (close < 0) {
                    result.error(i, "Unclosed declaration: missing '>'");
                    break;
                }
                i = close + 1;
                continue;
            }

            boolean closing = i + 1 < n && html.charAt(i + 1) == '/';
            int nameStart = i + (closing ? 2 : 1);
            Matcher nm = TAG_NAME.matcher(html).region(nameStart, n);
            if (!nm.lookingAt()) {
                result.warning(i, "Stray '<' in text; write it as &lt;");
                i++;
                continue;
            }
            String rawName = nm.group();
            String name = rawName.toLowerCase(Locale.ROOT);
            int tagStart = i;

            if (closing) {
                int gt = html.indexOf('>', nm.end());
                int nextLt = html.indexOf('<', nm.end());
                if (gt < 0 || (nextLt >= 0 && nextLt < gt)) {
                    result.error(tagStart, "Unclosed end tag </" + rawName + ": missing '>'");
                    i = nm.end();
                    continue;
                }
                if (!html.substring(nm.end(), gt).isBlank()) {
                    result.warning(tagStart, "End tag </" + rawName + "> should not have attributes");
                }
                i = gt + 1;
                if (VOID_ELEMENTS.contains(name)) {
                    result.error(tagStart, "</" + rawName + "> is not allowed: <" + name + "> is a void element with no end tag");
                    continue;
                }
                closeElement(stack, name, rawName, tagStart, html, result, strict, misnested);
                continue;
            }

            // Start tag: parse attributes up to '>'
            int[] tagEnd = new int[1];
            boolean[] selfClosing = new boolean[1];
            boolean ok = parseAttributes(html, nm.end(), rawName, tagStart, ids, tagEnd, selfClosing, result);
            if (!ok) {
                i = tagEnd[0];
                continue;
            }
            i = tagEnd[0];

            boolean foreign = inForeignContent(stack) || name.equals("svg") || name.equals("math");

            // Start tags that implicitly close open elements
            while (!stack.isEmpty()) {
                String top = stack.peek().name();
                Set<String> closers = IMPLICITLY_CLOSED_BY.get(top);
                if ((top.equals("p") && CLOSES_P.contains(name)) || (closers != null && closers.contains(name))) {
                    OpenElement closed = stack.pop();
                    if (strict) {
                        result.warning(closed.offset(), "Missing </" + closed.name() + ">: <" + closed.name()
                            + "> is closed implicitly by <" + name + "> on line " + lineNumber(html, tagStart));
                    }
                } else {
                    break;
                }
            }

            if (VOID_ELEMENTS.contains(name)) continue;
            if (selfClosing[0]) {
                if (!foreign) {
                    result.warning(tagStart, "Self-closing syntax '<" + rawName + " />' is ignored on non-void element <"
                        + name + ">; it stays open until </" + name + ">");
                } else {
                    continue;
                }
            }

            if (RAW_TEXT.contains(name)) {
                Matcher close = Pattern.compile("</" + Pattern.quote(name) + "\\s*>", Pattern.CASE_INSENSITIVE)
                    .matcher(html).region(i, n);
                if (!close.find()) {
                    result.error(tagStart, "Unclosed <" + rawName + ">: missing </" + name + ">");
                    break;
                }
                if (name.equals("style")) {
                    checkCssRegion(html, i, close.start(), result);
                }
                i = close.end();
                continue;
            }

            stack.push(new OpenElement(name, tagStart));
        }

        while (!stack.isEmpty()) {
            OpenElement open = stack.pop();
            if (!OPTIONAL_END.contains(open.name())) {
                result.error(open.offset(), "Unclosed <" + open.name() + ">: missing </" + open.name() + ">");
            } else if (strict) {
                result.warning(open.offset(), "Missing </" + open.name() + ">: <" + open.name()
                    + "> is never closed");
            }
        }
        return result;
    }

    private static boolean inForeignContent(Deque<OpenElement> stack) {
        for (OpenElement e : stack) {
            if (e.name().equals("svg") || e.name().equals("math")) return true;
        }
        return false;
    }

    private static void closeElement(Deque<OpenElement> stack, String name, String rawName, int offset,
                                     String html, Result result, boolean strict,
                                     Map<String, Integer> misnested) {
        boolean found = false;
        for (OpenElement e : stack) {
            if (e.name().equals(name)) { found = true; break; }
        }
        if (!found) {
            // html, head and body are often closed by the parser itself, so a late end tag for them is let go.
            // Any other element, including <p> and <li>, has a stray end tag that browsers do not ignore.
            Integer early = misnested.get(name);
            if (early != null && early > 0) {
                misnested.put(name, early - 1);
                result.error(offset, "Improper nesting: </" + rawName + "> comes too late, <" + name
                    + "> was already closed by an outer end tag. Close elements in the reverse order they were opened");
            } else if (!STRUCTURE_ELEMENTS.contains(name)) {
                result.error(offset, "Unexpected end tag </" + rawName + ">: no open <" + name + "> to close");
            }
            return;
        }
        while (!stack.isEmpty()) {
            OpenElement top = stack.pop();
            if (top.name().equals(name)) return;
            if (!OPTIONAL_END.contains(top.name())) {
                result.error(top.offset(), "Improper nesting: <" + top.name() + "> is not closed before </" + rawName
                    + "> on line " + lineNumber(html, offset) + ". Close elements in the reverse order they were opened");
                misnested.merge(top.name(), 1, Integer::sum);
            } else if (strict) {
                result.warning(top.offset(), "Missing </" + top.name() + ">: <" + top.name()
                    + "> is closed implicitly by </" + rawName + "> on line " + lineNumber(html, offset));
            }
        }
    }

    /**
     * Parses the attributes of a start tag beginning after its name. Sets {@code tagEnd[0]} to the
     * offset after '>' (or where scanning stopped) and returns false if the tag is malformed.
     */
    private static boolean parseAttributes(String html, int from, String rawName, int tagStart,
                                           Map<String, Integer> ids, int[] tagEnd, boolean[] selfClosing,
                                           Result result) {
        int n = html.length();
        int i = from;
        Set<String> seen = new HashSet<>();
        while (true) {
            while (i < n && Character.isWhitespace(html.charAt(i))) i++;
            if (i >= n) {
                result.error(tagStart, "Unclosed tag <" + rawName + ": missing '>'");
                tagEnd[0] = n;
                return false;
            }
            char c = html.charAt(i);
            if (c == '>') { tagEnd[0] = i + 1; return true; }
            if (c == '/' && i + 1 < n && html.charAt(i + 1) == '>') {
                selfClosing[0] = true;
                tagEnd[0] = i + 2;
                return true;
            }
            if (c == '<') {
                result.error(tagStart, "Unclosed tag <" + rawName + ": missing '>' before the next '<'");
                tagEnd[0] = i;
                return false;
            }
            int attrStart = i;
            while (i < n && !Character.isWhitespace(html.charAt(i)) && "=>/<\"'".indexOf(html.charAt(i)) < 0) i++;
            if (i == attrStart) {
                result.error(i, "Unexpected '" + c + "' in tag <" + rawName + ">");
                i++;
                continue;
            }
            String attr = html.substring(attrStart, i).toLowerCase(Locale.ROOT);
            if (!seen.add(attr)) {
                result.error(attrStart, "Duplicate attribute '" + attr + "' on <" + rawName + ">");
            }
            while (i < n && Character.isWhitespace(html.charAt(i))) i++;
            if (i < n && html.charAt(i) == '=') {
                i++;
                while (i < n && Character.isWhitespace(html.charAt(i))) i++;
                if (i >= n) continue;
                char q = html.charAt(i);
                int valueStart, valueEnd;
                if (q == '"' || q == '\'') {
                    int close = html.indexOf(q, i + 1);
                    if (close < 0) {
                        result.error(i, "Unclosed " + q + " in attribute '" + attr + "' of <" + rawName + ">");
                        tagEnd[0] = n;
                        return false;
                    }
                    valueStart = i + 1;
                    valueEnd = close;
                    String quoted = html.substring(valueStart, valueEnd);
                    if (quoted.indexOf('\n') >= 0 && quoted.indexOf('>') >= 0) {
                        // A value spanning lines and containing '>' almost always means a missing quote
                        result.error(i, "Attribute '" + attr + "' of <" + rawName + "> is probably missing its closing "
                            + q + " (the value runs on to line " + lineNumber(html, close) + ")");
                    }
                    i = close + 1;
                } else if (q == '>') {
                    result.error(attrStart, "Missing value after '" + attr + "=' on <" + rawName + ">");
                    continue;
                } else {
                    valueStart = i;
                    while (i < n && !Character.isWhitespace(html.charAt(i)) && html.charAt(i) != '>') i++;
                    valueEnd = i;
                }
                String value = html.substring(valueStart, valueEnd);
                if (attr.equals("id") && !value.isBlank()) {
                    Integer first = ids.putIfAbsent(value, attrStart);
                    if (first != null) {
                        result.warning(attrStart, "Duplicate id \"" + value + "\" (first used on line "
                            + lineNumber(html, first) + ")");
                    }
                }
                if (attr.equals("style")) {
                    checkDeclarationList(html, valueStart, valueEnd, result);
                }
            }
        }
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    static int lineNumber(String text, int offset) {
        int line = 1;
        int stop = Math.min(offset, text.length());
        for (int k = 0; k < stop; k++) {
            if (text.charAt(k) == '\n') line++;
        }
        return line;
    }

    static int columnNumber(String text, int offset) {
        int stop = Math.min(offset, text.length());
        int lineStart = text.lastIndexOf('\n', stop - 1) + 1;
        return stop - lineStart + 1;
    }

    private static String firstWord(String s) {
        return s.split("\\s+", 2)[0];
    }

    private static String abbreviate(String s) {
        String oneLine = s.replaceAll("\\s+", " ").trim();
        return oneLine.length() > 40 ? oneLine.substring(0, 37) + "..." : oneLine;
    }
}
