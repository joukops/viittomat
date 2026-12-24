package com.viittomat.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Pikahaku's full-screen video (Jouko 23.12.: like in the app). Turns with the phone, system bars hidden.
 * Swipe up/down = next/previous video (the same direction as the card's list), tap = pause/play, × or Back = back to the card.
 */
public class FullscreenActivity extends Activity {
    private String[] src, emb, mean, cred;
    private boolean[] d2;
    private android.content.SharedPreferences prefs;
    private Button angle;
    private int i;
    private FrameLayout root;
    private TextureView tv;
    private Surface surface;
    private MediaPlayer mp;
    private WebView web;
    private TextView label;
    private int vw, vh;

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        src = getIntent().getStringArrayExtra("src"); emb = getIntent().getStringArrayExtra("emb");
        mean = getIntent().getStringArrayExtra("mean"); cred = getIntent().getStringArrayExtra("cred");
        d2 = getIntent().getBooleanArrayExtra("d2"); if (d2 == null) d2 = new boolean[src == null ? 0 : src.length];
        prefs = getSharedPreferences("pikahaku", MODE_PRIVATE);
        i = b != null ? b.getInt("i") : getIntent().getIntExtra("i", 0);
        if (src == null || src.length == 0) { finish(); return; }
        root = new FrameLayout(this); root.setBackgroundColor(Color.BLACK);
        tv = new TextureView(this);
        tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { surface = new Surface(st); show(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {}
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { release(); if (surface != null) surface.release(); surface = null; return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
        });
        root.addView(tv, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        View touch = new View(this);
        GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent e, float vx, float vy) {
                if (Math.abs(vy) > Math.abs(vx)) { step(vy < 0 ? 1 : -1); return true; }
                step(vx < 0 ? 1 : -1); return true;
            }
            @Override public boolean onSingleTapUp(MotionEvent e) { if (mp != null) try { if (mp.isPlaying()) mp.pause(); else mp.start(); } catch (Exception ignored) {} return true; }
        });
        touch.setOnTouchListener((v, e) -> gd.onTouchEvent(e));
        root.addView(touch, new FrameLayout.LayoutParams(-1, -1));
        label = new TextView(this); label.setTextColor(Color.WHITE); label.setTextSize(18); label.setGravity(Gravity.CENTER);
        label.setShadowLayer(6, 0, 0, Color.BLACK); label.setPadding(dp(16), dp(8), dp(16), dp(16));
        root.addView(label, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        Button x = new Button(this); x.setText("×"); x.setTextSize(24); x.setTextColor(Color.WHITE); x.setAllCaps(false);
        x.setContentDescription("Sulje koko näyttö"); x.setPadding(0, 0, 0, 0); x.setMinWidth(0); x.setMinimumWidth(0); x.setMinHeight(0); x.setMinimumHeight(0);
        GradientDrawable g = new GradientDrawable(); g.setColor(0x73000000); g.setCornerRadius(dp(24)); x.setBackground(g); x.setStateListAnimator(null);
        x.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams xl = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END); xl.setMargins(0, dp(16), dp(16), 0);
        root.addView(x, xl);
        // angle button for Signbank two-angle clips (portrait only; landscape shows the whole clip, like the app)
        angle = new Button(this); angle.setAllCaps(false); angle.setTextColor(Color.WHITE); angle.setTextSize(14); angle.setTypeface(null, android.graphics.Typeface.BOLD); QuickActivity.angleIcon(angle, this);
        GradientDrawable ag = new GradientDrawable(); ag.setColor(0x8c000000); ag.setCornerRadius(dp(18)); angle.setBackground(ag); angle.setStateListAnimator(null);
        angle.setPadding(dp(14), 0, dp(14), 0); angle.setMinWidth(0); angle.setMinimumWidth(0); angle.setMinHeight(0); angle.setMinimumHeight(0);
        angle.setOnClickListener(v -> { prefs.edit().putInt("sbview", (prefs.getInt("sbview", 0) + 1) % 3).apply(); fit(); });
        FrameLayout.LayoutParams al = new FrameLayout.LayoutParams(-2, dp(40), Gravity.TOP | Gravity.START); al.setMargins(dp(16), dp(20), 0, 0);
        root.addView(angle, al);
        setContentView(root);
        hideBars();
    }

    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putInt("i", i); }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) hideBars(); }

    private void hideBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) { c.hide(WindowInsets.Type.systemBars()); c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    private void step(int d) { if (src.length < 2) return; i = (i + d + src.length) % src.length; show(); }

    private void show() {
        release();
        vw = vh = 0;
        if (web != null) { root.removeView(web); web.destroy(); web = null; }
        label.setText(mean[i] + (cred[i] == null || cred[i].isEmpty() ? "" : "  ·  " + cred[i]) + (src.length > 1 ? "\n" + (i + 1) + " / " + src.length + "  ·  pyyhkäise" : ""));
        fit();
        if (emb[i] != null) {
            web = new WebView(this);
            WebSettings ws = web.getSettings();
            ws.setJavaScriptEnabled(true); ws.setDomStorageEnabled(true); ws.setMediaPlaybackRequiresUserGesture(false);
            web.setBackgroundColor(Color.BLACK); web.setWebViewClient(new WebViewClient());
            root.addView(web, 1, new FrameLayout.LayoutParams(-1, -1));
            web.loadDataWithBaseURL(QuickActivity.SITE, QuickActivity.embedHtml(emb[i]), "text/html", "UTF-8", null);
            return;
        }
        if (surface == null) return;
        String url = QuickActivity.SITE + src[i];
        MediaPlayer p = new MediaPlayer(); mp = p;
        try {
            java.io.File f = VideoCache.cached(this, url);
            if (f != null) p.setDataSource(f.getPath()); else p.setDataSource(this, Uri.parse(url));
            p.setSurface(surface); p.setLooping(true); p.setVolume(0f, 0f);
            p.setOnPreparedListener(x -> { if (x != mp) return; vw = x.getVideoWidth(); vh = x.getVideoHeight(); fit(); x.start(); });
            p.setOnVideoSizeChangedListener((x, a, b) -> { if (x == mp) { vw = a; vh = b; fit(); } });
            p.prepareAsync();
        } catch (Exception ignored) {}
    }

    /** Whole video in view (letterbox), the same side crop as the card except Signbank. */
    private void fit() {
        boolean land = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        boolean two = d2[i] && emb[i] == null;
        angle.setVisibility(two && !land ? View.VISIBLE : View.GONE);
        int view = land ? 2 : prefs.getInt("sbview", 0);
        angle.setText(QuickActivity.ANGLE_BTN[view]);
        float crop = cred[i] != null && cred[i].toLowerCase().contains("signbank") ? 0f : QuickActivity.CROP;
        if (QuickActivity.fitView(tv, QuickActivity.region(two, crop, view), vw, vh, root.getWidth(), root.getHeight()) == null && vw > 0) root.post(this::fit);
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration c) { super.onConfigurationChanged(c); root.post(this::fit); }

    private void release() { if (mp != null) { try { mp.release(); } catch (Exception ignored) {} mp = null; } }

    @Override protected void onPause() { super.onPause(); if (mp != null) try { mp.pause(); } catch (Exception ignored) {} }

    @Override protected void onResume() { super.onResume(); if (mp != null) try { mp.start(); } catch (Exception ignored) {} }

    @Override protected void onDestroy() { release(); if (web != null) web.destroy(); super.onDestroy(); }
}
