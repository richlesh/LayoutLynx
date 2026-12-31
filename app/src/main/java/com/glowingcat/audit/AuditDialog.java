/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.audit;

import com.glowingcat.site.SiteScanner;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The audit panel: choose the current file or the whole folder, run the audit, click a finding to
 * jump to it in the editor, and export the list.
 */
public final class AuditDialog {

    /** What the panel needs from the editor window. */
    public interface Host {
        Frame frame();

        /** The file of the active tab, or null. */
        File currentFile();

        /** The website folder, or the folder of the open page; null when nothing is open. */
        File folder();

        /** The text of a file: the editor's copy when it is open, else the disk copy. */
        String textOf(File file) throws IOException;

        /** Opens the file in a tab and puts the caret on the line. */
        void jumpTo(File file, int line);
    }

    private final Host host;
    private final JDialog dialog;
    private final JRadioButton currentScope = new JRadioButton("Current file", true);
    private final JRadioButton folderScope = new JRadioButton("Whole folder");
    private final JLabel summary = new JLabel("Choose a scope and press Run.");
    private final FindingsModel model = new FindingsModel();
    private final JTable table = new JTable(model);
    private File base;
    private String title = "Audit";

    private static AuditDialog open;

    /** Shows the panel (reusing the open one) and runs the audit with the given scope. */
    public static void show(Host host, boolean wholeFolder) {
        if (open == null || open.host != host) {
            if (open != null) open.dialog.dispose();
            open = new AuditDialog(host);
        }
        open.currentScope.setSelected(!wholeFolder);
        open.folderScope.setSelected(wholeFolder);
        open.dialog.setVisible(true);
        open.dialog.toFront();
        open.run();
    }

    private AuditDialog(Host host) {
        this.host = host;
        dialog = new JDialog(host.frame(), "Audit CSS and Accessibility", false);
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) { if (open == AuditDialog.this) open = null; }
        });
        ButtonGroup group = new ButtonGroup();
        group.add(currentScope);
        group.add(folderScope);
        JButton run = new JButton("Run");
        run.addActionListener(e -> run());
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        top.add(new JLabel("Audit:"));
        top.add(currentScope);
        top.add(folderScope);
        top.add(run);
        summary.setBorder(BorderFactory.createEmptyBorder(0, 12, 6, 12));
        JPanel north = new JPanel(new BorderLayout());
        north.add(top, BorderLayout.NORTH);
        north.add(summary, BorderLayout.SOUTH);

        table.setAutoCreateRowSorter(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setPreferredWidth(70);
        table.getColumnModel().getColumn(1).setPreferredWidth(170);
        table.getColumnModel().getColumn(2).setPreferredWidth(50);
        table.getColumnModel().getColumn(3).setPreferredWidth(130);
        table.getColumnModel().getColumn(4).setPreferredWidth(520);
        table.getColumnModel().getColumn(0).setCellRenderer(new javax.swing.table.DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
                Component comp = super.getTableCellRendererComponent(t, v, sel, foc, r, c);
                if (!sel) comp.setForeground("Error".equals(v) ? new Color(0xB00020) : "Warning".equals(v) ? new Color(0x8A5A00) : t.getForeground());
                return comp;
            }
        });
        table.getSelectionModel().addListSelectionListener(e -> {
            int row = table.getSelectedRow();
            if (e.getValueIsAdjusting() || row < 0) return;
            Finding f = model.rows.get(table.convertRowIndexToModel(row));
            host.jumpTo(f.file(), f.line());
        });

        JButton export = new JButton("Export...");
        export.addActionListener(e -> export());
        JButton close = new JButton("Close");
        close.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        buttons.add(export);
        buttons.add(close);

        dialog.setLayout(new BorderLayout());
        dialog.add(north, BorderLayout.NORTH);
        dialog.add(new JScrollPane(table), BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setSize(900, 420);
        dialog.setLocationRelativeTo(host.frame());
    }

    private void run() {
        File current = host.currentFile();
        File folder = host.folder();
        List<File> files = new ArrayList<>();
        List<File> corpus = new ArrayList<>();
        if (currentScope.isSelected()) {
            if (current == null) {
                summary.setText("There is no saved file open to audit.");
                model.set(List.of());
                return;
            }
            files.add(current);
            base = current.getParentFile();
            title = "Audit of " + current.getName();
            if (Auditor.isCss(current)) {
                // Which classes are used is decided by the pages of the folder
                if (folder != null) corpus.addAll(SiteScanner.pages(SiteScanner.scan(folder)));
            } else {
                corpus.add(current);
            }
        } else {
            if (folder == null) {
                summary.setText("There is no folder to audit. Open a page or a folder first.");
                model.set(List.of());
                return;
            }
            files.addAll(Auditor.filesIn(folder));
            base = folder;
            title = "Audit of folder " + folder.getName();
            for (File f : files) if (!Auditor.isCss(f)) corpus.add(f);
        }
        summary.setText("Running...");
        List<File> fFiles = files, fCorpus = corpus;
        new SwingWorker<List<Finding>, Void>() {
            @Override protected List<Finding> doInBackground() {
                return new Auditor(host::textOf).audit(fFiles, fCorpus);
            }

            @Override protected void done() {
                try {
                    List<Finding> r = get();
                    model.set(r);
                    summary.setText(fFiles.size() + " file" + (fFiles.size() == 1 ? "" : "s") + " audited: "
                            + AuditReport.summary(r) + ". Click a row to jump to it.");
                } catch (Exception ex) {
                    summary.setText("The audit failed: " + ex);
                }
            }
        }.execute();
    }

    private void export() {
        if (model.rows.isEmpty()) {
            JOptionPane.showMessageDialog(dialog, "Nothing to export. Run an audit first.", "Export", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        FileDialog fd = new FileDialog(dialog, "Export Audit Report (.html, .csv or .txt)", FileDialog.SAVE);
        fd.setFile("audit-report.html");
        fd.setVisible(true);
        if (fd.getFile() == null) return;
        File out = new File(fd.getDirectory(), fd.getFile());
        try {
            Files.writeString(out.toPath(), AuditReport.render(AuditReport.format(out.getName()), model.rows, base, title),
                    StandardCharsets.UTF_8);
            summary.setText("Report saved to " + out.getAbsolutePath());
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(dialog, "Could not save the report: " + ex.getMessage(), "Export", JOptionPane.ERROR_MESSAGE);
        }
    }

    private final class FindingsModel extends AbstractTableModel {
        List<Finding> rows = List.of();
        private final String[] names = {"Severity", "File", "Line", "Rule", "Message"};

        void set(List<Finding> r) {
            rows = r;
            fireTableDataChanged();
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return names.length; }
        @Override public String getColumnName(int c) { return names[c]; }
        @Override public Class<?> getColumnClass(int c) { return c == 2 ? Integer.class : String.class; }

        @Override
        public Object getValueAt(int r, int c) {
            Finding f = rows.get(r);
            return switch (c) {
                case 0 -> f.severity().label();
                case 1 -> AuditReport.name(f.file(), base);
                case 2 -> f.line();
                case 3 -> f.rule();
                default -> f.message();
            };
        }
    }
}
