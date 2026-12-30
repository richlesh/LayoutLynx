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

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.*;
import javax.swing.undo.UndoManager;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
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
        boolean windowsLineEndings;
        long lastModifiedOnDisk;

        TabInfo(RSyntaxTextArea textArea, RTextScrollPane scrollPane, File file) {
            this.textArea = textArea;
            this.scrollPane = scrollPane;
            this.tabComponent = scrollPane; // default: scrollPane is the tab component
            this.file = file;
            this.undoManager = new UndoManager();
            this.dirty = false;
            this.windowsLineEndings = false;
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
        JMenuItem newItem = new JMenuItem("New");
        newItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_N, shortcutMask));
        newItem.addActionListener(e -> newFile());

        JMenuItem openItem = new JMenuItem("Open...");
        openItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_O, shortcutMask));
        openItem.addActionListener(e -> openFile());

        JMenuItem closeItem = new JMenuItem("Close");
        closeItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_W, shortcutMask));
        closeItem.addActionListener(e -> { if (confirmClose()) frame.dispose(); });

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
        fileMenu.addSeparator();
        fileMenu.add(saveItem);
        fileMenu.add(saveAsItem);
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
        editMenu.addSeparator();
        JMenuItem tidyItem = new JMenuItem("Tidy Document");
        tidyItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_T, shortcutMask | KeyEvent.SHIFT_DOWN_MASK));
        tidyItem.addActionListener(e -> tidyDocument());
        editMenu.add(tidyItem);
        JMenuItem checkSyntaxItem = new JMenuItem("Check Syntax");
        checkSyntaxItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_C, shortcutMask | KeyEvent.SHIFT_DOWN_MASK));
        checkSyntaxItem.addActionListener(e -> checkSyntax());
        editMenu.add(checkSyntaxItem);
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
        menuBar.add(new com.glowingcat.html.HtmlMenu(new com.glowingcat.html.HtmlMenu.Host() {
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
        }).menu());

        // --- CSS menu ---
        JMenu cssMenu = new JMenu("CSS");
        buildCSSMenu(cssMenu);
        menuBar.add(cssMenu);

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
        fileTree = new JTree(treeModel);
        fileTree.setRootVisible(true);
        fileTree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        // Use document icon for all nodes (no folder icons)
        javax.swing.tree.DefaultTreeCellRenderer treeRenderer = new javax.swing.tree.DefaultTreeCellRenderer() {
            @Override
            public Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel,
                    boolean expanded, boolean leaf, int row, boolean hasFocus) {
                super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, hasFocus);
                // Always use the leaf (document) icon regardless of whether the node has children
                setIcon(getLeafIcon());
                // Bullet before files with unsaved changes (skip the "Local (inline styles)" node)
                Object userObject = value instanceof DefaultMutableTreeNode n ? n.getUserObject() : null;
                if (userObject instanceof FileNodeData data && data.file != null
                        && data.displayName.equals(data.file.getName()) && isFileDirty(data.file)) {
                    setText(DIRTY_MARK + data.displayName);
                }
                return this;
            }
        };
        fileTree.setCellRenderer(treeRenderer);
        fileTree.addTreeSelectionListener(e -> {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) fileTree.getLastSelectedPathComponent();
            if (node == null || node.getUserObject() == null) return;
            Object userObj = node.getUserObject();
            if (userObj instanceof FileNodeData data) {
                openFileInTab(data.file);
            }
        });
        JScrollPane treeScroll = new JScrollPane(fileTree);
        treeScroll.setMinimumSize(new Dimension(150, 100));
        treeScroll.setPreferredSize(new Dimension(200, 400));

        // --- Editor Tabs (Pane 2) ---
        JPanel editorPanel = new JPanel(new BorderLayout());
        editorPanel.add(editorTabs, BorderLayout.CENTER);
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

    private void createNewTab(String title, String syntaxStyle, File file) {
        RSyntaxTextArea textArea = new RSyntaxTextArea(25, 80);
        installFontMenu(textArea);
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

        editorTabs.addTab(title, tabInfo.tabComponent);
        SwingUtilities.invokeLater(() -> editorTabs.setSelectedComponent(tabInfo.tabComponent));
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
        }

        RSyntaxTextArea textArea = new RSyntaxTextArea(25, 80);
        installFontMenu(textArea);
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
            String content = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            if (content.contains("\r\n")) {
                tabInfo.windowsLineEndings = true;
                content = content.replace("\r\n", "\n");
            }
            textArea.setText(content);
            textArea.setCaretPosition(0);
            tabInfo.dirty = false;
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(frame, "Error reading file: " + ex.getMessage(),
                "Error", JOptionPane.ERROR_MESSAGE);
            return;
        }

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

        editorTabs.addTab(file.getName(), tabInfo.tabComponent);
        SwingUtilities.invokeLater(() -> editorTabs.setSelectedComponent(tabInfo.tabComponent));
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
    private void updateWindowTitle() {
        boolean modified = false;
        for (TabInfo tab : openTabs.values()) {
            if (tab.dirty) { modified = true; break; }
        }
        String title = htmlFile != null ? "LayoutLynx - " + htmlFile.getName() : "LayoutLynx";
        if (modified) title += " - Modified";
        if (!title.equals(frame.getTitle())) frame.setTitle(title);
        frame.getRootPane().putClientProperty("Window.documentModified", modified);
    }

    private void updateDirtyIndicators() {
        updateWindowTitle();
        for (TabInfo tab : openTabs.values()) {
            if (tab.file == null) continue;
            for (int i = 0; i < editorTabs.getTabCount(); i++) {
                if (editorTabs.getComponentAt(i) == tab.tabComponent) {
                    String title = (tab.dirty ? DIRTY_MARK : "") + tab.file.getName();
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
        // A font declared in one file changes which fonts are struck in the others
        for (Runnable refresh : strikeRefreshers) refresh.run();
        if (!tab.dirty) {
            tab.dirty = true;
            updateDirtyIndicators();
        }
        // Only live-reload preview for HTML changes, not CSS
        if (tab.file != null && tab.file.equals(htmlFile)) {
            updatePreview();
        }
    }

    // =========================================================================
    // File Operations
    // =========================================================================

    private void newFile() {
        new EditorWindow();
    }

    /**
     * True while an Open is in progress, and for a short grace period afterwards. A duplicate
     * Open action (queued while the dialog was up, or while a new window was being built) is
     * dispatched only after openFile() returns, so the flag must outlive the call. It is static
     * because the duplicate can be delivered to a different window's menu.
     */
    private static boolean openInProgress;

    private void openChosenFile(File file) {
        Preferences.addRecentFile(file);
        if (file.getName().toLowerCase().endsWith(".css")) {
            // A stylesheet opens as a tab in this window
            openFileInTab(file);
        } else if (htmlFile != null) {
            // If this window already has an HTML file open, open in a new window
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
        filePathLabel.setText(file.getAbsolutePath());

        // Clear existing tabs
        editorTabs.removeAll();
        openTabs.clear();
        strikeRefreshers.clear();

        // Build the file tree
        rootNode = new DefaultMutableTreeNode(new FileNodeData(file.getName(), file));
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

        treeModel.reload();
        fileTree.expandRow(0);

        // Open the HTML file in a tab
        openFileInTab(file);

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
                    // Resolve relative to HTML file's directory
                    File cssFile = new File(htmlFile.getParentFile(), href);
                    if (cssFile.exists()) {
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
    private void addCssImportNodes(DefaultMutableTreeNode parentNode, File cssFile, java.util.Set<String> visited) {
        String canonicalPath;
        try {
            canonicalPath = cssFile.getCanonicalPath();
        } catch (IOException e) {
            canonicalPath = cssFile.getAbsolutePath();
        }
        if (!visited.add(canonicalPath)) return; // already visited, prevent cycles

        List<File> imports = parseCssImports(cssFile);
        // Reverse order: last @import = applied later = higher priority = shown first
        for (int i = imports.size() - 1; i >= 0; i--) {
            File imported = imports.get(i);
            DefaultMutableTreeNode childNode = new DefaultMutableTreeNode(new FileNodeData(imported.getName(), imported));
            parentNode.add(childNode);
            addCssImportNodes(childNode, imported, visited);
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
            if (path != null && !path.startsWith("http://") && !path.startsWith("https://")) {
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
            SwingUtilities.invokeLater(() -> editorTabs.setSelectedComponent(restore.tabComponent));
        }

        // Every tab was just re-read from disk above; re-display the preview with
        // cache-busted stylesheet URLs so the WebView doesn't reuse stale cached CSS.
        forcePreviewReload();
    }

    private void saveFile() {
        TabInfo tab = getActiveTab();
        if (tab == null) return;
        if (tab.file == null || !tab.file.exists()) {
            saveFileAs();
            return;
        }
        writeFile(tab, tab.file);
    }

    private void saveFileAs() {
        TabInfo tab = getActiveTab();
        if (tab == null) return;
        FileDialog fd = new FileDialog(frame, "Save As", FileDialog.SAVE);
        fd.setVisible(true);
        if (fd.getFile() != null) {
            File file = new File(fd.getDirectory(), fd.getFile());
            writeFile(tab, file);
            tab.file = file;
            updateDirtyIndicators();
        }
    }

    private void writeFile(TabInfo tab, File file) {
        try {
            String content = tab.textArea.getText();
            if (tab.windowsLineEndings) {
                content = content.replace("\n", "\r\n");
            }
            Files.writeString(file.toPath(), content, StandardCharsets.UTF_8);
            tab.dirty = false;
            tab.lastModifiedOnDisk = file.lastModified();
            updateDirtyIndicators();
            // Force preview reload when saving CSS files
            String name = file.getName().toLowerCase();
            if (name.endsWith(".css")) {
                forcePreviewReload();
            }
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(frame, "Error saving file: " + ex.getMessage(),
                "Error", JOptionPane.ERROR_MESSAGE);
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
                if (file == null || !file.isFile()) continue;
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
            String content = Files.readString(tab.file.toPath(), StandardCharsets.UTF_8);
            tab.windowsLineEndings = content.contains("\r\n");
            if (tab.windowsLineEndings) content = content.replace("\r\n", "\n");
            int caret = tab.textArea.getCaretPosition();
            tab.textArea.setText(content);
            tab.textArea.setCaretPosition(Math.min(caret, content.length()));
            tab.undoManager.discardAllEdits();
            tab.dirty = false;
            tab.lastModifiedOnDisk = tab.file.lastModified();
            updateDirtyIndicators();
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
                    else saveFileAs();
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
        if (!previewVisible || htmlFile == null) return;
        try {
            TabInfo htmlTab = openTabs.get(htmlFile);
            String content = htmlTab != null ? htmlTab.textArea.getText()
                : Files.readString(htmlFile.toPath(), StandardCharsets.UTF_8);
            previewPanel.updateContent(htmlFile, content);
        } catch (IOException e) {
            TabInfo htmlTab = openTabs.get(htmlFile);
            if (htmlTab != null) {
                previewPanel.updateContent(htmlFile, htmlTab.textArea.getText());
            }
        }
    }

    /**
     * Forces a full preview reload with cache-busting on CSS references.
     * Called after saving a CSS file to ensure the preview picks up the new styles.
     */
    private void forcePreviewReload() {
        if (!previewVisible || htmlFile == null) return;
        try {
            TabInfo htmlTab = openTabs.get(htmlFile);
            String content = htmlTab != null ? htmlTab.textArea.getText()
                : Files.readString(htmlFile.toPath(), StandardCharsets.UTF_8);
            String cacheBust = "?_t=" + System.currentTimeMillis();
            content = content.replaceAll("(\\.css)([\"'])", "$1" + cacheBust + "$2");
            previewPanel.updateContent(htmlFile, content);
        } catch (IOException e) {
            TabInfo htmlTab = openTabs.get(htmlFile);
            if (htmlTab != null) {
                String content = htmlTab.textArea.getText();
                String cacheBust = "?_t=" + System.currentTimeMillis();
                content = content.replaceAll("(\\.css)([\"'])", "$1" + cacheBust + "$2");
                previewPanel.updateContent(htmlFile, content);
            }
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
        PreferencesDialog dialog = new PreferencesDialog(frame, preferences);
        dialog.setVisible(true);
        if (dialog.isConfirmed()) {
            dialog.applyTo(preferences);
            preferences.save();
            applyPreferences();
        }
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

    private void showPageSetup() {
        // TODO: Implement page setup
    }

    private void printDocument() {
        TabInfo tab = getActiveTab();
        if (tab == null) return;
        try {
            tab.textArea.print();
        } catch (java.awt.print.PrinterException ex) {
            JOptionPane.showMessageDialog(frame, "Print error: " + ex.getMessage(),
                "Print Error", JOptionPane.ERROR_MESSAGE);
        }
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

        SyntaxChecker.Result result = isCss ? SyntaxChecker.checkCss(text) : SyntaxChecker.checkHtml(text);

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

    /** Data stored in tree nodes. */
    static class FileNodeData {
        final String displayName;
        final File file;

        FileNodeData(String displayName, File file) {
            this.displayName = displayName;
            this.file = file;
        }

        @Override
        public String toString() {
            return displayName;
        }
    }
}
