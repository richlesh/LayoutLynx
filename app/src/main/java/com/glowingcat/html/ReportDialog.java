/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.List;

/** A list of problems found in a document. Selecting one moves the caret to it. */
public final class ReportDialog {

    private ReportDialog() {}

    public static void show(Frame owner, String title, String summary, List<HtmlChecks.Issue> issues,
                            String text, RSyntaxTextArea area) {
        JDialog dialog = new JDialog(owner, title, false);
        DefaultListModel<HtmlChecks.Issue> model = new DefaultListModel<>();
        issues.forEach(model::addElement);
        JList<HtmlChecks.Issue> list = new JList<>(model);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus) {
                HtmlChecks.Issue i = (HtmlChecks.Issue) value;
                return super.getListCellRendererComponent(l,
                        "Line " + HtmlScanner.lineOf(text, i.offset()) + ": " + i.message(), index, sel, focus);
            }
        });
        list.addListSelectionListener(e -> {
            HtmlChecks.Issue i = list.getSelectedValue();
            if (!e.getValueIsAdjusting() && i != null && i.offset() <= area.getDocument().getLength()) {
                area.setCaretPosition(i.offset());
            }
        });

        JLabel header = new JLabel(summary);
        header.setBorder(BorderFactory.createEmptyBorder(10, 12, 6, 12));
        JButton close = new JButton("Close");
        close.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        buttons.add(close);

        dialog.setLayout(new BorderLayout());
        dialog.add(header, BorderLayout.NORTH);
        dialog.add(new JScrollPane(list), BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(close);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setSize(720, 340);
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }
}
