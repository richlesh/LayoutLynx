/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.html;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntConsumer;

/** Checks that http and https links answer. */
public final class LinkChecker {

    private LinkChecker() {}

    private static HttpClient client() {
        return HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(8)).build();
    }

    /** Returns null when the URL answers with a success status, or a short description of the problem. */
    public static String check(HttpClient client, String url) {
        URI uri;
        try {
            uri = URI.create(url.startsWith("//") ? "https:" + url : url);
        } catch (IllegalArgumentException e) {
            return "Malformed URL";
        }
        try {
            int status = send(client, uri, "HEAD");
            // Some servers refuse HEAD, so ask again with GET before calling the link broken
            if (status == 405 || status == 403 || status == 501 || status == 400) status = send(client, uri, "GET");
            return status >= 400 ? "HTTP " + status : null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "Cancelled";
        } catch (IOException | RuntimeException e) {
            String m = e.getMessage();
            return "Could not connect" + (m == null || m.isBlank() ? "" : " (" + m + ")");
        }
    }

    private static int send(HttpClient client, URI uri, String method) throws IOException, InterruptedException {
        HttpRequest.Builder b = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                .header("User-Agent", "LayoutLynx link checker");
        HttpRequest request = method.equals("HEAD") ? b.method("HEAD", HttpRequest.BodyPublishers.noBody()).build()
                : b.GET().build();
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    /**
     * Checks every remote link in {@code links}. Each distinct URL is requested once. Runs on the
     * calling thread, with a few requests at a time; {@code progress} receives the count finished.
     */
    public static List<HtmlChecks.Issue> checkAll(List<HtmlChecks.Link> links, AtomicBoolean cancelled, IntConsumer progress) {
        Map<String, List<HtmlChecks.Link>> byUrl = new LinkedHashMap<>();
        for (HtmlChecks.Link l : links) if (HtmlChecks.isRemote(l.url())) byUrl.computeIfAbsent(l.url(), k -> new ArrayList<>()).add(l);
        HttpClient client = client();
        ExecutorService pool = Executors.newFixedThreadPool(6);
        Map<String, Future<String>> futures = new LinkedHashMap<>();
        for (String url : byUrl.keySet()) futures.put(url, pool.submit(() -> cancelled.get() ? "Cancelled" : check(client, url)));
        List<HtmlChecks.Issue> issues = new ArrayList<>();
        int done = 0;
        for (Map.Entry<String, Future<String>> e : futures.entrySet()) {
            String problem;
            try {
                problem = e.getValue().get();
            } catch (Exception ex) {
                problem = "Check failed";
            }
            progress.accept(++done);
            if (problem != null && !cancelled.get()) {
                for (HtmlChecks.Link l : byUrl.get(e.getKey())) issues.add(new HtmlChecks.Issue(l.offset(), problem + ": " + l.url()));
            }
        }
        pool.shutdownNow();
        issues.sort((a, b) -> Integer.compare(a.offset(), b.offset()));
        return issues;
    }

    public static int remoteCount(List<HtmlChecks.Link> links) {
        java.util.Set<String> urls = new java.util.HashSet<>();
        for (HtmlChecks.Link l : links) if (HtmlChecks.isRemote(l.url())) urls.add(l.url());
        return urls.size();
    }

    static HttpClient newClient() {
        return client();
    }
}
