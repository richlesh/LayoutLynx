/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import com.glowingcat.lsp.LspClient;
import com.glowingcat.lsp.LspManager;
import com.glowingcat.lsp.Protocol.Position;
import com.glowingcat.lsp.Protocol.TextEdit;
import com.glowingcat.lsp.ServerCatalog;
import com.glowingcat.lsp.ServerCatalog.ServerSpec;
import com.glowingcat.lsp.TextEdits;
import com.glowingcat.lsp.swing.LspSettingsDialog;
import com.glowingcat.lsp.swing.RstaLspBinding;
import org.fife.ui.autocomplete.AutoCompletion;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.ActionMap;
import javax.swing.InputMap;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.KeyStroke;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Language server glue for LayoutLynx: which tabs get a server (HTML, CSS and JavaScript files
 * only), the one {@link LspManager} shared by every window, the Language Server menu, and the
 * key bindings put on a tab's editor while a server is attached.
 */
final class LspSupport {

    /** Client property under which {@link CssCompletionProvider} stores its {@link AutoCompletion}. */
    static final String CSS_COMPLETION_PROPERTY = "layoutlynx.cssCompletion";

    /** File extensions that get a language server. Others (JSON, Markdown...) never do. */
    static final Set<String> EXTENSIONS = Set.of("html", "htm", "xhtml", "css", "scss", "less", "js", "mjs", "cjs");

    /** Catalog servers LayoutLynx uses. */
    static final Set<String> SERVER_IDS = Set.of("vscode-html", "vscode-css", "typescript-language-server");

    private static LspManager shared;

    private LspSupport() {}

    /** The manager shared by all windows; created on first use, its servers stopped when the JVM exits. */
    static synchronized LspManager manager() {
        if (shared == null) {
            shared = LspManager.createDefault();
            LspManager m = shared;
            Thread hook = new Thread(m::shutdownAll, "lsp-shutdown");
            Runtime.getRuntime().addShutdownHook(hook);
        }
        return shared;
    }

    /** Stops every running server (no-op when none was started). */
    static synchronized void shutdown() {
        if (shared != null) shared.shutdownAll();
    }

    /** True for an HTML, CSS or JavaScript file. */
    static boolean handles(File file) {
        if (file == null) return false;
        String ext = ServerCatalog.extensionOf(file.toPath()); // ".css", or null
        return ext != null && EXTENSIONS.contains(ext.substring(1));
    }

    /** "HTML", "CSS" or "JavaScript" for the status hint. */
    static String languageName(File file) {
        String n = file.getName().toLowerCase(Locale.ROOT);
        if (n.endsWith(".css") || n.endsWith(".scss") || n.endsWith(".less")) return "CSS";
        if (n.endsWith(".js") || n.endsWith(".mjs") || n.endsWith(".cjs")) return "JavaScript";
        return "HTML";
    }

    /** True when the file is one LayoutLynx handles and its server is one of {@link #SERVER_IDS}. */
    static boolean usable(LspManager manager, File file) {
        if (!handles(file)) return false;
        ServerSpec s = manager.serverFor(file.toPath());
        return s != null && SERVER_IDS.contains(s.id);
    }

    /** A one-line hint when the file's server is enabled but not installed, else null. */
    static String missingHint(LspManager manager, File file) {
        if (!handles(file) || manager.serverFor(file.toPath()) != null) return null;
        if (manager.missingFor(file.toPath()).isEmpty()) return null;
        return "No " + languageName(file) + " language server installed: Language Server > Language Servers...";
    }

    /** "2 errors, 1 warning" for the status bar; empty when there are none. */
    static String diagnosticsText(int[] counts) {
        int err = counts[0], warn = counts[1];
        if (err == 0 && warn == 0) return "";
        StringBuilder sb = new StringBuilder();
        if (err > 0) sb.append(err).append(err == 1 ? " error" : " errors");
        if (warn > 0) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(warn).append(warn == 1 ? " warning" : " warnings");
        }
        return sb.toString();
    }

    /**
     * The CSS language server's completion popup opens on ':' and '-', which would show next to
     * LayoutLynx's own CSS completion. CSS tabs keep the built-in completion, so the server's
     * typing triggers are dropped (Ctrl+Space still reaches the server where the built-in one has
     * nothing to offer).
     * shortcut: edits the shared client's capabilities; a Host.completionOnTyping() hook in the
     * LSP library would be cleaner.
     */
    static void dropCssTypingTriggers(RstaLspBinding b) {
        LspClient c = b.client();
        if (c != null && b.server() != null && "vscode-css".equals(b.server().id)) {
            c.capabilities().completionTriggers.clear();
        }
    }

    /**
     * The top-level "Language Server" menu. The library's default keys (Ctrl+Space,
     * Ctrl+Shift+Space, F12, Shift+F12, F2, Alt+Enter, Alt+Shift+F, Alt+Shift+O) do not collide
     * with LayoutLynx's menus, which use the menu shortcut key (Cmd on macOS), Cmd+Option and
     * Cmd+Shift, so they are kept.
     */
    static JMenu createMenu(Supplier<RstaLspBinding> current, Runnable openSettings) {
        return RstaLspBinding.createMenu("Language Server", current, openSettings);
    }

    /**
     * Puts the menu's keys on the editor itself, so they win over RSyntaxTextArea's own bindings
     * (F2 is "next bookmark" there). Ctrl+Space keeps LayoutLynx's CSS completion where it has
     * suggestions (CSS rules, HTML style blocks) and asks the server otherwise.
     */
    static void bindKeys(RSyntaxTextArea area, RstaLspBinding binding) {
        InputMap in = area.getInputMap(JComponent.WHEN_FOCUSED);
        ActionMap am = area.getActionMap();
        List<Action> acts = RstaLspBinding.actions(() -> binding);
        for (int i = 0; i < acts.size(); i++) {
            Action a = acts.get(i);
            KeyStroke key = (KeyStroke) a.getValue(Action.ACCELERATOR_KEY);
            if (key == null) continue;
            String name = "lsp-" + i;
            am.put(name, i == 0 ? completeAction(area, binding) : a);
            in.put(key, name);
        }
    }

    /** Removes the keys {@link #bindKeys} added, restoring the editor's own bindings. */
    static void unbindKeys(RSyntaxTextArea area) {
        InputMap in = area.getInputMap(JComponent.WHEN_FOCUSED);
        for (Action a : RstaLspBinding.actions(() -> null)) {
            KeyStroke key = (KeyStroke) a.getValue(Action.ACCELERATOR_KEY);
            if (key != null && in.get(key) instanceof String s && s.startsWith("lsp-")) in.remove(key);
        }
        AutoCompletion ac = (AutoCompletion) area.getClientProperty(CSS_COMPLETION_PROPERTY);
        if (ac != null) {
            // Give the trigger key back to the built-in completion
            in.put(ac.getTriggerKey(), "AutoComplete");
        }
    }

    private static Action completeAction(RSyntaxTextArea area, RstaLspBinding binding) {
        return new AbstractAction("Complete") {
            @Override public void actionPerformed(ActionEvent e) {
                if (useBuiltInCompletion(area)) {
                    ((AutoCompletion) area.getClientProperty(CSS_COMPLETION_PROPERTY)).doCompletion();
                } else {
                    binding.triggerCompletion();
                }
            }
        };
    }

    /** True when LayoutLynx's CSS completion has suggestions at the caret. */
    static boolean useBuiltInCompletion(RSyntaxTextArea area) {
        AutoCompletion ac = (AutoCompletion) area.getClientProperty(CSS_COMPLETION_PROPERTY);
        return ac != null && !ac.getCompletionProvider().getCompletions(area).isEmpty();
    }

    /** Applies server edits to an open editor as one replacement (one undo step). */
    static void applyToArea(RSyntaxTextArea area, List<TextEdit> edits) {
        String old = area.getText();
        String now = TextEdits.apply(old, edits);
        if (now.equals(old)) return;
        int start = 0;
        int max = Math.min(old.length(), now.length());
        while (start < max && old.charAt(start) == now.charAt(start)) start++;
        int endOld = old.length(), endNew = now.length();
        while (endOld > start && endNew > start && old.charAt(endOld - 1) == now.charAt(endNew - 1)) { endOld--; endNew--; }
        area.replaceRange(now.substring(start, endNew), start, endOld);
    }

    /** The offset of a 0-based line and UTF-16 column in the editor's text. */
    static int offsetOf(RSyntaxTextArea area, int line, int character) {
        return TextEdits.offsetOf(area.getText(), new Position(line, character));
    }

    /** Opens the shared install/enable dialog. */
    static void openSettings(Window owner, Runnable onChanged) {
        LspSettingsDialog.show(owner, manager(), onChanged);
    }

}
