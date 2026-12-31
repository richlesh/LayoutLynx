/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.audit;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads CSS colors and computes WCAG 2 contrast ratios. */
public final class Contrast {

    private Contrast() {}

    private static final Map<String, Integer> NAMED = Map.ofEntries(
            Map.entry("black", 0x000000), Map.entry("white", 0xffffff), Map.entry("red", 0xff0000),
            Map.entry("green", 0x008000), Map.entry("blue", 0x0000ff), Map.entry("yellow", 0xffff00),
            Map.entry("gray", 0x808080), Map.entry("grey", 0x808080), Map.entry("silver", 0xc0c0c0),
            Map.entry("orange", 0xffa500), Map.entry("purple", 0x800080), Map.entry("navy", 0x000080),
            Map.entry("teal", 0x008080), Map.entry("maroon", 0x800000), Map.entry("olive", 0x808000),
            Map.entry("lime", 0x00ff00), Map.entry("aqua", 0x00ffff), Map.entry("cyan", 0x00ffff),
            Map.entry("fuchsia", 0xff00ff), Map.entry("magenta", 0xff00ff), Map.entry("pink", 0xffc0cb),
            Map.entry("brown", 0xa52a2a), Map.entry("gold", 0xffd700), Map.entry("lightgray", 0xd3d3d3),
            Map.entry("lightgrey", 0xd3d3d3), Map.entry("darkgray", 0xa9a9a9), Map.entry("darkgrey", 0xa9a9a9),
            Map.entry("lightblue", 0xadd8e6), Map.entry("darkblue", 0x00008b), Map.entry("darkgreen", 0x006400),
            Map.entry("darkred", 0x8b0000), Map.entry("lightgreen", 0x90ee90), Map.entry("lightyellow", 0xffffe0),
            Map.entry("whitesmoke", 0xf5f5f5), Map.entry("beige", 0xf5f5dc), Map.entry("ivory", 0xfffff0),
            Map.entry("tomato", 0xff6347), Map.entry("coral", 0xff7f50), Map.entry("crimson", 0xdc143c));

    private static final Pattern FUNC = Pattern.compile("^(rgba?|hsla?)\\(([^)]*)\\)$");

    /**
     * Parses a CSS color to 0xRRGGBB. Returns -1 when the value is not a plain opaque color this class
     * understands (transparent, partly transparent, currentcolor, var(), gradients, unknown names).
     */
    public static int parse(String value) {
        String v = value.strip().toLowerCase(Locale.ROOT);
        if (v.startsWith("#")) {
            String h = v.substring(1);
            if (!h.matches("[0-9a-f]+")) return -1;
            switch (h.length()) {
                case 3: return expand(h);
                case 6: return Integer.parseInt(h, 16);
                case 4: return h.charAt(3) == 'f' ? expand(h.substring(0, 3)) : -1;
                case 8: return h.endsWith("ff") ? Integer.parseInt(h.substring(0, 6), 16) : -1;
                default: return -1;
            }
        }
        Integer named = NAMED.get(v);
        if (named != null) return named;
        Matcher m = FUNC.matcher(v);
        if (!m.matches()) return -1;
        String[] p = m.group(2).trim().split("[\\s,/]+");
        if (p.length < 3) return -1;
        if (p.length > 3 && !isOpaque(p[3])) return -1;
        try {
            if (m.group(1).startsWith("rgb")) {
                return (channel(p[0]) << 16) | (channel(p[1]) << 8) | channel(p[2]);
            }
            double h = Double.parseDouble(p[0].replace("deg", ""));
            double s = Double.parseDouble(p[1].replace("%", "")) / 100;
            double l = Double.parseDouble(p[2].replace("%", "")) / 100;
            return hsl(h, s, l);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static boolean isOpaque(String a) {
        try {
            return a.endsWith("%") ? Double.parseDouble(a.replace("%", "")) >= 100 : Double.parseDouble(a) >= 1;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static int expand(String h) {
        int r = Character.digit(h.charAt(0), 16), g = Character.digit(h.charAt(1), 16), b = Character.digit(h.charAt(2), 16);
        return ((r * 17) << 16) | ((g * 17) << 8) | (b * 17);
    }

    private static int channel(String s) {
        double d = s.endsWith("%") ? Double.parseDouble(s.replace("%", "")) * 2.55 : Double.parseDouble(s);
        return (int) Math.max(0, Math.min(255, Math.round(d)));
    }

    private static int hsl(double h, double s, double l) {
        h = ((h % 360) + 360) % 360 / 360;
        double q = l < 0.5 ? l * (1 + s) : l + s - l * s, p = 2 * l - q;
        return ((int) Math.round(hue(p, q, h + 1.0 / 3) * 255) << 16)
                | ((int) Math.round(hue(p, q, h) * 255) << 8) | (int) Math.round(hue(p, q, h - 1.0 / 3) * 255);
    }

    private static double hue(double p, double q, double t) {
        if (t < 0) t += 1;
        if (t > 1) t -= 1;
        if (t < 1.0 / 6) return p + (q - p) * 6 * t;
        if (t < 0.5) return q;
        if (t < 2.0 / 3) return p + (q - p) * (2.0 / 3 - t) * 6;
        return p;
    }

    /** WCAG relative luminance of 0xRRGGBB. */
    public static double luminance(int rgb) {
        return 0.2126 * lin((rgb >> 16) & 255) + 0.7152 * lin((rgb >> 8) & 255) + 0.0722 * lin(rgb & 255);
    }

    private static double lin(int c) {
        double s = c / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    /** WCAG contrast ratio, 1 to 21. */
    public static double ratio(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }
}
