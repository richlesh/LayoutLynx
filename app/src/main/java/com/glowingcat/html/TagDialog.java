/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Edits the attributes of one tag. Used to insert a new element and, with existing attributes,
 * to change the tag under the caret.
 */
public final class TagDialog extends FormDialog {

    /** What the user entered: the attributes in output order, and the content text for a new element. */
    public record Result(Map<String, String> attributes, String content) {}

    private final Map<HtmlSpecs.Field, JComponent> inputs = new LinkedHashMap<>();
    private final Map<HtmlSpecs.Field, JComponent> commonInputs = new LinkedHashMap<>();
    private JTextField content;
    private JTextField other;
    private final File baseDir;

    private TagDialog(Frame owner, String title, String okLabel, File baseDir) {
        super(owner, title, okLabel);
        this.baseDir = baseDir;
    }

    /**
     * Shows the dialog.
     *
     * @param existing   the tag's current attributes (source order), or null for a new element
     * @param content    initial content text for a new container element; ignored when editing.
     *                   Null hides the content field, for when the element wraps a selection.
     * @param baseDir    folder used to make chosen file paths relative; may be null
     * @return the entered values, or null if cancelled
     */
    public static Result show(Frame owner, HtmlSpecs.Spec spec, Map<String, String> existing, String content, File baseDir) {
        boolean editing = existing != null;
        String title = (editing ? "Edit Tag: <" : "Insert <") + spec.tag() + ">";
        TagDialog d = new TagDialog(owner, title, editing ? "Update" : "Insert", baseDir);
        Map<String, String> known = existing == null ? Map.of() : existing;

        if (!editing && spec.container() && content != null) {
            d.content = d.addText(spec.contentLabel() + ":", content);
        }
        for (HtmlSpecs.Field f : spec.fields()) d.inputs.put(f, d.addField(f, valueOf(known, f.name())));
        d.addRow(null, new JSeparator());
        d.addRow(null, new JLabel("Common attributes"));
        for (HtmlSpecs.Field f : HtmlSpecs.COMMON) {
            if (spec.hasField(f.name())) continue;
            d.commonInputs.put(f, d.addField(f, valueOf(known, f.name())));
        }
        List<String> unknown = new ArrayList<>();
        for (Map.Entry<String, String> a : known.entrySet()) {
            if (spec.hasField(a.getKey()) || isCommon(a.getKey())) continue;
            unknown.add(a.getValue() == null ? a.getKey() : a.getKey() + "=\"" + a.getValue() + "\"");
        }
        d.other = d.addText("Other:", String.join(" ", unknown));
        d.other.setToolTipText("Any other attributes, written as name=\"value\"");

        d.scrollForm(560);
        if (!d.showDialog()) return null;

        Map<String, String> result = new LinkedHashMap<>();
        Map<String, JComponent> byName = new LinkedHashMap<>();
        Map<String, HtmlSpecs.Field> fieldByName = new LinkedHashMap<>();
        for (Map.Entry<HtmlSpecs.Field, JComponent> e : d.inputs.entrySet()) {
            byName.put(e.getKey().name().toLowerCase(Locale.ROOT), e.getValue());
            fieldByName.put(e.getKey().name().toLowerCase(Locale.ROOT), e.getKey());
        }
        for (Map.Entry<HtmlSpecs.Field, JComponent> e : d.commonInputs.entrySet()) {
            byName.put(e.getKey().name().toLowerCase(Locale.ROOT), e.getValue());
            fieldByName.put(e.getKey().name().toLowerCase(Locale.ROOT), e.getKey());
        }
        // Keep the order of attributes that were already there, then add new ones
        for (String name : known.keySet()) {
            String key = name.toLowerCase(Locale.ROOT);
            if (byName.containsKey(key)) put(result, name, fieldByName.get(key), byName.get(key));
        }
        for (String key : byName.keySet()) {
            boolean present = false;
            for (String r : result.keySet()) if (r.equalsIgnoreCase(key)) present = true;
            if (!present) put(result, fieldByName.get(key).name(), fieldByName.get(key), byName.get(key));
        }
        if (!d.other.getText().isBlank()) {
            result.putAll(HtmlScanner.attributes("<x " + d.other.getText() + ">"));
        }
        return new Result(result, d.content == null ? "" : d.content.getText());
    }

    private static boolean isCommon(String name) {
        for (HtmlSpecs.Field f : HtmlSpecs.COMMON) if (f.name().equalsIgnoreCase(name)) return true;
        return false;
    }

    private static String valueOf(Map<String, String> attrs, String name) {
        for (Map.Entry<String, String> e : attrs.entrySet()) {
            if (e.getKey().equalsIgnoreCase(name)) return e.getValue() == null ? "" : e.getValue();
        }
        return null;
    }

    /** Adds the result of one field. Blank text fields are left out, except alt text, where blank is meaningful. */
    private static void put(Map<String, String> result, String name, HtmlSpecs.Field f, JComponent c) {
        if (f.type() == HtmlSpecs.Type.BOOL) {
            if (((JCheckBox) c).isSelected()) result.put(name, null);
            return;
        }
        String v = textOf(c).strip();
        if (!v.isEmpty() || f.name().equals("alt")) result.put(name, v);
    }

    private static String textOf(JComponent c) {
        if (c instanceof JComboBox<?> box) {
            Object item = box.isEditable() ? box.getEditor().getItem() : box.getSelectedItem();
            return item == null ? "" : item.toString();
        }
        if (c instanceof JPanel p) {
            for (Component k : p.getComponents()) if (k instanceof JTextField t) return t.getText();
        }
        return ((JTextField) c).getText();
    }

    private JComponent addField(HtmlSpecs.Field f, String initial) {
        switch (f.type()) {
            case BOOL -> {
                JCheckBox box = new JCheckBox("", initial != null);
                addRow(f.label() + ":", box);
                return box;
            }
            case CHOICE -> {
                List<String> items = new ArrayList<>();
                items.add("");
                items.addAll(f.choices());
                if (initial != null && !initial.isEmpty() && !items.contains(initial)) items.add(initial);
                JComboBox<String> box = new JComboBox<>(items.toArray(new String[0]));
                box.setEditable(true);
                box.setSelectedItem(initial == null ? "" : initial);
                addRow(f.label() + ":", box);
                return box;
            }
            case URL, COLOR -> {
                JTextField t = new JTextField(initial == null ? "" : initial, 20);
                JButton pick = new JButton(f.type() == HtmlSpecs.Type.URL ? "Browse..." : "Choose...");
                pick.addActionListener(e -> {
                    if (f.type() == HtmlSpecs.Type.URL) browse(t);
                    else chooseColor(t);
                });
                JPanel p = new JPanel(new BorderLayout(6, 0));
                p.add(t, BorderLayout.CENTER);
                p.add(pick, BorderLayout.EAST);
                addRow(f.label() + ":", p);
                return p;
            }
            default -> {
                return addRow(f.label() + ":", new JTextField(initial == null ? "" : initial, 24));
            }
        }
    }

    private void browse(JTextField target) {
        JFileChooser chooser = new JFileChooser(baseDir);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File chosen = chooser.getSelectedFile();
        target.setText(relative(baseDir, chosen));
    }

    /** The path of {@code file} relative to {@code base} with forward slashes, or a file: URL when there is no base. */
    static String relative(File base, File file) {
        if (base == null) return file.toURI().toString();
        try {
            return base.toPath().toAbsolutePath().normalize().relativize(file.toPath().toAbsolutePath().normalize())
                    .toString().replace(File.separatorChar, '/');
        } catch (IllegalArgumentException e) {
            return file.toURI().toString();
        }
    }

    private void chooseColor(JTextField target) {
        Color start = Color.WHITE;
        String t = target.getText().strip();
        if (t.matches("#[0-9a-fA-F]{6}")) start = Color.decode(t);
        Color c = JColorChooser.showDialog(this, "Choose Color", start);
        if (c != null) target.setText(String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue()));
    }
}
