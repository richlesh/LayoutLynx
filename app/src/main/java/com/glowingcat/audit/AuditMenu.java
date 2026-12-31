/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.audit;

import javax.swing.*;

/** The Audit menu. */
public final class AuditMenu {

    private final JMenu menu = new JMenu("Audit");

    public AuditMenu(AuditDialog.Host host) {
        JMenuItem current = new JMenuItem("Audit Current File...");
        current.addActionListener(e -> AuditDialog.show(host, false));
        JMenuItem folder = new JMenuItem("Audit Whole Folder...");
        folder.addActionListener(e -> AuditDialog.show(host, true));
        menu.add(current);
        menu.add(folder);
    }

    public JMenu menu() {
        return menu;
    }
}
