/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import com.glowingcat.aichat.AIChatPanel;
import com.glowingcat.aichat.AIChatPreferences;
import com.glowingcat.aichat.AIChatPreferencesDialog;
import com.glowingcat.aichat.ChatColors;
import com.glowingcat.aichat.LLMClientFactory;
import com.glowingcat.lsp.swing.RstaLspBinding;
import com.glowingcat.site.RemoteSite;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.*;
import javax.swing.undo.UndoManager;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Represents the main editor window with four panes:
 * 1. File tree (left) - hierarchical list of HTML file and its CSS references
 * 2. Tabbed editor (center-left) - CSS/HTML editor with tabs
 * 3. Preview (center-right) - HTML/CSS live preview
 * 4. AI Chat (right) - AI assistant panel
 */
public class EditorWindow {

    /** Tracks the number of open windows so the app exits when the last one closes. */
    static final AtomicInteger windowCount = new AtomicInteger(0);

    /** Tracks all open EditorWindow instances. */
    static final List<EditorWindow> openInstances = new ArrayList<>();

    private final JFrame frame;
    private final JTabbedPane editorTabs;
    private final PreviewPanel previewPanel;
    private AIChatPanel aiChatPanel;
    private AIChatPreferences aiPreferences;
    private JTree fileTree;
    private DefaultTreeModel treeModel;
    private DefaultMutableTreeNode rootNode;
    private JSplitPane treeEditorSplit;
    private JSplitPane editorPreviewSplit;
    private JSplitPane mainSplit;
    private JLabel filePathLabel;
    private JToggleButton previewToggle;
    private JToggleButton aiToggle;
    private JToggleButton hiddenCharsToggle;
    private JToggleButton wordWrapToggle;
    private boolean wordWrapEnabled = false;
    private JToggleButton darkModeToggle;
    private boolean previewVisible = true;
    private boolean aiVisible = true;
    private boolean hiddenCharsVisible = false;
    private int lastPreviewDivider = -1;
    private int lastAiDivider = -1;
    private Preferences preferences;
    private File htmlFile;
    /** The HTML tab shown in the preview: the selected one, or the last one selected. */
    private TabInfo previewTab;
    private EditorStatusBar statusBar;
    private com.glowingcat.html.HtmlMenu htmlMenu;
    /** Counts are recomputed shortly after typing or moving the selection stops, not on every keystroke. */
    private final javax.swing.Timer statsTimer = new javax.swing.Timer(120, e -> {
        TabInfo tab = getActiveTab();
        if (tab != null) updateStatusCounts(tab);
    });
    {
        statsTimer.setRepeats(false);
    }
    private final Map<File, TabInfo> openTabs = new LinkedHashMap<>();

    private FindDialog findDialog;
    private ReplaceDialog replaceDialog;
    private JMenuItem saveItem;

    /** Info about an open tab. */
    private static class TabInfo {
        RSyntaxTextArea textArea;
        RTextScrollPane scrollPane;
        JComponent tabComponent; // the component added to the tab pane
        UndoManager undoManager;
        File file;
        boolean dirty;
        /** How lines end in the saved file: "\n", "\r" or "\r\n". The editor always holds "\n". */
        String lineEnding = FileText.systemLineEnding();
        /** The character encoding used when the file is saved. */
        java.nio.charset.Charset charset = StandardCharsets.UTF_8;
        long lastModifiedOnDisk;
        String untitledTitle = "Untitled";
        /** The language server binding, for HTML, CSS and JavaScript files; null until one is attached. */
        RstaLspBinding lsp;
        /** The last language server message for this tab, shown in the status bar. */
        String lspStatus;
        /** A downloaded web page or one of its files: no edits, Save goes to Save As. */
        boolean readOnly;
        /** Set while the editor itself replaces a read-only tab's text (loading, reloading). */
        boolean loading;

        TabInfo(RSyntaxTextArea textArea, RTextScrollPane scrollPane, File file) {
            this.textArea = textArea;
            this.scrollPane = scrollPane;
            this.tabComponent = scrollPane; // default: scrollPane is the tab component
            this.file = file;
            this.undoManager = new UndoManager();
            this.dirty = false;
            this.lastModifiedOnDisk = file != null ? file.lastModified() : 0;
        }
    }

    public EditorWindow() {
        preferences = Preferences.load();
        previewPanel = new PreviewPanel();
        editorTabs = new JTabbedPane(JTabbedPane.TOP);

        frame = new JFrame("LayoutLynx");
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                windowCount.incrementAndGet();
                openInstances.add(EditorWindow.this);
            }

            @Override
            public void windowClosing(WindowEvent e) {
                if (confirmClose()) {
                    saveWindowState();
                    for (TabInfo tab : openTabs.values()) detachLsp(tab);
                    frame.dispose();
                }
            }

            @Override
            public void windowClosed(WindowEvent e) {
                openInstances.remove(EditorWindow.this);
                if (windowCount.decrementAndGet() == 0) {
                    System.exit(0);
                } else {
                    for (EditorWindow instance : openInstances) {
                        if (instance.frame.isDisplayable()) {
                            instance.frame.toFront();
                            instance.frame.requestFocus();
                            break;
                        }
                    }
                }
            }
        });
        frame.setSize(preferences.getWindowWidth(), preferences.getWindowHeight());
        frame.setAutoRequestFocus(true);

        // macOS + JFXPanel workaround: clicking on a background window may not
        // bring it to front because JFXPanel captures mouse events at the native level.
        // This listener detects when the window becomes active and ensures it's raised.
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowActivated(WindowEvent e) {
                // Raising on activation is only needed on macOS; elsewhere it can make
                // two windows keep re-activating each other and hang the desktop.
                if (System.getProperty("os.name", "").toLowerCase().contains("mac")) {
                    frame.toFront();
                }
                SwingUtilities.invokeLater(() -> checkForExternalChanges());
            }
        });

        // Application icon
        java.net.URL iconUrl = getClass().getClassLoader().getResource("app_icon_256.png");
        if (iconUrl != null) {
            frame.setIconImage(new ImageIcon(iconUrl).getImage());
        }

        buildMenuBar();
        buildLayout();

        // Create an initial empty CSS tab
        createNewTab("Untitled.css", SyntaxConstants.SYNTAX_STYLE_CSS, null);

        // The preview follows the HTML tab that is selected, and keeps showing the last one
        // when a CSS or JavaScript tab is selected
        installTabReordering();
        updateStatusBar();
        editorTabs.addChangeListener(e -> {
            if (reorderingTabs) return;
            updateStatusBar();
            updateWindowTitle();
            TabInfo tab = getActiveTab();
            // Typing, Save and the menus then all go to the tab that is showing
            if (tab != null && frame.isActive()) {
                RSyntaxTextArea area = tab.textArea;
                SwingUtilities.invokeLater(area::requestFocusInWindow);
            }
            if (tab != null && isHtmlTab(tab) && tab != previewTab) {
                previewTab = tab;
                updatePreview();
            }
        });

        // Apply initial theme
        applyPreferences();

        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        frame.toFront();
        frame.requestFocus();
    }

    public JFrame getFrame() { return frame; }

    public static EditorWindow getActiveInstance() {
        for (EditorWindow instance : openInstances) {
            if (instance.frame.isActive()) return instance;
        }
        return openInstances.isEmpty() ? null : openInstances.get(openInstances.size() - 1);
    }

    public static void openFileInWindow(File file) {
        Preferences.addRecentFile(file);
        // If there's an empty untitled window, use it
        for (EditorWindow instance : openInstances) {
            if (instance.htmlFile == null && instance.openTabs.isEmpty()) {
                instance.openHtmlFile(file);
                instance.frame.toFront();
                return;
            }
        }
        EditorWindow w = new EditorWindow();
        w.openHtmlFile(file);
    }

    /**
     * True for what LayoutLynx opens from the file manager, the Dock and drag and drop: an HTML or
     * CSS file, or a folder (opened as a website).
     */
    static boolean isOpenableDocument(File file) {
        if (file.isDirectory()) return true;
        String name = file.getName().toLowerCase();
        return file.isFile() && (name.endsWith(".html") || name.endsWith(".htm")
                || name.endsWith(".shtml") || name.endsWith(".css"));
    }

    /**
     * Opens a file handed to the application from outside a window: double-click in the file
     * manager, a drop on the app icon, or a command-line argument. HTML opens as a page and CSS
     * as a tab, in the active window or in a new one.
     */
    public static void openExternalFile(File file) {
        if (!isOpenableDocument(file)) return;
        EditorWindow target = getActiveInstance();
        if (target == null) {
            target = new EditorWindow();
        }
        target.openChosenFile(file);
        target.frame.toFront();
    }

    /** Lets HTML and CSS files be dropped on the file tree to open them. */
    private void installFileDrop(JComponent... targets) {
        TransferHandler handler = new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport support) {
                if (!support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) return false;
                // Open the files; never ask the file manager to move them
                if (support.isDrop() && (support.getSourceDropActions() & COPY) != 0) support.setDropAction(COPY);
                return true;
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!canImport(support)) return false;
                try {
                    @SuppressWarnings("unchecked")
                    List<File> files = (List<File>) support.getTransferable()
                            .getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                    List<File> openable = new ArrayList<>();
                    for (File f : files) if (isOpenableDocument(f)) openable.add(f);
                    if (openable.isEmpty()) return false;
                    // Open after the drop completes so the drag source is not held up
                    SwingUtilities.invokeLater(() -> {
                        for (File f : openable) openChosenFile(f);
                    });
                    return true;
                } catch (Exception ex) {
                    return false;
                }
            }
        };
        for (JComponent c : targets) c.setTransferHandler(handler);
    }

    // =========================================================================
    // Menu Bar
    // =========================================================================

    private void buildMenuBar() {
        JMenuBar menuBar = new JMenuBar();
        int shortcutMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        boolean isMac = System.getProperty("os.name", "").toLowerCase().contains("mac");

        // On non-macOS, add an application menu with About, Settings, License Key, Quit
        if (!isMac) {
            JMenu appMenu = new JMenu("LayoutLynx");
            JMenuItem aboutItem = new JMenuItem("About LayoutLynx");
            aboutItem.addActionListener(e -> showAboutDialog());
            JMenuItem prefsItem = new JMenuItem("Settings...");
            prefsItem.addActionListener(e -> showPreferencesDialog());
            JMenuItem quitItem = new JMenuItem("Quit LayoutLynx");
            quitItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Q, shortcutMask));
            quitItem.addActionListener(e -> exitApplication());
            appMenu.add(aboutItem);
            appMenu.addSeparator();
            appMenu.add(prefsItem);
            appMenu.addSeparator();
            appMenu.add(quitItem);
            menuBar.add(appMenu);
        }

        // --- File menu ---
        JMenu fileMenu = new JMenu("File");
        JMenu newItem = new JMenu("New");
        JMenuItem newHtml = new JMenuItem("HTML");
        newHtml.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_N, shortcutMask));
        newHtml.addActionListener(e -> newFile(DocumentTemplate.HTML));
        JMenuItem newCss = new JMenuItem("CSS");
        newCss.addActionListener(e -> newFile(DocumentTemplate.CSS));
        JMenuItem newJs = new JMenuItem("JavaScript");
        newJs.addActionListener(e -> newFile(DocumentTemplate.JAVASCRIPT));
        newItem.add(newHtml);
        newItem.add(newCss);
        newItem.add(newJs);

        JMenuItem openItem = new JMenuItem("Open...");
        openItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_O, shortcutMask));
        openItem.addActionListener(e -> openFile());

        JMenuItem closeItem = new JMenuItem("Close");
        closeItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_W, shortcutMask));
        closeItem.addActionListener(e -> {
            TabInfo tab = getActiveTab();
            if (tab != null) closeTab(tab);
        });

        JMenuItem closeWindowItem = new JMenuItem("Close Window");
        closeWindowItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_W, shortcutMask | InputEvent.SHIFT_DOWN_MASK));
        closeWindowItem.addActionListener(e -> {
            if (confirmClose()) {
                saveWindowState();
                frame.dispose();
            }
        });

        saveItem = new JMenuItem("Save");
        saveItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S, shortcutMask));
        saveItem.addActionListener(e -> saveFile());

        JMenuItem saveAsItem = new JMenuItem("Save As...");
        saveAsItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S, shortcutMask | InputEvent.SHIFT_DOWN_MASK));
        saveAsItem.addActionListener(e -> saveFileAs());

        JMenuItem pageSetupItem = new JMenuItem("Page Setup...");
        pageSetupItem.addActionListener(e -> showPageSetup());

        JMenuItem printItem = new JMenuItem("Print...");
        printItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_P, shortcutMask));
        printItem.addActionListener(e -> printDocument());

        fileMenu.add(newItem);
        fileMenu.add(openItem);
        JMenuItem openFolderItem = new JMenuItem("Open Folder...");
        openFolderItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_O, shortcutMask | InputEvent.SHIFT_DOWN_MASK));
        openFolderItem.addActionListener(e -> openFolder());
        fileMenu.add(openFolderItem);
        JMenuItem openUrlItem = new JMenuItem("Open URL...");
        openUrlItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_U, shortcutMask | InputEvent.SHIFT_DOWN_MASK));
        openUrlItem.addActionListener(e -> openUrl());
        fileMenu.add(openUrlItem);
        JMenu recentMenu = new JMenu("Open Recent");
        recentMenu.addMenuListener(new javax.swing.event.MenuListener() {
            @Override public void menuSelected(javax.swing.event.MenuEvent e) { populateRecentMenu(recentMenu); }
            @Override public void menuDeselected(javax.swing.event.MenuEvent e) { }
            @Override public void menuCanceled(javax.swing.event.MenuEvent e) { }
        });
        populateRecentMenu(recentMenu);
        fileMenu.add(recentMenu);
        fileMenu.addSeparator();
        fileMenu.add(closeItem);
        fileMenu.add(closeWindowItem);
        fileMenu.addSeparator();
        fileMenu.add(saveItem);
        fileMenu.add(saveAsItem);
        JMenuItem refreshTocItem = new JMenuItem("Refresh TOC");
        refreshTocItem.addActionListener(e -> refreshToc());
        fileMenu.add(refreshTocItem);
        fileMenu.addSeparator();
        fileMenu.add(pageSetupItem);
        fileMenu.add(printItem);
        menuBar.add(fileMenu);

        // --- Edit menu ---
        JMenu editMenu = new JMenu("Edit");
        JMenuItem undoItem = new JMenuItem("Undo");
        undoItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Z, shortcutMask));
        undoItem.addActionListener(e -> {
            TabInfo tab = getActiveTab();
            if (tab != null && tab.undoManager.canUndo()) tab.undoManager.undo();
        });

        JMenuItem redoItem = new JMenuItem("Redo");
        redoItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Y, shortcutMask));
        redoItem.addActionListener(e -> {
            TabInfo tab = getActiveTab();
            if (tab != null && tab.undoManager.canRedo()) tab.undoManager.redo();
        });

        JMenuItem cutItem = new JMenuItem("Cut");
        cutItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_X, shortcutMask));
        cutItem.addActionListener(e -> {
            TabInfo tab = getActiveTab();
            if (tab != null) tab.textArea.cut();
        });

        JMenuItem copyItem = new JMenuItem("Copy");
        copyItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_C, shortcutMask));
        copyItem.addActionListener(e -> {
            TabInfo tab = getActiveTab();
            if (tab != null) tab.textArea.copy();
        });

        JMenuItem pasteItem = new JMenuItem("Paste");
        pasteItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_V, shortcutMask));
        pasteItem.addActionListener(e -> {
            TabInfo tab = getActiveTab();
            if (tab != null) tab.textArea.paste();
        });

        JMenuItem selectAllItem = new JMenuItem("Select All");
        selectAllItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_A, shortcutMask));
        selectAllItem.addActionListener(e -> {
            TabInfo tab = getActiveTab();
            if (tab != null) tab.textArea.selectAll();
        });

        editMenu.add(undoItem);
        editMenu.add(redoItem);
        editMenu.addSeparator();
        editMenu.add(cutItem);
        editMenu.add(copyItem);
        editMenu.add(pasteItem);
        editMenu.addSeparator();
        editMenu.add(selectAllItem);
        editMenu.addSeparator();
        JMenuItem tabsToSpacesItem = new JMenuItem("Convert Tabs to Spaces");
        tabsToSpacesItem.addActionListener(e -> convertTabsToSpaces());
        JMenuItem spacesToTabsItem = new JMenuItem("Convert Spaces to Tabs");
        spacesToTabsItem.addActionListener(e -> convertSpacesToTabs());
        editMenu.add(tabsToSpacesItem);
        editMenu.add(spacesToTabsItem);
        menuBar.add(editMenu);

        // --- Search menu ---
        JMenu searchMenu = new JMenu("Search");
        JMenuItem findItem = new JMenuItem("Find...");
        findItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F, shortcutMask));
        findItem.addActionListener(e -> showFindDialog());

        JMenuItem replaceItem = new JMenuItem("Replace...");
        replaceItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_R, shortcutMask));
        replaceItem.addActionListener(e -> showReplaceDialog());

        searchMenu.add(findItem);
        searchMenu.add(replaceItem);
        menuBar.add(searchMenu);

        // --- HTML menu ---
        htmlMenu = new com.glowingcat.html.HtmlMenu(new com.glowingcat.html.HtmlMenu.Host() {
            @Override public RSyntaxTextArea textArea() { return getActiveTextArea(); }
            @Override public Frame frame() { return frame; }
            @Override public File file() {
                TabInfo tab = getActiveTab();
                return tab != null ? tab.file : null;
            }
            @Override public String indentUnit() {
                return preferences.isUseTabs() ? "\t" : " ".repeat(Math.max(1, preferences.getTabSize()));
            }
            @Override public void checkSyntax() { EditorWindow.this.checkSyntax(); }
            @Override public void format() { tidyDocument(); }
            @Override public boolean isStrictSyntaxCheck() { return preferences.isStrictSyntaxCheck(); }
            @Override public void setStrictSyntaxCheck(boolean strict) {
                preferences.setStrictSyntaxCheck(strict);
                preferences.save();
            }
        });
        menuBar.add(htmlMenu.menu());

        // --- CSS menu ---
        JMenu cssMenu = new JMenu("CSS");
        buildCSSMenu(cssMenu);
        menuBar.add(cssMenu);

        // --- Audit menu ---
        menuBar.add(new com.glowingcat.audit.AuditMenu(new AuditHost()).menu());

        // --- Language Server menu ---
        menuBar.add(LspSupport.createMenu(() -> {
            TabInfo tab = getActiveTab();
            return tab != null ? tab.lsp : null;
        }, this::showLanguageServers));

        // --- Window menu ---
        JMenu windowMenu = new JMenu("Window");
        windowMenu.addMenuListener(new javax.swing.event.MenuListener() {
            @Override
            public void menuSelected(javax.swing.event.MenuEvent e) {
                windowMenu.removeAll();
                JMenuItem minimizeItem = new JMenuItem("Minimize");
                minimizeItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_M, shortcutMask));
                minimizeItem.addActionListener(ev -> frame.setState(Frame.ICONIFIED));
                windowMenu.add(minimizeItem);

                JMenuItem zoomItem = new JMenuItem("Zoom");
                zoomItem.addActionListener(ev -> {
                    if ((frame.getExtendedState() & Frame.MAXIMIZED_BOTH) != 0) {
                        frame.setExtendedState(Frame.NORMAL);
                    } else {
                        frame.setExtendedState(Frame.MAXIMIZED_BOTH);
                    }
                });
                windowMenu.add(zoomItem);
                windowMenu.addSeparator();

                JMenuItem prevItem = new JMenuItem("Previous");
                prevItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_QUOTE, shortcutMask | KeyEvent.SHIFT_DOWN_MASK));
                prevItem.addActionListener(ev -> switchWindow(-1));
                prevItem.setEnabled(openInstances.size() > 1);
                windowMenu.add(prevItem);

                JMenuItem nextItem = new JMenuItem("Next");
                nextItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_QUOTE, shortcutMask));
                nextItem.addActionListener(ev -> switchWindow(1));
                nextItem.setEnabled(openInstances.size() > 1);
                windowMenu.add(nextItem);
                windowMenu.addSeparator();

                JMenuItem cascadeItem = new JMenuItem("Cascade All");
                cascadeItem.addActionListener(ev -> cascadeWindows());
                cascadeItem.setEnabled(openInstances.size() > 1);
                windowMenu.add(cascadeItem);

                JMenuItem tileItem = new JMenuItem("Tile All");
                tileItem.addActionListener(ev -> tileWindows());
                tileItem.setEnabled(openInstances.size() > 1);
                windowMenu.add(tileItem);
                windowMenu.addSeparator();

                for (EditorWindow instance : openInstances) {
                    String title = instance.frame.getTitle();
                    JCheckBoxMenuItem windowItem = new JCheckBoxMenuItem(title);
                    windowItem.setSelected(instance == EditorWindow.this && frame.isFocused());
                    windowItem.addActionListener(ev -> {
                        instance.frame.toFront();
                        instance.frame.requestFocus();
                    });
                    windowMenu.add(windowItem);
                }
            }
            @Override public void menuDeselected(javax.swing.event.MenuEvent e) {}
            @Override public void menuCanceled(javax.swing.event.MenuEvent e) {}
        });
        menuBar.add(windowMenu);

        // --- Help menu (far right) ---
        JMenu helpMenu = new JMenu("Help");
        helpMenu.add(urlMenuItem("Online Documentation", "https://glowingcat.com/UserGuides/LayoutLynx/"));
        helpMenu.addSeparator();
        helpMenu.add(urlMenuItem("Contact Support...", "https://form.jotform.com/261267663007053"));
        helpMenu.add(urlMenuItem("Submit a Bug Report...", "https://github.com/richlesh/LayoutLynx/issues"));
        helpMenu.add(urlMenuItem("Submit Feature Request...", "https://github.com/richlesh/LayoutLynx/issues"));
        helpMenu.addSeparator();
        helpMenu.add(urlMenuItem("Purchase License Key...", "https://glowingcatsoftware.onfastspring.com/"));
        JMenuItem licenseKeyItem = new JMenuItem("License Key...");
        licenseKeyItem.addActionListener(e -> showLicenseDialog());
        helpMenu.add(licenseKeyItem);
        JMenuItem checkForUpdatesItem = new JMenuItem("Check for Updates...");
        checkForUpdatesItem.addActionListener(e -> checkForUpdates());
        helpMenu.add(checkForUpdatesItem);
        helpMenu.addSeparator();
        JMenuItem aiSettingsMenuItem = new JMenuItem("AI Settings...");
        aiSettingsMenuItem.addActionListener(e -> showAiSettingsDialog());
        helpMenu.add(aiSettingsMenuItem);
        JMenuItem aiAssistantItem = new JMenuItem("AI Assistant");
        aiAssistantItem.addActionListener(e -> {
            aiToggle.setSelected(!aiToggle.isSelected());
            toggleAI();
        });
        helpMenu.add(aiAssistantItem);
        menuBar.add(helpMenu);

        frame.setJMenuBar(menuBar);
    }

    private void buildCSSMenu(JMenu cssMenu) {
        // --- Selectors section ---
        JMenuItem universalSel = new JMenuItem("Universal (*)");
        universalSel.addActionListener(e -> insertCSS("* {\n    \n}\n"));
        JMenuItem elementSel = new JMenuItem("Element");
        elementSel.addActionListener(e -> insertCSS("element {\n    \n}\n"));
        JMenuItem classSel = new JMenuItem("Class (.)");
        classSel.addActionListener(e -> insertCSS(".classname {\n    \n}\n"));
        JMenuItem idSel = new JMenuItem("ID (#)");
        idSel.addActionListener(e -> insertCSS("#idname {\n    \n}\n"));
        JMenuItem attrSel = new JMenuItem("Attribute ([])");
        attrSel.addActionListener(e -> insertCSS("[attribute] {\n    \n}\n"));
        JMenuItem descendantSel = new JMenuItem("Descendant (A B)");
        descendantSel.addActionListener(e -> insertCSS("parent child {\n    \n}\n"));
        JMenuItem childSel = new JMenuItem("Child (A > B)");
        childSel.addActionListener(e -> insertCSS("parent > child {\n    \n}\n"));
        JMenuItem sibSel = new JMenuItem("Adjacent Sibling (A + B)");
        sibSel.addActionListener(e -> insertCSS("element + sibling {\n    \n}\n"));
        JMenuItem genSibSel = new JMenuItem("General Sibling (A ~ B)");
        genSibSel.addActionListener(e -> insertCSS("element ~ sibling {\n    \n}\n"));
        JMenuItem pseudoClassSel = new JMenuItem("Pseudo-class (:)");
        pseudoClassSel.addActionListener(e -> insertCSS("element:hover {\n    \n}\n"));
        JMenuItem pseudoElSel = new JMenuItem("Pseudo-element (::)");
        pseudoElSel.addActionListener(e -> insertCSS("element::before {\n    content: \"\";\n}\n"));
        JMenuItem mediaSel = new JMenuItem("@media Query");
        mediaSel.addActionListener(e -> insertCSS("@media (max-width: 768px) {\n    \n}\n"));
        JMenuItem keyframesSel = new JMenuItem("@keyframes");
        keyframesSel.addActionListener(e -> insertCSS("@keyframes animationName {\n    from {\n        \n    }\n    to {\n        \n    }\n}\n"));

        cssMenu.add(universalSel);
        cssMenu.add(elementSel);
        cssMenu.add(classSel);
        cssMenu.add(idSel);
        cssMenu.add(attrSel);
        cssMenu.addSeparator();
        cssMenu.add(descendantSel);
        cssMenu.add(childSel);
        cssMenu.add(sibSel);
        cssMenu.add(genSibSel);
        cssMenu.addSeparator();
        cssMenu.add(pseudoClassSel);
        cssMenu.add(pseudoElSel);
        cssMenu.addSeparator();
        cssMenu.add(mediaSel);
        cssMenu.add(keyframesSel);
        cssMenu.addSeparator();

        // --- Properties section ---
        JMenu layoutProps = new JMenu("Layout");
        addPropertyItem(layoutProps, "display", "display: flex;");
        addPropertyItem(layoutProps, "position", "position: relative;");
        addPropertyItem(layoutProps, "float", "float: left;");
        addPropertyItem(layoutProps, "clear", "clear: both;");
        addPropertyItem(layoutProps, "overflow", "overflow: hidden;");
        addPropertyItem(layoutProps, "z-index", "z-index: 1;");
        cssMenu.add(layoutProps);

        JMenu boxProps = new JMenu("Box Model");
        addPropertyItem(boxProps, "width", "width: 100%;");
        addPropertyItem(boxProps, "height", "height: auto;");
        addPropertyItem(boxProps, "margin", "margin: 0;");
        addPropertyItem(boxProps, "padding", "padding: 0;");
        addPropertyItem(boxProps, "border", "border: 1px solid #000;");
        addPropertyItem(boxProps, "border-radius", "border-radius: 4px;");
        addPropertyItem(boxProps, "box-sizing", "box-sizing: border-box;");
        cssMenu.add(boxProps);

        JMenu flexProps = new JMenu("Flexbox");
        addPropertyItem(flexProps, "flex-direction", "flex-direction: row;");
        addPropertyItem(flexProps, "flex-wrap", "flex-wrap: wrap;");
        addPropertyItem(flexProps, "justify-content", "justify-content: center;");
        addPropertyItem(flexProps, "align-items", "align-items: center;");
        addPropertyItem(flexProps, "align-self", "align-self: flex-start;");
        addPropertyItem(flexProps, "flex", "flex: 1;");
        addPropertyItem(flexProps, "gap", "gap: 8px;");
        cssMenu.add(flexProps);

        JMenu gridProps = new JMenu("Grid");
        addPropertyItem(gridProps, "grid-template-columns", "grid-template-columns: 1fr 1fr;");
        addPropertyItem(gridProps, "grid-template-rows", "grid-template-rows: auto;");
        addPropertyItem(gridProps, "grid-gap", "grid-gap: 16px;");
        addPropertyItem(gridProps, "grid-column", "grid-column: 1 / 3;");
        addPropertyItem(gridProps, "grid-row", "grid-row: 1 / 2;");
        cssMenu.add(gridProps);

        JMenu typographyProps = new JMenu("Typography");
        addPropertyItem(typographyProps, "font-family", "font-family: sans-serif;");
        addPropertyItem(typographyProps, "font-size", "font-size: 16px;");
        addPropertyItem(typographyProps, "font-weight", "font-weight: bold;");
        addPropertyItem(typographyProps, "font-style", "font-style: italic;");
        addPropertyItem(typographyProps, "line-height", "line-height: 1.5;");
        addPropertyItem(typographyProps, "letter-spacing", "letter-spacing: 0.5px;");
        addPropertyItem(typographyProps, "text-align", "text-align: center;");
        addPropertyItem(typographyProps, "text-decoration", "text-decoration: none;");
        addPropertyItem(typographyProps, "text-transform", "text-transform: uppercase;");
        cssMenu.add(typographyProps);

        JMenu colorProps = new JMenu("Colors & Backgrounds");
        addPropertyItem(colorProps, "color", "color: #333;");
        addPropertyItem(colorProps, "background-color", "background-color: #fff;");
        addPropertyItem(colorProps, "background-image", "background-image: url('');");
        addPropertyItem(colorProps, "background-size", "background-size: cover;");
        addPropertyItem(colorProps, "background-position", "background-position: center;");
        addPropertyItem(colorProps, "opacity", "opacity: 1;");
        cssMenu.add(colorProps);

        JMenu transformProps = new JMenu("Transforms & Transitions");
        addPropertyItem(transformProps, "transform", "transform: translateX(0);");
        addPropertyItem(transformProps, "transition", "transition: all 0.3s ease;");
        addPropertyItem(transformProps, "animation", "animation: name 1s ease infinite;");
        cssMenu.add(transformProps);

        cssMenu.addSeparator();
        JMenuItem toggleImportantItem = new JMenuItem("Toggle !important");
        toggleImportantItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_1,
                Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx() | KeyEvent.SHIFT_DOWN_MASK));
        toggleImportantItem.addActionListener(e -> toggleImportant());
        cssMenu.add(toggleImportantItem);
    }

    private static final Pattern IMPORTANT_SUFFIX = Pattern.compile("\\s*!\\s*important\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DECLARATION = Pattern.compile("\\s*(--[\\w-]+|-?[A-Za-z_][\\w-]*)\\s*:(?!:)[\\s\\S]*\\S[\\s\\S]*");
    private static final Pattern STYLE_ATTRIBUTE = Pattern.compile("\\bstyle\\s*=\\s*(\"([^\"]*)\"|'([^']*)')", Pattern.CASE_INSENSITIVE);
    private static final Pattern STYLE_BLOCK = Pattern.compile("<style\\b[^>]*>([\\s\\S]*?)</style\\s*>", Pattern.CASE_INSENSITIVE);

    /**
     * Adds !important to each selected CSS declaration that lacks it and removes it from
     * each one that has it. With no selection, toggles the declaration at the caret.
     * Works in CSS files, HTML &lt;style&gt; blocks and style="..." attributes. The whole
     * change is a single undoable edit.
     */
    private void toggleImportant() {
        TabInfo tab = getActiveTab();
        if (tab == null) return;
        RSyntaxTextArea area = tab.textArea;
        String text = area.getText();
        int selStart = area.getSelectionStart();
        int selEnd = area.getSelectionEnd();
        boolean caretOnly = selStart == selEnd;

        // The CSS region to work in: the whole file, or the <style> block / style attribute
        // in an HTML file that contains the selection
        int regionStart = -1, regionEnd = -1;
        if (SyntaxConstants.SYNTAX_STYLE_HTML.equals(area.getSyntaxEditingStyle())) {
            for (Pattern p : new Pattern[]{STYLE_BLOCK, STYLE_ATTRIBUTE}) {
                Matcher m = p.matcher(text);
                while (m.find()) {
                    int g = p == STYLE_BLOCK ? 1 : (m.group(2) != null ? 2 : 3);
                    if (m.start(g) <= selStart && selEnd <= m.end(g)) {
                        regionStart = m.start(g);
                        regionEnd = m.end(g);
                        break;
                    }
                }
                if (regionStart >= 0) break;
            }
        } else {
            regionStart = 0;
            regionEnd = text.length();
        }
        if (regionStart < 0) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }

        // Split the region into segments at ';' '{' '}' outside comments, strings and parentheses.
        // Each segment is {start, end, terminator}; a segment ending at '{' is a selector.
        List<int[]> segments = new ArrayList<>();
        int segStart = regionStart;
        int depth = 0;
        for (int i = regionStart; i < regionEnd; i++) {
            char c = text.charAt(i);
            if (c == '/' && i + 1 < regionEnd && text.charAt(i + 1) == '*') {
                int close = text.indexOf("*/", i + 2);
                i = (close < 0 || close + 2 > regionEnd) ? regionEnd : close + 1;
                continue;
            }
            if (c == '"' || c == '\'') {
                int close = text.indexOf(c, i + 1);
                if (close > 0 && close < regionEnd) i = close;
                continue;
            }
            if (c == '\\') { i++; continue; }
            if (c == '(') { depth++; continue; }
            if (c == ')') { depth = Math.max(0, depth - 1); continue; }
            if (depth == 0 && (c == ';' || c == '{' || c == '}')) {
                segments.add(new int[]{segStart, i, c});
                segStart = i + 1;
            }
        }
        segments.add(new int[]{segStart, regionEnd, 0});

        // Pick the declarations the selection (or caret) touches
        List<int[]> targets = new ArrayList<>();
        for (int[] seg : segments) {
            if (seg[2] == '{') continue;
            String segment = text.substring(seg[0], seg[1]);
            if (!DECLARATION.matcher(segment).matches()) continue;
            int ts = seg[0];
            while (ts < seg[1] && Character.isWhitespace(text.charAt(ts))) ts++;
            int te = seg[1];
            while (te > ts && Character.isWhitespace(text.charAt(te - 1))) te--;
            boolean hit = caretOnly ? (seg[0] <= selStart && selStart <= seg[1]) : (ts < selEnd && te > selStart);
            if (hit) targets.add(new int[]{ts, te});
        }
        if (targets.isEmpty()) {
            Toolkit.getDefaultToolkit().beep();
            return;
        }

        // Apply from last to first so earlier offsets stay valid; one undoable edit
        int firstStart = targets.get(0)[0];
        int lastEnd = targets.get(targets.size() - 1)[1];
        int delta = 0;
        area.beginAtomicEdit();
        try {
            for (int k = targets.size() - 1; k >= 0; k--) {
                int[] t = targets.get(k);
                String decl = text.substring(t[0], t[1]);
                Matcher important = IMPORTANT_SUFFIX.matcher(decl);
                String replacement = important.find() ? decl.substring(0, important.start()) : decl + " !important";
                area.replaceRange(replacement, t[0], t[1]);
                delta += replacement.length() - decl.length();
            }
        } finally {
            area.endAtomicEdit();
        }
        if (caretOnly) {
            area.setCaretPosition(Math.min(selStart, lastEnd + delta));
        } else {
            area.select(Math.min(selStart, firstStart), Math.max(selEnd, lastEnd) + delta);
        }
        area.requestFocusInWindow();
    }

    private void addPropertyItem(JMenu menu, String name, String value) {
        JMenuItem item = new JMenuItem(name);
        item.addActionListener(e -> insertCSSProperty(value));
        menu.add(item);
    }

    private void insertCSS(String text) {
        TabInfo tab = getActiveTab();
        if (tab != null) {
            tab.textArea.replaceSelection(text);
            tab.textArea.requestFocusInWindow();
        }
    }

    private void insertCSSProperty(String property) {
        TabInfo tab = getActiveTab();
        if (tab != null) {
            int pos = tab.textArea.getCaretPosition();
            String text = tab.textArea.getText();
            // If we're inside a rule block, just insert with indentation
            String insertion = "    " + property + "\n";
            tab.textArea.replaceSelection(insertion);
            tab.textArea.requestFocusInWindow();
        }
    }

    // =========================================================================
    // Layout
    // =========================================================================

    private void buildLayout() {
        // --- Toolbar ---
        JPanel toolbar = new JPanel(new BorderLayout());
        toolbar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, UIManager.getColor("Separator.foreground")),
            BorderFactory.createEmptyBorder(4, 8, 4, 8)
        ));

        filePathLabel = new JLabel(" ");
        filePathLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        toolbar.add(filePathLabel, BorderLayout.CENTER);

        JPanel togglePanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        togglePanel.setOpaque(false);

        // Word wrap toggle button
        wordWrapToggle = new JToggleButton();
        wordWrapToggle.setUI(new javax.swing.plaf.basic.BasicToggleButtonUI());
        wordWrapToggle.setToolTipText("Word Wrap");
        wordWrapToggle.setIcon(new Icon() {
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(c.getForeground());
                g2.setStroke(new BasicStroke(1.5f));
                // Three horizontal lines with a wrap arrow on the last
                g2.drawLine(x + 3, y + 5, x + 17, y + 5);
                g2.drawLine(x + 3, y + 10, x + 17, y + 10);
                g2.drawLine(x + 3, y + 15, x + 17, y + 15);
                // Wrap arrow curving back
                g2.drawArc(x + 13, y + 10, 8, 10, 270, 180);
                // Arrow head
                g2.drawLine(x + 13, y + 20, x + 15, y + 18);
                g2.drawLine(x + 13, y + 20, x + 15, y + 22);
                g2.dispose();
            }
            @Override public int getIconWidth() { return 20; }
            @Override public int getIconHeight() { return 20; }
        });
        wordWrapToggle.setSelected(wordWrapEnabled);
        wordWrapToggle.setFocusPainted(false);
        wordWrapToggle.setBorderPainted(false);
        wordWrapToggle.setContentAreaFilled(wordWrapEnabled);
        wordWrapToggle.setOpaque(wordWrapEnabled);
        if (wordWrapEnabled) wordWrapToggle.setBackground(preferences.getButtonHighlightColorObj());
        wordWrapToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        wordWrapToggle.setPreferredSize(new Dimension(28, 28));
        wordWrapToggle.addActionListener(e -> {
            wordWrapEnabled = wordWrapToggle.isSelected();
            wordWrapToggle.setBackground(wordWrapEnabled ? preferences.getButtonHighlightColorObj() : null);
            wordWrapToggle.setContentAreaFilled(wordWrapEnabled);
            wordWrapToggle.setOpaque(wordWrapEnabled);
            // Apply to all open tabs
            for (TabInfo tab : openTabs.values()) {
                applyWordWrap(tab.textArea);
            }
        });
        togglePanel.add(wordWrapToggle);

        // Hidden characters toggle button
        ImageIcon hiddenCharsIcon = null;
        var hiddenCharsUrl = getClass().getClassLoader().getResource("hidden_chars.png");
        if (hiddenCharsUrl != null) {
            hiddenCharsIcon = new ImageIcon(new ImageIcon(hiddenCharsUrl).getImage().getScaledInstance(20, 20, Image.SCALE_SMOOTH));
        }
        hiddenCharsToggle = new JToggleButton(hiddenCharsIcon != null ? hiddenCharsIcon : null, false);
        if (hiddenCharsIcon == null) hiddenCharsToggle.setText("¶");
        hiddenCharsToggle.setToolTipText("Show/Hide Invisible Characters");
        hiddenCharsToggle.setFocusPainted(false);
        hiddenCharsToggle.setBorderPainted(false);
        hiddenCharsToggle.setContentAreaFilled(false);
        hiddenCharsToggle.setOpaque(false);
        hiddenCharsToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        hiddenCharsToggle.setUI(new javax.swing.plaf.basic.BasicToggleButtonUI());
        hiddenCharsToggle.addActionListener(e -> {
            hiddenCharsVisible = hiddenCharsToggle.isSelected();
            hiddenCharsToggle.setBackground(hiddenCharsVisible ? preferences.getButtonHighlightColorObj() : null);
            hiddenCharsToggle.setContentAreaFilled(hiddenCharsVisible);
            hiddenCharsToggle.setOpaque(hiddenCharsVisible);
            // Apply to all open tabs
            for (TabInfo tab : openTabs.values()) {
                tab.textArea.setWhitespaceVisible(hiddenCharsVisible);
                tab.textArea.setEOLMarkersVisible(hiddenCharsVisible);
            }
        });
        togglePanel.add(hiddenCharsToggle);

        // Preview toggle button
        ImageIcon eyeIconFull = null;
        var eyeUrl = getClass().getClassLoader().getResource("eye.png");
        if (eyeUrl != null) {
            eyeIconFull = new ImageIcon(new ImageIcon(eyeUrl).getImage().getScaledInstance(20, 20, Image.SCALE_SMOOTH));
        }
        previewToggle = new JToggleButton(eyeIconFull != null ? eyeIconFull : null, true);
        if (eyeIconFull == null) previewToggle.setText("Preview");
        previewToggle.setToolTipText("Show/Hide Preview");
        previewToggle.setFocusPainted(false);
        previewToggle.setBorderPainted(false);
        previewToggle.setContentAreaFilled(true);
        previewToggle.setOpaque(true);
        previewToggle.setBackground(preferences.getButtonHighlightColorObj());
        previewToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        previewToggle.setUI(new javax.swing.plaf.basic.BasicToggleButtonUI());
        previewToggle.addActionListener(e -> togglePreview());
        togglePanel.add(previewToggle);

        // Reload button (circular arrow icon drawn programmatically): reloads all project documents
        JButton reloadButton = new JButton();
        reloadButton.setUI(new javax.swing.plaf.basic.BasicButtonUI());
        reloadButton.setToolTipText("Reload All Documents");
        reloadButton.setFocusPainted(false);
        reloadButton.setBorderPainted(false);
        reloadButton.setContentAreaFilled(false);
        reloadButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        reloadButton.setPreferredSize(new Dimension(28, 28));
        reloadButton.setIcon(new Icon() {
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(c.getForeground());
                g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                // Draw circular arc (270 degrees)
                int cx = x + 10, cy = y + 10, r = 6;
                g2.drawArc(cx - r, cy - r, r * 2, r * 2, 60, 270);
                // Draw arrowhead at the end of the arc (top-right area)
                int ax = cx + (int)(r * Math.cos(Math.toRadians(60)));
                int ay = cy - (int)(r * Math.sin(Math.toRadians(60)));
                g2.drawLine(ax + 2, ay + 1, ax - 3, ay + 2);
                g2.drawLine(ax + 2, ay + 1, ax + 0, ay - 3);
                g2.dispose();
            }
            @Override public int getIconWidth() { return 20; }
            @Override public int getIconHeight() { return 20; }
        });
        reloadButton.addActionListener(e -> {
            // Briefly highlight while reloading
            reloadButton.setContentAreaFilled(true);
            reloadButton.setOpaque(true);
            reloadButton.setBackground(preferences.getButtonHighlightColorObj());
            reloadAllDocuments();
            javax.swing.Timer unhighlight = new javax.swing.Timer(300, ev -> {
                reloadButton.setContentAreaFilled(false);
                reloadButton.setOpaque(false);
                reloadButton.repaint();
            });
            unhighlight.setRepeats(false);
            unhighlight.start();
        });
        togglePanel.add(reloadButton);

        // AI toggle button
        ImageIcon aiIconFull = null;
        var aiUrl = getClass().getClassLoader().getResource("AI.png");
        if (aiUrl != null) {
            aiIconFull = new ImageIcon(new ImageIcon(aiUrl).getImage().getScaledInstance(20, 20, Image.SCALE_SMOOTH));
        }
        aiToggle = new JToggleButton(aiIconFull != null ? aiIconFull : null, true);
        if (aiIconFull == null) aiToggle.setText("AI");
        aiToggle.setToolTipText("Show/Hide AI Assistant");
        aiToggle.setFocusPainted(false);
        aiToggle.setBorderPainted(false);
        aiToggle.setContentAreaFilled(true);
        aiToggle.setOpaque(true);
        aiToggle.setBackground(preferences.getButtonHighlightColorObj());
        aiToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        aiToggle.setUI(new javax.swing.plaf.basic.BasicToggleButtonUI());
        aiToggle.addActionListener(e -> toggleAI());
        togglePanel.add(aiToggle);

        // Dark mode toggle button (moon/sun) — rightmost
        darkModeToggle = new JToggleButton();
        darkModeToggle.setUI(new javax.swing.plaf.basic.BasicToggleButtonUI());
        darkModeToggle.setToolTipText("Toggle Dark Mode");
        darkModeToggle.setSelected(preferences.isDarkMode());
        darkModeToggle.setIcon(new Icon() {
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(c.getForeground());
                if (darkModeToggle.isSelected()) {
                    // Sun icon (switch to light) — yellow
                    g2.setColor(new Color(255, 200, 0));
                    int cx = x + 10, cy = y + 10;
                    g2.fillOval(cx - 4, cy - 4, 8, 8);
                    g2.setStroke(new BasicStroke(1.5f));
                    for (int i = 0; i < 8; i++) {
                        double angle = Math.toRadians(i * 45);
                        int x1 = cx + (int)(6 * Math.cos(angle));
                        int y1 = cy + (int)(6 * Math.sin(angle));
                        int x2 = cx + (int)(8 * Math.cos(angle));
                        int y2 = cy + (int)(8 * Math.sin(angle));
                        g2.drawLine(x1, y1, x2, y2);
                    }
                } else {
                    // Crescent moon icon (switch to dark)
                    g2.fillOval(x + 5, y + 3, 12, 12);
                    g2.setColor(darkModeToggle.getBackground() != null ? darkModeToggle.getBackground() : c.getBackground());
                    g2.fillOval(x + 9, y + 2, 10, 10);
                }
                g2.dispose();
            }
            @Override public int getIconWidth() { return 20; }
            @Override public int getIconHeight() { return 20; }
        });
        darkModeToggle.setFocusPainted(false);
        darkModeToggle.setBorderPainted(false);
        darkModeToggle.setContentAreaFilled(false);
        darkModeToggle.setOpaque(false);
        darkModeToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        darkModeToggle.setPreferredSize(new Dimension(28, 28));
        darkModeToggle.addActionListener(e -> toggleDarkMode());
        togglePanel.add(darkModeToggle);

        toolbar.add(togglePanel, BorderLayout.EAST);
        frame.add(toolbar, BorderLayout.NORTH);

        // --- File Tree (Pane 1) ---
        rootNode = new DefaultMutableTreeNode("No file open");
        treeModel = new DefaultTreeModel(rootNode);
        fileTree = new JTree(treeModel) {
            @Override
            public boolean getScrollableTracksViewportHeight() {
                // Fill the pane so the whole TOC area is a drop target
                return getParent() instanceof JViewport vp && vp.getHeight() > getPreferredSize().height;
            }

            @Override
            public void updateUI() {
                super.updateUI();
                // Small triangles to expand and collapse, whatever the look and feel
                if (getUI() instanceof javax.swing.plaf.basic.BasicTreeUI ui) {
                    ui.setCollapsedIcon(new DisclosureTriangle(false, this));
                    ui.setExpandedIcon(new DisclosureTriangle(true, this));
                }
            }
        };
        fileTree.setRootVisible(true);
        fileTree.setShowsRootHandles(true);
        // Pages linked from a page are filled in when the page is first expanded
        fileTree.addTreeWillExpandListener(new javax.swing.event.TreeWillExpandListener() {
            @Override
            public void treeWillExpand(javax.swing.event.TreeExpansionEvent e) {
                loadPageChildren((DefaultMutableTreeNode) e.getPath().getLastPathComponent());
            }

            @Override public void treeWillCollapse(javax.swing.event.TreeExpansionEvent e) { }
        });
        ToolTipManager.sharedInstance().registerComponent(fileTree);
        // A file listed only to show a circular reference cannot be selected
        fileTree.setSelectionModel(new DefaultTreeSelectionModel() {
            private TreePath[] selectable(TreePath[] paths) {
                List<TreePath> ok = new ArrayList<>();
                for (TreePath path : paths) {
                    Object last = path.getLastPathComponent();
                    boolean cycle = last instanceof DefaultMutableTreeNode n
                            && n.getUserObject() instanceof FileNodeData d && d.cycle;
                    if (!cycle) ok.add(path);
                }
                return ok.toArray(new TreePath[0]);
            }

            @Override public void setSelectionPaths(TreePath[] paths) {
                TreePath[] ok = selectable(paths);
                if (ok.length > 0) super.setSelectionPaths(ok);
            }

            @Override public void addSelectionPaths(TreePath[] paths) {
                TreePath[] ok = selectable(paths);
                if (ok.length > 0) super.addSelectionPaths(ok);
            }
        });
        fileTree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        // Use document icon for all nodes (no folder icons)
        javax.swing.tree.DefaultTreeCellRenderer treeRenderer = new javax.swing.tree.DefaultTreeCellRenderer() {
            @Override
            public Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel,
                    boolean expanded, boolean leaf, int row, boolean hasFocus) {
                super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, hasFocus);
                // Document icon for files, whether or not they have children; folders of a site get a folder icon
                setIcon(value instanceof DefaultMutableTreeNode fn && fn.getUserObject() instanceof FileNodeData fd
                        && fd.file != null && fd.file.isDirectory()
                        ? (expanded ? getOpenIcon() : getClosedIcon()) : getLeafIcon());
                // Bullet before files with unsaved changes (skip the "Local (inline styles)" node)
                Object userObject = value instanceof DefaultMutableTreeNode n ? n.getUserObject() : null;
                if (userObject instanceof FileNodeData data && data.file != null
                        && data.displayName.equals(data.file.getName()) && isFileDirty(data.file)) {
                    setText(DIRTY_MARK + data.displayName);
                }
                if (userObject instanceof FileNodeData data && data.cycle) {
                    // Already one of this file's ancestors: shown grayed out and not expandable
                    setForeground(UIManager.getColor("Label.disabledForeground") != null
                            ? UIManager.getColor("Label.disabledForeground") : Color.GRAY);
                    setToolTipText("Already listed above this file (circular @import)");
                } else if (userObject instanceof FileNodeData data && RemoteSite.isMirror(data.file)
                        && RemoteSite.sourceOf(data.file) != null) {
                    setToolTipText(RemoteSite.sourceOf(data.file).toString());
                } else {
                    setToolTipText(null);
                }
                return this;
            }
        };
        fileTree.setCellRenderer(treeRenderer);
        // Double-click (or Enter) opens the file's tab, or selects it if it is already open
        fileTree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() != 2 || !SwingUtilities.isLeftMouseButton(e)) return;
                TreePath path = fileTree.getPathForLocation(e.getX(), e.getY());
                if (path != null) openTreeNode((DefaultMutableTreeNode) path.getLastPathComponent());
            }
        });
        fileTree.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() != KeyEvent.VK_ENTER) return;
                DefaultMutableTreeNode node = (DefaultMutableTreeNode) fileTree.getLastSelectedPathComponent();
                if (node != null) {
                    openTreeNode(node);
                    e.consume();
                }
            }
        });
        JScrollPane treeScroll = new JScrollPane(fileTree);
        // The viewport too, so a drop on the empty space below the last file is accepted
        installFileDrop(fileTree, treeScroll, (JComponent) treeScroll.getViewport());
        treeScroll.setMinimumSize(new Dimension(150, 100));
        treeScroll.setPreferredSize(new Dimension(200, 400));

        // --- Editor Tabs (Pane 2) ---
        JPanel editorPanel = new JPanel(new BorderLayout());
        editorPanel.add(editorTabs, BorderLayout.CENTER);
        statusBar = new EditorStatusBar(new EditorStatusBar.Listener() {
            @Override public void syntaxChosen(String syntaxStyle) { setSyntaxOfActiveTab(syntaxStyle); }
            @Override public void encodingChosen(java.nio.charset.Charset charset) { setEncodingOfActiveTab(charset); }
            @Override public void lineEndingChosen(String lineEnding) { setLineEndingOfActiveTab(lineEnding); }
        });
        editorPanel.add(statusBar, BorderLayout.SOUTH);
        editorPanel.setMinimumSize(new Dimension(200, 100));

        // --- Split: Tree | Editor ---
        treeEditorSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, treeScroll, editorPanel);
        treeEditorSplit.setDividerLocation(200);
        treeEditorSplit.setResizeWeight(0.0);

        // --- Split: (Tree+Editor) | Preview ---
        editorPreviewSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, treeEditorSplit, previewPanel);
        editorPreviewSplit.setDividerLocation(preferences.getEditorPreviewDivider());
        editorPreviewSplit.setResizeWeight(0.5);

        // --- Split: (Tree+Editor+Preview) | AI ---
        aiPreferences = AIChatPreferences.load();
        aiChatPanel = AIChatPanel.builder()
            .editor(new com.glowingcat.aichat.DocumentEditor() {
                @Override public String getText() {
                    RSyntaxTextArea ta = getActiveTextArea();
                    return ta != null ? ta.getText() : "";
                }
                // The active tab's file; the AI chat's working folder follows its folder
                @Override public String getFilepath() {
                    TabInfo tab = getActiveTab();
                    return tab != null && tab.file != null ? tab.file.getAbsolutePath() : null;
                }
                @Override public void setText(String text) {
                    RSyntaxTextArea ta = getActiveTextArea();
                    if (ta != null) {
                        ta.setText(text);
                        ta.setCaretPosition(0);
                    }
                }
            })
            .preferences(aiPreferences)
            .chatColors(new ChatColors() {
                @Override public String getUserPromptColor() { return preferences.getUserPromptColor(); }
                @Override public String getUserTextColor() { return preferences.getUserTextColor(); }
                @Override public String getAiResponseColor() { return preferences.getAiResponseColor(); }
                @Override public String getAiTextColor() { return preferences.getAiTextColor(); }
            })
            .llmClient(LLMClientFactory.create(aiPreferences))
            .onPromptNag(() -> {
                if (!LicenseDialog.isLicensed(preferences)) SplashScreen.show();
            })
            .build();
        mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, editorPreviewSplit, aiChatPanel);
        mainSplit.setResizeWeight(1.0);
        mainSplit.setDividerLocation(frame.getWidth() - 380);

        frame.add(mainSplit, BorderLayout.CENTER);

        // Restore visibility state
        SwingUtilities.invokeLater(() -> {
            if (!preferences.isPreviewVisible()) {
                previewToggle.setSelected(false);
                previewVisible = false;
                lastPreviewDivider = preferences.getEditorPreviewDivider();
                editorPreviewSplit.setRightComponent(null);
                editorPreviewSplit.setDividerSize(0);
                previewToggle.setBackground(null);
                previewToggle.setContentAreaFilled(false);
                previewToggle.setOpaque(false);
            }
            if (!preferences.isAiVisible()) {
                aiToggle.setSelected(false);
                aiVisible = false;
                lastAiDivider = preferences.getMainDivider();
                mainSplit.setRightComponent(null);
                mainSplit.setDividerSize(0);
                aiToggle.setBackground(null);
                aiToggle.setContentAreaFilled(false);
                aiToggle.setOpaque(false);
            }
        });
    }

    // =========================================================================
    // Toggle Panels
    // =========================================================================

    private void togglePreview() {
        previewVisible = previewToggle.isSelected();
        if (previewVisible) {
            editorPreviewSplit.setRightComponent(previewPanel);
            editorPreviewSplit.setDividerSize(UIManager.getInt("SplitPane.dividerSize"));
            if (lastPreviewDivider > 0) {
                editorPreviewSplit.setDividerLocation(lastPreviewDivider);
            } else {
                editorPreviewSplit.setDividerLocation(editorPreviewSplit.getWidth() / 2);
            }
        } else {
            lastPreviewDivider = editorPreviewSplit.getDividerLocation();
            editorPreviewSplit.setRightComponent(null);
            editorPreviewSplit.setDividerSize(0);
        }
        editorPreviewSplit.revalidate();
        editorPreviewSplit.repaint();
        previewToggle.setBackground(previewVisible ? preferences.getButtonHighlightColorObj() : null);
        previewToggle.setContentAreaFilled(previewVisible);
        previewToggle.setOpaque(previewVisible);
    }

    private JMenuItem urlMenuItem(String label, String url) {
        JMenuItem item = new JMenuItem(label);
        item.addActionListener(e -> {
            try { Desktop.getDesktop().browse(java.net.URI.create(url)); }
            catch (Exception ex) { /* ignore */ }
        });
        return item;
    }

    private void checkForUpdates() {
        new Thread(() -> {
            try {
                java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
                        .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
                        .build();
                java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                        .uri(java.net.URI.create("https://api.github.com/repos/richlesh/LayoutLynx/releases/latest"))
                        .header("Accept", "application/vnd.github+json")
                        .GET()
                        .build();
                java.net.http.HttpResponse<String> response = client.send(request,
                        java.net.http.HttpResponse.BodyHandlers.ofString());
                String tagName = response.statusCode() == 200 ? extractJsonString(response.body(), "tag_name") : null;
                if (tagName == null) {
                    showUpdateError();
                    return;
                }
                String remoteVersion = tagName.startsWith("v") ? tagName.substring(1) : tagName;
                if (isNewerVersion(remoteVersion, AppVersion.get())) {
                    SwingUtilities.invokeLater(() -> {
                        try { Desktop.getDesktop().browse(
                                java.net.URI.create("https://github.com/richlesh/LayoutLynx/releases")); }
                        catch (Exception ex) { /* ignore */ }
                    });
                } else {
                    SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(frame, "You have the latest release.",
                                "Check for Updates", JOptionPane.INFORMATION_MESSAGE));
                }
            } catch (Exception ex) {
                showUpdateError();
            }
        }).start();
    }

    private void showUpdateError() {
        SwingUtilities.invokeLater(() ->
            JOptionPane.showMessageDialog(frame, "Unable to check for updates. Please try again later.",
                    "Check for Updates", JOptionPane.WARNING_MESSAGE));
    }

    /** Returns true if remote is newer than current (e.g. "1.5.1" vs "1.5.0"). */
    private static boolean isNewerVersion(String remote, String current) {
        String[] r = remote.split("\\.");
        String[] c = current.split("\\.");
        int n = Math.max(r.length, c.length);
        for (int i = 0; i < n; i++) {
            int rv = i < r.length ? parseVersionPart(r[i]) : 0;
            int cv = i < c.length ? parseVersionPart(c[i]) : 0;
            if (rv > cv) return true;
            if (rv < cv) return false;
        }
        return false;
    }

    private static int parseVersionPart(String part) {
        try { return Integer.parseInt(part.replaceAll("[^0-9]", "")); }
        catch (NumberFormatException e) { return 0; }
    }

    /** Simple JSON string extraction: finds "key":"value" and returns value. */
    private static String extractJsonString(String json, String key) {
        String search = "\"" + key + "\"";
        int idx = json.indexOf(search);
        if (idx < 0) return null;
        idx = json.indexOf(":", idx + search.length());
        if (idx < 0) return null;
        idx = json.indexOf("\"", idx + 1);
        if (idx < 0) return null;
        int end = json.indexOf("\"", idx + 1);
        if (end < 0) return null;
        return json.substring(idx + 1, end);
    }

    private void toggleAI() {
        aiVisible = aiToggle.isSelected();
        if (aiVisible) {
            mainSplit.setRightComponent(aiChatPanel);
            mainSplit.setDividerSize(UIManager.getInt("SplitPane.dividerSize"));
            if (lastAiDivider > 0) {
                mainSplit.setDividerLocation(lastAiDivider);
            } else {
                mainSplit.setDividerLocation(mainSplit.getWidth() - 380);
            }
        } else {
            lastAiDivider = mainSplit.getDividerLocation();
            mainSplit.setRightComponent(null);
            mainSplit.setDividerSize(0);
        }
        mainSplit.revalidate();
        mainSplit.repaint();
        aiToggle.setBackground(aiVisible ? preferences.getButtonHighlightColorObj() : null);
        aiToggle.setContentAreaFilled(aiVisible);
        aiToggle.setOpaque(aiVisible);
    }

    // =========================================================================
    // Tab Management
    // =========================================================================

    private TabInfo getActiveTab() {
        int idx = editorTabs.getSelectedIndex();
        if (idx < 0) return null;
        Component comp = editorTabs.getComponentAt(idx);
        for (TabInfo tab : openTabs.values()) {
            if (tab.tabComponent == comp) return tab;
        }
        return null;
    }

    private RSyntaxTextArea getActiveTextArea() {
        TabInfo tab = getActiveTab();
        return tab != null ? tab.textArea : null;
    }

    private void applyWordWrap(RSyntaxTextArea textArea) {
        textArea.setLineWrap(wordWrapEnabled);
        textArea.setWrapStyleWord(wordWrapEnabled);
    }

    /** Callbacks that re-check the missing-font strike-through in each open editor. */
    private final List<Runnable> strikeRefreshers = new ArrayList<>();

    /** Font families the open files declare themselves (@font-face, web font imports), lower case. */
    private java.util.Set<String> declaredFontNames() {
        java.util.Set<String> names = new java.util.HashSet<>();
        for (TabInfo tab : openTabs.values()) FontFamilyHelper.declaredFonts(tab.textArea.getText(), names);
        return names;
    }

    /**
     * Adds "Preview this Font" and "Use this font" to the editor's right-click menu. They appear
     * when the click is on a font-family list. "Preview this Font" shows a sample of the font in
     * a dialog; "Use this font" makes the preview use that one font. The text is not changed.
     */
    /** Opens the font sample dialog, with web fonts from every open file available to it. */
    private void showFontPreview(String font) {
        Map<File, String> sources = new LinkedHashMap<>();
        for (TabInfo tab : openTabs.values()) sources.put(tab.file, tab.textArea.getText());
        File baseDir = htmlFile != null ? htmlFile.getParentFile() : null;
        if (baseDir == null) {
            TabInfo active = getActiveTab();
            if (active != null && active.file != null) baseDir = active.file.getParentFile();
        }
        boolean available = MissingFontStrike.isAvailable(font, declaredFontNames());
        FontPreviewDialog.show(frame, font, sources, baseDir, available);
    }

    /**
     * The editor binds Cmd+/ to toggling a comment and has other bindings of its own; the HTML
     * menu's shortcuts are switched off in the editor so the menu gets the keys.
     */
    private static void freeMenuShortcuts(RSyntaxTextArea textArea) {
        int mask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        InputMap map = textArea.getInputMap(JComponent.WHEN_FOCUSED);
        map.put(KeyStroke.getKeyStroke(KeyEvent.VK_SLASH, mask), "none");
        map.put(KeyStroke.getKeyStroke(KeyEvent.VK_E, mask), "none");
        // Cmd+Option (Ctrl+Alt) letters and digits belong to the HTML menu's insert items
        int alt = mask | InputEvent.ALT_DOWN_MASK;
        for (int k : new int[]{KeyEvent.VK_SLASH, KeyEvent.VK_P, KeyEvent.VK_D, KeyEvent.VK_R, KeyEvent.VK_B,
                KeyEvent.VK_C, KeyEvent.VK_O, KeyEvent.VK_U, KeyEvent.VK_L, KeyEvent.VK_A, KeyEvent.VK_I,
                KeyEvent.VK_S, KeyEvent.VK_1, KeyEvent.VK_2, KeyEvent.VK_3, KeyEvent.VK_4, KeyEvent.VK_5,
                KeyEvent.VK_6}) {
            map.put(KeyStroke.getKeyStroke(k, alt), "none");
        }
        map.put(KeyStroke.getKeyStroke(KeyEvent.VK_M, alt), "none");
        map.put(KeyStroke.getKeyStroke(KeyEvent.VK_SLASH, alt | InputEvent.SHIFT_DOWN_MASK), "none");
        map.put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, alt), "none");
        map.put(KeyStroke.getKeyStroke(KeyEvent.VK_C, alt | InputEvent.SHIFT_DOWN_MASK), "none");
        map.put(KeyStroke.getKeyStroke(KeyEvent.VK_M, alt | InputEvent.SHIFT_DOWN_MASK), "none");
    }

    private void installFontMenu(RSyntaxTextArea textArea) {
        JPopupMenu popup = textArea.getPopupMenu();
        JMenuItem previewFont = new JMenuItem("Preview this Font");
        JMenuItem useFont = new JMenuItem("Use this font");
        JMenuItem restore = new JMenuItem("Restore font list");
        JSeparator separator = new JSeparator();
        FontFamilyHelper.Pick[] current = new FontFamilyHelper.Pick[1];

        previewFont.addActionListener(e -> {
            if (current[0] == null) return;
            showFontPreview(current[0].font());
        });
        useFont.addActionListener(e -> {
            if (current[0] == null) return;
            previewPanel.setFontOverride(current[0].list(), current[0].font());
            forcePreviewReload();
        });
        restore.addActionListener(e -> {
            if (current[0] == null) return;
            previewPanel.clearFontOverride(current[0].list());
            forcePreviewReload();
        });
        popup.add(separator);
        popup.add(previewFont);
        popup.add(useFont);
        popup.add(restore);

        popup.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            @Override public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
                int offset = textArea.getCaretPosition();
                java.awt.PointerInfo pointer = MouseInfo.getPointerInfo();
                if (pointer != null && textArea.isShowing()) {
                    Point p = pointer.getLocation();
                    SwingUtilities.convertPointFromScreen(p, textArea);
                    if (textArea.contains(p)) {
                        int pos = textArea.viewToModel2D(p);
                        if (pos >= 0) offset = pos;
                    }
                }
                boolean html = SyntaxConstants.SYNTAX_STYLE_HTML.equals(textArea.getSyntaxEditingStyle());
                current[0] = FontFamilyHelper.findAt(textArea.getText(), offset, html);
                boolean found = current[0] != null;
                previewFont.setVisible(found);
                useFont.setVisible(found);
                restore.setVisible(found && previewPanel.hasFontOverride(current[0].list()));
                separator.setVisible(found);
                if (found) {
                    useFont.setToolTipText("Show only " + current[0].font() + " in the preview");
                    previewFont.setToolTipText("Show a sample of " + current[0].font());
                }
            }
            @Override public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) { }
            @Override public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) { }
        });
    }

    private TabInfo createNewTab(String title, String syntaxStyle, File file) {
        RSyntaxTextArea textArea = new RSyntaxTextArea(25, 80);
        installFontMenu(textArea);
        freeMenuShortcuts(textArea);
        if (htmlMenu != null) htmlMenu.bindShortcuts(textArea);
        applyWordWrap(textArea);
        textArea.setSyntaxEditingStyle(syntaxStyle);
        textArea.setCodeFoldingEnabled(true);
        textArea.setAntiAliasingEnabled(true);
        textArea.setFont(new Font(preferences.getEditorFontFamily(), Font.PLAIN, preferences.getEditorFontSize()));
        textArea.setHighlightCurrentLine(false);
        textArea.setSelectionColor(preferences.getHighlightColorObj());
        textArea.setTabSize(preferences.getTabSize());
        textArea.setTabsEmulated(!preferences.isUseTabs());
        textArea.setTokenPainterFactory(new CustomTokenPainterFactory());

        // Disable colored backgrounds for embedded CSS/JS in HTML files
        if (SyntaxConstants.SYNTAX_STYLE_HTML.equals(syntaxStyle)) {
            textArea.setSecondaryLanguageBackground(1, null);
            textArea.setSecondaryLanguageBackground(2, null);
            textArea.setSecondaryLanguageBackground(3, null);
        }

        RTextScrollPane scrollPane = new RTextScrollPane(textArea);
        scrollPane.setFoldIndicatorEnabled(true);

        TabInfo tabInfo = new TabInfo(textArea, scrollPane, file);

        // Build the editor panel with optional color swatches (left) and minimap (right)
        JPanel editorPanel = new JPanel(new BorderLayout());

        if (SyntaxConstants.SYNTAX_STYLE_CSS.equals(syntaxStyle)) {
            CssSpecificityTooltip.install(textArea);
            CssCompletionProvider.install(textArea);
            strikeRefreshers.add(MissingFontStrike.install(textArea, false, this::declaredFontNames));
            ColorSwatchPanel swatchPanel = new ColorSwatchPanel(textArea);
            swatchPanel.setEditorScrollPane(scrollPane);
            editorPanel.add(swatchPanel, BorderLayout.WEST);
        }

        if (SyntaxConstants.SYNTAX_STYLE_HTML.equals(syntaxStyle)) {
            CssCompletionProvider.install(textArea, true);
            strikeRefreshers.add(MissingFontStrike.install(textArea, true, this::declaredFontNames));
            ColorSwatchPanel swatchPanel = new ColorSwatchPanel(textArea);
            swatchPanel.setEditorScrollPane(scrollPane);
            editorPanel.add(swatchPanel, BorderLayout.WEST);
        }

        editorPanel.add(scrollPane, BorderLayout.CENTER);

        MinimapPanel minimap = new MinimapPanel(textArea);
        minimap.setScrollPane(scrollPane);
        editorPanel.add(minimap, BorderLayout.EAST);

        tabInfo.tabComponent = editorPanel;

        // Wire up undo and document change listener
        textArea.getDocument().addUndoableEditListener(tabInfo.undoManager);
        textArea.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { onTabContentChanged(tabInfo); }
            @Override public void removeUpdate(DocumentEvent e) { onTabContentChanged(tabInfo); }
            @Override public void changedUpdate(DocumentEvent e) { onTabContentChanged(tabInfo); }
        });

        // Use a dummy key if no file (for untitled tabs)
        File key = file != null ? file : new File(title + "_" + System.nanoTime());
        openTabs.put(key, tabInfo);

        tabInfo.untitledTitle = title;
        addEditorTab(title, tabInfo);
        SwingUtilities.invokeLater(() -> {
            // The tab may already be gone, e.g. the startup tab when a page is opened at once
            if (editorTabs.indexOfComponent(tabInfo.tabComponent) >= 0) editorTabs.setSelectedComponent(tabInfo.tabComponent);
        });
        return tabInfo;
    }

    private boolean reorderingTabs;

    /** Lets a tab be dragged to a new position in the tab row. */
    private void installTabReordering() {
        MouseAdapter drag = new MouseAdapter() {
            private int dragged = -1;
            private Point start;
            private boolean moving;

            @Override
            public void mousePressed(MouseEvent e) {
                dragged = SwingUtilities.isLeftMouseButton(e) ? editorTabs.indexAtLocation(e.getX(), e.getY()) : -1;
                start = e.getPoint();
                moving = false;
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (dragged < 0) return;
                if (!moving && start.distance(e.getPoint()) < 6) return;
                moving = true;
                editorTabs.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                int target = editorTabs.indexAtLocation(e.getX(), e.getY());
                if (target >= 0 && target != dragged) {
                    moveTab(dragged, target);
                    dragged = target;
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                dragged = -1;
                editorTabs.setCursor(Cursor.getDefaultCursor());
            }
        };
        editorTabs.addMouseListener(drag);
        editorTabs.addMouseMotionListener(drag);
    }

    /** Moves a tab, keeping its title, close button and selection. */
    private void moveTab(int from, int to) {
        reorderingTabs = true;
        try {
            Component content = editorTabs.getComponentAt(from);
            Component header = editorTabs.getTabComponentAt(from);
            String title = editorTabs.getTitleAt(from);
            String tip = editorTabs.getToolTipTextAt(from);
            editorTabs.removeTabAt(from);
            editorTabs.insertTab(title, null, content, tip, to);
            editorTabs.setTabComponentAt(to, header);
            editorTabs.setSelectedIndex(to);
        } finally {
            reorderingTabs = false;
        }
    }

    // ---------------------------------------------------------------- status bar

    private void updateStatusBar() {
        if (statusBar == null) return;
        TabInfo tab = getActiveTab();
        if (tab == null) {
            statusBar.clear();
            return;
        }
        statusBar.enableChoices();
        statusBar.setSyntax(tab.textArea.getSyntaxEditingStyle());
        statusBar.setEncoding(tab.charset);
        statusBar.setLineEnding(tab.lineEnding);
        statusBar.setSaved(tab.file != null && tab.file.exists() ? tab.lastModifiedOnDisk : null);
        updateLspStatus(tab);
        updateStatusPosition(tab);
        updateStatusCounts(tab);
    }

    /** Shows the line and character of the insertion point, or of the end of the selection. */
    private void updateStatusPosition(TabInfo tab) {
        RSyntaxTextArea a = tab.textArea;
        int offset = a.getSelectionStart() != a.getSelectionEnd() ? a.getSelectionEnd() : a.getCaretPosition();
        try {
            int line = a.getLineOfOffset(offset);
            statusBar.setPosition(line + 1, offset - a.getLineStartOffset(line) + 1);
        } catch (javax.swing.text.BadLocationException e) {
            statusBar.setPosition(1, 1);
        }
    }

    /** Counts the selection if there is one, otherwise the whole document. */
    private void updateStatusCounts(TabInfo tab) {
        String selected = tab.textArea.getSelectedText();
        boolean selection = selected != null && !selected.isEmpty();
        String text = selection ? selected : tab.textArea.getText();
        long words = 0;
        boolean inWord = false;
        for (int i = 0; i < text.length(); i++) {
            boolean space = Character.isWhitespace(text.charAt(i));
            if (!space && !inWord) words++;
            inWord = !space;
        }
        long lines;
        if (selection) {
            lines = 1;
            for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') lines++;
        } else {
            lines = tab.textArea.getLineCount();
        }
        statusBar.setCounts(selection, text.length(), words, lines);
    }

    private void setSyntaxOfActiveTab(String syntaxStyle) {
        TabInfo tab = getActiveTab();
        if (tab == null || syntaxStyle.equals(tab.textArea.getSyntaxEditingStyle())) return;
        tab.textArea.setSyntaxEditingStyle(syntaxStyle);
        if (SyntaxConstants.SYNTAX_STYLE_HTML.equals(syntaxStyle)) {
            // Disable colored backgrounds for embedded CSS/JS in HTML, as for any HTML tab
            tab.textArea.setSecondaryLanguageBackground(1, null);
            tab.textArea.setSecondaryLanguageBackground(2, null);
            tab.textArea.setSecondaryLanguageBackground(3, null);
            previewTab = tab;
        } else if (previewTab == tab) {
            previewTab = null;
        }
        updatePreview();
        updateStatusBar();
    }

    private void setEncodingOfActiveTab(java.nio.charset.Charset charset) {
        TabInfo tab = getActiveTab();
        if (tab == null || charset.equals(tab.charset)) return;
        tab.charset = charset;
        tab.dirty = true; // the saved bytes will differ
        updateDirtyIndicators();
        updateStatusBar();
    }

    private void setLineEndingOfActiveTab(String lineEnding) {
        TabInfo tab = getActiveTab();
        if (tab == null || lineEnding.equals(tab.lineEnding)) return;
        tab.lineEnding = lineEnding;
        tab.dirty = true;
        updateDirtyIndicators();
        updateStatusBar();
    }

    private void openTreeNode(DefaultMutableTreeNode node) {
        if (!(node.getUserObject() instanceof FileNodeData data) || data.cycle || data.file == null) return;
        if (RemoteSite.isMirror(data.file) && !RemoteSite.isDownloaded(data.file)
                && RemoteSite.sourceOf(data.file) != null) {
            // A linked web page that has not been downloaded yet
            downloadWithProgress(RemoteSite.sourceOf(data.file), false, page -> {
                openFileInTab(page);
                loadPageChildren(node);
            });
            return;
        }
        if (data.file.isFile()) openFileInTab(data.file);
    }

    /** Adds the tab to the tab pane with a title and a close button. */
    private void addEditorTab(String title, TabInfo tab) {
        editorTabs.addTab(title, tab.tabComponent);
        editorTabs.setTabComponentAt(editorTabs.indexOfComponent(tab.tabComponent), new TabHeader(tab));
        tab.textArea.addCaretListener(e -> {
            if (tab == getActiveTab()) {
                updateStatusPosition(tab);
                statsTimer.restart();
            }
        });
    }

    /** The tab's title text with the close button; the text follows the tab pane's title for the tab. */
    private class TabHeader extends JPanel {
        TabHeader(TabInfo tab) {
            super(new FlowLayout(FlowLayout.LEFT, 0, 0));
            setOpaque(false);
            JLabel label = new JLabel() {
                @Override
                public String getText() {
                    int i = editorTabs.indexOfTabComponent(TabHeader.this);
                    return i >= 0 ? editorTabs.getTitleAt(i) : null;
                }
            };
            label.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 6));
            add(label);
            add(new CloseButton(() -> closeTab(tab)));
            setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
        }
    }

    /** A small X that is drawn, so it looks the same on every platform. */
    private static class CloseButton extends JButton {
        private boolean hover;

        CloseButton(Runnable action) {
            setPreferredSize(new Dimension(16, 16));
            setToolTipText("Close this tab");
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusable(false);
            addActionListener(e -> action.run());
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color fg = UIManager.getColor("Label.foreground");
            if (fg == null) fg = Color.DARK_GRAY;
            if (hover) {
                g2.setColor(new Color(fg.getRed(), fg.getGreen(), fg.getBlue(), 50));
                g2.fillOval(1, 1, getWidth() - 2, getHeight() - 2);
            }
            g2.setColor(hover ? fg : new Color(fg.getRed(), fg.getGreen(), fg.getBlue(), 150));
            g2.setStroke(new BasicStroke(1.5f));
            int m = 5;
            g2.drawLine(m, m, getWidth() - m - 1, getHeight() - m - 1);
            g2.drawLine(getWidth() - m - 1, m, m, getHeight() - m - 1);
            g2.dispose();
        }
    }

    /** Closes one tab, first asking whether to save it if it has unsaved changes. */
    private void closeTab(TabInfo tab) {
        if (tab.dirty) {
            editorTabs.setSelectedComponent(tab.tabComponent);
            String name = tab.file != null ? tab.file.getName() : tab.untitledTitle;
            int choice = JOptionPane.showConfirmDialog(frame, "Save changes to " + name + "?",
                    "Unsaved Changes", JOptionPane.YES_NO_CANCEL_OPTION);
            if (choice != JOptionPane.YES_OPTION && choice != JOptionPane.NO_OPTION) return;
            if (choice == JOptionPane.YES_OPTION) {
                if (tab.file != null && tab.file.exists()) writeFile(tab, tab.file);
                else saveFileAs(tab);
                if (tab.dirty) return; // the save failed or its dialog was cancelled
            }
        }
        editorTabs.remove(tab.tabComponent);
        openTabs.values().remove(tab);
        detachLsp(tab);
        if (previewTab == tab) previewTab = null;
        updateDirtyIndicators();
        // Show the page that is still selected, or the project's page if no HTML tab is left
        TabInfo now = getActiveTab();
        if (now != null && isHtmlTab(now)) previewTab = now;
        updatePreview();
        updateStatusBar();
    }

    private void openFileInTab(File file) {
        // Check if already open
        if (openTabs.containsKey(file)) {
            TabInfo tab = openTabs.get(file);
            editorTabs.setSelectedComponent(tab.tabComponent);
            return;
        }

        // Determine syntax style
        String syntaxStyle = SyntaxConstants.SYNTAX_STYLE_CSS;
        String name = file.getName().toLowerCase();
        if (name.endsWith(".html") || name.endsWith(".htm") || name.endsWith(".shtml")) {
            syntaxStyle = SyntaxConstants.SYNTAX_STYLE_HTML;
        } else if (name.endsWith(".js") || name.endsWith(".mjs")) {
            syntaxStyle = SyntaxConstants.SYNTAX_STYLE_JAVASCRIPT;
        }

        RSyntaxTextArea textArea = new RSyntaxTextArea(25, 80);
        installFontMenu(textArea);
        freeMenuShortcuts(textArea);
        if (htmlMenu != null) htmlMenu.bindShortcuts(textArea);
        applyWordWrap(textArea);
        textArea.setSyntaxEditingStyle(syntaxStyle);
        textArea.setCodeFoldingEnabled(true);
        textArea.setAntiAliasingEnabled(true);
        textArea.setFont(new Font(preferences.getEditorFontFamily(), Font.PLAIN, preferences.getEditorFontSize()));
        textArea.setHighlightCurrentLine(false);
        textArea.setSelectionColor(preferences.getHighlightColorObj());
        textArea.setTabSize(preferences.getTabSize());
        textArea.setTabsEmulated(!preferences.isUseTabs());
        textArea.setTokenPainterFactory(new CustomTokenPainterFactory());

        // Disable colored backgrounds for embedded CSS/JS in HTML files
        if (SyntaxConstants.SYNTAX_STYLE_HTML.equals(syntaxStyle)) {
            textArea.setSecondaryLanguageBackground(1, null);
            textArea.setSecondaryLanguageBackground(2, null);
            textArea.setSecondaryLanguageBackground(3, null);
        }

        RTextScrollPane scrollPane = new RTextScrollPane(textArea);
        scrollPane.setFoldIndicatorEnabled(true);

        TabInfo tabInfo = new TabInfo(textArea, scrollPane, file);

        // Build the editor panel with optional color swatches (left) and minimap (right)
        JPanel editorPanel = new JPanel(new BorderLayout());

        if (SyntaxConstants.SYNTAX_STYLE_CSS.equals(syntaxStyle)) {
            CssSpecificityTooltip.install(textArea);
            CssCompletionProvider.install(textArea);
            strikeRefreshers.add(MissingFontStrike.install(textArea, false, this::declaredFontNames));
            ColorSwatchPanel swatchPanel = new ColorSwatchPanel(textArea);
            swatchPanel.setEditorScrollPane(scrollPane);
            editorPanel.add(swatchPanel, BorderLayout.WEST);
        }

        if (SyntaxConstants.SYNTAX_STYLE_HTML.equals(syntaxStyle)) {
            CssCompletionProvider.install(textArea, true);
            strikeRefreshers.add(MissingFontStrike.install(textArea, true, this::declaredFontNames));
            ColorSwatchPanel swatchPanel = new ColorSwatchPanel(textArea);
            swatchPanel.setEditorScrollPane(scrollPane);
            editorPanel.add(swatchPanel, BorderLayout.WEST);
        }

        editorPanel.add(scrollPane, BorderLayout.CENTER);

        MinimapPanel minimap = new MinimapPanel(textArea);
        minimap.setScrollPane(scrollPane);
        editorPanel.add(minimap, BorderLayout.EAST);

        tabInfo.tabComponent = editorPanel;

        // Load file content
        try {
            FileText.Decoded decoded = FileText.read(file.toPath());
            tabInfo.lineEnding = decoded.lineEnding();
            tabInfo.charset = decoded.charset();
            String content = decoded.text();
            textArea.setText(content);
            textArea.setCaretPosition(0);
            tabInfo.dirty = false;
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(frame, "Error reading file: " + ex.getMessage(),
                "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }
        if (RemoteSite.isMirror(file)) makeReadOnly(tabInfo);

        // Wire up undo and document change listener
        textArea.getDocument().addUndoableEditListener(tabInfo.undoManager);
        textArea.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { onTabContentChanged(tabInfo); }
            @Override public void removeUpdate(DocumentEvent e) { onTabContentChanged(tabInfo); }
            @Override public void changedUpdate(DocumentEvent e) { onTabContentChanged(tabInfo); }
        });

        openTabs.put(file, tabInfo);

        // Apply current theme to new tab (editor, gutter, minimap, swatch panel)
        boolean dark = preferences.isDarkMode();
        Theme theme = dark ? Theme.DARK : Theme.LIGHT;
        applyEditorTheme(textArea, dark);
        textArea.setSelectionColor(preferences.getHighlightColorObj());
        if (SyntaxConstants.SYNTAX_STYLE_HTML.equals(syntaxStyle)) {
            textArea.setSecondaryLanguageBackground(1, null);
            textArea.setSecondaryLanguageBackground(2, null);
            textArea.setSecondaryLanguageBackground(3, null);
        }
        scrollPane.setBackground(theme.editorBackground);
        scrollPane.getGutter().setBackground(theme.lineNumberBackground);
        scrollPane.getGutter().setLineNumberColor(theme.lineNumberForeground);
        scrollPane.getGutter().setBorderColor(theme.borderColor);
        for (Component c : editorPanel.getComponents()) {
            if (c instanceof MinimapPanel) {
                c.setBackground(theme.editorBackground);
            } else if (c instanceof ColorSwatchPanel) {
                c.setBackground(theme.lineNumberBackground);
            }
        }

        addEditorTab(file.getName(), tabInfo);
        if (tabInfo.readOnly && RemoteSite.sourceOf(file) != null) {
            editorTabs.setToolTipTextAt(editorTabs.indexOfComponent(tabInfo.tabComponent),
                    RemoteSite.sourceOf(file) + " (read-only)");
        }
        attachLsp(tabInfo);
        SwingUtilities.invokeLater(() -> {
            // The tab may already be gone, e.g. the startup tab when a page is opened at once
            if (editorTabs.indexOfComponent(tabInfo.tabComponent) >= 0) editorTabs.setSelectedComponent(tabInfo.tabComponent);
        });
    }

    /**
     * Opens a file in a tab (if not already open) and highlights the given selector text.
     * Called from the computed styles dialog to navigate to the source of a property.
     *
     * @param fileName the CSS filename (e.g. "styles1.css"), or null to target the HTML file
     * @param selector the CSS selector text to find and highlight (e.g. "h1", ".container")
     */
    public void navigateToSelector(String fileName, String selector) {
        if (htmlFile == null || selector == null) return;

        // Determine target file: null fileName means the HTML file itself (inline <style>)
        File targetFile;
        if (fileName == null) {
            targetFile = htmlFile;
        } else {
            targetFile = new File(htmlFile.getParentFile(), fileName);
            if (!targetFile.isFile()) return;
        }

        // Open the file in a tab (switches to it if already open)
        openFileInTab(targetFile);

        // Bring editor frame to front so selection shows in active color
        frame.toFront();

        // Find and highlight the selector in the text area
        TabInfo tab = openTabs.get(targetFile);
        if (tab == null) return;

        SwingUtilities.invokeLater(() -> {
            RSyntaxTextArea textArea = tab.textArea;
            String text = textArea.getText();
            String searchPattern = selector.trim();

            int index = -1;
            int matchLength = searchPattern.length();

            // WebKit normalizes selectors (e.g., "*::before" -> "::before",
            // "*, *::before" -> "*, ::before"). Build alternate patterns to
            // match the original source which may differ from what WebKit reports.
            List<String> searchVariants = new ArrayList<>();
            searchVariants.add(searchPattern);
            // Try with * re-inserted before pseudo-elements
            String withStar = searchPattern.replaceAll("(?<=,\\s*)(::)", "*$1")
                .replaceAll("^(::)", "*$1");
            if (!withStar.equals(searchPattern)) {
                searchVariants.add(withStar);
            }
            // Try with * removed from before pseudo-elements (opposite direction)
            String withoutStar = searchPattern.replaceAll("\\*(::|:)", "$1");
            if (!withoutStar.equals(searchPattern)) {
                searchVariants.add(withoutStar);
            }

            // For HTML files, constrain search to within <style> blocks
            boolean isHtml = targetFile.getName().toLowerCase().matches(".*\\.(html?|shtml)$");

            if (isHtml) {
                // Find the selector only within <style>...</style> regions
                String lower = text.toLowerCase();
                int styleStart = 0;
                outer:
                while (styleStart < lower.length()) {
                    int openTag = lower.indexOf("<style", styleStart);
                    if (openTag < 0) break;
                    int openEnd = lower.indexOf(">", openTag);
                    if (openEnd < 0) break;
                    int closeTag = lower.indexOf("</style", openEnd);
                    if (closeTag < 0) closeTag = text.length();

                    // Search within this <style> block
                    String block = text.substring(openEnd + 1, closeTag);
                    for (String variant : searchVariants) {
                        java.util.regex.Pattern variantRegex = null;
                        try {
                            variantRegex = java.util.regex.Pattern.compile(buildFlexibleSelectorPattern(variant));
                        } catch (java.util.regex.PatternSyntaxException e) { /* ignore */ }
                        int found = findSelectorInBlock(block, variant, variantRegex);
                        if (found >= 0) {
                            index = openEnd + 1 + found;
                            matchLength = calcMatchLength(block, found, variant, variantRegex);
                            break outer;
                        }
                    }
                    styleStart = closeTag + 8;
                }
            } else {
                // For CSS files, search the entire file
                for (String variant : searchVariants) {
                    java.util.regex.Pattern variantRegex = null;
                    try {
                        variantRegex = java.util.regex.Pattern.compile(buildFlexibleSelectorPattern(variant));
                    } catch (java.util.regex.PatternSyntaxException e) { /* ignore */ }
                    int found = findSelectorInBlock(text, variant, variantRegex);
                    if (found >= 0) {
                        index = found;
                        matchLength = calcMatchLength(text, found, variant, variantRegex);
                        break;
                    }
                }
            }

            if (index >= 0) {
                textArea.setCaretPosition(index);
                textArea.select(index, index + matchLength);
                // Ensure the text area has focus so the selection renders in active color
                frame.toFront();
                frame.requestFocus();
                textArea.requestFocusInWindow();
            }
        });
    }

    /**
     * Builds a regex pattern that matches a CSS selector with flexible whitespace.
     * Allows newlines and varying whitespace between selector parts, especially
     * around commas (e.g., "html, body" matches "html,\n  body").
     */
    private String buildFlexibleSelectorPattern(String selector) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < selector.length(); i++) {
            char c = selector.charAt(i);
            if (c == ',') {
                // Allow optional whitespace around commas (including newlines)
                sb.append("\\s*,\\s*");
            } else if (Character.isWhitespace(c)) {
                // Collapse whitespace runs into \s+
                while (i + 1 < selector.length() && Character.isWhitespace(selector.charAt(i + 1))) {
                    i++;
                }
                sb.append("\\s+");
            } else if ("[](){}.*+?^$|\\".indexOf(c) >= 0) {
                // Escape regex special characters
                sb.append('\\').append(c);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * Finds a selector in a text block using flexible regex matching,
     * falling back to literal search. Returns the offset within the block, or -1.
     */
    private int findSelectorInBlock(String block, String literal, java.util.regex.Pattern flexPattern) {
        // Try literal search first (exact match, won't false-match inside comments)
        int pos = 0;
        while (pos < block.length()) {
            int found = block.indexOf(literal, pos);
            if (found < 0) break;
            int end = found + literal.length();
            if (end <= block.length()) {
                String after = block.substring(end).stripLeading();
                if (after.startsWith("{") || after.startsWith(",")) {
                    return found;
                }
            }
            pos = found + 1;
        }

        // Fall back to flexible regex (handles reformatted whitespace)
        if (flexPattern != null) {
            java.util.regex.Matcher m = flexPattern.matcher(block);
            while (m.find()) {
                int end = m.end();
                String after = block.substring(end).stripLeading();
                if (after.startsWith("{") || after.startsWith(",")) {
                    return m.start();
                }
            }
        }

        return -1;
    }

    /**
     * Calculates the actual match length at the given position (may differ from
     * the literal selector length if matched via flexible whitespace regex).
     */
    private int calcMatchLength(String block, int start, String literal, java.util.regex.Pattern flexPattern) {
        if (flexPattern != null) {
            java.util.regex.Matcher m = flexPattern.matcher(block);
            if (m.find(start) && m.start() == start) {
                return m.end() - m.start();
            }
        }
        return literal.length();
    }

    /** Prefix shown before the names of files with unsaved changes. */
    private static final String DIRTY_MARK = "\u2022 ";

    /** Refreshes the bullet on editor tab titles and in the project tree for unsaved files. */
    /**
     * Sets the window title to "LayoutLynx - name", adding " - Modified" while any open file has
     * unsaved changes. On macOS it also sets the native modified dot in the close button.
     */
    /**
     * The title names the tab being edited, which is what Save, Save As, Close and Print act on,
     * followed by the project's page when that is a different file.
     */
    private void updateWindowTitle() {
        TabInfo tab = getActiveTab();
        String title = "LayoutLynx";
        boolean modified = false;
        if (tab != null) {
            String name = tab.file != null ? tab.file.getName() : tab.untitledTitle;
            title = name + " - LayoutLynx";
            if (htmlFile != null && !htmlFile.equals(tab.file)) title += " (" + htmlFile.getName() + ")";
            modified = tab.dirty;
            if (modified) title = DIRTY_MARK + title;
        } else if (htmlFile != null) {
            title = "LayoutLynx - " + htmlFile.getName();
        }
        if (!title.equals(frame.getTitle())) frame.setTitle(title);
        // macOS: the close button's unsaved dot and the title bar's file icon follow the current tab
        frame.getRootPane().putClientProperty("Window.documentModified", modified);
        frame.getRootPane().putClientProperty("Window.documentFile",
                tab != null && tab.file != null && tab.file.exists() ? tab.file : null);
    }

    private void updateDirtyIndicators() {
        updateWindowTitle();
        for (TabInfo tab : openTabs.values()) {
            for (int i = 0; i < editorTabs.getTabCount(); i++) {
                if (editorTabs.getComponentAt(i) == tab.tabComponent) {
                    String name = tab.file != null ? tab.file.getName() : tab.untitledTitle;
                    String title = (tab.dirty ? DIRTY_MARK : "") + name;
                    if (!title.equals(editorTabs.getTitleAt(i))) editorTabs.setTitleAt(i, title);
                    break;
                }
            }
        }
        fileTree.repaint();
    }

    private boolean isFileDirty(File file) {
        TabInfo tab = file != null ? openTabs.get(file) : null;
        return tab != null && tab.dirty;
    }

    private void onTabContentChanged(TabInfo tab) {
        if (tab == getActiveTab()) statsTimer.restart();
        // A font declared in one file changes which fonts are struck in the others
        for (Runnable refresh : strikeRefreshers) refresh.run();
        if (!tab.dirty) {
            tab.dirty = true;
            updateDirtyIndicators();
        }
        // Only live-reload preview for HTML changes, not CSS
        if (tab == previewTab || (tab.file != null && tab.file.equals(htmlFile))) {
            updatePreview();
        }
    }

    // =========================================================================
    // File Operations
    // =========================================================================

    /** Adds a tab to this window, filled from the template. */
    private void newFile(DocumentTemplate template) {
        TabInfo tab = createNewTab(template.title, template.syntax, null);
        tab.textArea.setText(template.text());
        tab.textArea.setCaretPosition(0);
        tab.undoManager.discardAllEdits();
        tab.dirty = false;
        updateDirtyIndicators();
    }

    private boolean hasUnsavedTabs() {
        for (TabInfo tab : openTabs.values()) if (tab.dirty) return true;
        return false;
    }

    private static boolean isHtmlTab(TabInfo tab) {
        return SyntaxConstants.SYNTAX_STYLE_HTML.equals(tab.textArea.getSyntaxEditingStyle());
    }

    /**
     * True while an Open is in progress, and for a short grace period afterwards. A duplicate
     * Open action (queued while the dialog was up, or while a new window was being built) is
     * dispatched only after openFile() returns, so the flag must outlive the call. It is static
     * because the duplicate can be delivered to a different window's menu.
     */
    private static boolean openInProgress;

    private void openChosenFile(File file) {
        if (file.isDirectory()) {
            openChosenFolder(file);
            return;
        }
        Preferences.addRecentFile(file);
        if (file.getName().toLowerCase().endsWith(".css")) {
            // A stylesheet opens as a tab in this window
            openFileInTab(file);
        } else if (htmlFile != null || hasUnsavedTabs()) {
            // If this window already has an HTML file or unsaved new documents, open in a new window
            openFileInWindow(file);
        } else {
            openHtmlFile(file);
        }
    }

    /** Fills the File > Open Recent submenu from the saved list, dropping files that no longer exist. */
    private void populateRecentMenu(JMenu menu) {
        menu.removeAll();
        int shown = 0;
        for (String path : Preferences.getRecentFiles()) {
            File f = new File(path);
            if (!f.isFile()) {
                Preferences.removeRecentFile(path);
                continue;
            }
            JMenuItem item = new JMenuItem(f.getName());
            item.setToolTipText(path);
            item.addActionListener(e -> openChosenFile(f));
            menu.add(item);
            shown++;
        }
        if (shown == 0) {
            JMenuItem none = new JMenuItem("(No Recent Files)");
            none.setEnabled(false);
            menu.add(none);
        } else {
            menu.addSeparator();
            JMenuItem clear = new JMenuItem("Clear Menu");
            clear.addActionListener(e -> Preferences.clearRecentFiles());
            menu.add(clear);
        }
    }

    private void openFile() {
        if (openInProgress) return;
        openInProgress = true;
        try {
            FileDialog fd = new FileDialog(frame, "Open File", FileDialog.LOAD);
            fd.setFilenameFilter((dir, name) -> {
                String lower = name.toLowerCase();
                return lower.endsWith(".html") || lower.endsWith(".htm")
                        || lower.endsWith(".shtml") || lower.endsWith(".css");
            });
            fd.setVisible(true);
            if (fd.getFile() != null) {
                openChosenFile(new File(fd.getDirectory(), fd.getFile()));
            }
        } finally {
            // Release after any already-queued duplicate events have been dispatched and ignored
            javax.swing.Timer release = new javax.swing.Timer(500, ev -> openInProgress = false);
            release.setRepeats(false);
            release.start();
        }
    }

    /**
     * Opens an HTML file, parses it for CSS references, builds the file tree,
     * and opens the HTML in a tab.
     */
    void openHtmlFile(File file) {
        if (!file.exists()) return;
        this.htmlFile = file;
        updateWindowTitle();
        URI address = RemoteSite.isMirror(file) ? RemoteSite.sourceOf(file) : null;
        filePathLabel.setText(address != null
                ? address + "  (read-only: use Save As to keep a copy)" : file.getAbsolutePath());

        // Clear existing tabs
        editorTabs.removeAll();
        openTabs.clear();
        strikeRefreshers.clear();

        // Build the file tree
        List<File> cssFiles = buildFileTree(file);
        List<File> inlineImports = parseInlineStyleImports(file);

        // Open the HTML file in a tab
        previewTab = null;
        openFileInTab(file);
        previewTab = openTabs.get(file);

        // Open each CSS file and its @imports in tabs
        java.util.Set<String> openedCss = new java.util.HashSet<>();
        for (File css : cssFiles) {
            openCssAndImports(css, openedCss);
        }
        for (File css : inlineImports) {
            openCssAndImports(css, openedCss);
        }

        updatePreview();
    }

    /**
     * Fills the file tree for an HTML file: the page, its inline styles, the stylesheets it links
     * (with their @imports) and the scripts it loads. Returns the linked stylesheets.
     */
    private List<File> buildFileTree(File file) {
        URI address = RemoteSite.isMirror(file) ? RemoteSite.sourceOf(file) : null;
        rootNode = new DefaultMutableTreeNode(new FileNodeData(address != null ? address.toString() : file.getName(), file));
        treeModel.setRoot(rootNode);

        // Parse HTML for linked CSS files
        List<File> cssFiles = parseCSSReferences(file);

        // Add "Local" node first (most recently applied / highest specificity)
        DefaultMutableTreeNode localNode = new DefaultMutableTreeNode(new FileNodeData("Local (inline styles)", file));
        rootNode.add(localNode);
        // @import rules inside <style> blocks in the HTML are children of the Local node
        List<File> inlineImports = parseInlineStyleImports(file);
        java.util.Set<String> inlineVisited = new java.util.HashSet<>();
        for (int i = inlineImports.size() - 1; i >= 0; i--) {
            File imported = inlineImports.get(i);
            DefaultMutableTreeNode importNode = new DefaultMutableTreeNode(new FileNodeData(imported.getName(), imported));
            localNode.add(importNode);
            addCssImportNodes(importNode, imported, inlineVisited);
        }

        // Add CSS files in reverse order (last linked = applied later = higher priority)
        for (int i = cssFiles.size() - 1; i >= 0; i--) {
            File css = cssFiles.get(i);
            DefaultMutableTreeNode cssNode = new DefaultMutableTreeNode(new FileNodeData(css.getName(), css));
            rootNode.add(cssNode);
            // Recursively add @import children
            addCssImportNodes(cssNode, css, new java.util.HashSet<>());
        }

        // Scripts the page loads from local files
        for (File js : parseScriptReferences(file)) {
            rootNode.add(new DefaultMutableTreeNode(new FileNodeData(js.getName(), js)));
        }

        // Other pages of the site that this page links to
        treeRootDir = canonicalFile(file.getParentFile());
        java.util.Set<String> ancestors = new java.util.HashSet<>();
        ancestors.add(canonicalPath(file));
        for (File page : parseLinkedPages(file)) {
            rootNode.add(htmlPageNode(page, ancestors));
        }

        sortChildren(rootNode);
        if (siteFolder != null) showSiteTree();
        treeModel.reload();
        fileTree.expandRow(0);
        return cssFiles;
    }

    /** File > Open URL...: downloads a web page and opens it read-only, with its same-host files. */
    private void openUrl() {
        String suggestion = "https://";
        try {
            Object clip = Toolkit.getDefaultToolkit().getSystemClipboard()
                    .getData(java.awt.datatransfer.DataFlavor.stringFlavor);
            if (clip instanceof String text && text.strip().matches("(?i)^https?://\\S+$")) suggestion = text.strip();
        } catch (Exception ignored) {
            // No text on the clipboard
        }
        String text = suggestion;
        while (true) {
            text = (String) JOptionPane.showInputDialog(frame,
                    "Web page address (http or https):", "Open URL", JOptionPane.PLAIN_MESSAGE, null, null, text);
            if (text == null) return;
            URI address = RemoteSite.parseUserUrl(text);
            if (address != null) {
                downloadWithProgress(address, false, this::openRemotePage);
                return;
            }
            JOptionPane.showMessageDialog(frame, "\"" + text.strip() + "\" is not an http or https address.",
                    "Open URL", JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Opens a downloaded page in this window if it is empty, else in a new window. */
    private void openRemotePage(File page) {
        EditorWindow target = htmlFile != null || hasUnsavedTabs() ? new EditorWindow() : this;
        target.siteFolder = null;
        target.openHtmlFile(page);
        target.frame.toFront();
    }

    /** Downloads a page and its files with a progress window, then hands the local copy to {@code done}. */
    private void downloadWithProgress(URI address, boolean refresh, java.util.function.Consumer<File> done) {
        runWithProgress("Downloading " + address + "...",
                cancelled -> RemoteSite.download(address, refresh, cancelled), done);
    }

    /** Work that reports a failure with an exception and stops early when asked. */
    private interface Download<T> {
        T run(java.util.function.BooleanSupplier cancelled) throws Exception;
    }

    /**
     * Runs a download in the background. A small window with a Cancel button appears if it takes
     * more than a moment. On success {@code done} runs on the Swing thread; a failure is shown.
     */
    private <T> void runWithProgress(String message, Download<T> work, java.util.function.Consumer<T> done) {
        java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean();
        JDialog dialog = new JDialog(frame, "Open URL", false);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        JButton cancel = new JButton("Cancel");
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JLabel label = new JLabel(message.length() > 90 ? message.substring(0, 87) + "..." : message);
        panel.add(label, BorderLayout.NORTH);
        panel.add(bar, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.add(cancel);
        panel.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(panel);
        dialog.pack();
        dialog.setLocationRelativeTo(frame);
        javax.swing.Timer show = new javax.swing.Timer(400, e -> dialog.setVisible(true));
        show.setRepeats(false);
        SwingWorker<T, Void> worker = new SwingWorker<>() {
            @Override protected T doInBackground() throws Exception {
                return work.run(cancelled::get);
            }

            @Override protected void done() {
                show.stop();
                dialog.dispose();
                if (cancelled.get()) return;
                T result;
                try {
                    result = get();
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(frame, "Could not open the page:\n" + downloadError(ex),
                            "Open URL", JOptionPane.ERROR_MESSAGE);
                    return;
                }
                done.accept(result);
            }
        };
        cancel.addActionListener(e -> {
            cancelled.set(true);
            worker.cancel(true);
        });
        show.start();
        worker.execute();
    }

    private static String downloadError(Exception ex) {
        Throwable t = ex instanceof java.util.concurrent.ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
        if (t instanceof java.net.UnknownHostException) return "Unknown host " + t.getMessage();
        if (t instanceof java.net.http.HttpTimeoutException) return "The server did not answer in time.";
        if (t instanceof java.net.ConnectException) return "Could not connect to the server.";
        return t.getMessage() != null ? t.getMessage() : t.toString();
    }

    /** Downloaded files cannot be changed: typing beeps, and Save goes to Save As. */
    private void makeReadOnly(TabInfo tab) {
        tab.readOnly = true;
        if (tab.textArea.getDocument() instanceof javax.swing.text.AbstractDocument doc) {
            doc.setDocumentFilter(new javax.swing.text.DocumentFilter() {
                private boolean allowed() {
                    if (tab.loading) return true;
                    Toolkit.getDefaultToolkit().beep();
                    return false;
                }

                @Override public void insertString(FilterBypass fb, int offset, String string,
                        javax.swing.text.AttributeSet attr) throws javax.swing.text.BadLocationException {
                    if (allowed()) super.insertString(fb, offset, string, attr);
                }

                @Override public void remove(FilterBypass fb, int offset, int length)
                        throws javax.swing.text.BadLocationException {
                    if (allowed()) super.remove(fb, offset, length);
                }

                @Override public void replace(FilterBypass fb, int offset, int length, String text,
                        javax.swing.text.AttributeSet attrs) throws javax.swing.text.BadLocationException {
                    if (allowed()) super.replace(fb, offset, length, text, attrs);
                }
            });
        }
    }

    /** A downloaded file saved as the user's own copy can be edited. */
    private void makeEditable(TabInfo tab) {
        tab.readOnly = false;
        if (tab.textArea.getDocument() instanceof javax.swing.text.AbstractDocument doc) doc.setDocumentFilter(null);
        int i = editorTabs.indexOfComponent(tab.tabComponent);
        if (i >= 0) editorTabs.setToolTipTextAt(i, null);
        if (tab == previewTab && tab.file != null) filePathLabel.setText(tab.file.getAbsolutePath());
    }

    /** The folder opened with File > Open Folder, or null when the TOC shows a single page. */
    private File siteFolder;

    /** File > Open Folder...: choose a folder holding a website. */
    private void openFolder() {
        if (openInProgress) return;
        openInProgress = true;
        File dir = null;
        try {
            if (System.getProperty("os.name", "").toLowerCase().contains("mac")) {
                System.setProperty("apple.awt.fileDialogForDirectories", "true");
                try {
                    FileDialog fd = new FileDialog(frame, "Open Folder", FileDialog.LOAD);
                    fd.setVisible(true);
                    if (fd.getFile() != null) dir = new File(fd.getDirectory(), fd.getFile());
                } finally {
                    System.setProperty("apple.awt.fileDialogForDirectories", "false");
                }
            } else {
                JFileChooser chooser = new JFileChooser(htmlFile != null ? htmlFile.getParentFile() : null);
                chooser.setDialogTitle("Open Folder");
                chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
                if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) dir = chooser.getSelectedFile();
            }
        } finally {
            javax.swing.Timer release = new javax.swing.Timer(500, ev -> openInProgress = false);
            release.setRepeats(false);
            release.start();
        }
        if (dir != null) openChosenFolder(dir);
    }

    /** Opens a website folder in this window if it is empty, else in a new window. */
    private void openChosenFolder(File dir) {
        if (com.glowingcat.site.SiteScanner.startPage(com.glowingcat.site.SiteScanner.scan(dir)) == null) {
            JOptionPane.showMessageDialog(frame, "The folder \"" + dir.getName() + "\" has no HTML files.",
                    "Open Folder", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (htmlFile != null || hasUnsavedTabs()) {
            new EditorWindow().openSite(dir);
        } else {
            openSite(dir);
        }
    }

    /** Opens a website folder: the TOC lists its pages and the first page opens in a tab. */
    void openSite(File dir) {
        File start = com.glowingcat.site.SiteScanner.startPage(com.glowingcat.site.SiteScanner.scan(dir));
        if (start == null) return;
        siteFolder = dir;
        openHtmlFile(start);
    }

    /**
     * Replaces the page tree with the folder tree: the folder is the root, its HTML pages are
     * the children, and subfolders that hold pages come after them.
     */
    private void showSiteTree() {
        rootNode = siteNode(com.glowingcat.site.SiteScanner.scan(siteFolder));
        treeModel.setRoot(rootNode);
    }

    private static DefaultMutableTreeNode siteNode(com.glowingcat.site.SiteScanner.Node n) {
        DefaultMutableTreeNode node = new DefaultMutableTreeNode(new FileNodeData(n.file().getName(), n.file()));
        for (com.glowingcat.site.SiteScanner.Node c : n.children()) node.add(siteNode(c));
        return node;
    }

    /** What the Audit panel needs from this window. */
    private final class AuditHost implements com.glowingcat.audit.AuditDialog.Host {
        @Override public Frame frame() { return frame; }

        @Override public File currentFile() {
            TabInfo tab = getActiveTab();
            return tab != null ? tab.file : null;
        }

        @Override public File folder() {
            if (siteFolder != null) return siteFolder;
            if (htmlFile != null) return htmlFile.getParentFile();
            File f = currentFile();
            return f != null ? f.getParentFile() : null;
        }

        @Override public String textOf(File file) throws IOException {
            TabInfo tab = openTabs.get(file);
            if (tab != null) return tab.textArea.getText();
            return FileText.read(file.toPath()).text();
        }

        @Override public void jumpTo(File file, int line) {
            SwingUtilities.invokeLater(() -> {
                openFileInTab(file);
                TabInfo tab = openTabs.get(file);
                if (tab == null) return;
                try {
                    int l = Math.max(0, Math.min(line - 1, tab.textArea.getLineCount() - 1));
                    tab.textArea.setCaretPosition(tab.textArea.getLineStartOffset(l));
                    tab.textArea.requestFocusInWindow();
                } catch (javax.swing.text.BadLocationException ignored) {
                    // The file changed since the audit; stay where we are
                }
            });
        }
    }

    /** The folder of the page at the top of the tree. Linked pages must be in it or below it. */
    private File treeRootDir;

    /** Stands in for the children of a linked page until the page is expanded. */
    private static final Object LOADING = "Loading...";

    /** Linked web pages being downloaded because they were expanded. */
    private final java.util.Set<DefaultMutableTreeNode> downloadingNodes = new java.util.HashSet<>();

    private static File canonicalFile(File f) {
        try {
            return f.getCanonicalFile();
        } catch (IOException e) {
            return f.getAbsoluteFile();
        }
    }

    /**
     * Finds the other HTML pages that a page links to with {@code <a href="...">}, in the order
     * they appear. Only pages in the top page's folder or below it are listed.
     */
    private List<File> parseLinkedPages(File page) {
        // A downloaded page: the same-host pages it links to, downloaded or not
        if (RemoteSite.isMirror(page)) return RemoteSite.linkedPages(page);
        List<File> pages = new ArrayList<>();
        if (treeRootDir == null || page.getParentFile() == null) return pages;
        try {
            String content = Files.readString(page.toPath(), StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("<a\\s[^>]*?\\bhref\\s*=\\s*[\"']([^\"']+)[\"']",
                    Pattern.CASE_INSENSITIVE).matcher(content);
            java.util.Set<String> seen = new java.util.HashSet<>();
            while (m.find()) {
                String href = m.group(1).trim();
                if (href.startsWith("#") || href.startsWith("/")
                        || href.matches("(?i)^([a-z][a-z0-9+.-]*:|//).*")) continue;
                int cut = href.indexOf('#');
                if (cut >= 0) href = href.substring(0, cut);
                cut = href.indexOf('?');
                if (cut >= 0) href = href.substring(0, cut);
                String lower = href.toLowerCase();
                if (!(lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".shtml"))) continue;
                File target = canonicalFile(new File(page.getParentFile(), java.net.URLDecoder.decode(
                        href.replace("+", "%2B"), StandardCharsets.UTF_8)));
                if (!target.isFile() || !target.toPath().startsWith(treeRootDir.toPath())) continue;
                if (seen.add(target.getPath())) pages.add(target);
            }
        } catch (IOException | IllegalArgumentException e) {
            // Best effort
        }
        return pages;
    }

    /** A tree node for a linked page. A page that is already one of its own ancestors is grayed out and has no children. */
    private DefaultMutableTreeNode htmlPageNode(File page, java.util.Set<String> ancestors) {
        boolean cycle = ancestors.contains(canonicalPath(page));
        boolean remote = RemoteSite.isMirror(page);
        DefaultMutableTreeNode node = new DefaultMutableTreeNode(
                new FileNodeData(remote ? RemoteSite.pageLabel(page) : page.getName(), page, cycle));
        if (!cycle && remote && !RemoteSite.isDownloaded(page)) {
            // Not downloaded yet: it is downloaded when expanded or opened
            node.add(new DefaultMutableTreeNode(LOADING));
        } else if (!cycle && (!parseCSSReferences(page).isEmpty() || !parseScriptReferences(page).isEmpty()
                || !parseLinkedPages(page).isEmpty())) {
            node.add(new DefaultMutableTreeNode(LOADING));
        }
        return node;
    }

    /** Fills in a linked page's stylesheets, scripts and linked pages the first time it is expanded. */
    private void loadPageChildren(DefaultMutableTreeNode node) {
        if (node.getChildCount() != 1) return;
        DefaultMutableTreeNode first = (DefaultMutableTreeNode) node.getFirstChild();
        if (first.getUserObject() != LOADING || !(node.getUserObject() instanceof FileNodeData data)) return;
        if (RemoteSite.isMirror(data.file) && !RemoteSite.isDownloaded(data.file)) {
            URI address = RemoteSite.sourceOf(data.file);
            if (address == null || !downloadingNodes.add(node)) return;
            // Download in the background; "Loading..." stays until it is done
            new SwingWorker<File, Void>() {
                @Override protected File doInBackground() throws Exception {
                    return RemoteSite.download(address, false, () -> !frame.isDisplayable());
                }

                @Override protected void done() {
                    downloadingNodes.remove(node);
                    try {
                        get();
                        loadPageChildren(node);
                    } catch (Exception ex) {
                        first.setUserObject("Could not download: " + downloadError(ex));
                        treeModel.nodeChanged(first);
                    }
                }
            }.execute();
            return;
        }
        node.removeAllChildren();
        java.util.Set<String> ancestors = new java.util.HashSet<>();
        for (Object o : node.getUserObjectPath()) {
            if (o instanceof FileNodeData d && d.file != null && !d.cycle) ancestors.add(canonicalPath(d.file));
        }
        List<File> cssFiles = parseCSSReferences(data.file);
        for (int i = cssFiles.size() - 1; i >= 0; i--) {
            DefaultMutableTreeNode cssNode = new DefaultMutableTreeNode(
                    new FileNodeData(cssFiles.get(i).getName(), cssFiles.get(i)));
            node.add(cssNode);
            addCssImportNodes(cssNode, cssFiles.get(i), new java.util.HashSet<>());
        }
        for (File js : parseScriptReferences(data.file)) {
            node.add(new DefaultMutableTreeNode(new FileNodeData(js.getName(), js)));
        }
        for (File page : parseLinkedPages(data.file)) {
            node.add(htmlPageNode(page, ancestors));
        }
        sortChildren(node);
        treeModel.nodeStructureChanged(node);
    }

    private static int fileRank(File f) {
        String n = f.getName().toLowerCase();
        if (n.endsWith(".css")) return 0;
        if (n.endsWith(".js") || n.endsWith(".mjs")) return 1;
        if (n.endsWith(".html") || n.endsWith(".htm") || n.endsWith(".shtml")) return 2;
        return 3;
    }

    /**
     * Sorts a node's children, and theirs, by name ignoring case, with stylesheets first, then
     * scripts, then HTML pages. The "Local (inline styles)" line stays first.
     */
    private static void sortChildren(DefaultMutableTreeNode node) {
        if (node.getChildCount() == 0) return;
        List<DefaultMutableTreeNode> kids = new ArrayList<>();
        for (int i = 0; i < node.getChildCount(); i++) kids.add((DefaultMutableTreeNode) node.getChildAt(i));
        kids.sort((x, y) -> {
            boolean xLocal = x.getUserObject() instanceof FileNodeData dx && dx.file != null
                    && !dx.displayName.equals(dx.file.getName());
            boolean yLocal = y.getUserObject() instanceof FileNodeData dy && dy.file != null
                    && !dy.displayName.equals(dy.file.getName());
            if (xLocal != yLocal) return xLocal ? -1 : 1;
            if (!(x.getUserObject() instanceof FileNodeData fx) || !(y.getUserObject() instanceof FileNodeData fy)
                    || fx.file == null || fy.file == null) return 0;
            int r = Integer.compare(fileRank(fx.file), fileRank(fy.file));
            if (r != 0) return r;
            r = fx.displayName.compareToIgnoreCase(fy.displayName);
            return r != 0 ? r : fx.file.getPath().compareTo(fy.file.getPath());
        });
        node.removeAllChildren();
        for (DefaultMutableTreeNode k : kids) {
            node.add(k);
            sortChildren(k);
        }
    }

    private static String nodeKey(DefaultMutableTreeNode n) {
        return n.getUserObject() instanceof FileNodeData d ? d.displayName + "|" + d.file : String.valueOf(n.getUserObject());
    }

    /**
     * File > Refresh TOC: rebuilds the file tree from the saved files. Asks first whether to save
     * files that have unsaved changes, since the tree is built from what is on disk.
     */
    private void refreshToc() {
        if (htmlFile == null || !htmlFile.isFile()) {
            JOptionPane.showMessageDialog(frame, "Open an HTML file first.", "Refresh TOC",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<TabInfo> unsaved = new ArrayList<>();
        StringBuilder names = new StringBuilder();
        for (TabInfo tab : openTabs.values()) {
            if (tab.dirty && tab.file != null) {
                unsaved.add(tab);
                names.append("\n  \u2022 ").append(tab.file.getName());
            }
        }
        if (!unsaved.isEmpty()) {
            int choice = JOptionPane.showConfirmDialog(frame,
                    "These files have unsaved changes:" + names
                        + "\n\nSave them before refreshing the TOC?\n"
                        + "Choose No to build it from the saved files as they are.",
                    "Refresh TOC", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (choice == JOptionPane.CANCEL_OPTION || choice == JOptionPane.CLOSED_OPTION) return;
            if (choice == JOptionPane.YES_OPTION) {
                for (TabInfo tab : unsaved) writeFile(tab, tab.file);
            }
        }
        refreshFileTree();
    }

    /** Rebuilds the file tree after the HTML file is saved, so new links appear and removed ones go. */
    private void refreshFileTree() {
        if (htmlFile == null || !htmlFile.isFile()) return;
        // Remember which nodes were open so they can be opened again
        List<List<String>> open = new ArrayList<>();
        java.util.Enumeration<TreePath> expanded = fileTree.getExpandedDescendants(new TreePath(rootNode));
        while (expanded != null && expanded.hasMoreElements()) {
            List<String> keys = new ArrayList<>();
            for (Object o : expanded.nextElement().getPath()) keys.add(nodeKey((DefaultMutableTreeNode) o));
            open.add(keys);
        }
        open.sort(java.util.Comparator.comparingInt(List::size));
        buildFileTree(htmlFile);
        for (List<String> keys : open) {
            DefaultMutableTreeNode node = rootNode;
            for (int i = 1; i < keys.size() && node != null; i++) {
                DefaultMutableTreeNode next = null;
                for (int c = 0; c < node.getChildCount(); c++) {
                    DefaultMutableTreeNode child = (DefaultMutableTreeNode) node.getChildAt(c);
                    if (nodeKey(child).equals(keys.get(i))) { next = child; break; }
                }
                node = next;
            }
            if (node != null && node != rootNode) fileTree.expandPath(new TreePath(node.getPath()));
        }
    }

    /** Finds the local files named by {@code <script src="...">}. Web addresses are skipped. */
    private List<File> parseScriptReferences(File htmlFile) {
        List<File> scripts = new ArrayList<>();
        try {
            String content = Files.readString(htmlFile.toPath(), StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("<script[^>]*\\ssrc\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>",
                    Pattern.CASE_INSENSITIVE).matcher(content);
            boolean remote = RemoteSite.isMirror(htmlFile);
            while (m.find()) {
                String src = m.group(1).trim();
                if (remote) {
                    // Same-host scripts of a downloaded page, relative or not
                    File f = RemoteSite.resolve(htmlFile.getParentFile(), src, RemoteSite.Kind.JS);
                    if (f != null && f.isFile() && !scripts.contains(f)) scripts.add(f);
                    continue;
                }
                if (src.matches("(?i)^([a-z][a-z0-9+.-]*:|//).*")) continue;
                int cut = src.indexOf('?');
                if (cut >= 0) src = src.substring(0, cut);
                cut = src.indexOf('#');
                if (cut >= 0) src = src.substring(0, cut);
                File f = new File(htmlFile.getParentFile(), src);
                if (f.isFile() && !scripts.contains(f)) scripts.add(f);
            }
        } catch (IOException e) {
            // Best effort
        }
        return scripts;
    }

    /**
     * Recursively opens a CSS file and all its @import dependencies in editor tabs.
     */
    private void openCssAndImports(File cssFile, java.util.Set<String> opened) {
        String path;
        try { path = cssFile.getCanonicalPath(); } catch (IOException e) { path = cssFile.getAbsolutePath(); }
        if (!opened.add(path)) return;
        openFileInTab(cssFile);
        for (File imported : parseCssImports(cssFile)) {
            openCssAndImports(imported, opened);
        }
    }

    /**
     * Parses an HTML file to find referenced CSS files (link elements with rel="stylesheet").
     */
    private List<File> parseCSSReferences(File htmlFile) {
        List<File> cssFiles = new ArrayList<>();
        try {
            String content = Files.readString(htmlFile.toPath(), StandardCharsets.UTF_8);
            // Match <link ... href="..." ... rel="stylesheet" ...> or rel before href
            Pattern pattern = Pattern.compile(
                "<link[^>]*\\shref=[\"']([^\"']+)[\"'][^>]*>",
                Pattern.CASE_INSENSITIVE);
            Matcher matcher = pattern.matcher(content);
            while (matcher.find()) {
                String fullTag = matcher.group(0);
                if (fullTag.toLowerCase().contains("stylesheet") ||
                    fullTag.toLowerCase().contains("text/css")) {
                    String href = matcher.group(1);
                    // Resolve relative to HTML file's directory (a downloaded page: any same-host address)
                    File cssFile = RemoteSite.isMirror(htmlFile)
                            ? RemoteSite.resolve(htmlFile.getParentFile(), href, RemoteSite.Kind.CSS)
                            : new File(htmlFile.getParentFile(), href);
                    if (cssFile != null && cssFile.exists()) {
                        cssFiles.add(cssFile);
                    }
                }
            }
        } catch (IOException e) {
            // Best effort
        }
        return cssFiles;
    }

    /**
     * Recursively adds @import references from a CSS file as child nodes in the tree.
     * Uses a visited set to prevent infinite loops from circular imports.
     */
    private void addCssImportNodes(DefaultMutableTreeNode parentNode, File cssFile, java.util.Set<String> ancestors) {
        String self = canonicalPath(cssFile);
        ancestors.add(self);
        List<File> imports = parseCssImports(cssFile);
        // Reverse order: last @import = applied later = higher priority = shown first
        for (int i = imports.size() - 1; i >= 0; i--) {
            File imported = imports.get(i);
            // A file that is already among its own ancestors is listed once more, grayed out, with no children
            boolean cycle = ancestors.contains(canonicalPath(imported));
            DefaultMutableTreeNode childNode =
                    new DefaultMutableTreeNode(new FileNodeData(imported.getName(), imported, cycle));
            parentNode.add(childNode);
            if (!cycle) addCssImportNodes(childNode, imported, ancestors);
        }
        ancestors.remove(self);
    }

    private static String canonicalPath(File f) {
        try {
            return f.getCanonicalPath();
        } catch (IOException e) {
            return f.getAbsolutePath();
        }
    }

    /**
     * Parses a CSS file to find @import rules and returns the referenced files.
     * Supports: @import url("file.css"), @import url('file.css'), @import "file.css", @import 'file.css'
     */
    private List<File> parseCssImports(File cssFile) {
        try {
            String content = Files.readString(cssFile.toPath(), StandardCharsets.UTF_8);
            return findImportedFiles(content, cssFile.getParentFile());
        } catch (IOException e) {
            return new ArrayList<>(); // Best effort
        }
    }

    /**
     * Finds @import rules inside the HTML file's &lt;style&gt; blocks and returns the
     * referenced local files, resolved relative to the HTML file's directory.
     */
    private List<File> parseInlineStyleImports(File htmlFile) {
        List<File> imports = new ArrayList<>();
        try {
            String content = Files.readString(htmlFile.toPath(), StandardCharsets.UTF_8);
            Matcher styleMatcher = Pattern.compile("<style\\b[^>]*>(.*?)</style\\s*>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(content);
            while (styleMatcher.find()) {
                imports.addAll(findImportedFiles(styleMatcher.group(1), htmlFile.getParentFile()));
            }
        } catch (IOException e) {
            // Best effort
        }
        return imports;
    }

    /** Returns existing local files referenced by @import rules in the given CSS text. */
    private List<File> findImportedFiles(String css, File baseDir) {
        List<File> imports = new ArrayList<>();
        // Match @import url("...") or @import url('...') or @import "..." or @import '...'
        Matcher matcher = Pattern.compile(
            "@import\\s+(?:url\\s*\\(\\s*[\"']?([^\"')]+)[\"']?\\s*\\)|[\"']([^\"']+)[\"'])",
            Pattern.CASE_INSENSITIVE).matcher(css);
        while (matcher.find()) {
            String path = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            if (path != null && RemoteSite.isMirror(baseDir)) {
                File importedFile = RemoteSite.resolve(baseDir, path, RemoteSite.Kind.CSS);
                if (importedFile != null && importedFile.isFile()) imports.add(importedFile);
            } else if (path != null && !path.startsWith("http://") && !path.startsWith("https://")) {
                File importedFile = new File(baseDir, path.replaceAll("\\?.*$", ""));
                if (importedFile.exists()) {
                    imports.add(importedFile);
                }
            }
        }
        return imports;
    }

    /**
     * Reloads every document in the project from disk: the HTML file, its stylesheets
     * (including @imports) and any other open tabs. Asks before discarding unsaved edits.
     */
    private void reloadAllDocuments() {
        if (htmlFile == null) return;

        StringBuilder unsaved = new StringBuilder();
        for (TabInfo tab : openTabs.values()) {
            if (tab.dirty) {
                unsaved.append("\n  \u2022 ").append(tab.file != null ? tab.file.getName() : "Untitled");
            }
        }
        if (unsaved.length() > 0) {
            int choice = JOptionPane.showConfirmDialog(frame,
                    "These files have unsaved changes:" + unsaved
                        + "\n\nAre you sure you want to reload? Your unsaved changes will be lost.",
                    "Reload All Documents", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (choice != JOptionPane.YES_OPTION) return;
        }

        if (RemoteSite.isMirror(htmlFile) && RemoteSite.sourceOf(htmlFile) != null) {
            // A downloaded page: download it and its open files again, then reload them
            URI address = RemoteSite.sourceOf(htmlFile);
            List<File> others = new ArrayList<>();
            for (TabInfo tab : openTabs.values()) {
                if (tab.readOnly && tab.file != null && !tab.file.equals(htmlFile)) others.add(tab.file);
            }
            runWithProgress("Downloading " + address + "...", cancelled -> {
                File page = RemoteSite.download(address, true, cancelled);
                for (File f : others) {
                    if (cancelled.getAsBoolean()) break;
                    try {
                        if (isHtmlName(f) && RemoteSite.sourceOf(f) != null) RemoteSite.download(RemoteSite.sourceOf(f), true, cancelled);
                        else RemoteSite.refresh(f);
                    } catch (IOException ignored) {
                        // Keep the copy downloaded earlier
                    }
                }
                return page;
            }, page -> reloadFromDisk());
            return;
        }
        reloadFromDisk();
    }

    private static boolean isHtmlName(File f) {
        String n = f.getName().toLowerCase();
        return n.endsWith(".html") || n.endsWith(".htm") || n.endsWith(".shtml");
    }

    /** Re-reads the project's files from disk, keeping the open tabs and the current one. */
    private void reloadFromDisk() {
        // Remember what is open so extra tabs and the selection survive the reload
        List<File> previouslyOpen = new ArrayList<>(openTabs.keySet());
        TabInfo active = getActiveTab();
        File activeFile = active != null ? active.file : null;

        openHtmlFile(htmlFile);

        for (File f : previouslyOpen) {
            if (f.isFile() && !openTabs.containsKey(f)) openFileInTab(f);
        }
        TabInfo restore = activeFile != null ? openTabs.get(activeFile) : null;
        if (restore != null) {
            SwingUtilities.invokeLater(() -> {
                if (editorTabs.indexOfComponent(restore.tabComponent) >= 0) editorTabs.setSelectedComponent(restore.tabComponent);
            });
        }

        // Every tab was just re-read from disk above; re-display the preview with
        // cache-busted stylesheet URLs so the WebView doesn't reuse stale cached CSS.
        forcePreviewReload();
    }

    private void saveFile() {
        TabInfo tab = getActiveTab();
        if (tab == null) return;
        if (tab.file == null || !tab.file.exists() || tab.readOnly) {
            saveFileAs();
            return;
        }
        writeFile(tab, tab.file);
    }

    private void saveFileAs() {
        saveFileAs(getActiveTab());
    }

    private void saveFileAs(TabInfo tab) {
        if (tab == null) return;
        FileDialog fd = new FileDialog(frame, "Save As", FileDialog.SAVE);
        if (tab.readOnly) {
            // A downloaded file: suggest a folder of the user's, not the download cache
            fd.setDirectory(System.getProperty("user.home"));
            fd.setFile(tab.file.getName());
        } else if (tab.file != null) {
            if (tab.file.getParent() != null) fd.setDirectory(tab.file.getParent());
            fd.setFile(tab.file.getName());
        } else {
            if (htmlFile != null && htmlFile.getParent() != null) fd.setDirectory(htmlFile.getParent());
            fd.setFile(tab.untitledTitle);
        }
        fd.setVisible(true);
        if (fd.getFile() == null) return;
        File file = new File(fd.getDirectory(), fd.getFile());
        if (RemoteSite.isMirror(file)) {
            JOptionPane.showMessageDialog(frame, "Choose a folder outside LayoutLynx's download folder.",
                    "Save As", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!writeFile(tab, file)) return;
        // The copy is the user's own file, so it can be edited
        if (tab.readOnly) makeEditable(tab);

        // The tab now belongs to the new file
        openTabs.values().remove(tab);
        openTabs.put(file, tab);
        String lower = file.getName().toLowerCase();
        String style = lower.endsWith(".css") ? SyntaxConstants.SYNTAX_STYLE_CSS
                : (lower.endsWith(".js") || lower.endsWith(".mjs")) ? SyntaxConstants.SYNTAX_STYLE_JAVASCRIPT
                : (lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".shtml"))
                    ? SyntaxConstants.SYNTAX_STYLE_HTML : null;
        if (style != null && tab == getActiveTab()) setSyntaxOfActiveTab(style);
        // A new page with no project open becomes the project, so it gets a file tree
        if (htmlFile == null && SyntaxConstants.SYNTAX_STYLE_HTML.equals(tab.textArea.getSyntaxEditingStyle())) {
            htmlFile = file;
            updateWindowTitle();
            filePathLabel.setText(file.getAbsolutePath());
            buildFileTree(file);
        }
        updateDirtyIndicators();
        if (tab == previewTab) updatePreview();
    }

    /** Writes the tab to the file in its encoding and line ending. Returns false if nothing was saved. */
    private boolean writeFile(TabInfo tab, File file) {
        try {
            if (tab.lsp != null) tab.lsp.beforeSave(); // format / organize imports on save
            String content = tab.textArea.getText();
            if (!FileText.canEncode(content, tab.charset)) {
                int choice = JOptionPane.showConfirmDialog(frame,
                        "Some characters cannot be stored in " + tab.charset.displayName() + ".\n"
                            + "They will be saved as '?'. Save anyway?\n\n"
                            + "Choose a different encoding (such as UTF-8) from the status bar to keep them.",
                        "Save", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
                if (choice != JOptionPane.OK_OPTION) return false;
            }
            Files.write(file.toPath(), FileText.encode(content, tab.charset, tab.lineEnding));
            boolean renamed = !file.equals(tab.file);
            tab.file = file;
            if (renamed) refreshLsp(tab); // Save As: the server follows the new name
            else if (tab.lsp != null) tab.lsp.afterSave();
            tab.dirty = false;
            tab.lastModifiedOnDisk = file.lastModified();
            updateDirtyIndicators();
            updateStatusBar();
            // Force preview reload when saving CSS files
            String name = file.getName().toLowerCase();
            if (name.endsWith(".css")) {
                forcePreviewReload();
            }
            // New or removed stylesheet and script links show up in the file tree
            if (htmlFile != null && (name.endsWith(".html") || name.endsWith(".htm") || name.endsWith(".shtml"))) {
                refreshFileTree();
            }
            return true;
        } catch (IOException | RuntimeException ex) {
            // Report any failure: an uncaught exception here would leave the file silently unsaved
            JOptionPane.showMessageDialog(frame, "Error saving file: " + ex.getMessage(),
                "Error", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    private boolean checkingExternalChanges;

    /**
     * Looks for open HTML/CSS files whose modification time on disk differs from the last
     * time this editor read or wrote them, and asks whether to reload each one.
     * Called when the window is activated.
     */
    private void checkForExternalChanges() {
        if (checkingExternalChanges) return; // the dialogs below re-activate the window
        checkingExternalChanges = true;
        try {
            for (TabInfo tab : new ArrayList<>(openTabs.values())) {
                File file = tab.file;
                if (file == null || !file.isFile() || tab.readOnly) continue;
                String name = file.getName().toLowerCase();
                if (!(name.endsWith(".css") || name.endsWith(".html")
                        || name.endsWith(".htm") || name.endsWith(".shtml"))) continue;
                long onDisk = file.lastModified();
                if (onDisk == tab.lastModifiedOnDisk) continue;
                // Ask once per change, even if the user declines
                tab.lastModifiedOnDisk = onDisk;

                String msg = file.getName() + " has changed on disk.\n\n"
                        + (tab.dirty
                            ? "You also have unsaved changes in the editor. Reloading will discard them.\n\n"
                            : "")
                        + "Reload it from disk?";
                int choice = JOptionPane.showConfirmDialog(frame, msg, "File Changed on Disk",
                        JOptionPane.YES_NO_OPTION,
                        tab.dirty ? JOptionPane.WARNING_MESSAGE : JOptionPane.QUESTION_MESSAGE);
                if (choice == JOptionPane.YES_OPTION) reloadTabFromDisk(tab);
            }
        } finally {
            checkingExternalChanges = false;
        }
    }

    /** Replaces a tab's text with the file's current content, keeping the caret near its old position. */
    private void reloadTabFromDisk(TabInfo tab) {
        try {
            FileText.Decoded decoded = FileText.read(tab.file.toPath());
            tab.lineEnding = decoded.lineEnding();
            tab.charset = decoded.charset();
            String content = decoded.text();
            int caret = tab.textArea.getCaretPosition();
            tab.loading = true;
            try {
                tab.textArea.setText(content);
            } finally {
                tab.loading = false;
            }
            tab.textArea.setCaretPosition(Math.min(caret, content.length()));
            tab.undoManager.discardAllEdits();
            tab.dirty = false;
            tab.lastModifiedOnDisk = tab.file.lastModified();
            updateDirtyIndicators();
            updateStatusBar();
            forcePreviewReload();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(frame, "Error reading file: " + ex.getMessage(),
                "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    boolean confirmClose() {
        for (TabInfo tab : openTabs.values()) {
            if (tab.dirty) {
                String name = tab.file != null ? tab.file.getName() : "Untitled";
                int result = JOptionPane.showConfirmDialog(frame,
                    "Save changes to " + name + "?",
                    "Unsaved Changes", JOptionPane.YES_NO_CANCEL_OPTION);
                if (result == JOptionPane.YES_OPTION) {
                    if (tab.file != null) writeFile(tab, tab.file);
                    else saveFileAs(tab);
                } else if (result == JOptionPane.CANCEL_OPTION) {
                    return false;
                }
            }
        }
        return true;
    }

    // =========================================================================
    // Preview
    // =========================================================================

    private void updatePreview() {
        if (!previewVisible) return;
        previewSource((file, content) -> previewPanel.updateContent(file, content));
    }

    /**
     * Forces a full preview reload with cache-busting on CSS references.
     * Called after saving a CSS file to ensure the preview picks up the new styles.
     */
    private void forcePreviewReload() {
        if (!previewVisible) return;
        String cacheBust = "?_t=" + System.currentTimeMillis();
        previewSource((file, content) -> previewPanel.updateContent(file,
                content.replaceAll("(\\.css)([\"'])", "$1" + cacheBust + "$2")));
    }

    /** Hands the page to show in the preview to the consumer: the preview tab, else the project's HTML file. */
    private void previewSource(java.util.function.BiConsumer<File, String> consumer) {
        TabInfo tab = previewTab != null && openTabs.containsValue(previewTab) ? previewTab : null;
        if (tab == null && htmlFile != null) tab = openTabs.get(htmlFile);
        if (tab != null) {
            consumer.accept(tab.file, tab.textArea.getText());
            return;
        }
        if (htmlFile == null) return;
        try {
            consumer.accept(htmlFile, Files.readString(htmlFile.toPath(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            // Nothing to show
        }
    }

    // =========================================================================
    // Window State
    // =========================================================================

    private void saveWindowState() {
        preferences.setWindowWidth(frame.getWidth());
        preferences.setWindowHeight(frame.getHeight());
        if (previewVisible) {
            preferences.setEditorPreviewDivider(editorPreviewSplit.getDividerLocation());
        } else if (lastPreviewDivider > 0) {
            preferences.setEditorPreviewDivider(lastPreviewDivider);
        }
        if (aiVisible) {
            preferences.setMainDivider(mainSplit.getDividerLocation());
        } else if (lastAiDivider > 0) {
            preferences.setMainDivider(lastAiDivider);
        }
        preferences.setPreviewVisible(previewVisible);
        preferences.setAiVisible(aiVisible);
        preferences.save();
    }

    // =========================================================================
    // Dialogs
    // =========================================================================

    void showAboutDialog() {
        AboutDialog.show(frame, preferences);
    }

    void showPreferencesDialog() {
        PreferencesDialog dialog = new PreferencesDialog(frame, preferences, () -> LspSupport.openSettings(
                KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow(), EditorWindow::refreshAllLsp));
        dialog.setVisible(true);
        if (dialog.isConfirmed()) {
            boolean lspWasEnabled = preferences.isLspEnabled();
            dialog.applyTo(preferences);
            preferences.save();
            applyPreferences();
            // Every window keeps its own Preferences; the language server choices apply to all
            for (EditorWindow w : openInstances) {
                w.preferences.setLspEnabled(preferences.isLspEnabled());
                w.preferences.setLspFormatOnSave(preferences.isLspFormatOnSave());
                w.preferences.setLspOrganizeImportsOnSave(preferences.isLspOrganizeImportsOnSave());
            }
            if (lspWasEnabled != preferences.isLspEnabled()) refreshAllLsp();
        }
    }

    // =========================================================================
    // Language servers
    // =========================================================================

    /** Language Server > Language Servers...: install, enable and configure servers. */
    private void showLanguageServers() {
        LspSupport.openSettings(frame, EditorWindow::refreshAllLsp);
    }

    /** Starts a language server for an HTML, CSS or JavaScript tab when they are enabled. */
    private void attachLsp(TabInfo tab) {
        if (!preferences.isLspEnabled() || !LspSupport.handles(tab.file)) return;
        com.glowingcat.lsp.LspManager manager = LspSupport.manager();
        if (!LspSupport.usable(manager, tab.file)) {
            setLspStatus(tab, LspSupport.missingHint(manager, tab.file));
            return;
        }
        if (tab.lsp == null) {
            tab.lsp = new RstaLspBinding(tab.textArea, manager, lspHost(tab));
            LspSupport.configureCompletion(tab.lsp, tab.file);
            tab.textArea.addPropertyChangeListener(RSyntaxTextArea.PARSER_NOTICES_PROPERTY, e -> {
                if (tab == getActiveTab()) updateLspStatus(tab);
            });
        }
        if (tab.lsp.attach()) LspSupport.bindKeys(tab.textArea, tab.lsp);
    }

    /** Closes the tab's document on its server; the server keeps running for other tabs. */
    private void detachLsp(TabInfo tab) {
        if (tab.lsp != null) {
            tab.lsp.detach();
            LspSupport.unbindKeys(tab.textArea);
        }
        setLspStatus(tab, null);
    }

    /** After Save As, a settings change or turning language servers on or off. */
    private void refreshLsp(TabInfo tab) {
        detachLsp(tab);
        attachLsp(tab);
    }

    /** Re-attaches every open tab in every window, e.g. after a server was installed or disabled. */
    static void refreshAllLsp() {
        for (EditorWindow w : new ArrayList<>(openInstances)) {
            for (TabInfo tab : new ArrayList<>(w.openTabs.values())) w.refreshLsp(tab);
        }
    }

    private RstaLspBinding.Host lspHost(TabInfo tab) {
        return new RstaLspBinding.Host() {
            @Override public java.nio.file.Path file() { return tab.file != null ? tab.file.toPath() : null; }
            @Override public void openLocation(java.nio.file.Path file, int line, int character) {
                openLspLocation(file.toFile(), line, character);
            }
            @Override public void status(String message) {
                setLspStatus(tab, message);
            }
            @Override public boolean formatOnSave() { return preferences.isLspFormatOnSave(); }
            @Override public boolean organizeImportsOnSave() { return preferences.isLspOrganizeImportsOnSave(); }
            @Override public int tabSize() { return preferences.getTabSize(); }
            @Override public boolean insertSpaces() { return !preferences.isUseTabs(); }
            @Override public boolean applyEdits(java.nio.file.Path file, List<com.glowingcat.lsp.Protocol.TextEdit> edits) {
                // A file open in a tab is changed there (undoable, and not overwritten on the next save)
                for (EditorWindow w : openInstances) {
                    TabInfo open = w.findTab(file.toFile());
                    if (open != null) {
                        LspSupport.applyToArea(open.textArea, edits);
                        return true;
                    }
                }
                return RstaLspBinding.applyToDisk(file, edits);
            }
        };
    }

    /** The tab showing this file, or null. */
    private TabInfo findTab(File file) {
        File want = file.getAbsoluteFile().toPath().normalize().toFile();
        for (TabInfo tab : openTabs.values()) {
            if (tab.file != null && tab.file.getAbsoluteFile().toPath().normalize().toFile().equals(want)) return tab;
        }
        return null;
    }

    /** Go to Definition / Find References: opens the file if needed and puts the caret there. */
    private void openLspLocation(File file, int line, int character) {
        TabInfo tab = findTab(file);
        if (tab == null && file.isFile()) {
            openFileInTab(file);
            tab = findTab(file);
        }
        if (tab == null) return;
        editorTabs.setSelectedComponent(tab.tabComponent);
        int offset = LspSupport.offsetOf(tab.textArea, line, character);
        tab.textArea.setCaretPosition(Math.min(offset, tab.textArea.getDocument().getLength()));
        tab.textArea.requestFocusInWindow();
    }

    private void setLspStatus(TabInfo tab, String message) {
        tab.lspStatus = message;
        if (tab == getActiveTab()) updateLspStatus(tab);
    }

    /** Error and warning counts while a server runs, otherwise its last message. */
    private void updateLspStatus(TabInfo tab) {
        if (statusBar == null) return;
        String diagnostics = tab.lsp != null && tab.lsp.isActive()
                ? LspSupport.diagnosticsText(tab.lsp.diagnosticCounts()) : "";
        statusBar.setLanguageServer(diagnostics.isEmpty() ? tab.lspStatus : diagnostics, tab.lspStatus);
    }

    void showAiSettingsDialog() {
        ChatColors currentColors = new ChatColors() {
            @Override public String getUserPromptColor() { return preferences.getUserPromptColor(); }
            @Override public String getUserTextColor() { return preferences.getUserTextColor(); }
            @Override public String getAiResponseColor() { return preferences.getAiResponseColor(); }
            @Override public String getAiTextColor() { return preferences.getAiTextColor(); }
        };
        AIChatPreferencesDialog dialog = new AIChatPreferencesDialog(frame, aiPreferences, currentColors);
        dialog.setVisible(true);
        if (dialog.isConfirmed()) {
            dialog.applyTo(aiPreferences);
            aiPreferences.save();
            // Save colors to app preferences
            preferences.setUserPromptColor(dialog.getSelectedUserPromptColor());
            preferences.setUserTextColor(dialog.getSelectedUserTextColor());
            preferences.setAiResponseColor(dialog.getSelectedAiResponseColor());
            preferences.setAiTextColor(dialog.getSelectedAiTextColor());
            preferences.save();
            if (aiChatPanel != null) {
                aiChatPanel.setLlmClient(LLMClientFactory.create(aiPreferences));
                aiChatPanel.updateFont();
                aiChatPanel.setChatColors(currentColors);
            }
        }
    }

    void showLicenseDialog() {
        LicenseDialog.show(frame, preferences);
    }

    private void showFindDialog() {
        RSyntaxTextArea textArea = getActiveTextArea();
        if (textArea == null) return;
        if (findDialog == null) {
            findDialog = new FindDialog(frame, textArea);
        } else {
            findDialog.setTextArea(textArea);
        }
        findDialog.setVisible(true);
    }

    private void showReplaceDialog() {
        RSyntaxTextArea textArea = getActiveTextArea();
        if (textArea == null) return;
        if (replaceDialog == null) {
            replaceDialog = new ReplaceDialog(frame, textArea);
        } else {
            replaceDialog.setTextArea(textArea);
        }
        replaceDialog.setVisible(true);
    }

    /** The paper, orientation and margins chosen in Page Setup, shared by all windows until LayoutLynx quits. */
    private static java.awt.print.PageFormat pageFormat;

    /**
     * File > Page Setup: the system's page setup dialog (native on macOS and Windows), for
     * paper size, orientation and scale. The choice is used by Print.
     */
    private void showPageSetup() {
        java.awt.print.PrinterJob job = java.awt.print.PrinterJob.getPrinterJob();
        java.awt.print.PageFormat current = pageFormat != null ? pageFormat : job.defaultPage();
        java.awt.print.PageFormat chosen = job.pageDialog(current);
        if (chosen != current) pageFormat = chosen; // the dialog returns the same object when cancelled
    }

    /**
     * File > Print: the system print dialog (native on macOS and Windows), so the current tab can
     * go to a printer or, on macOS, be saved as a PDF from the dialog's PDF menu. Each page has the
     * file name at the top and the page number at the bottom.
     */
    private void printDocument() {
        TabInfo tab = getActiveTab();
        if (tab == null) return;
        String name = tab.file != null ? tab.file.getName() : tab.untitledTitle;
        java.awt.print.PrinterJob job = java.awt.print.PrinterJob.getPrinterJob();
        job.setJobName(name);
        java.awt.print.Printable printable = tab.textArea.getPrintable(
                new java.text.MessageFormat(name.replace("'", "''").replace("{", "'{'")),
                new java.text.MessageFormat("Page {0}"));
        java.awt.print.PageFormat format = job.validatePage(pageFormat != null ? pageFormat : job.defaultPage());
        job.setPrintable(printable, format);
        // The no-argument dialog is the operating system's own print dialog where there is one
        if (!job.printDialog()) return;
        Thread printing = new Thread(() -> {
            try {
                job.print();
            } catch (java.awt.print.PrinterException ex) {
                SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(frame,
                        "Print error: " + ex.getMessage(), "Print Error", JOptionPane.ERROR_MESSAGE));
            }
        }, "LayoutLynx-print");
        printing.setDaemon(true);
        printing.start();
    }

    private void switchWindow(int direction) {
        int idx = openInstances.indexOf(this);
        if (idx < 0 || openInstances.size() <= 1) return;
        int next = (idx + direction + openInstances.size()) % openInstances.size();
        EditorWindow target = openInstances.get(next);
        target.frame.toFront();
        target.frame.requestFocus();
    }

    private void cascadeWindows() {
        GraphicsConfiguration gc = frame.getGraphicsConfiguration();
        Rectangle bounds = gc.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        int x = bounds.x + insets.left;
        int y = bounds.y + insets.top;
        int availW = bounds.width - insets.left - insets.right;
        int availH = bounds.height - insets.top - insets.bottom;
        int w = (int)(availW * 0.75);
        int h = (int)(availH * 0.75);
        int offset = 25;
        for (int i = 0; i < openInstances.size(); i++) {
            JFrame f = openInstances.get(i).frame;
            f.setExtendedState(Frame.NORMAL);
            f.setBounds(x + i * offset, y + i * offset, w, h);
            f.toFront();
        }
    }

    private void tileWindows() {
        int count = openInstances.size();
        if (count == 0) return;
        GraphicsConfiguration gc = frame.getGraphicsConfiguration();
        Rectangle bounds = gc.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        int x = bounds.x + insets.left;
        int y = bounds.y + insets.top;
        int availW = bounds.width - insets.left - insets.right;
        int availH = bounds.height - insets.top - insets.bottom;
        int cols = (int) Math.ceil(Math.sqrt(count));
        int rows = (int) Math.ceil((double) count / cols);
        int tileW = availW / cols;
        int tileH = availH / rows;
        for (int i = 0; i < count; i++) {
            int col = i % cols;
            int row = i / cols;
            JFrame f = openInstances.get(i).frame;
            f.setExtendedState(Frame.NORMAL);
            f.setBounds(x + col * tileW, y + row * tileH, tileW, tileH);
        }
    }

    private void exitApplication() {
        for (EditorWindow instance : new ArrayList<>(openInstances)) {
            if (!instance.confirmClose()) return;
        }
        System.exit(0);
    }

    private void toggleDarkMode() {
        boolean dark = darkModeToggle.isSelected();
        preferences.setTheme(dark ? "dark" : "light");
        preferences.save();
        applyPreferences();
    }

    private void applyPreferences() {
        boolean dark = preferences.isDarkMode();
        Theme theme = dark ? Theme.DARK : Theme.LIGHT;

        // Switch FlatLaf theme if needed
        boolean isFlatLaf = UIManager.getLookAndFeel() instanceof com.formdev.flatlaf.FlatLaf;
        boolean isFlatDark = isFlatLaf && UIManager.getLookAndFeel().getClass().getName().contains("Dark");
        if (!isFlatLaf || dark != isFlatDark) {
            try {
                if (dark) {
                    UIManager.setLookAndFeel(new com.formdev.flatlaf.FlatDarkLaf());
                } else {
                    UIManager.setLookAndFeel(new com.formdev.flatlaf.FlatLightLaf());
                }
                UIManager.put("ScrollBar.width", 16);
                UIManager.put("ScrollBar.thumbArc", 10);
                UIManager.put("ScrollBar.trackArc", 10);
                if (dark) {
                    UIManager.put("ScrollBar.track", new Color(0x1E, 0x1E, 0x1E));
                    UIManager.put("ScrollBar.thumb", new Color(0x55, 0x55, 0x55));
                } else {
                    UIManager.put("ScrollBar.track", null);
                    UIManager.put("ScrollBar.thumb", null);
                }
                for (EditorWindow w : openInstances) {
                    SwingUtilities.updateComponentTreeUI(w.frame);
                    if (w.findDialog != null) SwingUtilities.updateComponentTreeUI(w.findDialog);
                    if (w.replaceDialog != null) SwingUtilities.updateComponentTreeUI(w.replaceDialog);
                    // Re-apply editor themes for all windows (updateComponentTreeUI resets them)
                    for (TabInfo tab : w.openTabs.values()) {
                        w.applyEditorTheme(tab.textArea, dark);
                        tab.textArea.setFont(new Font(w.preferences.getEditorFontFamily(), Font.PLAIN, w.preferences.getEditorFontSize()));
                        tab.textArea.setSelectionColor(w.preferences.getHighlightColorObj());
                        if (tab.scrollPane != null) {
                            tab.scrollPane.getGutter().setBackground(theme.lineNumberBackground);
                            tab.scrollPane.getGutter().setLineNumberColor(theme.lineNumberForeground);
                            tab.scrollPane.getGutter().setBorderColor(theme.borderColor);
                        }
                    }
                }
            } catch (Exception e) {
                // Fall back
            }
        }

        // Sync dark mode toggle button state
        if (darkModeToggle != null) {
            darkModeToggle.setSelected(dark);
            darkModeToggle.repaint();
        }

        // Apply theme to editor text areas, scrollpanes, and minimaps
        for (TabInfo tab : openTabs.values()) {
            tab.textArea.setFont(new Font(preferences.getEditorFontFamily(), Font.PLAIN, preferences.getEditorFontSize()));
            tab.textArea.setTabSize(preferences.getTabSize());
            tab.textArea.setTabsEmulated(!preferences.isUseTabs());
            applyEditorTheme(tab.textArea, dark);
            // Re-apply user settings AFTER theme (theme overwrites these)
            tab.textArea.setSelectionColor(preferences.getHighlightColorObj());
            // Disable colored backgrounds for embedded CSS/JS in HTML files
            if (SyntaxConstants.SYNTAX_STYLE_HTML.equals(tab.textArea.getSyntaxEditingStyle())) {
                tab.textArea.setSecondaryLanguageBackground(1, null);
                tab.textArea.setSecondaryLanguageBackground(2, null);
                tab.textArea.setSecondaryLanguageBackground(3, null);
            }

            // Theme the scrollpane gutter
            if (tab.scrollPane != null) {
                tab.scrollPane.setBackground(theme.editorBackground);
                tab.scrollPane.getGutter().setBackground(theme.lineNumberBackground);
                tab.scrollPane.getGutter().setLineNumberColor(theme.lineNumberForeground);
                tab.scrollPane.getGutter().setBorderColor(theme.borderColor);
            }

            // Theme minimap and color swatch panels within the tab component
            if (tab.tabComponent instanceof JPanel) {
                for (Component c : ((JPanel) tab.tabComponent).getComponents()) {
                    if (c instanceof MinimapPanel) {
                        c.setBackground(theme.editorBackground);
                        c.repaint();
                    } else if (c instanceof ColorSwatchPanel) {
                        c.setBackground(theme.lineNumberBackground);
                    }
                }
            }
        }

        // File tree
        if (fileTree != null) {
            fileTree.setBackground(dark ? theme.panelBackground : Color.WHITE);
            fileTree.setForeground(theme.panelForeground);
            javax.swing.tree.DefaultTreeCellRenderer renderer =
                (javax.swing.tree.DefaultTreeCellRenderer) fileTree.getCellRenderer();
            renderer.setBackgroundNonSelectionColor(dark ? theme.panelBackground : Color.WHITE);
            renderer.setTextNonSelectionColor(theme.panelForeground);
            renderer.setBackgroundSelectionColor(dark ? new Color(70, 70, 100) : UIManager.getColor("Tree.selectionBackground"));
            renderer.setTextSelectionColor(dark ? Color.WHITE : UIManager.getColor("Tree.selectionForeground"));
            if (fileTree.getParent() != null) {
                fileTree.getParent().setBackground(dark ? theme.panelBackground : Color.WHITE);
            }
        }

        // Status bar under the editor
        if (statusBar != null) {
            statusBar.applyTheme(theme.panelBackground, theme.panelForeground, theme.borderColor);
        }

        // Dark mode toggle icon repaint
        if (darkModeToggle != null) {
            darkModeToggle.repaint();
        }

        // Preview panel — inject dark/light scrollbar CSS into WebView
        if (previewPanel != null) {
            previewPanel.setDarkMode(dark);
        }

        // AI chat panel
        if (aiChatPanel != null) {
            aiChatPanel.setDarkMode(dark);
            aiChatPanel.updateFont();
        }

        frame.repaint();
    }

    /**
     * Applies light or dark theme to an RSyntaxTextArea.
     */
    private void applyEditorTheme(RSyntaxTextArea textArea, boolean dark) {
        Theme appTheme = dark ? Theme.DARK : Theme.LIGHT;
        if (dark) {
            try {
                org.fife.ui.rsyntaxtextarea.Theme theme =
                    org.fife.ui.rsyntaxtextarea.Theme.load(
                        getClass().getResourceAsStream("/org/fife/ui/rsyntaxtextarea/themes/dark.xml"));
                theme.apply(textArea);
            } catch (Exception e) {
                // Fallback: manually set dark colors
                textArea.setForeground(new Color(187, 187, 187));
                textArea.setCurrentLineHighlightColor(new Color(50, 50, 50));
                textArea.setCaretColor(Color.WHITE);
            }
        } else {
            try {
                org.fife.ui.rsyntaxtextarea.Theme theme =
                    org.fife.ui.rsyntaxtextarea.Theme.load(
                        getClass().getResourceAsStream("/org/fife/ui/rsyntaxtextarea/themes/default.xml"));
                theme.apply(textArea);
            } catch (Exception e) {
                // Fallback: standard light colors
                textArea.setForeground(Color.BLACK);
                textArea.setCurrentLineHighlightColor(new Color(232, 242, 254));
                textArea.setCaretColor(Color.BLACK);
            }
        }
        // Override background to match app theme
        textArea.setBackground(appTheme.editorBackground);
        // Re-apply user's font after theme (theme may override it)
        textArea.setFont(new Font(preferences.getEditorFontFamily(), Font.PLAIN, preferences.getEditorFontSize()));
    }

    private void convertTabsToSpaces() {
        TabInfo tab = getActiveTab();
        if (tab == null) return;
        int tabSize = preferences.getTabSize();
        String spaces = " ".repeat(tabSize);
        String text = tab.textArea.getText();
        String converted = text.replace("\t", spaces);
        if (!converted.equals(text)) {
            int caret = tab.textArea.getCaretPosition();
            tab.textArea.setText(converted);
            tab.textArea.setCaretPosition(Math.min(caret, converted.length()));
        }
    }

    private void convertSpacesToTabs() {
        TabInfo tab = getActiveTab();
        if (tab == null) return;
        int tabSize = preferences.getTabSize();
        String spaces = " ".repeat(tabSize);
        String text = tab.textArea.getText();
        // Only convert leading spaces on each line to preserve alignment intent
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            int i = 0;
            while (i + tabSize <= line.length() && line.substring(i, i + tabSize).equals(spaces)) {
                sb.append('\t');
                i += tabSize;
            }
            sb.append(line.substring(i));
            sb.append('\n');
        }
        // Remove trailing newline added by split processing
        if (!text.endsWith("\n") && sb.length() > 0 && sb.charAt(sb.length() - 1) == '\n') {
            sb.setLength(sb.length() - 1);
        }
        String converted = sb.toString();
        if (!converted.equals(text)) {
            int caret = tab.textArea.getCaretPosition();
            tab.textArea.setText(converted);
            tab.textArea.setCaretPosition(Math.min(caret, converted.length()));
        }
    }

    /**
     * Checks the syntax of the focused CSS or HTML tab and shows the problems found.
     * Structural checks run first; property names, values and selectors are then
     * validated against the preview's browser engine and reported as warnings.
     */
    private void checkSyntax() {
        TabInfo tab = getActiveTab();
        if (tab == null) return;
        String text = tab.textArea.getText();
        String syntax = tab.textArea.getSyntaxEditingStyle();
        boolean isCss = SyntaxConstants.SYNTAX_STYLE_CSS.equals(syntax);
        boolean isHtml = SyntaxConstants.SYNTAX_STYLE_HTML.equals(syntax);
        String name = tab.file != null ? tab.file.getName() : "Untitled";
        if (!isCss && !isHtml) {
            JOptionPane.showMessageDialog(frame, "Check Syntax works on CSS and HTML documents.",
                    "Check Syntax", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        SyntaxChecker.Result result = isCss ? SyntaxChecker.checkCss(text) : SyntaxChecker.checkHtml(text, preferences.isStrictSyntaxCheck());

        List<String[]> decls = new ArrayList<>();
        for (SyntaxChecker.Declaration d : result.declarations) decls.add(new String[]{d.property(), d.value()});
        List<String> sels = new ArrayList<>();
        for (SyntaxChecker.Selector sel : result.selectors) sels.add(sel.text());

        previewPanel.validateCss(decls, sels, (declResults, selResults) -> {
            if (declResults != null) {
                for (int k = 0; k < declResults.length; k++) {
                    SyntaxChecker.Declaration d = result.declarations.get(k);
                    if (declResults[k] == 2) {
                        result.warning(d.offset(), "Unknown property '" + d.property() + "'");
                    } else if (declResults[k] == 1) {
                        result.warning(d.offset(), "Invalid value for '" + d.property() + "': " + d.value());
                    }
                }
            }
            if (selResults != null) {
                for (int k = 0; k < selResults.length; k++) {
                    SyntaxChecker.Selector sel = result.selectors.get(k);
                    if (selResults[k] == 1 && !sel.text().contains("&")) {
                        result.warning(sel.offset(), "Invalid selector '" + sel.text() + "'");
                    }
                }
            }
            showSyntaxResults(tab, name, text, result.sortedIssues(), declResults != null);
        });
    }

    private void showSyntaxResults(TabInfo tab, String name, String text,
                                   List<SyntaxChecker.Issue> issues, boolean engineChecked) {
        if (issues.isEmpty()) {
            JOptionPane.showMessageDialog(frame, "No syntax problems found in " + name + "."
                    + (engineChecked ? "" : "\n(Property and selector validation was unavailable.)"),
                    "Check Syntax", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        long errors = issues.stream().filter(x -> x.severity() == SyntaxChecker.Severity.ERROR).count();
        long warnings = issues.size() - errors;

        DefaultListModel<String> model = new DefaultListModel<>();
        for (SyntaxChecker.Issue issue : issues) {
            model.addElement(String.format("Line %d, Col %d   %s: %s",
                    SyntaxChecker.lineNumber(text, issue.offset()),
                    SyntaxChecker.columnNumber(text, issue.offset()),
                    issue.severity() == SyntaxChecker.Severity.ERROR ? "Error" : "Warning",
                    issue.message()));
        }
        JList<String> list = new JList<>(model);
        list.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index,
                                                          boolean selected, boolean focus) {
                super.getListCellRendererComponent(l, value, index, selected, focus);
                if (!selected && issues.get(index).severity() == SyntaxChecker.Severity.ERROR) {
                    setForeground(preferences.isDarkMode() ? new Color(255, 120, 120) : new Color(190, 0, 0));
                }
                return this;
            }
        });
        // Selecting a problem moves the caret to it in the editor
        list.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            int idx = list.getSelectedIndex();
            if (idx < 0 || !openTabs.containsValue(tab)) return;
            editorTabs.setSelectedComponent(tab.tabComponent);
            int offset = Math.min(issues.get(idx).offset(), tab.textArea.getDocument().getLength());
            tab.textArea.setCaretPosition(offset);
            try {
                int line = tab.textArea.getLineOfOffset(offset);
                tab.textArea.select(offset, tab.textArea.getLineEndOffset(line) - (line < tab.textArea.getLineCount() - 1 ? 1 : 0));
            } catch (javax.swing.text.BadLocationException ex) {
                // Leave the caret where it is
            }
            tab.textArea.requestFocusInWindow();
        });

        JDialog dialog = new JDialog(frame, "Check Syntax \u2014 " + name + " (" + errors + " error"
                + (errors == 1 ? "" : "s") + ", " + warnings + " warning" + (warnings == 1 ? "" : "s") + ")", false);
        JPanel content = new JPanel(new BorderLayout(0, 6));
        content.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        content.add(new JScrollPane(list), BorderLayout.CENTER);
        if (!engineChecked) {
            content.add(new JLabel("Property and selector validation was unavailable."), BorderLayout.SOUTH);
        }
        dialog.setContentPane(content);
        dialog.setSize(760, 320);
        dialog.setLocationRelativeTo(frame);
        dialog.setVisible(true);
    }

    private void tidyDocument() {
        TabInfo tab = getActiveTab();
        if (tab == null) return;

        String input = tab.textArea.getText();
        String syntax = tab.textArea.getSyntaxEditingStyle();
        boolean isCss = SyntaxConstants.SYNTAX_STYLE_CSS.equals(syntax);

        // Show options dialog
        TidyOptionsDialog options = new TidyOptionsDialog(frame, preferences, isCss);
        options.setVisible(true);
        if (!options.isConfirmed()) return;

        // Format using js-beautify via GraalJS
        String formatted;
        if (isCss) {
            formatted = JsBeautifyFormatter.formatCss(input, options.getCssOptionsJson());
        } else {
            formatted = JsBeautifyFormatter.formatHtml(input, options.getHtmlOptionsJson());
        }

        if (formatted != null && !formatted.equals(input)) {
            int caret = tab.textArea.getCaretPosition();
            tab.textArea.setText(formatted);
            tab.textArea.setCaretPosition(Math.min(caret, formatted.length()));
        }
    }

    // =========================================================================
    // Inner Classes
    // =========================================================================

    /** A small filled triangle used to expand and collapse tree nodes. */
    private static class DisclosureTriangle implements Icon {
        private final boolean expanded;
        private final JComponent owner;

        DisclosureTriangle(boolean expanded, JComponent owner) {
            this.expanded = expanded;
            this.owner = owner;
        }

        @Override public int getIconWidth() { return 12; }
        @Override public int getIconHeight() { return 12; }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(owner.getForeground());
            int[] xs = expanded ? new int[]{x + 2, x + 10, x + 6} : new int[]{x + 3, x + 3, x + 9};
            int[] ys = expanded ? new int[]{y + 4, y + 4, y + 9} : new int[]{y + 2, y + 10, y + 6};
            g2.fillPolygon(xs, ys, 3);
            g2.dispose();
        }
    }

    /** Data stored in tree nodes. */
    static class FileNodeData {
        final String displayName;
        final File file;
        /** True for a file shown only because it is its own ancestor (a circular import). */
        final boolean cycle;

        FileNodeData(String displayName, File file) {
            this(displayName, file, false);
        }

        FileNodeData(String displayName, File file, boolean cycle) {
            this.displayName = displayName;
            this.file = file;
            this.cycle = cycle;
        }

        @Override
        public String toString() {
            return displayName;
        }
    }
}
