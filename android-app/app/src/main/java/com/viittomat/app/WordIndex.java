package com.viittomat.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Word list from viittomat.com/pikahaku.json (copy in the app for the first start; refreshed in the background each time). */
final class WordIndex {
    static final class Vid { String src, embed, meaning, credit; boolean d2; }  // d2 = Signbank two-angle clip (front left, side right)  // src = mp4 on viittomat.com, embed = Suvi (Vimeo) / SignWiki (YouTube) player URL
    static final class Entry { String word, label; final List<Vid> vids = new ArrayList<>(); }

    private static volatile Map<String, Entry> words = new HashMap<>();
    private static volatile Map<String, String> alias = new HashMap<>();
    private static final Locale FI = new Locale("fi");
    /** Run on the main thread after a fresh list arrives. */
    static volatile Runnable onFresh;
    /** Newest Viittomat app versionCode offered on viittomat.com (pikahaku.json "app"); 0 = unknown. */
    static volatile int app = 0;

    static void load(Context c) {
        File f = new File(c.getFilesDir(), "pikahaku.json");
        try {
            InputStream in = f.exists() ? new java.io.FileInputStream(f) : c.getAssets().open("pikahaku.json");
            parse(read(in));
        } catch (Exception e) {
            try { parse(read(c.getAssets().open("pikahaku.json"))); } catch (Exception ignored) {}
        }
        new Thread(() -> {
            try {
                HttpURLConnection h = (HttpURLConnection) new URL("https://viittomat.com/pikahaku.json").openConnection();
                h.setConnectTimeout(8000); h.setReadTimeout(15000);
                if (h.getResponseCode() != 200) return;
                String s = read(h.getInputStream());
                parse(s);
                Runnable r = onFresh; if (r != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(r);
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(s.getBytes(StandardCharsets.UTF_8)); }
            } catch (Exception ignored) {}
        }).start();
    }

    private static String read(InputStream in) throws Exception {
        try (InputStream i = in) {
            ByteArrayOutputStream b = new ByteArrayOutputStream(); byte[] buf = new byte[16384]; int n;
            while ((n = i.read(buf)) > 0) b.write(buf, 0, n);
            return b.toString("UTF-8");
        }
    }

    private static void parse(String s) throws Exception {
        JSONObject o = new JSONObject(s);
        Map<String, Entry> w = new HashMap<>();
        JSONArray a = o.getJSONArray("words");
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i);
            Entry e = new Entry(); e.word = x.getString("w"); e.label = x.optString("l", e.word);
            JSONArray vs = x.optJSONArray("vs");
            if (vs != null) for (int j = 0; j < vs.length(); j++) {
                JSONObject y = vs.getJSONObject(j); Vid v = new Vid();
                v.src = y.has("v") ? y.getString("v") : null; v.embed = y.has("e") ? y.getString("e") : null; if (v.src == null && v.embed == null) continue; v.meaning = y.optString("m", ""); v.credit = y.optString("c", ""); v.d2 = y.optInt("d", 0) == 1; e.vids.add(v);
            }
            w.put(norm(e.word), e);
        }
        Map<String, String> al = new HashMap<>();
        JSONObject ao = o.optJSONObject("alias");
        if (ao != null) for (java.util.Iterator<String> it = ao.keys(); it.hasNext(); ) { String k = it.next(); al.put(norm(k), norm(ao.getString(k))); }
        words = w; alias = al; app = o.optInt("app", 0);
    }

    static String norm(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s.toLowerCase(FI), Normalizer.Form.NFC).replaceAll("[.,!?]", "").replaceAll("\\s+", " ").trim();
    }

    private static Entry find(String t) {
        if (t.isEmpty()) return null;
        Entry e = words.get(t);
        if (e != null) return e;
        String a = alias.get(t);
        return a != null ? words.get(a) : null;
    }

    /** Finnish inflection: "koiran", "koirat" -> koira (longest word the speech starts with, at most 3 letters more). */
    private static Entry stem(String t) {
        Entry best = null; int bl = 0;
        for (Map.Entry<String, Entry> m : words.entrySet()) {
            String k = m.getKey();
            if (k.length() >= 3 && k.length() > bl && t.length() - k.length() <= 3 && t.startsWith(k)) { best = m.getValue(); bl = k.length(); }
        }
        return best;
    }

    /** Typing in Pikahaku: words (and other names for them) that start with the typed letters, shortest first. */
    static List<Entry> suggest(String typed, int max) {
        String t = norm(typed); List<Entry> out = new ArrayList<>();
        if (t.isEmpty()) return out;
        List<String> keys = new ArrayList<>();
        for (String k : words.keySet()) if (k.startsWith(t)) keys.add(k);
        for (Map.Entry<String, String> a : alias.entrySet()) if (a.getKey().startsWith(t) && !keys.contains(a.getValue())) keys.add(a.getValue());
        java.util.Collections.sort(keys, (a, b) -> a.length() != b.length() ? a.length() - b.length() : java.text.Collator.getInstance(FI).compare(a, b));
        for (String k : keys) { Entry e = words.get(k); if (e != null && !out.contains(e)) out.add(e); if (out.size() >= max) break; }
        return out;
    }

    /** Typed search (Enter): exact word or other name, then inflected form. */
    static Entry lookup(String typed) { String t = norm(typed); Entry e = find(t); return e != null ? e : stem(t); }

    /** Best dictionary word for the recogniser's alternatives: whole phrase, single words, then inflected forms. */
    static Entry match(List<String> alts) {
        for (String s : alts) { Entry e = find(norm(s)); if (e != null) return e; }
        for (String s : alts) for (String p : norm(s).split(" ")) { Entry e = find(p); if (e != null) return e; }
        for (String s : alts) { String t = norm(s); Entry e = stem(t); if (e != null) return e; for (String p : t.split(" ")) { e = stem(p); if (e != null) return e; } }
        return null;
    }
}
