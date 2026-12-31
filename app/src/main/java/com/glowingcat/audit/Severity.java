/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.audit;

/** How serious an audit finding is. */
public enum Severity {
    ERROR, WARNING, INFO;

    public String label() {
        return name().charAt(0) + name().substring(1).toLowerCase();
    }
}
