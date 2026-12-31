/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.audit;

import java.io.File;
import java.util.List;
import java.util.Locale;

/** Writes audit findings as plain text, CSV or HTML. File names are shown relative to a base folder. */
public final class AuditReport {

    private AuditReport() {}

    /** The format for a file name: .csv, .html/.htm, otherwise text. */
    public static String format(String fileName) {
        String n = fileName.toLowerCase(Locale.ROOT);
        if (n.endsWith(".csv")) return "csv";
        if (n.endsWith(".html") || n.endsWith(".htm")) return "html";
        return "txt";
    }

    public static String render(String format, List<Finding> findings, File base, String title) {
        return switch (format) {
            case "csv" -> csv(findings, base);
            case "html" -> html(findings, base, title);
            default -> text(findings, base, title);
        };
    }

    static String name(File f, File base) {
        if (base != null) {
            String b = base.getAbsolutePath(), p = f.getAbsolutePath();
            if (p.startsWith(b + File.separator)) return p.substring(b.length() + 1);
        }
        return f.getName();
    }

    public static String summary(List<Finding> findings) {
        int[] c = new int[Severity.values().length];
        for (Finding f : findings) c[f.severity().ordinal()]++;
        return c[0] + " error" + (c[0] == 1 ? "" : "s") + ", " + c[1] + " warning" + (c[1] == 1 ? "" : "s")
                + ", " + c[2] + " info";
    }

    static String text(List<Finding> findings, File base, String title) {
        StringBuilder sb = new StringBuilder(title).append('\n').append(summary(findings)).append("\n\n");
        for (Finding f : findings) {
            sb.append(name(f.file(), base)).append(':').append(f.line()).append("  ")
                    .append(f.severity().label()).append("  [").append(f.rule()).append("]  ").append(f.message()).append('\n');
        }
        return sb.toString();
    }

    static String csv(List<Finding> findings, File base) {
        StringBuilder sb = new StringBuilder("File,Line,Severity,Category,Rule,Message\r\n");
        for (Finding f : findings) {
            sb.append(q(name(f.file(), base))).append(',').append(f.line()).append(',').append(f.severity().label()).append(',')
                    .append(q(f.category())).append(',').append(q(f.rule())).append(',').append(q(f.message())).append("\r\n");
        }
        return sb.toString();
    }

    private static String q(String s) {
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    static String html(List<Finding> findings, File base, String title) {
        StringBuilder sb = new StringBuilder("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n<title>")
                .append(esc(title)).append("</title>\n<style>body{font-family:sans-serif;margin:2em;color:#222;background:#fff}"
                        + "table{border-collapse:collapse}th,td{border:1px solid #bbb;padding:4px 8px;text-align:left}"
                        + "th{background:#eee}.error{color:#a00;font-weight:bold}.warning{color:#7a4b00}.info{color:#555}</style>\n"
                        + "</head>\n<body>\n<h1>").append(esc(title)).append("</h1>\n<p>").append(summary(findings))
                .append("</p>\n<table>\n<tr><th>File</th><th>Line</th><th>Severity</th><th>Rule</th><th>Message</th></tr>\n");
        for (Finding f : findings) {
            sb.append("<tr><td>").append(esc(name(f.file(), base))).append("</td><td>").append(f.line())
                    .append("</td><td class=\"").append(f.severity().name().toLowerCase(Locale.ROOT)).append("\">")
                    .append(f.severity().label()).append("</td><td>").append(esc(f.rule())).append("</td><td>")
                    .append(esc(f.message())).append("</td></tr>\n");
        }
        return sb.append("</table>\n</body>\n</html>\n").toString();
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
