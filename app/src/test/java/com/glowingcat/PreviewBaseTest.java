/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import static org.junit.Assert.assertEquals;

import java.net.URI;
import org.junit.Test;

public class PreviewBaseTest {

    private static final URI PAGE = URI.create("https://example.com/blog/post?a=1&b=2");

    @Test
    public void baseGoesRightAfterHead() {
        assertEquals("<html><head lang=\"en\"><base href=\"https://example.com/blog/post?a=1&amp;b=2\"><title>x</title></head></html>",
                PreviewPanel.withBase("<html><head lang=\"en\"><title>x</title></head></html>", PAGE));
    }

    @Test
    public void pageWithoutHeadGetsBaseFirst() {
        assertEquals("<base href=\"https://example.com/blog/post?a=1&amp;b=2\"><p>hi</p>", PreviewPanel.withBase("<p>hi</p>", PAGE));
    }

    @Test
    public void pagesOwnBaseIsKept() {
        String html = "<head><BASE href=\"/\"></head>";
        assertEquals(html, PreviewPanel.withBase(html, PAGE));
    }

    @Test
    public void headerIsNotHead() {
        assertEquals("<base href=\"https://example.com/\"><header></header>",
                PreviewPanel.withBase("<header></header>", URI.create("https://example.com/")));
    }
}
