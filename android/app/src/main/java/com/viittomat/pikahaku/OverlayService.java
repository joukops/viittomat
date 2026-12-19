package com.viittomat.pikahaku;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.MediaPlayer;
import android.view.Surface;
import android.view.TextureView;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/** The floating window over the Home screen: listens at once, plays the spoken word's videos (swipe or arrows for the others). */
public class OverlayService extends Service {
    static final String LISTEN = "listen", STOP = "stop";
    private static final String SITE = "https://viittomat.com/";
    private static final int INK = 0xff1d2140, SOFT = 0xff6b6280, ACC = 0xffd9572b, LIVE = 0xffd93025, PINK = 0xffffd6de;

    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private WindowManager.LayoutParams lp;
    private LinearLayout root;
    private FrameLayout frame;
    private TextView status, count, mean, credit;
    // TextureView (not VideoView): a SurfaceView ignores the window's clipping, so cropped videos spilled outside it
    private TextureView video;
    private MediaPlayer mp;
    private Surface surface;
    private String pending;
    private WebView web;  // Suvi (Vimeo) and SignWiki (YouTube) players, page origin viittomat.com like on the site
    private FrameLayout vbox;
    private Button mic, open, prev, next, upd;
    private SpeechRecognizer sr;
    private boolean listening;
    private WordIndex.Entry cur;
    private int vi, boxW;
    private float crop;
    /** Same side crop as the word page in the app (default 10 % each side); Signbank videos (two camera angles) are never cropped. */
    private static final float CROP = 0.1f;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        WordIndex.onFresh = this::checkUpdate;
        WordIndex.load(this);  // cached list now, fresh list from viittomat.com in the background
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && STOP.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        foreground();
        if (root == null) build();
        listen();
        return START_NOT_STICKY;
    }

    private void foreground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("pikahaku", "Viittomat Pikahaku", NotificationManager.IMPORTANCE_MIN));
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, OverlayService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "pikahaku").setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Viittomat Pikahaku on auki · Versio " + BuildConfig.VERSION_NAME + " · " + BuildConfig.BUILD_DATE).setContentText("Napauta, niin ikkuna sulkeutuu").setContentIntent(stop).setOngoing(true).build();
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        else startForeground(1, n);
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable round(int color, float r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(r)); return g; }

    private Button button(String text, int bg, int fg, float size) {
        Button b = new Button(this); b.setText(text); b.setAllCaps(false); b.setTextSize(size); b.setTextColor(fg);
        b.setTypeface(null, Typeface.BOLD); b.setBackground(round(bg, 28)); b.setPadding(dp(10), 0, dp(10), 0); b.setStateListAnimator(null);
        return b;
    }

    private void build() {
        int sw = getResources().getDisplayMetrics().widthPixels, w = Math.min(sw - dp(28), dp(480));
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(8), dp(6), dp(8), dp(10));
        GradientDrawable card = round(Color.WHITE, 22); card.setStroke(Math.max(1, dp(1)), 0x241d2140);  // thin, quiet frame
        root.setBackground(card);
        root.setElevation(dp(10));
        frame = new FrameLayout(this); frame.setPadding(dp(10), dp(6), dp(10), dp(16)); frame.setClipToPadding(false);
        frame.addView(root, new FrameLayout.LayoutParams(-1, -2));

        drag(root);  // drag the window by any free spot (not the video or a button)

        // video, 16:9, swipe = other videos, tap = pause/play
        vbox = new FrameLayout(this);
        vbox.setBackground(round(Color.BLACK, 14));
        vbox.setClipToOutline(true);
        video = new TextureView(this);
        video.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w1, int h1) { surface = new Surface(st); if (pending != null) start(pending); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w1, int h1) { if (mp != null) fit(mp.getVideoWidth(), mp.getVideoHeight()); }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { release(); if (surface != null) surface.release(); surface = null; return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
        });
        vbox.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        View touch = new View(this);
        GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (Math.abs(vx) > Math.abs(vy)) { step(vx < 0 ? 1 : -1); return true; } return false; }
            @Override public boolean onSingleTapUp(MotionEvent e) { if (mp != null) { try { if (mp.isPlaying()) mp.pause(); else mp.start(); } catch (Exception ignored) {} } return true; }
        });
        touch.setOnTouchListener((v, e) -> gd.onTouchEvent(e));
        vbox.addView(touch, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, (w - dp(16)) * 9 / 16);
        vlp.topMargin = dp(2);
        root.addView(vbox, vlp);
        boxW = w - dp(16);

        // ‹ 1 / 3 ›  + meaning and credit
        LinearLayout nav = new LinearLayout(this); nav.setGravity(Gravity.CENTER_VERTICAL);
        prev = button("‹", 0x00000000, INK, 30); next = button("›", 0x00000000, INK, 30);
        prev.setOnClickListener(v -> step(-1)); next.setOnClickListener(v -> step(1));
        count = new TextView(this); count.setTextSize(15); count.setTextColor(SOFT); count.setGravity(Gravity.CENTER);
        nav.addView(prev, new LinearLayout.LayoutParams(dp(56), dp(44)));
        nav.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(next, new LinearLayout.LayoutParams(dp(56), dp(44)));
        root.addView(nav);
        // Jouko 12-19 04:31: video on top, no word title; the video's meaning in a larger font, credit small
        mean = new TextView(this); mean.setTextSize(21); mean.setTextColor(INK); mean.setTypeface(null, Typeface.BOLD); mean.setGravity(Gravity.CENTER);
        mean.setPadding(dp(6), 0, dp(6), 0);
        root.addView(mean);
        credit = new TextView(this); credit.setTextSize(13); credit.setTextColor(SOFT); credit.setGravity(Gravity.CENTER); credit.setPadding(dp(6), dp(2), dp(6), 0);
        root.addView(credit);
        status = new TextView(this); status.setTextSize(19); status.setTextColor(SOFT); status.setGravity(Gravity.CENTER); status.setPadding(dp(6), dp(4), dp(6), dp(4));
        root.addView(status);

        // "Päivitä Pikahaku" when viittomat.com has a newer version (pikahaku.json "apk")
        upd = button("⬇ Päivitä sovellus", 0xffe8f0fe, 0xff1a4fbf, 15);
        upd.setOnClickListener(v -> { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(SITE + "viittomat-pikahaku.apk")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); stopSelf(); });
        upd.setVisibility(View.GONE);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(-2, dp(40)); ulp.gravity = Gravity.CENTER_HORIZONTAL; ulp.topMargin = dp(6);
        root.addView(upd, ulp);

        // bottom: Avaa sana (small, left) · Kuuntele (centre) · × (right)
        FrameLayout row = new FrameLayout(this);
        open = button("Avaa sana", 0xff6b7079, Color.WHITE, 15);
        mic = button("🎤 Kuuntele", ACC, Color.WHITE, 19); mic.setPadding(dp(18), 0, dp(18), 0);
        Button x = button("×", PINK, INK, 24); x.setPadding(0, 0, 0, 0);
        open.setOnClickListener(v -> openWord());
        mic.setOnClickListener(v -> { if (listening) stopListening(); else listen(); });
        x.setOnClickListener(v -> stopSelf());
        row.addView(open, new FrameLayout.LayoutParams(-2, dp(40), Gravity.START | Gravity.CENTER_VERTICAL));
        row.addView(mic, new FrameLayout.LayoutParams(-2, dp(56), Gravity.CENTER));
        row.addView(x, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.END | Gravity.CENTER_VERTICAL));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2); rlp.topMargin = dp(8);
        root.addView(row, rlp);

        lp = new WindowManager.LayoutParams(w + dp(20), WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.y = dp(48);
        wm.addView(frame, lp);
        showWord(null, null);
        checkUpdate();
    }

    private void checkUpdate() { if (upd != null) upd.setVisibility(WordIndex.apk > BuildConfig.VERSION_CODE ? View.VISIBLE : View.GONE); }

    /** Box = the video minus the cropped sides. The TextureView fills the box; a matrix widens the picture so its sides fall outside and are clipped. */
    private void fit(int vw, int vh) {
        if (vw <= 0 || vh <= 0) return;
        float shown = vw * (1 - 2 * crop);
        int bh = Math.round(boxW * vh / shown), max = Math.round(getResources().getDisplayMetrics().heightPixels * 0.55f);
        if (bh > max) bh = max;
        LinearLayout.LayoutParams bl = (LinearLayout.LayoutParams) vbox.getLayoutParams();
        if (bl.height != bh) { bl.height = bh; vbox.setLayoutParams(bl); }
        float sx = (bh * (float) vw / vh) / boxW;  // picture width at full box height, relative to the box width
        Matrix m = new Matrix(); m.setScale(sx, 1f, boxW / 2f, bh / 2f);
        video.setTransform(m);
    }

    private void start(String url) {
        pending = url;
        if (surface == null) return;
        release();
        MediaPlayer p = new MediaPlayer(); mp = p;
        try {
            java.io.File f = VideoCache.cached(this, url);
            if (f != null) p.setDataSource(f.getPath());
            else { p.setDataSource(this, Uri.parse(url)); VideoCache.prefetch(this, url); }
            p.setSurface(surface);
            p.setLooping(true);
            p.setVolume(0f, 0f);
            p.setOnPreparedListener(x -> { if (x != mp) return; fit(x.getVideoWidth(), x.getVideoHeight()); x.start(); });
            p.setOnVideoSizeChangedListener((x, a, b) -> { if (x == mp) fit(a, b); });
            p.setOnErrorListener((x, a, b) -> { count.setText("Videota ei voitu näyttää"); return true; });
            p.prepareAsync();
        } catch (Exception e) { count.setText("Videota ei voitu näyttää"); }
    }

    private void embed(String url) {
        release(); pending = null; video.setVisibility(View.INVISIBLE);
        crop = 0f;
        LinearLayout.LayoutParams bl = (LinearLayout.LayoutParams) vbox.getLayoutParams(); bl.height = boxW * 9 / 16; vbox.setLayoutParams(bl);
        if (web == null) {
            web = new WebView(this);
            WebSettings ws = web.getSettings();
            ws.setJavaScriptEnabled(true); ws.setDomStorageEnabled(true); ws.setMediaPlaybackRequiresUserGesture(false);
            web.setBackgroundColor(Color.BLACK);
            web.setWebViewClient(new WebViewClient());
            vbox.addView(web, 1, new FrameLayout.LayoutParams(-1, -1));  // under the swipe layer
        }
        web.setVisibility(View.VISIBLE);
        String src = url.replace("&", "&amp;").replace("\"", "&quot;");
        web.loadDataWithBaseURL(SITE, "<!DOCTYPE html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"></head>"
                + "<body style=\"margin:0;background:#000;overflow:hidden\"><iframe src=\"" + src + "\" style=\"border:0;width:100vw;height:100vh;display:block\" "
                + "allow=\"autoplay; encrypted-media; picture-in-picture\" allowfullscreen></iframe></body></html>", "text/html", "UTF-8", null);
    }

    private void hideWeb() { if (web != null) { web.loadUrl("about:blank"); web.setVisibility(View.GONE); } }

    private void release() { if (mp != null) { try { mp.release(); } catch (Exception ignored) {} mp = null; } }

    private void drag(View v) {
        final float[] s = new float[4];
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: s[0] = e.getRawX(); s[1] = e.getRawY(); s[2] = lp.x; s[3] = lp.y; return true;
                case MotionEvent.ACTION_MOVE: lp.x = (int) (s[2] + e.getRawX() - s[0]); lp.y = (int) Math.max(0, s[3] + e.getRawY() - s[1]);
                    wm.updateViewLayout(frame, lp); return true;
            }
            return false;
        });
    }

    // ---- speech ----
    private void listen() {
        if (sr == null) {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) { say("Puheentunnistus ei ole käytössä tässä puhelimessa."); return; }
            sr = SpeechRecognizer.createSpeechRecognizer(this);
            sr.setRecognitionListener(listener);
        }
        if (mp != null) { try { mp.pause(); } catch (Exception ignored) {} }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fi-FI")
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        try { sr.cancel(); sr.startListening(i); setListening(true); say("Kuuntelen… sano sana"); }
        catch (Exception e) { setListening(false); say("Kuuntelu ei alkanut. Paina Kuuntele."); }
    }

    private void stopListening() { if (sr != null) sr.stopListening(); setListening(false); }

    private void setListening(boolean on) {
        listening = on;
        mic.setText(on ? "🎤 Kuuntelen" : "🎤 Kuuntele");
        mic.setBackground(round(on ? LIVE : ACC, 28));
    }

    private void say(String s) { mean.setVisibility(View.GONE); credit.setVisibility(View.GONE); status.setVisibility(View.VISIBLE); status.setText(s); }

    private void showMeaning() { status.setVisibility(View.GONE); mean.setVisibility(mean.length() > 0 ? View.VISIBLE : View.GONE); credit.setVisibility(credit.length() > 0 ? View.VISIBLE : View.GONE); }

    private final RecognitionListener listener = new RecognitionListener() {
        @Override public void onReadyForSpeech(Bundle b) { setListening(true); }
        @Override public void onBeginningOfSpeech() {}
        @Override public void onRmsChanged(float v) {}
        @Override public void onBufferReceived(byte[] b) {}
        @Override public void onEndOfSpeech() {}
        @Override public void onEvent(int t, Bundle b) {}
        @Override public void onPartialResults(Bundle b) {
            ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (r != null && !r.isEmpty() && !r.get(0).isEmpty()) say("”" + r.get(0) + "”");
        }
        @Override public void onResults(Bundle b) {
            setListening(false);
            ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            if (r == null || r.isEmpty()) { say("En kuullut sanaa. Paina Kuuntele."); return; }
            WordIndex.Entry e = WordIndex.match(r);
            if (e == null) { showWord(null, null); say("En löytänyt sanaa ”" + r.get(0) + "”"); return; }
            showWord(e, r.get(0));
        }
        @Override public void onError(int err) {
            setListening(false);
            if (err == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) { h.postDelayed(OverlayService.this::listen, 300); return; }
            if (err == SpeechRecognizer.ERROR_NO_MATCH || err == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) { if (cur == null) say("En kuullut sanaa. Paina Kuuntele."); else showMeaning(); return; }
            if (err == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { say("Salli mikrofoni Pikahaun asetuksista."); return; }
            if (err == SpeechRecognizer.ERROR_NETWORK || err == SpeechRecognizer.ERROR_NETWORK_TIMEOUT) { say("Ei verkkoyhteyttä puheentunnistukseen."); return; }
            if (cur == null) say("Kuuntelu keskeytyi. Paina Kuuntele."); else showMeaning();
        }
    };

    // ---- word + videos ----
    private void showWord(WordIndex.Entry e, String heard) {
        cur = e; vi = 0;
        if (e != null) remember(e.word);
        boolean has = e != null && !e.vids.isEmpty();
        open.setEnabled(e != null); open.setAlpha(e != null ? 1f : .4f);
        vbox.setVisibility(has || e == null ? View.VISIBLE : View.GONE);
        if (!has) {
            release(); hideWeb(); pending = null; video.setVisibility(View.INVISIBLE);
            count.setText(""); mean.setText(""); credit.setText("");
            if (e != null) say(e.label + ": ei videota. Avaa sana, niin näet lisää.");
            prev.setVisibility(View.INVISIBLE); next.setVisibility(View.INVISIBLE);
            return;
        }
        for (WordIndex.Vid v : e.vids) if (v.embed == null) VideoCache.prefetch(this, SITE + v.src);
        play();
    }

    private void step(int d) {
        if (cur == null || cur.vids.size() < 2) return;
        vi = (vi + d + cur.vids.size()) % cur.vids.size();
        play();
    }

    private void play() {
        WordIndex.Vid v = cur.vids.get(vi);
        crop = v.credit.toLowerCase().contains("signbank") ? 0f : CROP;
        int n = cur.vids.size();
        video.setVisibility(View.VISIBLE);
        if (v.embed != null) embed(v.embed); else { hideWeb(); start(SITE + v.src); }
        count.setText(n > 1 ? (vi + 1) + " / " + n + "  ·  pyyhkäise" : "");
        prev.setVisibility(n > 1 ? View.VISIBLE : View.INVISIBLE); next.setVisibility(n > 1 ? View.VISIBLE : View.INVISIBLE);
        mean.setText(v.meaning.isEmpty() ? cur.label : v.meaning);
        credit.setText(v.credit);
        showMeaning();
    }

    /** Words found here wait for the next "Avaa sana", which hands them to the app's Katsotut sanat (an Android app can't write the browser's storage). */
    private void remember(String w) {
        android.content.SharedPreferences sp = getSharedPreferences("pikahaku", MODE_PRIVATE);
        java.util.ArrayList<String> l = new java.util.ArrayList<>(java.util.Arrays.asList(sp.getString("seen", "").split("\\|")));
        l.remove(""); l.remove(w); l.add(w);
        while (l.size() > 100) l.remove(0);
        sp.edit().putString("seen", TextUtils.join("|", l)).apply();
    }

    private void openWord() {
        if (cur == null) return;
        String u = SITE;
        try { u = SITE + "?sana=" + URLEncoder.encode(cur.word, "UTF-8") + "&from=pikahaku&pv=" + BuildConfig.VERSION_CODE;
            String seen = getSharedPreferences("pikahaku", MODE_PRIVATE).getString("seen", "");
            if (!seen.isEmpty()) u += "&seen=" + URLEncoder.encode(seen, "UTF-8"); } catch (Exception ignored) {}
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        getSharedPreferences("pikahaku", MODE_PRIVATE).edit().remove("seen").apply();
        stopSelf();
    }

    @Override public void onDestroy() {
        WordIndex.onFresh = null;
        if (sr != null) { sr.destroy(); sr = null; }
        if (frame != null) { try { release(); if (web != null) web.destroy(); wm.removeView(frame); } catch (Exception ignored) {} frame = null; root = null; }
        super.onDestroy();
    }
}
