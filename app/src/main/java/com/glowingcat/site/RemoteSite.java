/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.site;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Web pages opened with File > Open URL. Each page, and the stylesheets and scripts it uses from
 * the same host, is downloaded into a local copy (the mirror) under a cache folder laid out as
 * {@code <scheme>/<host>[_<port>]/<path>}, so the rest of the editor works on ordinary files and
 * relative references between them resolve as they do on the server.
 *
 * <p>Links are followed only to the same host. A link counts as a page when its address ends in
 * .html, .htm or .shtml, or when the server reports it as HTML. Linked pages are downloaded only
 * when asked for ({@link #download}).
 */
public final class RemoteSite {

    public enum Kind { HTML, CSS, JS }

    /** Largest file downloaded, so a huge or endless response cannot fill the disk. */
    static final int MAX_BYTES = 10 * 1024 * 1024;
    /** Most links checked per page with a HEAD request. */
    static final int MAX_LINK_CHECKS = 200;

    private static volatile File cacheRoot = canonical(new File(System.getProperty("java.io.tmpdir"), "LayoutLynx-web"));

    /** Canonical local path to the address it was downloaded from (after redirects). */
    private static final Map<String, URI> SOURCES = new ConcurrentHashMap<>();
    /** Page address as linked (no fragment) to its address after redirects. Only HTML pages are here. */
    private static final Map<URI, URI> PAGES = new ConcurrentHashMap<>();

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(15))
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    private static final String USER_AGENT = "Mozilla/5.0 (compatible; LayoutLynx)";

    private static final Pattern LINK_TAG = Pattern.compile("<link\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern HREF_ATTR = Pattern.compile("\\bhref\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern SCRIPT_SRC = Pattern.compile("<script\\b[^>]*\\ssrc\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern ANCHOR_HREF = Pattern.compile("<a\\s[^>]*?\\bhref\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern STYLE_BLOCK = Pattern.compile("<style\\b[^>]*>(.*?)</style\\s*>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern CSS_IMPORT = Pattern.compile(
            "@import\\s+(?:url\\s*\\(\\s*[\"']?([^\"')]+)[\"']?\\s*\\)|[\"']([^\"']+)[\"'])", Pattern.CASE_INSENSITIVE);
    private static final Pattern META_CHARSET = Pattern.compile("<meta[^>]+charset\\s*=\\s*[\"']?([\\w.:-]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_EXT = Pattern.compile("(?i).*\\.(html?|shtml)$");
    /** Addresses ending like these are never pages, so they are not checked with a request. */
    private static final Pattern NOT_PAGE_EXT = Pattern.compile("(?i).*\\.(css|js|mjs|json|xml|rss|atom|txt|md|pdf|zip|gz|tgz|"
            + "rar|7z|dmg|exe|msi|pkg|deb|rpm|apk|iso|png|jpe?g|gif|webp|avif|svg|ico|bmp|tiff?|mp[34]|m4a|wav|ogg|"
            + "webm|mov|avi|woff2?|ttf|otf|eot|docx?|xlsx?|pptx?|csv)$");

    private RemoteSite() { }

    // ---------------------------------------------------------------------------------------
    // Local copies
    // ---------------------------------------------------------------------------------------

    /** The folder holding all downloaded pages. */
    public static File cacheRoot() {
        return cacheRoot;
    }

    /** For tests: keep downloads in another folder and forget earlier ones. */
    static void setCacheRoot(File root) {
        cacheRoot = canonical(root);
        SOURCES.clear();
        PAGES.clear();
    }

    /** True if the file or folder is inside the download cache, that is, it is a copy of a web page or part of one. */
    public static boolean isMirror(File f) {
        return f != null && canonical(f).toPath().startsWith(cacheRoot.toPath())
                && !canonical(f).equals(cacheRoot);
    }

    /** True once the file has been downloaded in this session. */
    public static boolean isDownloaded(File f) {
        return f != null && f.isFile() && SOURCES.containsKey(canonical(f).getPath());
    }

    /** The address a downloaded file came from, or null. */
    public static URI sourceOf(File f) {
        if (f == null) return null;
        URI u = SOURCES.get(canonical(f).getPath());
        if (u != null) return u;
        // Known linked pages that are not downloaded yet
        for (URI page : PAGES.values()) {
            if (canonical(localFile(page, Kind.HTML)).equals(canonical(f))) return page;
        }
        return null;
    }

    /** What the file tree shows for a page: its path on the server, e.g. {@code /about/}. */
    public static String pageLabel(File f) {
        URI u = sourceOf(f);
        if (u == null) return f.getName();
        String path = u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : decode(u.getRawPath());
        return u.getRawQuery() != null ? path + "?" + u.getRawQuery() : path;
    }

    /** The local copy of an address. Folders ({@code /about/}) become {@code index.html}; a file gets the extension of its kind if it lacks one. */
    public static File localFile(URI uri, Kind kind) {
        URI u = uri.normalize();
        String host = u.getHost() == null ? "unknown" : u.getHost().toLowerCase(Locale.ROOT);
        String hostDir = u.getPort() >= 0 && u.getPort() != defaultPort(u.getScheme()) ? host + "_" + u.getPort() : host;
        File f = new File(new File(cacheRoot, u.getScheme().toLowerCase(Locale.ROOT)), hostDir);
        String path = u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath();
        String[] segments = path.split("/");
        for (int i = 0; i < segments.length; i++) {
            String seg = segments[i];
            if (seg.isEmpty() || seg.equals(".") || seg.equals("..")) continue;
            boolean last = i == segments.length - 1 && !path.endsWith("/");
            String name = safeName(decode(seg));
            if (last) name = withExtension(name, kind);
            f = new File(f, name);
        }
        if (path.endsWith("/")) f = new File(f, "index" + defaultExtension(kind));
        return f;
    }

    /** The address of a folder in the cache, ending in '/'. Null outside the cache. */
    static URI folderUri(File dir) {
        File d = canonical(dir);
        if (!d.toPath().startsWith(cacheRoot.toPath())) return null;
        java.nio.file.Path rel = cacheRoot.toPath().relativize(d.toPath());
        if (rel.getNameCount() < 2) return null;
        String scheme = rel.getName(0).toString();
        String hostDir = rel.getName(1).toString();
        String host = hostDir;
        int port = -1;
        int us = hostDir.lastIndexOf('_');
        if (us > 0 && hostDir.substring(us + 1).matches("\\d+")) {
            host = hostDir.substring(0, us);
            port = Integer.parseInt(hostDir.substring(us + 1));
        }
        StringBuilder path = new StringBuilder("/");
        for (int i = 2; i < rel.getNameCount(); i++) path.append(rel.getName(i)).append('/');
        try {
            return new URI(scheme, null, host, port, path.toString(), null, null);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    /**
     * The address a reference in a file of the cache points to, if it is on the same host, else
     * null. The fragment is dropped. {@code baseDir} is the folder of the referring file.
     */
    public static URI resolveSameHost(File baseDir, String href) {
        URI base = folderUri(baseDir);
        if (base == null) return null;
        return resolveSameHost(base, href);
    }

    static URI resolveSameHost(URI base, String href) {
        if (href == null) return null;
        String h = href.strip();
        if (h.isEmpty() || h.startsWith("#")) return null;
        if (h.matches("(?i)^(data|javascript|mailto|tel|blob|about):.*")) return null;
        try {
            URI ref = new URI(escape(h));
            URI u = base.resolve(ref);
            if (u.getScheme() == null || !u.getScheme().matches("(?i)https?")) return null;
            if (u.getHost() == null || !u.getHost().equalsIgnoreCase(base.getHost())) return null;
            if (effectivePort(u) != effectivePort(base)
                    && u.getScheme().equalsIgnoreCase(base.getScheme())) return null;
            return key(u);
        } catch (URISyntaxException | IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * The form of an address used to compare and look up pages: lower-case scheme and host, the
     * default port dropped, an empty path made "/", no fragment.
     */
    static URI key(URI u) {
        try {
            String scheme = u.getScheme().toLowerCase(Locale.ROOT);
            int port = u.getPort() == defaultPort(scheme) ? -1 : u.getPort();
            String path = u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath();
            String authority = u.getHost().toLowerCase(Locale.ROOT) + (port >= 0 ? ":" + port : "");
            return new URI(scheme + "://" + authority + path + (u.getRawQuery() != null ? "?" + u.getRawQuery() : ""))
                    .normalize();
        } catch (URISyntaxException | RuntimeException e) {
            return u;
        }
    }

    /**
     * Where a reference in a file of the cache is kept locally, or null if it is not on the same
     * host (or, for pages, not known to be a page). The file may not exist yet.
     */
    public static File resolve(File baseDir, String href, Kind kind) {
        URI u = resolveSameHost(baseDir, href);
        if (u == null) return null;
        if (kind == Kind.HTML) {
            URI page = PAGES.get(u);
            return page == null ? null : canonical(localFile(page, Kind.HTML));
        }
        return canonical(localFile(u, kind));
    }

    /** The same-host pages a downloaded page links to, in order, without itself. They may not be downloaded yet. */
    public static List<File> linkedPages(File page) {
        List<File> pages = new ArrayList<>();
        String html = readText(page);
        if (html == null) return pages;
        File self = canonical(page);
        Set<String> seen = new java.util.HashSet<>();
        for (String href : anchorHrefs(html)) {
            File f = resolve(page.getParentFile(), href, Kind.HTML);
            if (f != null && !f.equals(self) && seen.add(f.getPath())) pages.add(f);
        }
        return pages;
    }

    // ---------------------------------------------------------------------------------------
    // Downloading
    // ---------------------------------------------------------------------------------------

    /**
     * Downloads a page and the stylesheets (with their {@code @import}s) and scripts it uses from
     * the same host, and finds which of its same-host links are pages. Returns the local copy of
     * the page. With {@code refresh} false, stylesheets and scripts downloaded earlier in this
     * session are not downloaded again.
     *
     * @throws IOException if the page cannot be downloaded or is not HTML
     */
    public static File download(URI pageUri, boolean refresh, BooleanSupplier cancelled) throws IOException {
        URI requested = key(pageUri);
        Fetched page = fetch(requested);
        if (!page.isHtml() && !HTML_EXT.matcher(String.valueOf(page.uri.getPath())).matches()) {
            throw new IOException(requested + " is not an HTML page (" + (page.contentType == null
                    ? "no content type" : page.contentType) + ")");
        }
        URI finalUri = key(page.uri);
        File local = canonical(localFile(finalUri, Kind.HTML));
        write(local, page.body, finalUri);
        PAGES.put(requested, finalUri);
        PAGES.put(finalUri, finalUri);

        String html = new String(page.body, page.charset());
        File dir = local.getParentFile();
        Set<URI> visited = new java.util.HashSet<>();
        for (String href : stylesheetHrefs(html)) {
            if (cancelled.getAsBoolean()) throw new IOException("Cancelled");
            fetchStylesheet(resolveSameHost(dir, href), refresh, visited);
        }
        for (String css : styleBlocks(html)) {
            for (String imp : cssImports(css)) fetchStylesheet(resolveSameHost(dir, imp), refresh, visited);
        }
        for (String src : scriptSrcs(html)) {
            if (cancelled.getAsBoolean()) throw new IOException("Cancelled");
            URI u = resolveSameHost(dir, src);
            if (u != null) fetchAsset(u, Kind.JS, refresh);
        }
        findPages(finalUri, html, cancelled);
        return local;
    }

    /** Downloads a file of the cache again from its address. */
    public static void refresh(File f) throws IOException {
        URI u = SOURCES.get(canonical(f).getPath());
        if (u == null) return;
        Fetched got = fetch(u);
        write(canonical(f), got.body, u);
    }

    private static void fetchStylesheet(URI u, boolean refresh, Set<URI> visited) {
        if (u == null || !visited.add(u)) return;
        File f = fetchAsset(u, Kind.CSS, refresh);
        String css = f == null ? null : readText(f);
        if (css == null) return;
        for (String imp : cssImports(css)) fetchStylesheet(resolveSameHost(f.getParentFile(), imp), refresh, visited);
    }

    /** Downloads a stylesheet or script; returns its local copy, or null if it could not be downloaded. */
    private static File fetchAsset(URI u, Kind kind, boolean refresh) {
        File f = canonical(localFile(u, kind));
        if (!refresh && isDownloaded(f)) return f;
        try {
            Fetched got = fetch(u);
            write(f, got.body, u);
            return f;
        } catch (IOException e) {
            return null; // Best effort: the page still opens without it
        }
    }

    /** Records which same-host links of a page are pages: by extension, or by asking the server. */
    private static void findPages(URI pageUri, String html, BooleanSupplier cancelled) {
        Set<URI> toCheck = new LinkedHashSet<>();
        for (String href : anchorHrefs(html)) {
            URI u = resolveSameHost(pageUri, href);
            if (u == null || u.equals(pageUri) || PAGES.containsKey(u)) continue;
            String path = u.getPath() == null ? "" : u.getPath();
            if (HTML_EXT.matcher(path).matches()) PAGES.put(u, u);
            else if (!NOT_PAGE_EXT.matcher(path).matches() && toCheck.size() < MAX_LINK_CHECKS) toCheck.add(u);
        }
        if (toCheck.isEmpty()) return;
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(8, toCheck.size()), r -> {
            Thread t = new Thread(r, "LayoutLynx-link-check");
            t.setDaemon(true);
            return t;
        });
        try {
            List<Future<?>> jobs = new ArrayList<>();
            for (URI u : toCheck) {
                jobs.add(pool.submit(() -> {
                    if (cancelled.getAsBoolean()) return;
                    URI page = htmlAt(u);
                    if (page != null) PAGES.put(u, page);
                }));
            }
            for (Future<?> job : jobs) {
                try {
                    job.get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (java.util.concurrent.ExecutionException e) {
                    // That link is left out
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** The address after redirects if the server says it is HTML, else null. */
    static URI htmlAt(URI u) {
        for (String method : new String[] {"HEAD", "GET"}) {
            try {
                HttpRequest req = HttpRequest.newBuilder(u).timeout(REQUEST_TIMEOUT)
                        .header("User-Agent", USER_AGENT).header("Accept", "text/html,*/*;q=0.5")
                        .method(method, HttpRequest.BodyPublishers.noBody()).build();
                HttpResponse<InputStream> resp = CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
                resp.body().close();
                int status = resp.statusCode();
                // Some servers refuse HEAD; ask again with GET (the body is not read)
                if (method.equals("HEAD") && (status == 405 || status == 501 || status == 403)) continue;
                if (status < 200 || status >= 300) return null;
                String type = resp.headers().firstValue("Content-Type").orElse("");
                return isHtmlType(type) && sameHost(resp.uri(), u) ? key(resp.uri()) : null;
            } catch (IOException | IllegalArgumentException e) {
                if (method.equals("GET")) return null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return null;
    }

    private record Fetched(URI uri, byte[] body, String contentType) {
        boolean isHtml() {
            return contentType != null && isHtmlType(contentType);
        }

        Charset charset() {
            Charset cs = charsetOf(contentType);
            if (cs == null) {
                Matcher m = META_CHARSET.matcher(new String(body, 0, Math.min(body.length, 4096), StandardCharsets.ISO_8859_1));
                if (m.find()) {
                    try {
                        cs = Charset.forName(m.group(1));
                    } catch (IllegalArgumentException e) {
                        cs = null;
                    }
                }
            }
            return cs != null ? cs : StandardCharsets.UTF_8;
        }
    }

    private static Fetched fetch(URI u) throws IOException {
        HttpRequest req = HttpRequest.newBuilder(u).timeout(REQUEST_TIMEOUT)
                .header("User-Agent", USER_AGENT).GET().build();
        HttpResponse<InputStream> resp;
        try {
            resp = CLIENT.send(req, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Cancelled", e);
        } catch (IllegalArgumentException e) {
            throw new IOException("Bad address: " + u, e);
        }
        try (InputStream in = resp.body()) {
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                throw new IOException("HTTP " + resp.statusCode() + " for " + u);
            }
            byte[] body = in.readNBytes(MAX_BYTES + 1);
            if (body.length > MAX_BYTES) throw new IOException(u + " is larger than " + (MAX_BYTES >> 20) + " MB");
            return new Fetched(resp.uri(), body, resp.headers().firstValue("Content-Type").orElse(null));
        }
    }

    private static void write(File f, byte[] body, URI source) throws IOException {
        File dir = f.getParentFile();
        // A folder in the way of a file, or a file in the way of a folder, cannot both be kept
        if (f.isDirectory()) throw new IOException("Cannot save " + source + ": " + f + " is a folder");
        Files.createDirectories(dir.toPath());
        Files.write(f.toPath(), body);
        SOURCES.put(canonical(f).getPath(), source);
    }

    // ---------------------------------------------------------------------------------------
    // Parsing
    // ---------------------------------------------------------------------------------------

    static List<String> stylesheetHrefs(String html) {
        List<String> out = new ArrayList<>();
        Matcher m = LINK_TAG.matcher(html);
        while (m.find()) {
            String tag = m.group().toLowerCase(Locale.ROOT);
            if (!tag.contains("stylesheet") && !tag.contains("text/css")) continue;
            Matcher h = HREF_ATTR.matcher(m.group());
            if (h.find()) out.add(h.group(1));
        }
        return out;
    }

    static List<String> scriptSrcs(String html) {
        return all(SCRIPT_SRC, html);
    }

    static List<String> anchorHrefs(String html) {
        return all(ANCHOR_HREF, html);
    }

    static List<String> styleBlocks(String html) {
        return all(STYLE_BLOCK, html);
    }

    static List<String> cssImports(String css) {
        List<String> out = new ArrayList<>();
        Matcher m = CSS_IMPORT.matcher(css);
        while (m.find()) out.add(m.group(1) != null ? m.group(1) : m.group(2));
        return out;
    }

    private static List<String> all(Pattern p, String text) {
        List<String> out = new ArrayList<>();
        Matcher m = p.matcher(text);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    // ---------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------

    /**
     * Reads a user's address: adds https:// when no scheme is given. Returns null unless it is
     * an http or https address with a host.
     */
    public static URI parseUserUrl(String text) {
        if (text == null) return null;
        String t = text.strip();
        if (t.isEmpty()) return null;
        if (!t.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) t = "https://" + t;
        try {
            URI u = new URI(escape(t));
            if (u.getScheme() == null || !u.getScheme().matches("(?i)https?") || u.getHost() == null) return null;
            if (u.getRawPath() == null || u.getRawPath().isEmpty()) u = u.resolve("/");
            return u;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    static boolean isHtmlType(String contentType) {
        String t = contentType.toLowerCase(Locale.ROOT).strip();
        return t.startsWith("text/html") || t.startsWith("application/xhtml+xml");
    }

    private static Charset charsetOf(String contentType) {
        if (contentType == null) return null;
        Matcher m = Pattern.compile("(?i)charset\\s*=\\s*\"?([\\w.:-]+)").matcher(contentType);
        if (!m.find()) return null;
        try {
            return Charset.forName(m.group(1));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean sameHost(URI a, URI b) {
        return a.getHost() != null && a.getHost().equalsIgnoreCase(b.getHost());
    }

    private static int defaultPort(String scheme) {
        return "https".equalsIgnoreCase(scheme) ? 443 : "http".equalsIgnoreCase(scheme) ? 80 : -1;
    }

    private static int effectivePort(URI u) {
        return u.getPort() >= 0 ? u.getPort() : defaultPort(u.getScheme());
    }

    /** Percent-encodes characters that browsers accept in addresses but {@link URI} does not, such as spaces. */
    private static String escape(String s) {
        StringBuilder sb = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            if (c <= 0x20 || c >= 0x7f || "\"<>\\^`{|}".indexOf(c) >= 0) sb.append(String.format("%%%02X", c));
            else sb.append((char) c);
        }
        return sb.toString();
    }

    private static String decode(String s) {
        try {
            return java.net.URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return s;
        }
    }

    private static String safeName(String name) {
        String n = name.replaceAll("[<>:\"\\\\|?*\\x00-\\x1f]", "_");
        return n.isEmpty() ? "_" : n;
    }

    private static String withExtension(String name, Kind kind) {
        String lower = name.toLowerCase(Locale.ROOT);
        return switch (kind) {
            case HTML -> HTML_EXT.matcher(lower).matches() ? name : name + ".html";
            case CSS -> lower.endsWith(".css") ? name : name + ".css";
            case JS -> lower.endsWith(".js") || lower.endsWith(".mjs") ? name : name + ".js";
        };
    }

    private static String defaultExtension(Kind kind) {
        return switch (kind) {
            case HTML -> ".html";
            case CSS -> ".css";
            case JS -> ".js";
        };
    }

    private static String readText(File f) {
        try {
            byte[] bytes = Files.readAllBytes(f.toPath());
            Fetched asIf = new Fetched(f.toURI(), bytes, null);
            return new String(bytes, asIf.charset());
        } catch (IOException e) {
            return null;
        }
    }

    private static File canonical(File f) {
        try {
            return f.getCanonicalFile();
        } catch (IOException e) {
            return f.getAbsoluteFile();
        }
    }
}
