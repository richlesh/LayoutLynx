/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds {@code font-family} lists in editor text and applies "use this font" overrides to the
 * HTML sent to the preview. The files on disk and the editor text are never modified.
 */
final class FontFamilyHelper {

    private FontFamilyHelper() {}

    /** A font-family list and the single font chosen from it. */
    record Pick(String list, String font) {}

    /** The value of a font-family declaration: quoted strings, or anything except ; } and quotes. */
    private static final Pattern DECLARATION = Pattern.compile(
            "font-family\\s*:\\s*((?:\"[^\"]*+\"|'[^']*+'|[^;}\"']++)*+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern STYLE_ATTRIBUTE = Pattern.compile(
            "\\bstyle\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", Pattern.CASE_INSENSITIVE);
    private static final Pattern STYLE_BLOCK = Pattern.compile(
            "<style\\b[^>]*>(.*?)</style\\s*>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern IMPORTANT = Pattern.compile("\\s*!\\s*important\\s*$", Pattern.CASE_INSENSITIVE);

    /**
     * Returns the font-family list at {@code offset} and the font in it nearest to the offset,
     * or null if the offset is not inside a font-family declaration.
     *
     * @param html true for HTML text (only {@code <style>} blocks and {@code style} attributes
     *             are searched), false for plain CSS
     */
    static Pick findAt(String text, int offset, boolean html) {
        int start = 0;
        int end = text.length();
        if (html) {
            int[] region = htmlRegion(text, offset);
            if (region == null) return null;
            start = region[0];
            end = region[1];
        }
        Matcher m = DECLARATION.matcher(text).region(start, end);
        while (m.find()) {
            int valueStart = m.start(1);
            int valueEnd = m.end(1);
            if (offset < m.start() || offset > valueEnd) continue;
            String value = text.substring(valueStart, valueEnd);
            Matcher imp = IMPORTANT.matcher(value);
            if (imp.find()) value = value.substring(0, imp.start());
            return pickEntry(value, valueStart, offset);
        }
        return null;
    }

    /**
     * Returns the document range [start, end) of every font name in every font-family list
     * in the text. For HTML only {@code <style>} blocks and {@code style} attributes are searched.
     */
    static List<int[]> fontRanges(String text, boolean html) {
        List<int[]> regions = new ArrayList<>();
        if (html) {
            Matcher block = STYLE_BLOCK.matcher(text);
            while (block.find()) regions.add(new int[] {block.start(1), block.end(1)});
            Matcher attr = STYLE_ATTRIBUTE.matcher(text);
            while (attr.find()) {
                int g = attr.start(1) >= 0 ? 1 : 2;
                regions.add(new int[] {attr.start(g), attr.end(g)});
            }
        } else {
            regions.add(new int[] {0, text.length()});
        }
        List<int[]> result = new ArrayList<>();
        for (int[] region : regions) {
            Matcher m = DECLARATION.matcher(text).region(region[0], region[1]);
            while (m.find()) {
                int valueStart = m.start(1);
                String value = text.substring(valueStart, m.end(1));
                Matcher imp = IMPORTANT.matcher(value);
                if (imp.find()) value = value.substring(0, imp.start());
                char quote = 0;
                int from = 0;
                for (int i = 0; i <= value.length(); i++) {
                    char c = i < value.length() ? value.charAt(i) : ',';
                    if (quote != 0) {
                        if (c == quote) quote = 0;
                    } else if (c == '"' || c == '\'') {
                        quote = c;
                    } else if (c == ',') {
                        int lo = from;
                        int hi = i;
                        while (lo < hi && Character.isWhitespace(value.charAt(lo))) lo++;
                        while (hi > lo && Character.isWhitespace(value.charAt(hi - 1))) hi--;
                        if (hi > lo) result.add(new int[] {valueStart + lo, valueStart + hi});
                        from = i + 1;
                    }
                }
            }
        }
        return result;
    }

    private static final Pattern FONT_FACE = Pattern.compile(
            "@font-face\\s*\\{([^}]*)\\}", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern FACE_FAMILY = Pattern.compile(
            "font-family\\s*:\\s*([^;}]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern REMOTE_URL = Pattern.compile("(?:https?:)?//[^\\s\"')<>]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern FAMILY_PARAM = Pattern.compile("(?:[?&;]|&amp;)family=([^&\\s]+)", Pattern.CASE_INSENSITIVE);

    /**
     * Adds (in lower case) the font families this text makes available: names declared in
     * {@code @font-face} rules, and families requested from web font services through
     * {@code family=} parameters in URLs (Google Fonts and compatible), for example in
     * {@code @import url(...)} or {@code <link href="...">}.
     */
    static void declaredFonts(String text, java.util.Set<String> out) {
        Matcher face = FONT_FACE.matcher(text);
        while (face.find()) {
            Matcher fam = FACE_FAMILY.matcher(face.group(1));
            if (fam.find()) {
                String name = fam.group(1).strip();
                if (name.length() >= 2 && (name.startsWith("\"") || name.startsWith("'"))
                        && name.charAt(name.length() - 1) == name.charAt(0)) {
                    name = name.substring(1, name.length() - 1).strip();
                }
                if (!name.isEmpty()) out.add(name.toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", " "));
            }
        }
        Matcher url = REMOTE_URL.matcher(text);
        while (url.find()) {
            Matcher param = FAMILY_PARAM.matcher(url.group());
            while (param.find()) {
                for (String part : param.group(1).split("\\|")) {
                    String name = part;
                    int colon = name.indexOf(':');
                    if (colon >= 0) name = name.substring(0, colon);
                    try {
                        name = java.net.URLDecoder.decode(name, java.nio.charset.StandardCharsets.UTF_8);
                    } catch (IllegalArgumentException ignored) {
                        // Leave undecoded
                    }
                    name = name.strip().toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", " ");
                    if (!name.isEmpty()) out.add(name);
                }
            }
        }
    }

    /** The span of the style attribute value or style block that contains the offset. */
    private static int[] htmlRegion(String text, int offset) {
        Matcher attr = STYLE_ATTRIBUTE.matcher(text);
        while (attr.find()) {
            int g = attr.start(1) >= 0 ? 1 : 2;
            if (offset >= attr.start(g) && offset <= attr.end(g)) return new int[] {attr.start(g), attr.end(g)};
        }
        Matcher block = STYLE_BLOCK.matcher(text);
        while (block.find()) {
            if (offset >= block.start(1) && offset <= block.end(1)) return new int[] {block.start(1), block.end(1)};
        }
        return null;
    }

    /** Splits a list at top-level commas and returns the entry nearest to the offset. */
    private static Pick pickEntry(String list, int listStart, int offset) {
        List<int[]> ranges = new ArrayList<>();
        char quote = 0;
        int from = 0;
        for (int i = 0; i <= list.length(); i++) {
            char c = i < list.length() ? list.charAt(i) : ',';
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == ',') {
                ranges.add(new int[] {from, i});
                from = i + 1;
            }
        }
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (int[] r : ranges) {
            String entry = list.substring(r[0], r[1]).strip();
            if (entry.isEmpty()) continue;
            int lo = listStart + r[0];
            int hi = listStart + r[1];
            int distance = offset < lo ? lo - offset : Math.max(0, offset - hi);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = entry;
            }
        }
        return best == null ? null : new Pick(list.strip(), best);
    }

    /**
     * Replaces every {@code font-family} declaration whose list equals an override key with
     * the single chosen font.
     */
    static String applyOverrides(String content, Map<String, String> overrides) {
        if (overrides.isEmpty()) return content;
        for (Map.Entry<String, String> e : overrides.entrySet()) {
            StringBuilder list = new StringBuilder();
            for (String token : e.getKey().strip().split("\\s+")) {
                if (list.length() > 0) list.append("\\s+");
                list.append(Pattern.quote(token));
            }
            // The lookahead keeps a longer list that merely starts with this one from matching
            Pattern p = Pattern.compile("(font-family\\s*:\\s*)" + list + "(?=\\s*(?:!|;|\\}|\"|'|<|/|$))",
                    Pattern.CASE_INSENSITIVE);
            content = p.matcher(content).replaceAll(
                    "$1" + Matcher.quoteReplacement(attributeSafe(e.getValue())));
        }
        return content;
    }

    /** Uses single quotes so the font name cannot end a double-quoted style attribute. */
    private static String attributeSafe(String font) {
        if (font.length() >= 2 && font.startsWith("\"") && font.endsWith("\"")) {
            return "'" + font.substring(1, font.length() - 1) + "'";
        }
        return font;
    }
}
