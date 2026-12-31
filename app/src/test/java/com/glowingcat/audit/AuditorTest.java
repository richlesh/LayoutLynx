/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.audit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class AuditorTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private File write(String name, String text) throws Exception {
        File f = new File(tmp.getRoot(), name);
        f.getParentFile().mkdirs();
        Files.writeString(f.toPath(), text);
        return f;
    }

    private List<Finding> audit(File... files) {
        return new Auditor(f -> Files.readString(f.toPath())).audit(List.of(files), List.of());
    }

    private static Finding find(List<Finding> list, String rule) {
        for (Finding f : list) if (f.rule().equals(rule)) return f;
        return null;
    }

    @Test
    public void contrastRatios() {
        assertEquals(21.0, Contrast.ratio(0x000000, 0xffffff), 0.01);
        assertEquals(1.0, Contrast.ratio(0x777777, 0x777777), 0.01);
        assertEquals(0xff0000, Contrast.parse("red"));
        assertEquals(0x112233, Contrast.parse("#123"));
        assertEquals(0x0a141e, Contrast.parse("rgb(10, 20, 30)"));
        assertEquals(-1, Contrast.parse("rgba(0,0,0,0.5)"));
        assertEquals(0x00ff00, Contrast.parse("hsl(120, 100%, 50%)"));
    }

    @Test
    public void cssRules() throws Exception {
        File css = write("a.css",
                ":root { --fg: #aaa; }\n"
              + "p { color: var(--fg); background: #fff; }\n"
              + "a { colour: red; width: 10; color: #12; }\n"
              + "button { outline: none; }\n"
              + "div { margin: 0; margin: 0; }\n"
              + "p { }\n");
        List<Finding> r = audit(css);
        assertEquals(2, find(r, "color-contrast").line());
        assertTrue(find(r, "unknown-property").message().contains("color"));
        assertEquals(3, find(r, "missing-unit").line());
        assertEquals(3, find(r, "invalid-color").line());
        assertEquals(4, find(r, "outline-removed").line());
        assertEquals(5, find(r, "duplicate-declaration").line());
        assertEquals(6, find(r, "duplicate-selector").line());
    }

    @Test
    public void focusStyleElsewhereSilencesOutlineWarning() throws Exception {
        File css = write("b.css", "a { outline: none; }\na:focus-visible { box-shadow: 0 0 0 2px blue; }\n");
        assertEquals(null, find(audit(css), "outline-removed"));
    }

    @Test
    public void syntaxProblems() throws Exception {
        File css = write("c.css", "a { color red }\nb { color: red;\n");
        List<Finding> r = audit(css);
        assertTrue(r.stream().anyMatch(f -> f.message().contains("no colon")));
        assertTrue(r.stream().anyMatch(f -> f.message().contains("Missing closing brace")));
    }

    @Test
    public void htmlRulesWithStyleBlockLines() throws Exception {
        File html = write("p.html", "<!DOCTYPE html>\n<html>\n<head>\n<style>\nh1 { color: #999; background: #fff; }\n</style>\n</head>\n<body>\n"
                + "<h1></h1><h3 id=\"x\">t</h3><img src=\"a.png\">\n<div id=\"x\" aria-labelledby=\"nope\" tabindex=\"3\"></div>\n"
                + "<button></button><label for=\"zz\">z</label>\n</body>\n</html>\n");
        List<Finding> r = audit(html);
        assertEquals(5, find(r, "color-contrast").line());
        assertEquals(2, find(r, "html-lang").line());
        assertEquals(1, find(r, "doc-title").line());
        assertEquals(9, find(r, "img-alt").line());
        assertEquals(9, find(r, "heading-order").line());
        assertEquals(9, find(r, "empty-heading").line());
        assertEquals(10, find(r, "duplicate-id").line());
        assertEquals(10, find(r, "aria-ref").line());
        assertEquals(10, find(r, "tabindex").line());
        assertEquals(11, find(r, "button-name").line());
        assertEquals(11, find(r, "label-for").line());
    }

    @Test
    public void inlineStyleContrastAndUnusedClass() throws Exception {
        File html = write("q.html", "<html lang=\"en\"><title>t</title><p class=\"used\" style=\"color:#ccc;background:#fff\">x</p></html>");
        File css = write("q.css", ".used{margin:0}\n.gone{margin:0}\n#nope{margin:0}\n");
        List<Finding> all = new Auditor(f -> Files.readString(f.toPath())).audit(List.of(html, css), List.of(html));
        assertTrue(find(all, "color-contrast") != null);
        List<String> unused = new ArrayList<>();
        for (Finding f : all) if (f.rule().equals("unused-selector")) unused.add(f.message().split(" ")[1]);
        assertEquals(List.of(".gone", "#nope"), unused.stream().map(s -> s.startsWith(".") || s.startsWith("#") ? s : s).toList());
    }

    @Test
    public void reportFormats() throws Exception {
        File css = write("d.css", "a { colour: red; }\n");
        List<Finding> r = audit(css);
        assertEquals("csv", AuditReport.format("x.CSV"));
        assertTrue(AuditReport.csv(r, tmp.getRoot()).startsWith("File,Line,Severity"));
        assertTrue(AuditReport.csv(r, tmp.getRoot()).contains("\"d.css\",1,Warning"));
        assertTrue(AuditReport.html(r, tmp.getRoot(), "T<").contains("<title>T&lt;</title>"));
        assertTrue(AuditReport.text(r, tmp.getRoot(), "T").contains("d.css:1"));
    }
}
