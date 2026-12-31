/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.audit;

import java.io.File;

/**
 * One problem the audit found. {@code line} is 1-based. {@code rule} is a short stable id such as
 * {@code img-alt}; {@code category} groups rules: Accessibility, Contrast, Focus or CSS.
 */
public record Finding(File file, int line, Severity severity, String category, String rule, String message) {}
