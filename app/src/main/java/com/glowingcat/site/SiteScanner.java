/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.site;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Reads a folder holding a website into a tree: the folder, the HTML pages in it, and the
 * subfolders that hold HTML pages somewhere below them.
 */
public final class SiteScanner {

    private SiteScanner() {}

    /** A folder or an HTML page. A page has no children. */
    public record Node(File file, boolean folder, List<Node> children) {}

    private static final Set<String> SKIPPED = Set.of("node_modules", "target", "build", "dist");

    public static boolean isHtml(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.endsWith(".html") || n.endsWith(".htm") || n.endsWith(".shtml");
    }

    /**
     * The tree for a folder. Hidden folders and common build or dependency folders are skipped.
     * Pages come first, then subfolders, each sorted by name ignoring case. The root is always
     * returned, even when no page was found below it.
     */
    public static Node scan(File dir) {
        Set<String> seen = new HashSet<>();
        seen.add(canonical(dir));
        Node root = scanFolder(dir, seen);
        return root != null ? root : new Node(dir, true, List.of());
    }

    private static Node scanFolder(File dir, Set<String> seen) {
        File[] files = dir.listFiles();
        if (files == null) return null;
        List<File> sorted = new ArrayList<>(List.of(files));
        sorted.sort(Comparator.comparing((File f) -> f.getName().toLowerCase(Locale.ROOT)).thenComparing(File::getName));
        List<Node> pages = new ArrayList<>();
        List<Node> folders = new ArrayList<>();
        for (File f : sorted) {
            if (f.getName().startsWith(".")) continue;
            if (f.isFile() && isHtml(f.getName())) {
                pages.add(new Node(f, false, List.of()));
            } else if (f.isDirectory() && !SKIPPED.contains(f.getName())) {
                // A symbolic link back up the tree would loop forever
                if (!seen.add(canonical(f))) continue;
                Node sub = scanFolder(f, seen);
                if (sub != null) folders.add(sub);
            }
        }
        if (pages.isEmpty() && folders.isEmpty()) return null;
        List<Node> children = new ArrayList<>(pages);
        children.addAll(folders);
        return new Node(dir, true, children);
    }

    /** The page to show first: index.html or index.htm in the folder, else the first page found. Null if none. */
    public static File startPage(Node root) {
        for (Node n : root.children()) {
            String name = n.file().getName().toLowerCase(Locale.ROOT);
            if (!n.folder() && (name.equals("index.html") || name.equals("index.htm"))) return n.file();
        }
        for (Node n : root.children()) {
            if (!n.folder()) return n.file();
        }
        for (Node n : root.children()) {
            File f = startPage(n);
            if (f != null) return f;
        }
        return null;
    }

    /** Every HTML page in the folder tree, in tree order. */
    public static List<File> pages(Node root) {
        List<File> out = new ArrayList<>();
        collect(root, out);
        return out;
    }

    private static void collect(Node n, List<File> out) {
        if (!n.folder()) out.add(n.file());
        for (Node c : n.children()) collect(c, out);
    }

    private static String canonical(File f) {
        try {
            return f.getCanonicalPath();
        } catch (IOException e) {
            return f.getAbsolutePath();
        }
    }
}
