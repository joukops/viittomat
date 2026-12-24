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
        Uri r = build(c, u);
        if (r != u) sent(c, r);
        return r;
    }

    /** The URL with the waiting words added; the stores are left as they are. */
    static Uri build(Context c, Uri u) {
        if (u == null || !"viittomat.com".equals(u.getHost())) return u;
        List<String> s = get(c, SEEN), a = get(c, ADD);
        boolean addS = !s.isEmpty() && u.getQueryParameter(SEEN) == null, addA = !a.isEmpty() && u.getQueryParameter(ADD) == null;
        if (!addS && !addA) return u;
        Uri.Builder b = u.buildUpon();
        if (addS) b.appendQueryParameter(SEEN, TextUtils.join("|", s));
        if (addA) b.appendQueryParameter(ADD, TextUtils.join("|", a));
        return b.build();
    }

    /** Removes only the words that this URL really carried (a word bookmarked meanwhile keeps waiting). */
    static void sent(Context c, Uri u) {
        drop(c, SEEN, u.getQueryParameter(SEEN));
        drop(c, ADD, u.getQueryParameter(ADD));
    }

    private static void drop(Context c, String key, String carried) {
        if (carried == null || carried.isEmpty()) return;
        for (String w : carried.split("\\|")) put(c, key, w, false);
    }

    /**
     * Adds ?vkfree=<free MB on the data partition>. The page (pwa_patch, block dllow) holds back the automatic download when
     * space is low, because Chrome deletes saved site files under about 2 GB free; a web page can't measure free space.
     */
    static Uri withFree(Context c, Uri u) {
        if (u == null || !"viittomat.com".equals(u.getHost()) || u.getQueryParameter("vkfree") != null) return u;
        try {
            long mb = new android.os.StatFs(c.getFilesDir().getPath()).getAvailableBytes() / (1024L * 1024L);
            return u.buildUpon().appendQueryParameter("vkfree", String.valueOf(mb)).build();
        } catch (Exception e) { return u; }
    }
}
