/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Builds whole tables: an empty shell, or a table made from delimited text. */
public final class HtmlTables {

    private HtmlTables() {}

    /** How the columns of selected text are separated. */
    public enum Delimiter { TAB, COMMA, SEMICOLON, PIPE, SPACES, CUSTOM }

    /** Options for a table. Blank strings leave an attribute out. */
    public record Options(boolean headerRow, boolean footerRow, String caption, String border, String width,
                          String cssClass, String id, boolean xhtml) {
        public static Options plain() {
            return new Options(false, false, "", "", "", "", "", false);
        }
    }

    /** A table text and the offset of the first cell's content. */
    public record Built(String text, int caret) {}

    /** An empty table with {@code rows} body rows of {@code cols} cells. */
    public static Built shell(int rows, int cols, Options o, String indent) {
        List<List<String>> body = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            List<String> row = new ArrayList<>();
            for (int c = 0; c < cols; c++) row.add("");
            body.add(row);
        }
        List<String> header = null;
        if (o.headerRow()) {
            header = new ArrayList<>();
            for (int c = 0; c < cols; c++) header.add("");
        }
        List<String> footer = null;
        if (o.footerRow()) {
            footer = new ArrayList<>();
            for (int c = 0; c < cols; c++) footer.add("");
        }
        return build(header, body, footer, o, indent);
    }

    /** A table from text: one row per line, cells split by the delimiter. */
    public static Built fromText(String text, Delimiter delimiter, String custom, boolean firstRowIsHeader,
                                 Options o, String indent) {
        List<List<String>> rows = parse(text, delimiter, custom);
        if (rows.isEmpty()) rows.add(new ArrayList<>(List.of("")));
        int cols = 0;
        for (List<String> r : rows) cols = Math.max(cols, r.size());
        for (List<String> r : rows) while (r.size() < cols) r.add("");
        List<String> header = null;
        if (firstRowIsHeader) header = rows.remove(0);
        return build(header, rows, null, o, indent);
    }

    private static Built build(List<String> header, List<List<String>> body, List<String> footer, Options o, String indent) {
        Map<String, String> attrs = new LinkedHashMap<>();
        putIfSet(attrs, "id", o.id());
        putIfSet(attrs, "class", o.cssClass());
        putIfSet(attrs, "border", o.border());
        putIfSet(attrs, "width", o.width());
        StringBuilder sb = new StringBuilder(HtmlEdit.openTag("table", attrs, o.xhtml())).append('\n');
        if (!o.caption().isBlank()) sb.append(indent).append("<caption>").append(escape(o.caption())).append("</caption>\n");
        boolean sections = header != null || footer != null;
        String rowIndent = sections ? indent + indent : indent;
        if (header != null) {
            sb.append(indent).append("<thead>\n");
            row(sb, header, "th", rowIndent, indent);
            sb.append(indent).append("</thead>\n");
        }
        if (sections) sb.append(indent).append("<tbody>\n");
        for (List<String> r : body) row(sb, r, "td", rowIndent, indent);
        if (sections) sb.append(indent).append("</tbody>\n");
        if (footer != null) {
            sb.append(indent).append("<tfoot>\n");
            row(sb, footer, "td", rowIndent, indent);
            sb.append(indent).append("</tfoot>\n");
        }
        sb.append("</table>");
        String out = sb.toString();
        int cell = findFirstCell(out);
        return new Built(out, cell >= 0 ? cell : out.length());
    }

    private static int findFirstCell(String out) {
        java.util.regex.Matcher m = Pattern.compile("<t[dh]>").matcher(out);
        return m.find() ? m.end() : -1;
    }

    private static void row(StringBuilder sb, List<String> cells, String cellTag, String rowIndent, String indent) {
        sb.append(rowIndent).append("<tr>\n");
        for (String c : cells) {
            sb.append(rowIndent).append(indent).append('<').append(cellTag).append('>').append(escape(c))
                    .append("</").append(cellTag).append(">\n");
        }
        sb.append(rowIndent).append("</tr>\n");
    }

    private static void putIfSet(Map<String, String> attrs, String name, String value) {
        if (value != null && !value.isBlank()) attrs.put(name, value.strip());
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // ---------------------------------------------------------------- parsing

    /** Splits text into rows of cells. Blank lines are skipped. */
    public static List<List<String>> parse(String text, Delimiter delimiter, String custom) {
        List<List<String>> rows = new ArrayList<>();
        if (delimiter == Delimiter.COMMA) {
            return parseCsv(text, ',');
        }
        if (delimiter == Delimiter.SEMICOLON) {
            return parseCsv(text, ';');
        }
        for (String line : text.split("\\R")) {
            if (line.isBlank()) continue;
            String[] parts = switch (delimiter) {
                case TAB -> line.split("\t", -1);
                case PIPE -> {
                    String l = line.strip();
                    if (l.startsWith("|")) l = l.substring(1);
                    if (l.endsWith("|")) l = l.substring(0, l.length() - 1);
                    yield l.split("\\|", -1);
                }
                case SPACES -> line.strip().split(" {2,}|\t+", -1);
                case CUSTOM -> custom == null || custom.isEmpty() ? new String[]{line} : line.split(Pattern.quote(custom), -1);
                default -> new String[]{line};
            };
            List<String> row = new ArrayList<>();
            for (String p : parts) row.add(p.strip());
            rows.add(row);
        }
        return rows;
    }

    /** Parses delimiter-separated text, honoring double-quoted cells that hold delimiters, quotes or line breaks. */
    private static List<List<String>> parseCsv(String text, char sep) {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        boolean any = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') { cell.append('"'); i++; }
                    else quoted = false;
                } else {
                    cell.append(c);
                }
            } else if (c == '"' && cell.toString().isBlank()) {
                quoted = true;
                cell.setLength(0);
                any = true;
            } else if (c == sep) {
                row.add(cell.toString().strip());
                cell.setLength(0);
                any = true;
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                if (any || !cell.toString().isBlank()) {
                    row.add(cell.toString().strip());
                    rows.add(row);
                }
                row = new ArrayList<>();
                cell.setLength(0);
                any = false;
            } else {
                cell.append(c);
                any = true;
            }
        }
        if (any || !cell.toString().isBlank()) {
            row.add(cell.toString().strip());
            rows.add(row);
        }
        return rows;
    }
}
