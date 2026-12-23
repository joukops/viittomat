package com.viittomat.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Words found in Pikahaku ("seen") and words bookmarked there ("lisaa") wait here until the full app opens.
 * The page (viittomat.com) reads &seen= and &lisaa= from the launch URL: seen -> Katsotut sanat, lisaa -> the active list.
 * An Android app can't write the browser's localStorage, so the URL is the only way over.
 */
final class Handover {
    private static final String PREFS = "pikahaku", SEEN = "seen", ADD = "lisaa";
    private static final int MAX = 100;

    private static SharedPreferences sp(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private static List<String> get(Context c, String key) {
        List<String> l = new ArrayList<>(Arrays.asList(sp(c).getString(key, "").split("\\|")));
        l.remove("");
        return l;
    }

    private static void put(Context c, String key, String w, boolean add) {
        List<String> l = get(c, key);
        l.remove(w);
        if (add) l.add(w);
        while (l.size() > MAX) l.remove(0);
        sp(c).edit().putString(key, TextUtils.join("|", l)).apply();
    }

    static void seen(Context c, String w) { put(c, SEEN, w, true); }

    static boolean marked(Context c, String w) { return get(c, ADD).contains(w); }

    /** Bookmark tap in Pikahaku: on -> waits for the app, off -> taken back before it was handed over. */
    static void mark(Context c, String w, boolean on) { put(c, ADD, w, on); }

    static int markedCount(Context c) { return get(c, ADD).size(); }

    /** Adds &seen= and &lisaa= to a viittomat.com URL and empties both stores (the app is opening with them). */
    static Uri attach(Context c, Uri u) {
        if (u == null || !"viittomat.com".equals(u.getHost())) return u;
        Uri.Builder b = u.buildUpon();
        List<String> s = get(c, SEEN), a = get(c, ADD);
        if (!s.isEmpty() && u.getQueryParameter(SEEN) == null) b.appendQueryParameter(SEEN, TextUtils.join("|", s));
        if (!a.isEmpty() && u.getQueryParameter(ADD) == null) b.appendQueryParameter(ADD, TextUtils.join("|", a));
        sp(c).edit().remove(SEEN).remove(ADD).apply();
        return b.build();
    }
}
