/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class HtmlLogicTest {

    // ------------------------------------------------------------ scanner

    @Test
    public void scannerFindsTagsAndSkipsScriptContent() {
        String html = "<p class=\"a>b\">x</p><script>if (a<b) {}</script><br><!-- c --><!DOCTYPE html>";
        List<HtmlScanner.Tag> tags = HtmlScanner.scan(html);
        StringBuilder names = new StringBuilder();
        for (HtmlScanner.Tag t : tags) names.append(t.kind()).append(':').append(t.name()).append(' ');
        assertEquals("OPEN:p CLOSE:p OPEN:script CLOSE:script SELF:br COMMENT: DECL: ", names.toString());
        assertEquals("<p class=\"a>b\">", html.substring(tags.get(0).start(), tags.get(0).end()));
    }

    @Test
    public void attributesKeepOrderAndBareNames() {
        Map<String, String> a = HtmlScanner.attributes("<input type=text NAME='n' disabled value=\"a b\" />");
        assertEquals("[type, NAME, disabled, value]", a.keySet().toString());
        assertEquals("text", a.get("type"));
        assertEquals("n", a.get("NAME"));
        assertNull(a.get("disabled"));
        assertEquals("a b", a.get("value"));
    }

    @Test
    public void closeCurrentTagUsesInnermostOpenElementAndSourceCase() {
        assertEquals("</p>", HtmlEdit.closeTagAt("<div><p>text", 12));
        assertEquals("</div>", HtmlEdit.closeTagAt("<div><p>text</p>", 16));
        assertEquals("</DIV>", HtmlEdit.closeTagAt("<DIV>x", 6));
        assertNull(HtmlEdit.closeTagAt("<p>a</p>", 8));
        // Void elements never need closing
        assertEquals("</div>", HtmlEdit.closeTagAt("<div><br><img src=a>", 20));
        // Inside a tag, the tag itself is not yet open
        assertEquals("</div>", HtmlEdit.closeTagAt("<div><p class=\"x\">", 12));
    }

    @Test
    public void balanceTagsGrowsFromContentToElementToParent() {
        String html = "<div><p>hello</p></div>";
        int caret = html.indexOf("ell");
        int[] r = HtmlEdit.balanceRange(html, caret, caret);
        assertEquals("hello", html.substring(r[0], r[1]));
        r = HtmlEdit.balanceRange(html, r[0], r[1]);
        assertEquals("<p>hello</p>", html.substring(r[0], r[1]));
        // The div's content is the same range as the p, so the next step is the whole div
        r = HtmlEdit.balanceRange(html, r[0], r[1]);
        assertEquals(html, html.substring(r[0], r[1]));
        assertNull(HtmlEdit.balanceRange(html, r[0], r[1]));
    }

    @Test
    public void unbalancedFindsStrayAndMissingTags() {
        assertTrue(HtmlEdit.unbalanced("<div><p>a</p></div>").isEmpty());
        assertEquals(1, HtmlEdit.unbalanced("<div><b>a</div>").size());
        assertEquals(1, HtmlEdit.unbalanced("a</span>").size());
        assertTrue(HtmlEdit.unbalanced("<ul><li>a<li>b</ul>").size() == 2);
    }

    @Test
    public void tagToEditFindsTagAtCaretEndTagOrEnclosingElement() {
        String html = "<div id=a><p>text</p></div>";
        assertEquals("p", HtmlEdit.tagToEdit(html, html.indexOf("<p>") + 2).name());
        assertEquals("p", HtmlEdit.tagToEdit(html, html.indexOf("</p>") + 3).name());
        assertEquals("p", HtmlEdit.tagToEdit(html, html.indexOf("text") + 1).name());
        assertEquals("div", HtmlEdit.tagToEdit(html, 3).name());
    }

    // ------------------------------------------------------------ building

    @Test
    public void openTagEscapesQuotesAndHandlesXhtml() {
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("src", "a&b.png");
        attrs.put("alt", "say \"hi\"");
        assertEquals("<img src=\"a&amp;b.png\" alt=\"say &quot;hi&quot;\">", HtmlEdit.openTag("img", attrs, false));
        assertEquals("<img src=\"a&amp;b.png\" alt=\"say &quot;hi&quot;\" />", HtmlEdit.openTag("img", attrs, true));
        Map<String, String> bare = new LinkedHashMap<>();
        bare.put("disabled", null);
        assertEquals("<button disabled>", HtmlEdit.openTag("button", bare, false));
        assertEquals("<button disabled=\"disabled\">", HtmlEdit.openTag("button", bare, true));
    }

    @Test
    public void existingEntitiesInAttributesAreNotEscapedAgain() {
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("href", "x?a=1&amp;b=2&c=3&#38;d&copy;e");
        assertEquals("<a href=\"x?a=1&amp;b=2&amp;c=3&#38;d&copy;e\">", HtmlEdit.openTag("a", attrs, false));
        // Editing a tag and writing it back unchanged gives the same tag
        String original = "<a href=\"x?a=1&amp;b=2\" title=\"say &quot;hi&quot;\">";
        assertEquals(original, HtmlEdit.openTag("a", HtmlScanner.attributes(original), false));
    }

    @Test
    public void elementWrapsSelectionOrPlacesCaretInside() {
        HtmlEdit.Edit wrapped = HtmlEdit.element("em", Map.of(), "", "word", 4, 8, false);
        assertEquals("abc <em>word</em> def", wrapped.applyTo("abc word def"));
        HtmlEdit.Edit empty = HtmlEdit.element("strong", Map.of(), "", "", 3, 3, false);
        assertEquals("abc<strong></strong>def", empty.applyTo("abcdef"));
        assertEquals(3 + "<strong>".length(), empty.offset() + empty.caret());
        HtmlEdit.Edit hr = HtmlEdit.element("hr", Map.of(), "", "sel", 0, 3, true);
        assertEquals("sel<hr />", hr.applyTo("sel"));
    }

    @Test
    public void listsBuildFromSelectedLines() {
        assertEquals("<ul>\n  <li>a</li>\n  <li>b</li>\n</ul>", HtmlEdit.list("ul", "a\n\n b\n", "  "));
        assertEquals("<ol>\n  <li></li>\n</ol>", HtmlEdit.list("ol", "", "  "));
        assertEquals("<dl>\n  <dt>t</dt>\n  <dd>d</dd>\n  <dt>t2</dt>\n  <dd></dd>\n</dl>",
                HtmlEdit.definitionList("t\nd\nt2", "  "));
        assertEquals("<li>a</li>\n<li>b</li>", HtmlEdit.listItems("a\nb"));
    }

    @Test
    public void tagCaseChangesNamesButNotValuesOrText() {
        String html = "<DIV CLASS=\"Big\"><A HREF='X.html' Target=_blank>Text</A><BR/></DIV><script>IF(A<B)</script>";
        assertEquals("<div class=\"Big\"><a href='X.html' target=_blank>Text</a><br/></div><script>IF(A<B)</script>",
                HtmlEdit.convertTagCase(html, false));
        assertEquals("<P ID=\"a\">x</P>", HtmlEdit.convertTagCase("<p id=\"a\">x</p>", true));
    }

    @Test
    public void headInsertGoesBeforeCloseHeadOnlyWhenCaretIsOutsideHead() {
        String doc = "<html>\n<head>\n  <title>t</title>\n</head>\n<body></body>\n</html>";
        HtmlEdit.Edit e = HtmlEdit.insertInHead(doc, "<meta name=\"a\">", 5, "  ", doc.indexOf("<body>"));
        assertEquals("<html>\n<head>\n  <title>t</title>\n  <meta name=\"a\">\n</head>\n<body></body>\n</html>", e.applyTo(doc));
        assertNull(HtmlEdit.insertInHead(doc, "<meta>", 0, "  ", doc.indexOf("<title>")));
    }

    // ------------------------------------------------------------ document

    @Test
    public void docTypeIsDetectedReplacedAndFixesXmlns() {
        String html5 = "<!DOCTYPE html>\n<html lang=\"en\"><head></head></html>";
        assertEquals(HtmlDocument.DocType.HTML5, HtmlDocument.detectDocType(html5));
        String x = HtmlDocument.setDocType(html5, HtmlDocument.DocType.XHTML10_STRICT);
        assertEquals(HtmlDocument.DocType.XHTML10_STRICT, HtmlDocument.detectDocType(x));
        assertTrue(x.contains("<html xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"en\">"));
        String back = HtmlDocument.setDocType(x, HtmlDocument.DocType.HTML401_TRANSITIONAL);
        assertEquals(HtmlDocument.DocType.HTML401_TRANSITIONAL, HtmlDocument.detectDocType(back));
        assertFalse(back.contains("xmlns"));
        String none = HtmlDocument.setDocType("<html></html>", HtmlDocument.DocType.HTML5);
        assertTrue(none.startsWith("<!DOCTYPE html>\n<html>"));
        assertNull(HtmlDocument.detectDocType("<html></html>"));
    }

    @Test
    public void charsetIsReplacedOrAddedInTheHead() {
        String doc = "<!DOCTYPE html>\n<html>\n<head>\n  <meta charset=\"iso-8859-1\">\n</head></html>";
        assertEquals("iso-8859-1", HtmlDocument.detectCharset(doc));
        String utf = HtmlDocument.setCharset(doc, "UTF-8", "  ");
        assertEquals("UTF-8", HtmlDocument.detectCharset(utf));
        assertEquals(1, utf.split("<meta", -1).length - 1);

        String fresh = "<!DOCTYPE html>\n<html>\n<head>\n</head></html>";
        assertEquals("<!DOCTYPE html>\n<html>\n<head>\n  <meta charset=\"UTF-8\">\n</head></html>",
                HtmlDocument.setCharset(fresh, "UTF-8", "  "));

        String html4 = HtmlDocument.setCharset("<!DOCTYPE HTML PUBLIC \"-//W3C//DTD HTML 4.01//EN\">\n<html><head></head></html>",
                "Shift_JIS", "  ");
        assertTrue(html4.contains("<meta http-equiv=\"Content-Type\" content=\"text/html; charset=Shift_JIS\">"));
        assertEquals("Shift_JIS", HtmlDocument.detectCharset(html4));

        assertNull(HtmlDocument.setCharset("<p>no head</p>", "UTF-8", "  "));
    }

    // ------------------------------------------------------------ tables

    @Test
    public void tableShellHasHeaderBodyAndCaret() {
        HtmlTables.Options o = new HtmlTables.Options(true, false, "Sales", "1", "", "", "", false);
        HtmlTables.Built b = HtmlTables.shell(2, 2, o, "  ");
        String expected = String.join("\n",
                "<table border=\"1\">",
                "  <caption>Sales</caption>",
                "  <thead>",
                "    <tr>",
                "      <th></th>",
                "      <th></th>",
                "    </tr>",
                "  </thead>",
                "  <tbody>",
                "    <tr>",
                "      <td></td>",
                "      <td></td>",
                "    </tr>",
                "    <tr>",
                "      <td></td>",
                "      <td></td>",
                "    </tr>",
                "  </tbody>",
                "</table>");
        assertEquals(expected, b.text());
        assertTrue(b.text().substring(0, b.caret()).endsWith("<th>"));
    }

    @Test
    public void tableFromTextPadsRaggedRowsEscapesAndHonorsCsvQuotes() {
        HtmlTables.Built b = HtmlTables.fromText("Name,Note\n\"Smith, J\",\"a \"\"q\"\" <b>\"\nLone", HtmlTables.Delimiter.COMMA, "",
                true, HtmlTables.Options.plain(), " ");
        String t = b.text();
        assertTrue(t, t.contains("<th>Name</th>"));
        assertTrue(t, t.contains("<td>Smith, J</td>"));
        assertTrue(t, t.contains("<td>a \"q\" &lt;b&gt;</td>"));
        assertTrue(t, t.contains("<td>Lone</td>"));
        assertTrue("short row is padded", t.contains("<td></td>"));
        assertEquals(4, t.split("<td>", -1).length - 1);
    }

    @Test
    public void delimitersSplitCells() {
        assertEquals("[[a, b], [c, d]]", HtmlTables.parse("a\tb\nc\td", HtmlTables.Delimiter.TAB, "").toString());
        assertEquals("[[a, b], [c, d]]", HtmlTables.parse("| a | b |\n| c | d |", HtmlTables.Delimiter.PIPE, "").toString());
        assertEquals("[[one, two words], [x, y]]", HtmlTables.parse("one   two words\nx  y", HtmlTables.Delimiter.SPACES, "").toString());
        assertEquals("[[a, b]]", HtmlTables.parse("a::b", HtmlTables.Delimiter.CUSTOM, "::").toString());
        assertEquals("[[a, b], [c]]", HtmlTables.parse("a;b\n\nc", HtmlTables.Delimiter.SEMICOLON, "").toString());
    }

    // ------------------------------------------------------------ text conversion

    @Test
    public void textToHtmlMakesParagraphsBreaksAndLinks() {
        HtmlText.ToHtmlOptions o = new HtmlText.ToHtmlOptions(true, true, true, false, false);
        String out = HtmlText.textToHtml("Tom & Jerry <3\nsecond line\n\nSee https://x.com/a?b=1&c=2.", o);
        assertEquals("<p>Tom &amp; Jerry &lt;3<br>\nsecond line</p>\n<p>See <a href=\"https://x.com/a?b=1&amp;c=2\">https://x.com/a?b=1&amp;c=2</a>.</p>", out);
        assertEquals("<p>caf&eacute;</p>", HtmlText.textToHtml("caf\u00e9", new HtmlText.ToHtmlOptions(true, false, false, true, false)));
        assertEquals("a<br />\nb", HtmlText.textToHtml("a\nb", new HtmlText.ToHtmlOptions(false, true, false, false, true)));
    }

    @Test
    public void htmlToTextStripsTagsDecodesEntitiesAndKeepsStructure() {
        String html = "<html><head><title>T</title><style>p{}</style></head><body><h1>Head</h1>"
                + "<p>One &amp; two&nbsp;three <a href=\"http://x.com\">link</a></p><ul><li>a</li><li>b</li></ul>"
                + "<script>x()</script><!-- no -->&#65;&copy;</body></html>";
        String text = HtmlText.htmlToText(html, true);
        assertEquals("Head\n\nOne & two three link (http://x.com)\n\n* a\n* b\n\nA\u00a9", text);
        assertEquals("One link", HtmlText.htmlToText("<p>One <a href=\"http://x.com\">link</a></p>", false));
    }

    @Test
    public void cleanRunsTheChosenSteps() {
        String html = "<P>Keep</P>\n<p></p>\n<p>&nbsp;</p>   \n\n\n\n<B>bold</B> <font color=red>red</font><!-- gone -->\n"
                + "<pre>  keep   \n\n\n\nspaces  </pre>\n<span class=x></span>";
        HtmlText.CleanOptions all = new HtmlText.CleanOptions(true, true, true, true, true, true, true);
        String out = HtmlText.clean(html, all);
        assertEquals("<p>Keep</p>\n\n<strong>bold</strong> red\n<pre>  keep   \n\n\n\nspaces  </pre>\n<span class=x></span>", out);
        assertFalse(out.contains("<font"));
        assertFalse(out.contains("gone"));
        assertTrue(out.contains("<pre>  keep   \n\n\n\nspaces  </pre>"));
        assertTrue("elements with attributes stay", out.contains("<span class=x></span>"));
        HtmlText.CleanOptions none = new HtmlText.CleanOptions(false, false, false, false, false, false, false);
        assertEquals(html, HtmlText.clean(html, none));
    }

    // ------------------------------------------------------------ checks

    @Test
    public void localLinkCheckFindsMissingFilesAndAnchors() throws Exception {
        File dir = Files.createTempDirectory("ll-links").toFile();
        new File(dir, "exists.html").createNewFile();
        new File(dir, "my file.png").createNewFile();
        String html = "<a href=\"exists.html#x\">a</a><a href=\"missing.html\">b</a><img src=\"my%20file.png\">"
                + "<a href=\"#sec\">c</a><a href=\"#nope\">d</a><h2 id=\"sec\">s</h2>"
                + "<a href=\"https://example.com\">e</a><a href=\"mailto:a@b.c\">f</a><a href=\"/rooted\">g</a>";
        List<HtmlChecks.Issue> issues = HtmlChecks.localLinkIssues(html, dir);
        assertEquals(issues.toString(), 2, issues.size());
        assertTrue(issues.get(0).message().contains("missing.html"));
        assertTrue(issues.get(1).message().contains("nope"));
        assertEquals(8, HtmlChecks.links(html).size());
        assertTrue(HtmlChecks.isRemote("HTTPS://x"));
        assertFalse(HtmlChecks.isRemote("page.html"));
    }

    @Test
    public void accessibilityFindsCommonProblems() {
        String html = "<!DOCTYPE html><html><head></head><body><h1>A</h1><h3>B</h3>"
                + "<img src=a.png><img src=b.png alt=\"\"><input type=text name=n><input type=text id=ok><label for=ok>ok</label>"
                + "<label>in <input type=text></label><input type=hidden>"
                + "<a href=\"x.html\"></a><a href=\"y.html\">click here</a><a href=\"z.html\"><img src=z.png alt=\"Zed\"></a>"
                + "<table><tr><td>x</td></tr></table><iframe src=f.html></iframe><marquee>m</marquee></body></html>";
        String all = HtmlChecks.accessibility(html).stream().map(HtmlChecks.Issue::message).reduce("", (a, b) -> a + b + "|");
        assertTrue(all, all.contains("no lang attribute"));
        assertTrue(all, all.contains("no <title>"));
        assertTrue(all, all.contains("skips from h1 to h3"));
        assertEquals(1, all.split("Image has no alt", -1).length - 1);
        assertEquals(1, all.split("Form field", -1).length - 1);
        assertTrue(all, all.contains("Link has no text"));
        assertTrue(all, all.contains("click here"));
        assertTrue(all, all.contains("no header cells"));
        assertTrue(all, all.contains("<iframe> has no title"));
        assertTrue(all, all.contains("<marquee>"));
        assertEquals(1, all.split("Link has no text", -1).length - 1);

        String good = "<!DOCTYPE html><html lang=en><head><title>T</title></head><body><h1>A</h1><img src=a alt=x></body></html>";
        assertTrue(HtmlChecks.accessibility(good).isEmpty());
        assertNotNull(HtmlChecks.accessibility("<img src=a>"));
        assertEquals(1, HtmlChecks.accessibility("<img src=a>").size());
    }

    @Test
    public void nonAsciiCharactersUseNamedEntitiesWhenOneExistsAndHexOtherwise() {
        HtmlText.ToHtmlOptions o = new HtmlText.ToHtmlOptions(false, false, false, true, false);
        assertEquals("&copy; &eacute; &mdash; &euro; &alpha;", HtmlText.textToHtml("\u00a9 \u00e9 \u2014 \u20ac \u03b1", o));
        assertEquals("&#x1F600; &#x4E2D;", HtmlText.textToHtml("\uD83D\uDE00 \u4e2d", o));
        assertEquals("&#xE9; &#xA9; &amp; &lt;", HtmlText.textToHtml("\u00e9 \u00a9 & <",
                new HtmlText.ToHtmlOptions(false, false, false, true, true)));
        assertEquals("\u00e9 &amp;", HtmlText.textToHtml("\u00e9 &", new HtmlText.ToHtmlOptions(false, false, false, false, false)));
    }

    @Test
    public void namedEntitiesFromTheTableAreDecoded() {
        assertEquals("\u00e9 \u03b1 \u2014", HtmlText.decodeEntities("&eacute; &alpha; &mdash;"));
    }

    @Test
    public void wrappingASelectionKeepsItsLineBreaksAndSpacesExactly() {
        String sel = "  line one\n\n\tline two  \r\n";
        Map<String, String> attrs = new LinkedHashMap<>();
        attrs.put("class", "note");
        HtmlEdit.Edit e = HtmlEdit.element("div", attrs, "", sel, 5, 5 + sel.length(), false);
        assertEquals("<div class=\"note\">" + sel + "</div>", e.text());
        assertEquals(5, e.offset());
        assertEquals(sel.length(), e.length());
    }

    private static String removeTag(String marked) {
        // [ and ] mark the selection, | the insertion point
        int s = marked.indexOf('['), e;
        String text;
        if (s >= 0) {
            text = marked.replace("[", "");
            e = text.indexOf(']');
            text = text.replace("]", "");
        } else {
            s = marked.indexOf('|');
            text = marked.replace("|", "");
            e = s;
        }
        HtmlEdit.Edit edit = HtmlEdit.removeTag(text, s, e);
        return edit == null ? null : edit.applyTo(text);
    }

    @Test
    public void removeTagWithTheCaretInATagRemovesItAndItsPartner() {
        assertEquals("<p>a b c</p>", removeTag("<p>a <b|>b</b> c</p>"));
        assertEquals("<p>a b c</p>", removeTag("<p>a <b>b</|b> c</p>"));
        assertEquals("<p>ab</p>", removeTag("<p>a<b|r>b</p>"));
    }

    @Test
    public void removeTagWithACaretOrSelectionInTextRemovesTheInnermostElementAroundIt() {
        assertEquals("<p><b>bo  ld</b></p>", removeTag("<p><b><i>bo | ld</i></b></p>").replace(" | ", "  "));
        assertEquals("<p><b>x</b></p>", removeTag("<p><b><i>[x]</i></b></p>"));
        assertEquals("<p>x</p>", removeTag("<p>[<b>x</b>]</p>"));
        assertEquals(null, removeTag("plain | text"));
    }

    @Test
    public void removeTagKeepsTheContentAndDropsLinesThatHeldOnlyATag() {
        String in = "<body>\n  <div class=\"x\">\n    <p>one</p>\n\n    two  \n  </div>\n</body>";
        String out = "<body>\n    <p>one</p>\n\n    two  \n</body>";
        assertEquals(out, removeTag(in.replace("two", "t|wo")).replace("t|wo", "two"));
    }
}
