package com.glowingcat;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import com.glowingcat.lsp.LspManager;
import com.glowingcat.lsp.Protocol.Position;
import com.glowingcat.lsp.Protocol.Range;
import com.glowingcat.lsp.Protocol.TextEdit;
import com.glowingcat.lsp.swing.RstaLspBinding;
import com.google.gson.Gson;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Headless tests of the language server glue; servers are the library's MockServer (no windows). */
public class LspSupportTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private LspManager manager;

    @After
    public void stop() { if (manager != null) manager.shutdownAll(); }

    private static <T> T edt(Callable<T> c) throws Exception {
        AtomicReference<T> r = new AtomicReference<>();
        AtomicReference<Exception> err = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            try { r.set(c.call()); } catch (Exception e) { err.set(e); }
        });
        if (err.get() != null) throw err.get();
        return r.get();
    }

    private static void waitFor(Callable<Boolean> cond) throws Exception {
        long end = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < end) {
            if (edt(cond)) return;
            Thread.sleep(50);
        }
        fail("condition not met in time");
    }

    /** A server root whose catalog points the CSS server at MockServer. */
    private LspManager mockCssManager() throws Exception {
        Path root = tmp.newFolder("servers").toPath();
        Files.writeString(root.resolve("catalog.json"),
            "{\"servers\":[{\"id\":\"vscode-css\",\"name\":\"Mock CSS\",\"extensions\":{\".css\":\"css\"},"
                + "\"install\":{\"method\":\"path\",\"bin\":\"none\"}}]}");
        LspManager m = new LspManager(root);
        String java = new File(System.getProperty("java.home"), "bin/java").getPath();
        m.settings().entry("vscode-css").command =
            List.of(java, "-cp", System.getProperty("java.class.path"), "com.glowingcat.lsp.MockServer");
        return m;
    }

    @Test
    public void onlyHtmlCssAndJavaScriptFilesGetAServer() {
        for (String n : new String[]{"a.html", "A.HTM", "s.css", "s.scss", "s.less", "app.js", "m.mjs", "c.cjs"}) {
            assertTrue(n, LspSupport.handles(new File(n)));
        }
        for (String n : new String[]{"data.json", "README.md", "noext", "x.ts", "page.php"}) {
            assertFalse(n, LspSupport.handles(new File(n)));
        }
        assertFalse(LspSupport.handles(null));
        assertEquals("CSS", LspSupport.languageName(new File("a.scss")));
        assertEquals("JavaScript", LspSupport.languageName(new File("a.mjs")));
        assertEquals("HTML", LspSupport.languageName(new File("a.htm")));
    }

    @Test
    public void missingServerGivesAHint() throws Exception {
        // An empty install root: the bundled catalog's servers are enabled but not installed
        manager = new LspManager(tmp.newFolder("empty").toPath());
        File css = tmp.newFile("a.css");
        assertFalse(LspSupport.usable(manager, css));
        assertEquals("No CSS language server installed: Language Server > Language Servers...",
            LspSupport.missingHint(manager, css));
        // JSON has a catalog server, but LayoutLynx does not use it
        assertNull(LspSupport.missingHint(manager, tmp.newFile("a.json")));
    }

    @Test
    public void diagnosticsText() {
        assertEquals("", LspSupport.diagnosticsText(new int[]{0, 0}));
        assertEquals("1 error", LspSupport.diagnosticsText(new int[]{1, 0}));
        assertEquals("2 warnings", LspSupport.diagnosticsText(new int[]{0, 2}));
        assertEquals("3 errors, 1 warning", LspSupport.diagnosticsText(new int[]{3, 1}));
    }

    @Test
    public void preferencesDefaultsAndRoundTrip() {
        Gson gson = new Gson();
        // A settings file from 2.0.0 has none of the new fields
        Preferences old = gson.fromJson("{\"tabSize\":2}", Preferences.class);
        assertTrue(old.isLspEnabled());
        assertFalse(old.isLspFormatOnSave());
        assertFalse(old.isLspOrganizeImportsOnSave());

        Preferences p = new Preferences();
        p.setLspEnabled(false);
        p.setLspFormatOnSave(true);
        p.setLspOrganizeImportsOnSave(true);
        Preferences back = gson.fromJson(gson.toJson(p), Preferences.class);
        assertFalse(back.isLspEnabled());
        assertTrue(back.isLspFormatOnSave());
        assertTrue(back.isLspOrganizeImportsOnSave());
    }

    @Test
    public void editsApplyAsOneUndoStep() throws Exception {
        RSyntaxTextArea area = edt(() -> new RSyntaxTextArea("color: red;\nmargin: 0;"));
        edt(() -> {
            area.discardAllEdits();
            LspSupport.applyToArea(area, List.of(
                new TextEdit(new Range(new Position(0, 7), new Position(0, 10)), "blue"),
                new TextEdit(new Range(new Position(1, 8), new Position(1, 9)), "4px")));
            return null;
        });
        assertEquals("color: blue;\nmargin: 4px;", edt(area::getText));
        edt(() -> { area.undoLastAction(); return null; });
        assertEquals("color: red;\nmargin: 0;", edt(area::getText));
        assertEquals(12 + 8, (int) edt(() -> LspSupport.offsetOf(area, 1, 8)));
    }

    @Test
    public void cssTabAttachesKeepsBuiltInCompletionAndRestoresKeys() throws Exception {
        manager = mockCssManager();
        File css = tmp.newFile("style.css");
        Files.writeString(css.toPath(), "a { co }");
        assertTrue(LspSupport.usable(manager, css));
        assertNull(LspSupport.missingHint(manager, css));

        RSyntaxTextArea area = edt(() -> {
            RSyntaxTextArea a = new RSyntaxTextArea("a { co }");
            a.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_CSS);
            CssCompletionProvider.install(a);
            return a;
        });
        KeyStroke ctrlSpace = KeyStroke.getKeyStroke("ctrl SPACE");
        KeyStroke f2 = KeyStroke.getKeyStroke("F2");
        Object f2Before = edt(() -> area.getInputMap(JComponent.WHEN_FOCUSED).get(f2));

        RstaLspBinding b = edt(() -> new RstaLspBinding(area, manager, new RstaLspBinding.Host() {
            public Path file() { return css.toPath(); }
            public void openLocation(Path f, int line, int ch) { }
        }));
        assertTrue(edt(b::attach));
        edt(() -> { LspSupport.bindKeys(area, b); return null; });
        waitFor(b::isActive);
        assertEquals("vscode-css", b.server().id);
        assertEquals("lsp-0", edt(() -> area.getInputMap(JComponent.WHEN_FOCUSED).get(ctrlSpace)));
        assertEquals("lsp-4", edt(() -> area.getInputMap(JComponent.WHEN_FOCUSED).get(f2)));

        // CSS tabs turn off the server's typing triggers (LayoutLynx's own CSS completion stays)
        assertTrue(b.isAutoComplete());
        edt(() -> { LspSupport.configureCompletion(b, css); return null; });
        assertFalse(b.isAutoComplete());
        edt(() -> { LspSupport.configureCompletion(b, new File("x.js")); return null; });
        assertTrue(b.isAutoComplete());

        // Inside a rule after "co" the built-in CSS completion has suggestions, so Ctrl+Space stays with it
        edt(() -> { area.setCaretPosition(6); return null; });
        assertTrue(edt(() -> LspSupport.useBuiltInCompletion(area)));
        // Outside a rule it has none, so Ctrl+Space goes to the server
        edt(() -> { area.setCaretPosition(0); return null; });
        assertFalse(edt(() -> LspSupport.useBuiltInCompletion(area)));

        // Diagnostics arrive as parser notices (what the status bar counts)
        waitFor(() -> !area.getParserNotices().isEmpty());

        edt(() -> { b.detach(); LspSupport.unbindKeys(area); return null; });
        assertFalse(b.isActive());
        assertEquals("AutoComplete", edt(() -> area.getInputMap(JComponent.WHEN_FOCUSED).get(ctrlSpace)));
        assertEquals(f2Before, edt(() -> area.getInputMap(JComponent.WHEN_FOCUSED).get(f2)));
    }

    /**
     * Opt-in check against the real CSS server: run with
     * {@code -Dlayoutlynx.lsp.real.root=<folder with vscode-css installed>}. It checks that a CSS tab
     * attaches and the server answers; diagnostics are not checked (vscode-css 4.10 sent none to
     * this client in testing).
     */
    @Test
    public void realCssServerAttachesAndAnswers() throws Exception {
        String root = System.getProperty("layoutlynx.lsp.real.root");
        assumeTrue("set layoutlynx.lsp.real.root to run", root != null && !root.isBlank());
        manager = new LspManager(Path.of(root));
        File css = tmp.newFile("real.css");
        String text = "a { color: red; }\n";
        Files.writeString(css.toPath(), text);
        assertTrue(LspSupport.usable(manager, css));
        RSyntaxTextArea area = edt(() -> new RSyntaxTextArea(text));
        RstaLspBinding b = edt(() -> new RstaLspBinding(area, manager, new RstaLspBinding.Host() {
            public Path file() { return css.toPath(); }
            public void openLocation(Path f, int line, int ch) { }
        }));
        assertTrue(edt(b::attach));
        waitFor(b::isActive);
        assertEquals("vscode-css", b.server().id);
        com.glowingcat.lsp.Protocol.Hover h = b.client()
            .hover(com.glowingcat.lsp.LspClient.uriOf(css.toPath()), new Position(0, 5))
            .get(20, java.util.concurrent.TimeUnit.SECONDS);
        assertNotNull(h);
        assertTrue(h.text, h.text.toLowerCase().contains("color"));
        edt(() -> { b.detach(); return null; });
    }
}
