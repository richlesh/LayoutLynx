/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Finds the web browsers installed on this computer and opens a file in one. */
public final class Browsers {

    private Browsers() {}

    /**
     * An installed browser. {@code launch} is the application path on macOS, the executable
     * elsewhere; {@code match} is a lower-case piece of the running process path that identifies it.
     */
    public record Browser(String name, String launch, String match) {}

    private static final String[][] MAC = {
            {"Safari", "Safari"}, {"Google Chrome", "Google Chrome"}, {"Firefox", "Firefox"},
            {"Microsoft Edge", "Microsoft Edge"}, {"Brave Browser", "Brave Browser"}, {"Opera", "Opera"},
            {"Vivaldi", "Vivaldi"}, {"Arc", "Arc"}, {"Chromium", "Chromium"}, {"Orion", "Orion"},
            {"DuckDuckGo", "DuckDuckGo"}, {"Firefox Developer Edition", "Firefox Developer Edition"}};

    private static final String[][] LINUX = {
            {"Firefox", "firefox", "firefox"}, {"Google Chrome", "google-chrome-stable", "chrome"},
            {"Google Chrome", "google-chrome", "chrome"}, {"Chromium", "chromium", "chromium"},
            {"Chromium", "chromium-browser", "chromium"}, {"Microsoft Edge", "microsoft-edge", "msedge"},
            {"Brave", "brave-browser", "brave"}, {"Opera", "opera", "opera"}, {"Vivaldi", "vivaldi", "vivaldi"},
            {"GNOME Web", "epiphany", "epiphany"}};

    private static final String[][] WINDOWS = {
            {"Microsoft Edge", "ProgramFiles(x86)", "Microsoft\\Edge\\Application\\msedge.exe"},
            {"Microsoft Edge", "ProgramFiles", "Microsoft\\Edge\\Application\\msedge.exe"},
            {"Google Chrome", "ProgramFiles", "Google\\Chrome\\Application\\chrome.exe"},
            {"Google Chrome", "ProgramFiles(x86)", "Google\\Chrome\\Application\\chrome.exe"},
            {"Google Chrome", "LOCALAPPDATA", "Google\\Chrome\\Application\\chrome.exe"},
            {"Firefox", "ProgramFiles", "Mozilla Firefox\\firefox.exe"},
            {"Firefox", "ProgramFiles(x86)", "Mozilla Firefox\\firefox.exe"},
            {"Brave", "ProgramFiles", "BraveSoftware\\Brave-Browser\\Application\\brave.exe"},
            {"Opera", "LOCALAPPDATA", "Programs\\Opera\\opera.exe"},
            {"Vivaldi", "LOCALAPPDATA", "Vivaldi\\Application\\vivaldi.exe"}};

    private static boolean isMac() { return os().contains("mac"); }
    private static boolean isWindows() { return os().contains("win"); }
    private static String os() { return System.getProperty("os.name", "").toLowerCase(Locale.ROOT); }

    /** Browsers found on this computer, without duplicates. */
    public static List<Browser> installed() {
        List<Browser> found = new ArrayList<>();
        if (isMac()) {
            String home = System.getProperty("user.home");
            for (String[] b : MAC) {
                for (String dir : new String[]{"/Applications", home + "/Applications", "/System/Applications",
                        "/System/Cryptexes/App/System/Applications"}) {
                    File app = new File(dir, b[1] + ".app");
                    if (app.isDirectory()) {
                        found.add(new Browser(b[0], app.getPath(), ("/" + b[1] + ".app/contents/macos/").toLowerCase(Locale.ROOT)));
                        break;
                    }
                }
            }
        } else if (isWindows()) {
            for (String[] b : WINDOWS) {
                String base = System.getenv(b[1]);
                if (base == null) continue;
                File exe = new File(base, b[2]);
                if (exe.isFile() && found.stream().noneMatch(x -> x.name().equals(b[0]))) {
                    found.add(new Browser(b[0], exe.getPath(), exe.getName().toLowerCase(Locale.ROOT)));
                }
            }
        } else {
            for (String[] b : LINUX) {
                if (found.stream().anyMatch(x -> x.name().equals(b[0]))) continue;
                findOnPath(b[1]).ifPresent(p -> found.add(new Browser(b[0], p, b[2])));
            }
        }
        return found;
    }

    private static Optional<String> findOnPath(String command) {
        String path = System.getenv("PATH");
        if (path == null) return Optional.empty();
        for (String dir : path.split(File.pathSeparator)) {
            File f = new File(dir, command);
            if (f.isFile() && f.canExecute()) return Optional.of(f.getPath());
        }
        return Optional.empty();
    }

    /** The browsers from {@code all} that have a process running now. */
    public static List<Browser> running(List<Browser> all) {
        List<String> commands = new ArrayList<>();
        ProcessHandle.allProcesses().forEach(p -> p.info().command().ifPresent(c -> commands.add(c.toLowerCase(Locale.ROOT).replace('\\', '/'))));
        List<Browser> result = new ArrayList<>();
        for (Browser b : all) {
            for (String c : commands) {
                String base = c.substring(c.lastIndexOf('/') + 1);
                boolean hit = isMac() ? c.contains(b.match()) : base.equals(b.match()) || base.equals(b.match() + ".exe");
                if (hit) {
                    result.add(b);
                    break;
                }
            }
        }
        return result;
    }

    /** Opens {@code file} in {@code browser}. */
    public static void open(Browser browser, File file) throws IOException {
        ProcessBuilder pb = isMac()
                ? new ProcessBuilder("open", "-a", browser.launch(), file.getAbsolutePath())
                : new ProcessBuilder(browser.launch(), file.toURI().toString());
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        pb.start();
    }
}
