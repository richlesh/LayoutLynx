/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.site;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class SiteScannerTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private void touch(String rel) throws Exception {
        Path p = tmp.getRoot().toPath().resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, "x");
    }

    private String dump(SiteScanner.Node n, String indent) {
        StringBuilder sb = new StringBuilder(indent).append(n.file().getName()).append(n.folder() ? "/" : "").append('\n');
        for (SiteScanner.Node c : n.children()) sb.append(dump(c, indent + " "));
        return sb.toString();
    }

    @Test
    public void pagesThenFoldersAndOnlyFoldersWithHtml() throws Exception {
        touch("b.html"); touch("A.htm"); touch("style.css");
        touch("blog/post.html"); touch("blog/2020/old.shtml");
        touch("img/pic.png"); touch("css/only.css");
        touch(".git/x.html"); touch("node_modules/m/x.html");
        touch("empty/deeper/notes.txt");
        String root = tmp.getRoot().getName();
        assertEquals(root + "/\n A.htm\n b.html\n blog/\n  post.html\n  2020/\n   old.shtml\n"
                .replace("  2020/\n   old.shtml\n", "  2020/\n   old.shtml\n"),
                dump(SiteScanner.scan(tmp.getRoot()), "").replace("\n  2020", "\n  2020"));
    }

    @Test
    public void startPagePrefersIndex() throws Exception {
        touch("a.html"); touch("index.html"); touch("sub/z.html");
        assertEquals("index.html", SiteScanner.startPage(SiteScanner.scan(tmp.getRoot())).getName());
    }

    @Test
    public void startPageFallsBackToSubfolderAndEmptyIsNull() throws Exception {
        assertNull(SiteScanner.startPage(SiteScanner.scan(tmp.getRoot())));
        touch("sub/z.html");
        assertEquals("z.html", SiteScanner.startPage(SiteScanner.scan(tmp.getRoot())).getName());
        assertEquals(1, SiteScanner.pages(SiteScanner.scan(tmp.getRoot())).size());
    }
}
