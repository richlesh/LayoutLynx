/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.List;

/** A small modal form: label and field rows with OK and Cancel. */
public class FormDialog extends JDialog {

    private final JPanel form = new JPanel(new GridBagLayout());
    private final JButton okButton;
    private boolean confirmed;
    private int row;

    public FormDialog(Frame owner, String title, String okLabel) {
        super(owner, title, true);
        form.setBorder(BorderFactory.createEmptyBorder(12, 14, 8, 14));
        okButton = new JButton(okLabel);
        JButton cancel = new JButton("Cancel");
        okButton.addActionListener(e -> { confirmed = true; dispose(); });
        cancel.addActionListener(e -> dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        buttons.add(cancel);
        buttons.add(okButton);
        setLayout(new BorderLayout());
        add(form, BorderLayout.CENTER);
        add(buttons, BorderLayout.SOUTH);
        getRootPane().setDefaultButton(okButton);
        getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    /** Adds a label with a component in the second column. */
    public <T extends JComponent> T addRow(String label, T field) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row++;
        c.insets = new Insets(3, 0, 3, 8);
        c.anchor = GridBagConstraints.WEST;
        if (label != null) {
            c.gridx = 0;
            form.add(new JLabel(label), c);
        }
        c.gridx = 1;
        c.weightx = 1;
        c.insets = new Insets(3, 0, 3, 0);
        c.fill = GridBagConstraints.HORIZONTAL;
        form.add(field, c);
        return field;
    }

    public JTextField addText(String label, String initial) {
        return addRow(label, new JTextField(initial == null ? "" : initial, 24));
    }

    public JCheckBox addCheck(String label, boolean initial) {
        JCheckBox box = new JCheckBox(label, initial);
        addRow(null, box);
        return box;
    }

    public JSpinner addNumber(String label, int initial, int min, int max) {
        JSpinner s = new JSpinner(new SpinnerNumberModel(initial, min, max, 1));
        JPanel wrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        wrap.add(s);
        addRow(label, wrap);
        return s;
    }

    public JComboBox<String> addChoice(String label, List<String> choices, String initial, boolean editable) {
        JComboBox<String> box = new JComboBox<>(choices.toArray(new String[0]));
        box.setEditable(editable);
        box.setSelectedItem(initial == null ? "" : initial);
        addRow(label, box);
        return box;
    }

    public void addNote(String text) {
        JLabel note = new JLabel("<html><body style='width: 300px'>" + text + "</body></html>");
        note.setFont(note.getFont().deriveFont(Font.ITALIC));
        addRow(null, note);
    }

    /** Shows the dialog and returns true if the user pressed OK. */
    public boolean showDialog() {
        pack();
        setMinimumSize(new Dimension(380, 0));
        setLocationRelativeTo(getOwner());
        setVisible(true);
        return confirmed;
    }

    /** Replaces the dialog content with a scrolling form (for long attribute lists). */
    protected void scrollForm(int maxHeight) {
        getContentPane().remove(form);
        JScrollPane scroll = new JScrollPane(form, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);
        pack();
        Dimension d = getSize();
        if (d.height > maxHeight) setSize(d.width + scroll.getVerticalScrollBar().getPreferredSize().width, maxHeight);
    }
}
