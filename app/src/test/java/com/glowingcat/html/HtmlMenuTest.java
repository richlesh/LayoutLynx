/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.awt.Frame;
import java.io.File;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.SwingUtilities;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.junit.Before;
import org.junit.Test;

/** Drives the real HTML menu with a stub editor. Only items that need no dialog are clicked. */
public class HtmlMenuTest {

    private RSyntaxTextArea area;
    private JMenu menu;

    @Before
    public void setUp() throws Exception {
        System.setProperty("java.awt.headless", "true");
        SwingUtilities.invokeAndWait(() -> {
            area = new RSyntaxTextArea();
            area.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_HTML);
            menu = new HtmlMenu(new HtmlMenu.Host() {
                @Override public RSyntaxTextArea textArea() { return area; }
                @Override public Frame frame() { return null; }
                @Override public File file() { return null; }
                @Override public String indentUnit() { return "  "; }
                @Override public void checkSyntax() {}
                @Override public void format() {}
                @Override public boolean isStrictSyntaxCheck() { return false; }
                @Override public void setStrictSyntaxCheck(boolean strict) {}
            }).menu();
        });
    }

    private static String describe(JMenu m, String indent) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < m.getItemCount(); i++) {
            JMenuItem item = m.getItem(i);
            if (item == null) {
                sb.append(indent).append("---\n");
            } else if (item instanceof JMenu sub && !(item instanceof JRadioButtonMenuItem)) {
                sb.append(indent).append(sub.getText()).append(" >\n").append(describe(sub, indent + "  "));
            } else {
                sb.append(indent).append(item.getText()).append('\n');
            }
        }
        return sb.toString();
    }

    private JMenuItem find(String... path) {
        JMenu m = menu;
        for (int i = 0; i < path.length - 1; i++) {
            JMenu next = null;
            for (int k = 0; k < m.getItemCount(); k++) {
                if (m.getItem(k) instanceof JMenu sub && sub.getText().equals(path[i])) next = sub;
            }
            m = next;
        }
        for (int k = 0; k < m.getItemCount(); k++) {
            JMenuItem item = m.getItem(k);
            if (item != null && item.getText().equals(path[path.length - 1])) return item;
        }
        throw new AssertionError("No menu item " + String.join(" > ", path));
    }

    private void click(String... path) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                find(path).doClick(0);
            } catch (AssertionError e) {
                throw e;
            }
        });
    }

    private void text(String s, int selStart, int selEnd) throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            area.setText(s);
            area.setCaretPosition(selStart);
            if (selEnd > selStart) area.moveCaretPosition(selEnd);
        });
    }

    @Test
    public void menuMatchesTheRequestedStructure() {
        String expected = """
                Edit Tag...
                Close Current Tag
                Balance Tags
                Remove Tag
                ---
                Document Type >
                  HTML 5
                  HTML 4.01 Strict
                  HTML 4.01 Transitional
                  HTML 4.01 Frameset
                  XHTML 1.0 Strict
                  XHTML 1.0 Transitional
                  XHTML 1.0 Frameset
                  XHTML 1.1
                Character Set >
                  UTF-8
                  UTF-16
                  ISO Latin-1 (ISO-8859-1)
                  ISO Latin-2 (ISO-8859-2)
                  ISO Latin-9 (ISO-8859-15)
                  Windows Latin-1 (Windows-1252)
                  Windows Cyrillic (Windows-1251)
                  US-ASCII
                  Cyrillic (KOI8-R)
                  Japanese (Shift_JIS)
                  Japanese (EUC-JP)
                  Japanese (ISO-2022-JP)
                  Chinese Simplified (GB2312)
                  Chinese Simplified (GBK)
                  Chinese Traditional (Big5)
                  Korean (EUC-KR)
                Head Elements >
                  Title...
                  Base...
                  Link...
                  Meta...
                  Script...
                  NoScript
                  Style...
                Block Elements >
                  Paragraph...
                  Div...
                  Horizontal Rule...
                  H1
                  H2
                  H3
                  H4
                  H5
                  H6
                  Address...
                  Blockquote
                  Center
                  Deleted Text
                  Inserted Text
                  Pre
                Lists >
                  Ordered
                  Unordered
                  Definition
                  Menu
                  Directory
                  ---
                  List Item
                  List Items
                Tables >
                  Table...
                  Row...
                  TD...
                  TH...
                  Caption...
                  ColGroup...
                  Col...
                  THead...
                  TBody...
                  TFoot...
                  ---
                  Create Table Shell...
                  Convert to Table...
                Forms >
                  Form...
                  Button...
                  Field Set
                  Legend...
                  Label...
                  Input...
                  Select...
                  Option Group...
                  Option...
                  TextArea...
                Inline >
                  Anchor...
                  Image...
                  Object...
                  Script...
                  Map...
                  Area...
                  Break...
                  Font...
                  Base Font...
                  Bidirectional Override...
                  Quotation
                  Span...
                  Superscript
                  Subscript
                Phrase Elements >
                  Abbreviation
                  Acronym
                  Citation
                  Computer Code
                  Defined Term
                  Deleted Text...
                  Emphasis
                  Inserted Text...
                  Input Text
                  Sample Output
                  Strong Emphasis
                  Variable
                Font Style Elements >
                  Big
                  Small
                  Bold
                  Italic
                  Strike-through
                  Teletype Text
                  Underline
                Frames >
                  Frameset...
                  Frames...
                  No Frames
                ---
                Check >
                  Document Syntax
                  Document Links
                  Check Accessibility
                  ---
                  Strict Check Syntax
                Utilities >
                  Convert Text to HTML...
                  Convert HTML to Text...
                  Convert tags to Uppercase
                  Convert tags to Lowercase
                Tidy >
                  Clean Document...
                  Reflow Document...
                Preview >
                  All Running Browsers
                """;
        assertEquals(expected, describe(menu, ""));
        assertEquals("HTML", menu.getText());
    }

    @Test
    public void simpleItemsWrapTheSelection() throws Exception {
        text("say hello now", 4, 9);
        click("Phrase Elements", "Strong Emphasis");
        assertEquals("say <strong>hello</strong> now", area.getText());
        text("a b", 0, 1);
        click("Block Elements", "H2");
        assertEquals("<h2>a</h2> b", area.getText());
    }

    @Test
    public void itemWithNoSelectionPutsTheCaretBetweenTheTags() throws Exception {
        text("ab", 1, 1);
        click("Font Style Elements", "Bold");
        assertEquals("a<b></b>b", area.getText());
        assertEquals(4, area.getCaretPosition());
    }

    @Test
    public void closeCurrentTagAndBalanceTags() throws Exception {
        text("<div><p>hi", 10, 10);
        click("Close Current Tag");
        assertEquals("<div><p>hi</p>", area.getText());
        click("Close Current Tag");
        assertEquals("<div><p>hi</p></div>", area.getText());

        text("<div><p>hi</p></div>", 9, 9);
        click("Balance Tags");
        assertEquals("hi", area.getSelectedText());
        click("Balance Tags");
        assertEquals("<p>hi</p>", area.getSelectedText());
    }

    @Test
    public void listsUseTheSelectedLines() throws Exception {
        text("  one\n  two", 2, 11);
        click("Lists", "Unordered");
        assertEquals("  <ul>\n    <li>one</li>\n    <li>two</li>\n  </ul>", area.getText());
        text("", 0, 0);
        click("Lists", "Ordered");
        assertEquals("<ol>\n  <li></li>\n</ol>", area.getText());
        assertEquals("<ol>\n  <li>".length(), area.getCaretPosition());
    }

    @Test
    public void headElementsGoIntoTheHead() throws Exception {
        String doc = "<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Strict//EN\" \"x\">\n<html>\n<head>\n</head>\n<body>\n</body>\n</html>";
        text(doc, doc.indexOf("<body>") + 6, doc.indexOf("<body>") + 6);
        click("Head Elements", "NoScript");
        assertTrue(area.getText(), area.getText().contains("<head>\n  <noscript></noscript>\n</head>"));
        assertEquals(area.getText().indexOf("</noscript>"), area.getCaretPosition());
    }

    @Test
    public void documentTypeAndCharsetItemsEditTheDocumentAndShowTheCurrentChoice() throws Exception {
        text("<html>\n<head>\n</head>\n</html>", 0, 0);
        click("Document Type", "XHTML 1.1");
        assertTrue(area.getText().startsWith("<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.1//EN\""));
        assertTrue(area.getText().contains("<html xmlns=\"http://www.w3.org/1999/xhtml\">"));
        click("Character Set", "Japanese (Shift_JIS)");
        assertTrue(area.getText(), area.getText().contains("charset=Shift_JIS"));

        // Opening the submenus marks the current choice
        SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < menu.getItemCount(); i++) {
                if (menu.getItem(i) instanceof JMenu sub && (sub.getText().equals("Document Type") || sub.getText().equals("Character Set"))) {
                    for (javax.swing.event.MenuListener l : sub.getMenuListeners()) l.menuSelected(new javax.swing.event.MenuEvent(sub));
                }
            }
        });
        assertTrue(((JRadioButtonMenuItem) find("Document Type", "XHTML 1.1")).isSelected());
        assertFalse(((JRadioButtonMenuItem) find("Document Type", "HTML 5")).isSelected());
        assertTrue(((JRadioButtonMenuItem) find("Character Set", "Japanese (Shift_JIS)")).isSelected());
    }

    @Test
    public void tagCaseItemsConvertTheSelectionOrTheWholeDocument() throws Exception {
        text("<p CLASS=a>X</p> <b>y</b>", 0, 15);
        click("Utilities", "Convert tags to Uppercase");
        assertEquals("<P CLASS=a>X</P> <b>y</b>", area.getText());
        text("<P ID=a>X</P> <B>y</B>", 0, 0);
        click("Utilities", "Convert tags to Lowercase");
        assertEquals("<p id=a>X</p> <b>y</b>", area.getText());
    }

    @Test
    public void undoRevertsAMenuEditInOneStep() throws Exception {
        text("<html>\n<head>\n</head>\n</html>", 0, 0);
        SwingUtilities.invokeAndWait(() -> area.discardAllEdits());
        click("Document Type", "XHTML 1.1");
        SwingUtilities.invokeAndWait(() -> area.undoLastAction());
        assertEquals("<html>\n<head>\n</head>\n</html>", area.getText());
    }
}
