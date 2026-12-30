/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SyntaxCheckerHtmlTest {

    private static SyntaxChecker.Result check(String body) {
        return SyntaxChecker.checkHtml("<!DOCTYPE html><html><head><title>t</title></head><body>" + body
                + "</body></html>");
    }

    @Test
    public void aStrayCloseParagraphIsReported() {
        SyntaxChecker.Result r = check("<p>One</p></p>");
        assertEquals(r.issues.toString(), 1, r.issues.size());
        assertTrue(r.issues.get(0).message().contains("</p>"));
    }

    @Test
    public void aCloseParagraphAfterABlockClosedItImplicitlyIsReported() {
        SyntaxChecker.Result r = check("<p>One<ul><li>a</li></ul></p>");
        assertEquals(r.issues.toString(), 1, r.issues.size());
    }

    @Test
    public void aStrayCloseListItemIsReported() {
        assertEquals(1, check("<ul><li>a</li></li></ul>").issues.size());
    }

    @Test
    public void wellFormedParagraphsAndOmittedEndTagsAreFine() {
        assertTrue(check("<p>One</p><p>Two<p>Three</p>").issues.isEmpty());
        assertTrue(check("<ul><li>a<li>b</li></ul>").issues.isEmpty());
    }

    @Test
    public void strictModeFlagsEndTagsThatWereLeftOut() {
        String doc = "<!DOCTYPE html><html><head><title>t</title></head><body><p>One<p>Two</p><ul><li>a<li>b</ul></body></html>";
        assertTrue(SyntaxChecker.checkHtml(doc).issues.isEmpty());
        SyntaxChecker.Result strict = SyntaxChecker.checkHtml(doc, true);
        String all = strict.issues.toString();
        assertFalse(all, strict.issues.isEmpty());
        assertTrue(all, all.contains("Missing </p>"));
        assertTrue(all, all.contains("Missing </li>"));
    }

    @Test
    public void strictModeIsQuietForCompleteMarkup() {
        String doc = "<!DOCTYPE html><html><head><title>t</title></head><body><p>One</p><ul><li>a</li></ul></body></html>";
        assertTrue(SyntaxChecker.checkHtml(doc, true).issues.toString(), SyntaxChecker.checkHtml(doc, true).issues.isEmpty());
    }

    @Test
    public void overlappingTagsAreReportedAsImproperNesting() {
        SyntaxChecker.Result r = check("<p><b><i>test</b></i></p>");
        String all = r.issues.toString();
        assertEquals(all, 2, r.issues.size());
        assertTrue(all, r.issues.get(0).message().startsWith("Improper nesting: <i>"));
        assertTrue(all, r.issues.get(1).message().startsWith("Improper nesting: </i>"));
    }

    @Test
    public void properlyNestedTagsAreFine() {
        assertTrue(check("<p><b><i>test</i></b></p>").issues.isEmpty());
    }
}
