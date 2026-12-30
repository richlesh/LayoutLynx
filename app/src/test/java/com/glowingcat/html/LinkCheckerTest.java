/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class LinkCheckerTest {

    private HttpServer server;
    private String base;

    @Before
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/ok", ex -> { ex.sendResponseHeaders(200, -1); ex.close(); });
        server.createContext("/missing", ex -> { ex.sendResponseHeaders(404, -1); ex.close(); });
        // Refuses HEAD but serves GET, like some real servers
        server.createContext("/nohead", ex -> {
            ex.sendResponseHeaders("HEAD".equals(ex.getRequestMethod()) ? 405 : 200, -1);
            ex.close();
        });
        server.createContext("/moved", ex -> {
            ex.getResponseHeaders().add("Location", "/ok");
            ex.sendResponseHeaders(302, -1);
            ex.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @After
    public void stop() {
        server.stop(0);
    }

    @Test
    public void checkReportsStatusRetriesGetAndFollowsRedirects() {
        var client = LinkChecker.newClient();
        assertNull(LinkChecker.check(client, base + "/ok"));
        assertEquals("HTTP 404", LinkChecker.check(client, base + "/missing"));
        assertNull(LinkChecker.check(client, base + "/nohead"));
        assertNull(LinkChecker.check(client, base + "/moved"));
        assertTrue(LinkChecker.check(client, "http://127.0.0.1:1/").startsWith("Could not connect"));
    }

    @Test
    public void checkAllReportsEachBrokenLinkOnceAndAtItsOwnOffset() {
        String html = "<a href=\"" + base + "/ok\">1</a><a href=\"" + base + "/missing\">2</a>"
                + "<img src=\"" + base + "/missing\"><a href=\"local.html\">3</a>";
        List<HtmlChecks.Link> links = HtmlChecks.links(html);
        assertEquals(2, LinkChecker.remoteCount(links));
        int[] progress = {0};
        List<HtmlChecks.Issue> issues = LinkChecker.checkAll(links, new AtomicBoolean(), n -> progress[0] = n);
        assertEquals(2, issues.size());
        assertEquals(html.indexOf("<a href=\"" + base + "/missing"), issues.get(0).offset());
        assertEquals(html.indexOf("<img"), issues.get(1).offset());
        assertTrue(issues.get(0).message().startsWith("HTTP 404"));
        assertEquals(2, progress[0]);
    }
}
