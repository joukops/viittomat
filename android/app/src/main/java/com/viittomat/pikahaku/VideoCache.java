package com.viittomat.pikahaku;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Jouko 12-19: a video seen a minute ago took long to start again, because MediaPlayer streamed it from the
 * network every time (new TLS connection, no cache). The videos are small (median ~60 KB), so they are
 * downloaded once into the app's cache (keep-alive connection shared with the word list) and played from the file.
 */
final class VideoCache {
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final java.util.Set<String> CHECKED = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private static final long MAX = 50L * 1024 * 1024;

    interface Done { void file(File f); }

    static File dir(Context c) { File d = new File(c.getCacheDir(), "video"); d.mkdirs(); return d; }

    private static File fileFor(Context c, String url) { return new File(dir(c), url.substring(url.lastIndexOf('/') + 1)); }

    /** The cached file at once if there is one, else after the download (null on failure). Callback on the main thread. */
    static void get(Context c, String url, Done done) {
        File f = fileFor(c, url);
        if (f.length() > 0) { f.setLastModified(System.currentTimeMillis()); done.file(f); return; }
        POOL.execute(() -> { File r = download(f, url); MAIN.post(() -> done.file(r)); });
    }

    /** The cached file, or null. A hit is re-checked once per run (size from a HEAD request): the site sometimes re-encodes a video under the same name. */
    static File cached(Context c, String url) {
        File f = fileFor(c, url);
        if (f.length() == 0) return null;
        f.setLastModified(System.currentTimeMillis());
        if (CHECKED.add(url)) POOL.execute(() -> {
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
                h.setRequestMethod("HEAD"); h.setConnectTimeout(8000); h.setReadTimeout(8000);
                long len = h.getResponseCode() == 200 ? h.getContentLengthLong() : -1;
                if (len > 0 && len != f.length()) f.delete();
            } catch (Exception ignored) { }
        });
        return f;
    }

    /** Fetch in the background so swiping to the word's other videos is instant. */
    static void prefetch(Context c, String url) {
        File f = fileFor(c, url);
        if (f.length() == 0) POOL.execute(() -> download(f, url));
    }

    private static synchronized File done(File f) { return f.length() > 0 ? f : null; }

    private static File download(File f, String url) {
        if (f.length() > 0) return f;
        File tmp = new File(f.getPath() + "." + Thread.currentThread().getId() + ".part");
        try {
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            h.setConnectTimeout(8000); h.setReadTimeout(15000);
            if (h.getResponseCode() != 200) return null;
            try (InputStream in = h.getInputStream(); FileOutputStream o = new FileOutputStream(tmp)) {
                byte[] b = new byte[32768]; int n;
                while ((n = in.read(b)) > 0) o.write(b, 0, n);
            }
            long len = h.getContentLengthLong();
            if (len > 0 && tmp.length() != len) { tmp.delete(); return null; }
            if (!tmp.renameTo(f) && f.length() == 0) return null;
            trim(f.getParentFile());
            return done(f);
        } catch (Exception e) {
            tmp.delete();
            return null;
        }
    }

    private static void trim(File d) {
        File[] fs = d.listFiles(); if (fs == null) return;
        long sum = 0; for (File x : fs) sum += x.length();
        if (sum <= MAX) return;
        Arrays.sort(fs, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (File x : fs) { if (sum <= MAX * 3 / 4) break; sum -= x.length(); x.delete(); }
    }
}
