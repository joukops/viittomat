package com.viittomat.app;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.androidbrowserhelper.trusted.LauncherActivity;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * Pikahaku as a small floating card over the Home screen, opened from the widget or the icon's shortcuts.
 * It is an ordinary (transparent) activity window, so it needs no "draw over other apps" permission and no
 * foreground service: the mic is used only while the card is on screen. Tap outside the card or press Back to close.
 */
public class QuickActivity extends Activity {
    static final String MIC = "com.viittomat.app.MIC", TYPE = "com.viittomat.app.TYPE";
    private static final String SITE = "https://viittomat.com/";
    private static final int INK = 0xff1d2140, SOFT = 0xff6b6280, ACC = 0xffd9572b, LIVE = 0xffd93025, PINK = 0xffffd6de, FIELD = 0xfff3f1f6;
    /** Same side crop as the word page (10 % each side); Signbank videos (two camera angles) are never cropped. */
    private static final float CROP = 0.1f;

    private final Handler h = new Handler(Looper.getMainLooper());
    private LinearLayout card;
    private EditText field;
    private LinearLayout chips;
    private HorizontalScrollView chipScroll;
    private FrameLayout vbox;
    private TextureView video;   // TextureView, not VideoView: a SurfaceView ignores the card's rounded clipping
    private MediaPlayer mp;
    private Surface surface;
    private String pending;
    private WebView web;         // Suvi (Vimeo) and SignWiki (YouTube) players, page origin viittomat.com like on the site
    private TextView status, count, mean, credit;
    private Button mic, open, prev, next;
    private SpeechRecognizer sr;
    private boolean listening, wantListen;
    private WordIndex.Entry cur;
    private int vi, boxW;
    private float crop;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        WordIndex.load(this);  // cached list now, fresh list from viittomat.com in the background
        build();
        handle(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); handle(i); }

    private void handle(Intent i) {
        if (i != null && TYPE.equals(i.getAction())) { stopListening(); focusField(); }
        else { hideKeyboard(); listen(); }
    }

    /** The card closes when the user leaves it (Home, another app); it is not kept in Recents. */
    @Override protected void onStop() { super.onStop(); if (!isChangingConfigurations()) finish(); }

    @Override protected void onPause() { super.onPause(); if (mp != null) try { mp.pause(); } catch (Exception ignored) {} }

    @Override protected void onResume() { super.onResume(); if (mp != null && !listening) try { mp.start(); } catch (Exception ignored) {} }

    @Override public void finish() { super.finish(); overridePendingTransition(0, android.R.anim.fade_out); }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private GradientDrawable round(int color, float r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(r)); return g; }

    private Button button(String text, int bg, int fg, float size) {
        Button b = new Button(this); b.setText(text); b.setAllCaps(false); b.setTextSize(size); b.setTextColor(fg);
        b.setTypeface(null, Typeface.BOLD); b.setBackground(round(bg, 28)); b.setPadding(dp(10), 0, dp(10), 0); b.setStateListAnimator(null);
        b.setMinWidth(0); b.setMinimumWidth(0); b.setMinHeight(0); b.setMinimumHeight(0);
        return b;
    }

    private void build() {
        int sw = getResources().getDisplayMetrics().widthPixels, w = Math.min(sw - dp(28), dp(480));
        FrameLayout screen = new FrameLayout(this);
        screen.setOnClickListener(v -> finish());  // tap outside the card = close
        screen.setOnApplyWindowInsetsListener((v, in) -> { v.setPadding(0, in.getSystemWindowInsetTop(), 0, in.getSystemWindowInsetBottom()); return in; });

        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(8), dp(8), dp(8), dp(10));
        GradientDrawable bg = round(Color.WHITE, 22); bg.setStroke(Math.max(1, dp(1)), 0x241d2140);
        card.setBackground(bg);
        card.setElevation(dp(10));
        card.setClickable(true);
        drag(card);  // drag the card by any free spot (not the video, the field or a button)
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(w, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        clp.topMargin = dp(40);
        screen.addView(card, clp);

        // search field: type a word (Enter or a suggestion opens it)
        field = new EditText(this);
        field.setHint("Kirjoita sana…");
        field.setTextSize(18); field.setTextColor(INK); field.setHintTextColor(SOFT);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setBackground(round(FIELD, 24));
        field.setPadding(dp(16), 0, dp(16), 0);
        field.setOnEditorActionListener((v, a, e) -> {
            if (a == EditorInfo.IME_ACTION_SEARCH || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER && e.getAction() == KeyEvent.ACTION_DOWN)) { typedSearch(); return true; }
            return false;
        });
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { suggest(s.toString()); }
        });
        field.setOnFocusChangeListener((v, f) -> { if (f) stopListening(); });
        card.addView(field, new LinearLayout.LayoutParams(-1, dp(48)));

        chips = new LinearLayout(this); chips.setOrientation(LinearLayout.HORIZONTAL);
        chipScroll = new HorizontalScrollView(this); chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.addView(chips);
        chipScroll.setVisibility(View.GONE);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2); sl.topMargin = dp(6);
        card.addView(chipScroll, sl);

        // video, swipe = other videos, tap = pause/play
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
        boxW = w - dp(16);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, boxW * 9 / 16);
        vlp.topMargin = dp(8);
        card.addView(vbox, vlp);

        // ‹ 1 / 3 ›  + meaning and credit
        LinearLayout nav = new LinearLayout(this); nav.setGravity(Gravity.CENTER_VERTICAL);
        prev = button("‹", 0x00000000, INK, 30); next = button("›", 0x00000000, INK, 30);
        prev.setContentDescription("Edellinen video"); next.setContentDescription("Seuraava video");
        prev.setOnClickListener(v -> step(-1)); next.setOnClickListener(v -> step(1));
        count = new TextView(this); count.setTextSize(15); count.setTextColor(SOFT); count.setGravity(Gravity.CENTER);
        nav.addView(prev, new LinearLayout.LayoutParams(dp(56), dp(44)));
        nav.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        nav.addView(next, new LinearLayout.LayoutParams(dp(56), dp(44)));
        card.addView(nav);
        mean = new TextView(this); mean.setTextSize(21); mean.setTextColor(INK); mean.setTypeface(null, Typeface.BOLD); mean.setGravity(Gravity.CENTER);
        mean.setPadding(dp(6), 0, dp(6), 0);
        card.addView(mean);
        credit = new TextView(this); credit.setTextSize(13); credit.setTextColor(SOFT); credit.setGravity(Gravity.CENTER); credit.setPadding(dp(6), dp(2), dp(6), 0);
        card.addView(credit);
        status = new TextView(this); status.setTextSize(19); status.setTextColor(SOFT); status.setGravity(Gravity.CENTER); status.setPadding(dp(6), dp(4), dp(6), dp(4));
        card.addView(status);

        // bottom: Avaa sana (small, left) · Kuuntele (centre) · × (right)
        FrameLayout row = new FrameLayout(this);
        open = button("Avaa sana", 0xff6b7079, Color.WHITE, 15);
        mic = button("🎤 Kuuntele", ACC, Color.WHITE, 19); mic.setPadding(dp(18), 0, dp(18), 0);
        Button x = button("×", PINK, INK, 24); x.setPadding(0, 0, 0, 0); x.setContentDescription("Sulje");
        open.setOnClickListener(v -> openWord());
        mic.setOnClickListener(v -> { if (listening) stopListening(); else { hideKeyboard(); listen(); } });
        x.setOnClickListener(v -> finish());
        row.addView(open, new FrameLayout.LayoutParams(-2, dp(40), Gravity.START | Gravity.CENTER_VERTICAL));
        row.addView(mic, new FrameLayout.LayoutParams(-2, dp(56), Gravity.CENTER));
        row.addView(x, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.END | Gravity.CENTER_VERTICAL));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2); rlp.topMargin = dp(8);
        card.addView(row, rlp);

        setContentView(screen);
        showWord(null);
    }

    private void drag(View v) {
        final float[] s = new float[4];
        v.setOnTouchListener((view, e) -> {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: s[0] = e.getRawX(); s[1] = e.getRawY(); s[2] = card.getTranslationX(); s[3] = card.getTranslationY(); return true;
                case MotionEvent.ACTION_MOVE: card.setTranslationX(s[2] + e.getRawX() - s[0]); card.setTranslationY(Math.max(-dp(30), s[3] + e.getRawY() - s[1])); return true;
            }
            return false;
        });
    }

    // ---- typing ----
    private void focusField() {
        field.requestFocus();
        h.postDelayed(() -> { InputMethodManager im = getSystemService(InputMethodManager.class); if (im != null) im.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT); }, 150);
    }

    private void hideKeyboard() {
        InputMethodManager im = getSystemService(InputMethodManager.class);
        if (im != null) im.hideSoftInputFromWindow(field.getWindowToken(), 0);
        field.clearFocus();
    }

    private void suggest(String t) {
        chips.removeAllViews();
        List<WordIndex.Entry> l = WordIndex.suggest(t, 8);
        chipScroll.setVisibility(l.isEmpty() ? View.GONE : View.VISIBLE);
        for (WordIndex.Entry e : l) {
            Button c = button(e.label, FIELD, INK, 16); c.setTypeface(null, Typeface.NORMAL); c.setPadding(dp(14), 0, dp(14), 0);
            c.setOnClickListener(v -> pick(e));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(40)); p.rightMargin = dp(6);
            chips.addView(c, p);
        }
    }

    private void typedSearch() {
        String t = field.getText().toString();
        if (t.trim().isEmpty()) return;
        WordIndex.Entry e = WordIndex.lookup(t);
        if (e == null) { List<WordIndex.Entry> l = WordIndex.suggest(t, 1); if (!l.isEmpty()) e = l.get(0); }
        if (e == null) { showWord(null); say("En löytänyt sanaa ”" + t.trim() + "”"); return; }
        pick(e);
    }

    private void pick(WordIndex.Entry e) {
        hideKeyboard();
        field.setText(""); chipScroll.setVisibility(View.GONE);
        showWord(e);
    }

    // ---- speech ----
    private boolean micOk() { return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }

    private void listen() {
        if (!micOk()) {
            wantListen = true;
            say("Salli mikrofoni, niin voit hakea puhumalla. Voit myös kirjoittaa sanan.");
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
            return;
        }
        if (sr == null) {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) { say("Puheentunnistus ei ole käytössä tässä puhelimessa. Kirjoita sana."); return; }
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

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (micOk() && wantListen) { wantListen = false; listen(); }
        else if (!micOk()) { wantListen = false; say("Mikrofonia ei sallittu. Kirjoita sana yllä olevaan kenttään."); focusField(); }
    }

    private void stopListening() { if (sr != null && listening) sr.cancel(); setListening(false); if (cur != null) showMeaning(); }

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
            if (e == null) { showWord(null); say("En löytänyt sanaa ”" + r.get(0) + "”"); return; }
            showWord(e);
        }
        @Override public void onError(int err) {
            setListening(false);
            if (err == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) { h.postDelayed(QuickActivity.this::listen, 300); return; }
            if (err == SpeechRecognizer.ERROR_CLIENT) return;  // our own cancel (typing started)
            if (err == SpeechRecognizer.ERROR_NO_MATCH || err == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) { if (cur == null) say("En kuullut sanaa. Paina Kuuntele tai kirjoita sana."); else showMeaning(); return; }
            if (err == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { say("Salli mikrofoni Viittomat-sovelluksen asetuksista."); return; }
            if (err == SpeechRecognizer.ERROR_NETWORK || err == SpeechRecognizer.ERROR_NETWORK_TIMEOUT) { say("Ei verkkoyhteyttä puheentunnistukseen. Kirjoita sana."); return; }
            if (cur == null) say("Kuuntelu keskeytyi. Paina Kuuntele."); else showMeaning();
        }
    };

    // ---- word + videos ----
    private void showWord(WordIndex.Entry e) {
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

    /** Box = the video minus the cropped sides. The TextureView fills the box; a matrix widens the picture so its sides fall outside and are clipped. */
    private void fit(int vw, int vh) {
        if (vw <= 0 || vh <= 0) return;
        float shown = vw * (1 - 2 * crop);
        int bh = Math.round(boxW * vh / shown), max = Math.round(getResources().getDisplayMetrics().heightPixels * 0.5f);
        if (bh > max) bh = max;
        LinearLayout.LayoutParams bl = (LinearLayout.LayoutParams) vbox.getLayoutParams();
        if (bl.height != bh) { bl.height = bh; vbox.setLayoutParams(bl); }
        float sx = (bh * (float) vw / vh) / boxW;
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
            p.setOnPreparedListener(x -> { if (x != mp) return; fit(x.getVideoWidth(), x.getVideoHeight()); if (!listening) x.start(); });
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

    /** Words found here wait for the next "Avaa sana", which hands them to the app's Katsotut sanat. */
    private void remember(String w) {
        android.content.SharedPreferences sp = getSharedPreferences("pikahaku", MODE_PRIVATE);
        ArrayList<String> l = new ArrayList<>(java.util.Arrays.asList(sp.getString("seen", "").split("\\|")));
        l.remove(""); l.remove(w); l.add(w);
        while (l.size() > 100) l.remove(0);
        sp.edit().putString("seen", TextUtils.join("|", l)).apply();
    }

    /** Opens the word in the full app (the Trusted Web Activity), not in a separate browser tab. */
    private void openWord() {
        if (cur == null) return;
        String u = SITE;
        try { u = SITE + "?sana=" + URLEncoder.encode(cur.word, "UTF-8") + "&from=pikahaku&src=app&av=" + BuildConfig.VERSION_CODE;
            String seen = getSharedPreferences("pikahaku", MODE_PRIVATE).getString("seen", "");
            if (!seen.isEmpty()) u += "&seen=" + URLEncoder.encode(seen, "UTF-8"); } catch (Exception ignored) {}
        startActivity(new Intent(this, LauncherActivity.class).setAction(Intent.ACTION_VIEW).setData(Uri.parse(u))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        getSharedPreferences("pikahaku", MODE_PRIVATE).edit().remove("seen").apply();
        finish();
    }

    @Override protected void onDestroy() {
        if (sr != null) { sr.destroy(); sr = null; }
        release();
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
