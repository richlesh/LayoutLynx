/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.site;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class RemoteSiteTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private HttpServer server;
    private String base;
    /** Path to {content type, body}. */
    private final Map<String, String[]> files = new ConcurrentHashMap<>();
    private final List<String> requests = java.util.Collections.synchronizedList(new ArrayList<>());

    @Before
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            requests.add(ex.getRequestMethod() + " " + path);
            String[] f = files.get(path);
            byte[] body = f == null ? "missing".getBytes(StandardCharsets.UTF_8) : f[1].getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", f == null ? "text/plain" : f[0]);
            boolean head = ex.getRequestMethod().equals("HEAD");
            ex.sendResponseHeaders(f == null ? 404 : 200, head ? -1 : body.length);
            if (!head) {
                try (OutputStream out = ex.getResponseBody()) {
                    out.write(body);
                }
            }
            ex.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        RemoteSite.setCacheRoot(tmp.newFolder("cache"));
    }

    @After
    public void stop() {
        server.stop(0);
    }

    private void serve(String path, String type, String body) {
        files.put(path, new String[] {type, body});
    }

    private void site() {
        serve("/", "text/html; charset=utf-8", """
                <html><head>
                <link rel="stylesheet" href="css/site.css">
                <link href="%1$s/css/print.css" rel="stylesheet" media="print">
                <link rel="stylesheet" href="https://fonts.example.com/font.css">
                <style>@import "/css/extra.css";</style>
                <script src="%1$s/js/app.js"></script>
                <script src="https://cdn.example.com/lib.js"></script>
                </head><body>
                <a href="#top">top</a>
                <a href="about/">About</a>
                <a href="/contact">Contact</a>
                <a href="docs/guide.html#intro">Guide</a>
                <a href="files/report.pdf">Report</a>
                <a href="/data">Data</a>
                <a href="http://other.example/page.html">Elsewhere</a>
                <a href="mailto:me@example.com">Mail</a>
                <a href="%1$s/contact">Contact again</a>
                </body></html>
                """.formatted(base));
        serve("/css/site.css", "text/css", "@import url(\"base.css\");\nbody { color: red; }");
        serve("/css/base.css", "text/css", "html { margin: 0; }");
        serve("/css/print.css", "text/css", "body { color: black; }");
        serve("/css/extra.css", "text/css", "p { margin: 0; }");
        serve("/js/app.js", "application/javascript", "console.log(1);");
        serve("/about/", "text/html", "<html><body><a href=\"../index.html\">Home</a><a href=\"team\">Team</a></body></html>");
        serve("/about/team", "text/html", "<html><body>Team</body></html>");
        serve("/contact", "text/html", "<html><body>Contact</body></html>");
        serve("/data", "application/json", "{}");
        serve("/index.html", "text/html", "<html></html>");
    }

    private File cached(String rel) {
        String host = "127.0.0.1_" + server.getAddress().getPort();
        return new File(RemoteSite.cacheRoot(), "http/" + host + "/" + rel);
    }

    private List<String> labels(List<File> pages) {
        List<String> out = new ArrayList<>();
        for (File f : pages) out.add(RemoteSite.pageLabel(f));
        return out;
    }

    @Test
    public void downloadsPageStylesheetsAndScriptsFromTheSameHost() throws Exception {
        site();
        File page = RemoteSite.download(URI.create(base + "/"), false, () -> false);

        assertEquals(cached("index.html").getCanonicalFile(), page);
        assertTrue(cached("css/site.css").isFile());
        assertTrue("@import of a linked stylesheet", cached("css/base.css").isFile());
        assertTrue("absolute same-host link", cached("css/print.css").isFile());
        assertTrue("@import in a <style> block", cached("css/extra.css").isFile());
        assertTrue("absolute same-host script", cached("js/app.js").isFile());
        assertEquals(URI.create(base + "/"), RemoteSite.sourceOf(page));
        assertTrue(RemoteSite.isMirror(page));
        assertFalse(RemoteSite.isMirror(tmp.getRoot()));
        assertFalse("no request to other hosts", requests.stream().anyMatch(r -> r.contains("lib.js") || r.contains("font.css")));
    }

    @Test
    public void linkedPagesAreSameHostHtmlOnly() throws Exception {
        site();
        File page = RemoteSite.download(URI.create(base + "/"), false, () -> false);

        // about/ and /contact are HTML by content type, docs/guide.html by name; /data is JSON,
        // the PDF is never asked for, other hosts and mailto: are left out, duplicates appear once
        assertEquals(List.of("/about/", "/contact", "/docs/guide.html"), labels(RemoteSite.linkedPages(page)));
        assertFalse(requests.contains("HEAD /files/report.pdf"));
        assertFalse("linked pages are not downloaded until asked for", cached("about/index.html").exists());

        File about = RemoteSite.resolve(page.getParentFile(), "about/", RemoteSite.Kind.HTML);
        assertEquals(cached("about/index.html").getCanonicalFile(), about);
        assertEquals(URI.create(base + "/about/"), RemoteSite.sourceOf(about));
    }

    @Test
    public void expandingALinkedPageDownloadsItAndFindsItsLinks() throws Exception {
        site();
        File page = RemoteSite.download(URI.create(base + "/"), false, () -> false);
        File about = RemoteSite.resolve(page.getParentFile(), "about/", RemoteSite.Kind.HTML);

        File downloaded = RemoteSite.download(RemoteSite.sourceOf(about), false, () -> false);
        assertEquals(about, downloaded);
        assertTrue(RemoteSite.isDownloaded(about));
        // ../index.html is the same local file as the top page, so the tree can show it as a cycle
        List<File> links = RemoteSite.linkedPages(about);
        assertEquals(2, links.size());
        assertEquals(page, links.get(0));
        assertEquals(cached("about/team.html").getCanonicalFile(), links.get(1));
    }

    @Test
    public void resolvesOnlySameHostReferences() throws Exception {
        site();
        File page = RemoteSite.download(URI.create(base + "/"), false, () -> false);
        File dir = page.getParentFile();
        assertEquals(cached("css/site.css").getCanonicalFile(), RemoteSite.resolve(dir, "css/site.css?v=3", RemoteSite.Kind.CSS));
        assertEquals(cached("css/site.css").getCanonicalFile(), RemoteSite.resolve(dir, base + "/css/site.css", RemoteSite.Kind.CSS));
        assertEquals(cached("css/site.css").getCanonicalFile(), RemoteSite.resolve(dir, "//127.0.0.1:"
                + server.getAddress().getPort() + "/css/site.css", RemoteSite.Kind.CSS));
        assertNull(RemoteSite.resolve(dir, "https://cdn.example.com/lib.js", RemoteSite.Kind.JS));
        assertNull(RemoteSite.resolve(dir, "http://127.0.0.1:1/css/site.css", RemoteSite.Kind.CSS));
        assertNull(RemoteSite.resolve(dir, "data:text/css,body{}", RemoteSite.Kind.CSS));
        assertNull("not a page", RemoteSite.resolve(dir, "/data", RemoteSite.Kind.HTML));
        assertNull("outside the cache", RemoteSite.resolve(tmp.getRoot(), "a.css", RemoteSite.Kind.CSS));
    }

    @Test
    public void refusesAddressesThatAreNotHtml() {
        site();
        try {
            RemoteSite.download(URI.create(base + "/data"), false, () -> false);
            fail("JSON is not a page");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("not an HTML page"));
        }
        try {
            RemoteSite.download(URI.create(base + "/nothing-here"), false, () -> false);
            fail("404");
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("404"));
        }
    }

    @Test
    public void refreshDownloadsAgain() throws Exception {
        site();
        File page = RemoteSite.download(URI.create(base + "/"), false, () -> false);
        File css = cached("css/site.css");
        serve("/css/site.css", "text/css", "body { color: blue; }");
        RemoteSite.download(URI.create(base + "/"), false, () -> false);
        assertTrue("kept without refresh", java.nio.file.Files.readString(css.toPath()).contains("red"));
        RemoteSite.download(URI.create(base + "/"), true, () -> false);
        assertTrue(java.nio.file.Files.readString(css.toPath()).contains("blue"));
        assertTrue(page.isFile());
    }

    @Test
    public void localFileNames() {
        assertEquals(new File(RemoteSite.cacheRoot(), "https/example.com/index.html"),
                RemoteSite.localFile(URI.create("https://Example.com"), RemoteSite.Kind.HTML));
        assertEquals(new File(RemoteSite.cacheRoot(), "https/example.com/blog/post.html"),
                RemoteSite.localFile(URI.create("https://example.com:443/blog/post"), RemoteSite.Kind.HTML));
        assertEquals(new File(RemoteSite.cacheRoot(), "http/example.com_8080/a b/s.css"),
                RemoteSite.localFile(URI.create("http://example.com:8080/a%20b/s"), RemoteSite.Kind.CSS));
        assertEquals(new File(RemoteSite.cacheRoot(), "https/example.com/x/y.js"),
                RemoteSite.localFile(URI.create("https://example.com/../x/./y.js"), RemoteSite.Kind.JS));
    }

    @Test
    public void parsesWhatTheUserTypes() {
        assertEquals(URI.create("https://example.com/"), RemoteSite.parseUserUrl(" example.com "));
        assertEquals(URI.create("http://example.com/a%20b.html"), RemoteSite.parseUserUrl("http://example.com/a b.html"));
        assertNull(RemoteSite.parseUserUrl("ftp://example.com/"));
        assertNull(RemoteSite.parseUserUrl(""));
        assertNull(RemoteSite.parseUserUrl("https://"));
    }
}
