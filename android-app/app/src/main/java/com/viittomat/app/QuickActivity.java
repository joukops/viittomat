package com.viittomat.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Pikahaku as a small floating card over the Home screen, opened from the widget, the Pikahaku icon or the icon's shortcuts.
 * An ordinary (transparent) activity window: no "draw over other apps" permission and no foreground service.
 *
 * Version 5 (Jouko 23.12.): the card keeps its look, plus
 *  - bookmark (top corner): bookmarks the word; it goes to the app's active list the next time the app opens (Handover),
 *  - all the word's videos in a vertical list; the one most in view plays (one at a time), the next one peeks in,
 *    the corner button opens full screen,
 *  - a small text field on the bottom row between Avaa sana and Kuuntele (widens while typing),
 *  - Kuuntele at the right edge; the left-handed layout (⇄ button, remembered) mirrors the rows.
 */
public class QuickActivity extends Activity {
    static final String MIC = "com.viittomat.app.MIC", TYPE = "com.viittomat.app.TYPE";
    static final String SITE = "https://viittomat.com/";
    private static final int INK = 0xff1d2140, SOFT = 0xff6b6280, ACC = 0xffd9572b, LIVE = 0xffd93025, PINK = 0xffffd6de, FIELD = 0xfff3f1f6, LINE = 0xffd6d2de;
    /** Same side crop as the word page (10 % each side); Signbank videos (two camera angles) are never cropped. */
    static final float CROP = 0.1f;

    /** One video in the list. Only the active one has a player (or a web player for Suvi/SignWiki embeds). */
    private final class Item {
        WordIndex.Vid v; int idx; float crop;
        LinearLayout root; FrameLayout box; TextureView tv; Surface surface; TextView play; WebView web;
        int vw, vh;
        Button angle;
    }

    private final Handler h = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private boolean lefty;
    /** Signbank two-angle clips: 0 = front view (default, like the app), 1 = side view, 2 = both. */
    static final String[] ANGLE = {"Etukuva", "Sivukuva", "Molemmat"};
    /** Button text (Jouko 24.12.): short word + a small arrow to the right, since the side view sits right of the front view. */
    static final String[] ANGLE_BTN = {"Etu", "Sivu", "Molemmat"};  // + arrow_forward icon after the text, as on the page (Versio 309)
    private int sbview;
    private LinearLayout card, top, bottom;
    private Button open, mic, swap;
    private ImageButton mark, find;
    private View spacer;
    private Button upd;
    private EditText field;
    private LinearLayout chips;
    private HorizontalScrollView chipScroll;
    private ScrollView scroll;
    private LinearLayout list;
    private TextView status;
    private final List<Item> items = new ArrayList<>();
    private Item active;
    private MediaPlayer mp;
    private SpeechRecognizer sr;
    private boolean listening, wantListen, keepOpen, typing;
    private WordIndex.Entry cur;
    private int cardW, boxW, listH, screenH, imeH;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("pikahaku", MODE_PRIVATE);
        lefty = prefs.getBoolean("lefty", false);
        sbview = prefs.getInt("sbview", 0);
        WordIndex.load(this);  // cached list now, fresh list from viittomat.com in the background
        build();
        handle(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); handle(i); }

    private void handle(Intent i) {
        if (i != null && TYPE.equals(i.getAction())) startTyping();
        else { hideKeyboard(); listen(); }
    }

    /** The card closes when the user leaves it (Home, another app), not when it opens its own full-screen view. */
    @Override protected void onStop() { super.onStop(); if (!isChangingConfigurations() && !keepOpen) finish(); }

    @Override protected void onPause() { super.onPause(); if (mp != null) try { mp.pause(); } catch (Exception ignored) {} }

    @Override protected void onResume() {
        super.onResume();
        keepOpen = false;
        int sv = prefs.getInt("sbview", 0);  // the angle may have been changed in full screen
        if (sv != sbview) { sbview = (sv + 2) % 3; nextAngle(); }
        if (mp != null && !listening) try { mp.start(); } catch (Exception ignored) {}
    }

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
        int sw = getResources().getDisplayMetrics().widthPixels;
        screenH = getResources().getDisplayMetrics().heightPixels;
        cardW = Math.min(sw - dp(28), dp(480));
        boxW = cardW - dp(16);
        FrameLayout screen = new FrameLayout(this);
        screen.setOnClickListener(v -> finish());  // tap outside the card = close
        screen.setOnApplyWindowInsetsListener((v, in) -> {
            int ime = Build.VERSION.SDK_INT >= 30 ? in.getInsets(WindowInsets.Type.ime()).bottom : 0;
            int bars = Build.VERSION.SDK_INT >= 30 ? in.getInsets(WindowInsets.Type.systemBars()).top : in.getSystemWindowInsetTop();
            v.setPadding(0, bars, 0, 0);
            if (ime != imeH) { imeH = ime; sizeList(); }
            return in;
        });

        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(8), dp(8), dp(8), dp(10));
        GradientDrawable bg = round(Color.WHITE, 22); bg.setStroke(Math.max(1, dp(1)), 0x241d2140);
        card.setBackground(bg);
        card.setElevation(dp(10));
        card.setClickable(true);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(cardW, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        clp.topMargin = dp(28);
        screen.addView(card, clp);

        // top row: ⇄ (left) · bookmark (right corner); mirrored for left-handed
        top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
        mark = new ImageButton(this); mark.setImageResource(R.drawable.ic_bookmark); mark.setBackground(null);
        mark.setScaleType(ImageView.ScaleType.CENTER); mark.setContentDescription("Lisää listalle");
        mark.setOnClickListener(v -> toggleMark());
        View gap = new View(this);
        swap = button("⇄", 0x00000000, SOFT, 18); swap.setContentDescription("Vaihda kätisyys"); swap.setPadding(0, 0, 0, 0);
        swap.setOnClickListener(v -> { lefty = !lefty; prefs.edit().putBoolean("lefty", lefty).apply(); applyHand();
            Toast.makeText(this, lefty ? "Vasenkätinen asettelu" : "Oikeakätinen asettelu", Toast.LENGTH_SHORT).show(); });
        top.addView(swap, new LinearLayout.LayoutParams(dp(40), dp(36)));
        top.addView(gap, new LinearLayout.LayoutParams(0, 1, 1));
        // "Päivitä sovellus" when viittomat.com offers a newer APK (pikahaku.json "app"); until Google Play takes over updates
        upd = button("Päivitä sovellus", 0xfffbe3da, INK, 13); upd.setTypeface(null, Typeface.NORMAL); upd.setPadding(dp(10), 0, dp(10), 0);
        upd.setOnClickListener(v -> { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(SITE + "viittomat-android.apk")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception ignored) {} finish(); });
        LinearLayout.LayoutParams ul = new LinearLayout.LayoutParams(-2, dp(32)); ul.setMarginEnd(dp(6));
        top.addView(upd, ul);
        showUpdate();
        WordIndex.onFresh = this::showUpdate;
        top.addView(mark, new LinearLayout.LayoutParams(dp(44), dp(40)));
        card.addView(top);

        status = new TextView(this); status.setTextSize(19); status.setTextColor(SOFT); status.setGravity(Gravity.CENTER);
        status.setPadding(dp(6), dp(10), dp(6), dp(10)); status.setVisibility(View.GONE);
        card.addView(status);

        // the word's videos, one under another; the one most in view plays
        scroll = new ScrollView(this); scroll.setVerticalScrollBarEnabled(false); scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new FrameLayout.LayoutParams(-1, -2));
        scroll.setOnScrollChangeListener((v, a, b2, c, d) -> pickActive());
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, 0); sl.topMargin = dp(6);
        card.addView(scroll, sl);

        chips = new LinearLayout(this); chips.setOrientation(LinearLayout.HORIZONTAL);
        chipScroll = new HorizontalScrollView(this); chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.addView(chips);
        chipScroll.setVisibility(View.GONE);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.topMargin = dp(6);
        card.addView(chipScroll, cl);

        // bottom: Avaa sana · small text field · Kuuntele (right); mirrored for left-handed
        bottom = new LinearLayout(this); bottom.setGravity(Gravity.CENTER_VERTICAL);
        open = button("Avaa sana", 0xff6b7079, Color.WHITE, 14); open.setSingleLine(true);
        open.setOnClickListener(v -> openWord());
        field = new EditText(this);
        field.setHint("Kirjoita");
        field.setTextSize(16); field.setTextColor(INK); field.setHintTextColor(SOFT);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setBackground(round(FIELD, 20));
        field.setPadding(dp(12), 0, dp(12), 0);
        field.setOnEditorActionListener((v, a, e) -> {
            if (a == EditorInfo.IME_ACTION_SEARCH || (e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER && e.getAction() == KeyEvent.ACTION_DOWN)) { typedSearch(); return true; }
            return false;
        });
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            public void afterTextChanged(Editable s) { suggest(s.toString()); }
        });
        field.setOnFocusChangeListener((v, f) -> setTyping(f));
        mic = button("🎤 Kuuntele", ACC, Color.WHITE, 16); mic.setSingleLine(true); mic.setPadding(dp(12), 0, dp(12), 0);
        mic.setOnClickListener(v -> { if (listening) stopListening(); else { hideKeyboard(); listen(); } });
        // search button: opens the text field and the keyboard with one tap (Jouko 24.12.)
        find = new ImageButton(this); find.setImageResource(R.drawable.ic_search_ink); find.setBackground(round(FIELD, 22));
        find.setScaleType(ImageView.ScaleType.CENTER); find.setContentDescription("Kirjoita sana");
        find.setOnClickListener(v -> startTyping());
        spacer = new View(this);
        Button x = button("×", PINK, INK, 22); x.setPadding(0, 0, 0, 0); x.setContentDescription("Sulje");
        x.setOnClickListener(v -> finish());
        field.setVisibility(View.GONE);
        bottom.addView(open, new LinearLayout.LayoutParams(-2, dp(44)));
        LinearLayout.LayoutParams fdl = new LinearLayout.LayoutParams(dp(44), dp(44)); fdl.setMarginStart(dp(6));
        bottom.addView(find, fdl);
        bottom.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(0, dp(44), 1); fl.setMarginEnd(dp(6));
        bottom.addView(field, fl);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-2, dp(52)); ml.setMarginStart(dp(6));
        bottom.addView(mic, ml);
        LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(dp(36), dp(36)); xl.setMarginStart(dp(12));  // clear gap: no closing by mistake
        bottom.addView(x, xl);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, -2); bl.topMargin = dp(8);
        card.addView(bottom, bl);

        setContentView(screen);
        applyHand();
        showWord(null);
    }

    private void showUpdate() { if (upd != null) upd.setVisibility(WordIndex.app > BuildConfig.VERSION_CODE ? View.VISIBLE : View.GONE); }

    /** Left-handed = the top and bottom rows run right to left (Kuuntele on the left edge). */
    private void applyHand() {
        int dir = lefty ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR;
        top.setLayoutDirection(dir); bottom.setLayoutDirection(dir); chipScroll.setLayoutDirection(dir); chips.setLayoutDirection(dir);
        for (Item it : items) if (it.angle != null) {
            FrameLayout.LayoutParams ap = (FrameLayout.LayoutParams) it.angle.getLayoutParams();
            ap.gravity = Gravity.CENTER_VERTICAL | (lefty ? Gravity.START : Gravity.END); it.angle.setLayoutParams(ap);
        }
    }

    /** The list gets the room left in the card: the first video in full plus the top of the next one. */
    private void sizeList() {
        int avail = screenH - dp(28) - dp(40) - imeH;           // card top margin, a little air at the bottom, keyboard
        int chrome = dp(8 + 36 + 6 + 8 + 52 + 10) + (status.getVisibility() == View.VISIBLE ? dp(48) : 0) + (chipScroll.getVisibility() == View.VISIBLE ? dp(46) : 0);
        int want = items.isEmpty() ? 0 : firstHeight() + (items.size() > 1 ? dp(56) : 0);
        listH = Math.max(0, Math.min(want, Math.min(avail - chrome, dp(560))));
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) scroll.getLayoutParams();
        if (p.height != listH) { p.height = listH; scroll.setLayoutParams(p); }
        scroll.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        h.post(this::pickActive);
    }

    private int firstHeight() { Item f = items.get(0); return boxHeight(f) + dp(52); }

    /** The part of the video's width that is shown: side crop, or one camera angle of a Signbank two-angle clip. */
    static float[] region(boolean d2, float crop, int view) {
        if (d2) return view == 0 ? new float[]{0f, .5f} : view == 1 ? new float[]{.5f, 1f} : new float[]{0f, 1f};
        return new float[]{crop, 1 - crop};
    }

    private float[] region(Item it) { return region(it.v.d2, it.crop, sbview); }

    /** Video box height: from the shown part's shape; 16:9 until the video is known; never taller than 42 % of the screen. */
    private int boxHeight(Item it) {
        float[] r = region(it);
        int bh = it.vw > 0 ? Math.round(boxW * it.vh / (it.vw * (r[1] - r[0]))) : boxW * 9 / 16;
        return Math.min(bh, Math.round(screenH * 0.42f));
    }

    // ---- typing ----
    private void setTyping(boolean on) {
        if (typing == on) return;
        typing = on;
        if (on) stopListening();
        open.setVisibility(on ? View.GONE : View.VISIBLE);
        find.setVisibility(on ? View.GONE : View.VISIBLE);
        spacer.setVisibility(on ? View.GONE : View.VISIBLE);
        field.setVisibility(on ? View.VISIBLE : View.GONE);
        mic.setText(on ? "🎤" : listening ? "🎤 Kuuntelen" : "🎤 Kuuntele");
        mic.setPadding(dp(12), 0, dp(12), 0);
        field.setHint("Kirjoita sana…");
        if (!on) chipScroll.setVisibility(View.GONE);
        sizeList();
    }

    /** Empty field + cursor + keyboard at once. */
    private void startTyping() {
        stopListening();
        field.setText("");
        setTyping(true);
        field.requestFocus();
        showKeyboard();
    }

    private void showKeyboard() {
        Runnable r = () -> {
            if (!field.hasFocus()) field.requestFocus();
            if (Build.VERSION.SDK_INT >= 30) { WindowInsetsController c = field.getWindowInsetsController(); if (c != null) c.show(WindowInsets.Type.ime()); }
            InputMethodManager im = getSystemService(InputMethodManager.class); if (im != null) im.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
        };
        field.post(r);
        h.postDelayed(r, 250);  // the window may not have focus yet when the card has just opened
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
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(40)); p.setMarginEnd(dp(6));
            chips.addView(c, p);
        }
        sizeList();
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
        field.setText(""); chipScroll.setVisibility(View.GONE);
        hideKeyboard();
        showWord(e);
    }

    // ---- bookmark ----
    private void toggleMark() {
        if (cur == null) return;
        boolean on = !Handover.marked(this, cur.word);
        Handover.mark(this, cur.word, on);
        showMark();
        Toast.makeText(this, on ? "”" + cur.label + "” lisätään listalle, kun avaat Viittomat-sovelluksen" : "Poistettu", Toast.LENGTH_SHORT).show();
    }

    private void showMark() {
        boolean has = cur != null, on = has && Handover.marked(this, cur.word);
        mark.setEnabled(has); mark.setAlpha(has ? 1f : .35f);
        mark.setImageResource(on ? R.drawable.ic_bookmark_on : R.drawable.ic_bookmark);
        mark.setContentDescription(on ? "Listalla, poista" : "Lisää listalle");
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
        else if (!micOk()) { wantListen = false; say("Mikrofonia ei sallittu. Kirjoita sana alla olevaan kenttään."); field.requestFocus(); showKeyboard(); }
    }

    private void stopListening() { if (sr != null && listening) sr.cancel(); setListening(false); if (cur != null && !cur.vids.isEmpty()) hideStatus(); }

    private void setListening(boolean on) {
        listening = on;
        mic.setText(typing ? "🎤" : on ? "🎤 Kuuntelen" : "🎤 Kuuntele");
        mic.setBackground(round(on ? LIVE : ACC, 28));
        if (!on && mp != null && cur != null) try { mp.start(); } catch (Exception ignored) {}
    }

    private void say(String s) { status.setText(s); if (status.getVisibility() != View.VISIBLE) { status.setVisibility(View.VISIBLE); sizeList(); } }

    private void hideStatus() { if (status.getVisibility() != View.GONE) { status.setVisibility(View.GONE); sizeList(); } }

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
            boolean shown = cur != null && !cur.vids.isEmpty();
            if (err == SpeechRecognizer.ERROR_NO_MATCH || err == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) { if (shown) hideStatus(); else say("En kuullut sanaa. Paina Kuuntele tai kirjoita sana."); return; }
            if (err == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) { say("Salli mikrofoni Viittomat-sovelluksen asetuksista."); return; }
            if (err == SpeechRecognizer.ERROR_NETWORK || err == SpeechRecognizer.ERROR_NETWORK_TIMEOUT) { say("Ei verkkoyhteyttä puheentunnistukseen. Kirjoita sana."); return; }
            if (shown) hideStatus(); else say("Kuuntelu keskeytyi. Paina Kuuntele.");
        }
    };

    // ---- word + videos ----
    private void showWord(WordIndex.Entry e) {
        cur = e;
        if (e != null) Handover.seen(this, e.word);
        release(); active = null;
        for (Item it : items) { if (it.web != null) it.web.destroy(); if (it.surface != null) it.surface.release(); }
        items.clear(); list.removeAllViews();
        open.setEnabled(e != null); open.setAlpha(e != null ? 1f : .4f);
        showMark();
        if (e == null) { sizeList(); return; }
        if (e.vids.isEmpty()) { say(e.label + ": ei videota. Avaa sana, niin näet lisää."); sizeList(); return; }
        hideStatus();
        int n = e.vids.size();
        for (int i = 0; i < n; i++) {
            WordIndex.Vid v = e.vids.get(i);
            if (v.embed == null) VideoCache.prefetch(this, SITE + v.src);
            items.add(makeItem(v, i, n));
        }
        scroll.scrollTo(0, 0);
        sizeList();
        h.post(() -> { if (!items.isEmpty()) activate(items.get(0)); });
    }

    private Item makeItem(WordIndex.Vid v, int i, int n) {
        Item it = new Item(); it.v = v; it.idx = i;
        it.crop = v.embed != null || v.credit.toLowerCase().contains("signbank") ? 0f : CROP;
        it.root = new LinearLayout(this); it.root.setOrientation(LinearLayout.VERTICAL);
        it.box = new FrameLayout(this);
        it.box.setBackground(round(Color.BLACK, 14));
        it.box.setClipToOutline(true);
        it.tv = new TextureView(this);
        it.tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w1, int h1) { it.surface = new Surface(st); if (it == active && mp == null && it.v.embed == null) start(it); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w1, int h1) { fit(it); }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { if (it == active) release(); if (it.surface != null) it.surface.release(); it.surface = null; return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
        });
        it.box.addView(it.tv, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        it.play = new TextView(this); it.play.setText(v.embed != null ? "▶  " + (v.credit.isEmpty() ? "video" : v.credit) : "▶");
        it.play.setTextColor(Color.WHITE); it.play.setTextSize(v.embed != null ? 18 : 34); it.play.setGravity(Gravity.CENTER);
        it.play.setBackgroundColor(0x55000000);
        it.box.addView(it.play, new FrameLayout.LayoutParams(-1, -1));
        it.box.setOnClickListener(x -> {
            if (it != active) { scrollTo(it); activate(it); return; }
            if (mp != null) try { if (mp.isPlaying()) { mp.pause(); it.play.setVisibility(View.VISIBLE); } else { mp.start(); it.play.setVisibility(View.GONE); } } catch (Exception ignored) {}
        });
        it.box.setContentDescription("Video " + (i + 1) + " / " + n);
        Button fs = button("⛶", 0x73000000, Color.WHITE, 16); fs.setPadding(0, 0, 0, 0); fs.setContentDescription("Koko näyttö");
        fs.setBackground(round(0x73000000, 8));
        fs.setOnClickListener(x -> fullscreen(it.idx));
        FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP | Gravity.END); fp.setMargins(0, dp(6), dp(6), 0);
        it.box.addView(fs, fp);
        if (v.d2) {  // small angle tab at the middle of the video's side edge (left-handed: left edge), like the app
            it.angle = button(ANGLE_BTN[sbview], 0x99000000, Color.WHITE, 12);
            it.angle.setPadding(dp(10), 0, dp(8), 0); it.angle.setBackground(round(0x99000000, 10));
            angleIcon(it.angle, this);
            it.angle.setContentDescription("Kuvakulma");
            it.angle.setOnClickListener(x -> nextAngle());
            FrameLayout.LayoutParams ap = new FrameLayout.LayoutParams(-2, dp(32), Gravity.CENTER_VERTICAL | (lefty ? Gravity.START : Gravity.END));
            ap.setMarginStart(dp(4)); ap.setMarginEnd(dp(4));
            it.box.addView(it.angle, ap);
        }
        it.root.addView(it.box, new LinearLayout.LayoutParams(-1, boxHeight(it)));
        TextView mean = new TextView(this); mean.setTextSize(21); mean.setTextColor(INK); mean.setTypeface(null, Typeface.BOLD); mean.setGravity(Gravity.CENTER);
        mean.setText(v.meaning.isEmpty() ? cur.label : v.meaning); mean.setPadding(dp(6), dp(4), dp(6), 0);
        it.root.addView(mean);
        TextView credit = new TextView(this); credit.setTextSize(13); credit.setTextColor(SOFT); credit.setGravity(Gravity.CENTER);
        credit.setText((n > 1 ? (i + 1) + " / " + n + "  ·  " : "") + v.credit);
        it.root.addView(credit);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2); if (i > 0) rl.topMargin = dp(14);
        list.addView(it.root, rl);
        return it;
    }

    private void scrollTo(Item it) { scroll.smoothScrollTo(0, it.root.getTop()); }

    /** The video whose box shows most inside the list plays; the others wait with a play mark. */
    private void pickActive() {
        if (items.isEmpty() || scroll.getHeight() == 0) return;
        int y0 = scroll.getScrollY(), y1 = y0 + scroll.getHeight();
        Item best = null; int bestVis = -1;
        for (Item it : items) {
            int t = it.root.getTop() + it.box.getTop(), b = t + it.box.getHeight();
            int vis = Math.min(b, y1) - Math.max(t, y0);
            if (vis > bestVis) { bestVis = vis; best = it; }
        }
        if (best != null && best != active) activate(best);
    }

    private void activate(Item it) {
        if (active != null && active != it) {
            if (active.web != null) { active.box.removeView(active.web); active.web.destroy(); active.web = null; }
            active.play.setVisibility(View.VISIBLE);
        }
        release();
        active = it;
        if (it.v.embed != null) embed(it); else if (it.surface != null) start(it);
    }

    private void start(Item it) {
        MediaPlayer p = new MediaPlayer(); mp = p;
        String url = SITE + it.v.src;
        try {
            java.io.File f = VideoCache.cached(this, url);
            if (f != null) p.setDataSource(f.getPath());
            else { p.setDataSource(this, Uri.parse(url)); VideoCache.prefetch(this, url); }
            p.setSurface(it.surface);
            p.setLooping(true);
            p.setVolume(0f, 0f);
            p.setOnPreparedListener(x -> { if (x != mp) return; known(it, x.getVideoWidth(), x.getVideoHeight()); if (!listening) { x.start(); it.play.setVisibility(View.GONE); } });
            p.setOnVideoSizeChangedListener((x, a, b) -> { if (x == mp) known(it, a, b); });
            p.setOnErrorListener((x, a, b) -> { it.play.setText("Videota ei voitu näyttää"); it.play.setTextSize(15); it.play.setVisibility(View.VISIBLE); return true; });
            p.prepareAsync();
        } catch (Exception e) { it.play.setText("Videota ei voitu näyttää"); it.play.setTextSize(15); }
    }

    private void known(Item it, int vw, int vh) {
        if (vw <= 0 || vh <= 0) return;
        it.vw = vw; it.vh = vh;
        int bh = boxHeight(it);
        ViewGroup.LayoutParams p = it.box.getLayoutParams();
        if (p.height != bh) { p.height = bh; it.box.setLayoutParams(p); if (it.idx == 0) sizeList(); }
        fit(it);
    }

    /** The TextureView fills the box; a matrix widens the picture so the cropped sides fall outside and are clipped. */
    private void fit(Item it) {
        if (it.vw <= 0) return;
        int bh = it.box.getLayoutParams().height;
        int[] wh = fitView(it.tv, region(it), it.vw, it.vh, boxW, bh);
        if (wh == null) h.post(() -> fit(it));
    }

    /**
     * Sizes the TextureView to the shown part's shape, as large as fits in W x H (centred), and widens the picture with a
     * matrix so that only that part is inside the view. Returns null if the layout must run first.
     */
    static int[] fitView(TextureView tv, float[] r, int vw, int vh, int W, int H) {
        if (vw <= 0 || vh <= 0 || W <= 0 || H <= 0) return null;
        float part = r[1] - r[0], aspect = vw * part / vh;
        int tw = Math.min(W, Math.round(H * aspect)), th = Math.min(H, Math.round(W / aspect));
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) tv.getLayoutParams();
        if (p.width != tw || p.height != th) { p.width = tw; p.height = th; p.gravity = Gravity.CENTER; tv.setLayoutParams(p); }
        float sx = 1f / part;
        Matrix m = new Matrix(); m.setScale(sx, 1f); m.postTranslate(-r[0] * tw * sx, 0);
        tv.setTransform(m);
        return new int[]{tw, th};
    }

    /** The arrow points right also for left-handed users (the side view is right of the front view). */
    static void angleIcon(Button b, android.content.Context c) {
        android.graphics.drawable.Drawable d = c.getDrawable(R.drawable.ic_arrow_fwd);
        b.setCompoundDrawablesWithIntrinsicBounds(null, null, d, null);
        b.setCompoundDrawablePadding(Math.round(4 * c.getResources().getDisplayMetrics().density));
        b.setTextDirection(View.TEXT_DIRECTION_LTR); b.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
    }

    /** Angle button: Etukuva → Sivukuva → Molemmat, for all two-angle clips (remembered). */
    private void nextAngle() {
        sbview = (sbview + 1) % 3;
        prefs.edit().putInt("sbview", sbview).apply();
        for (Item it : items) if (it.v.d2) {
            it.angle.setText(ANGLE_BTN[sbview]);
            ViewGroup.LayoutParams p = it.box.getLayoutParams(); p.height = boxHeight(it); it.box.setLayoutParams(p);
            fit(it);
        }
        sizeList();
        Toast.makeText(this, ANGLE[sbview], Toast.LENGTH_SHORT).show();
    }

    private void embed(Item it) {
        WebView w = new WebView(this); it.web = w;
        WebSettings ws = w.getSettings();
        ws.setJavaScriptEnabled(true); ws.setDomStorageEnabled(true); ws.setMediaPlaybackRequiresUserGesture(false);
        w.setBackgroundColor(Color.BLACK);
        w.setWebViewClient(new WebViewClient());
        it.box.addView(w, 1, new FrameLayout.LayoutParams(-1, -1));  // over the texture, under the full-screen button
        it.play.setVisibility(View.GONE);
        w.loadDataWithBaseURL(SITE, embedHtml(it.v.embed), "text/html", "UTF-8", null);
    }

    static String embedHtml(String url) {
        String src = url.replace("&", "&amp;").replace("\"", "&quot;");
        return "<!DOCTYPE html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"></head>"
                + "<body style=\"margin:0;background:#000;overflow:hidden\"><iframe src=\"" + src + "\" style=\"border:0;width:100vw;height:100vh;display:block\" "
                + "allow=\"autoplay; encrypted-media; picture-in-picture\" allowfullscreen></iframe></body></html>";
    }

    private void release() { if (mp != null) { try { mp.release(); } catch (Exception ignored) {} mp = null; } }

    private void fullscreen(int idx) {
        if (cur == null) return;
        int n = cur.vids.size();
        String[] src = new String[n], emb = new String[n], mean = new String[n], cred = new String[n]; boolean[] d2 = new boolean[n];
        for (int i = 0; i < n; i++) { WordIndex.Vid v = cur.vids.get(i); src[i] = v.src; emb[i] = v.embed; mean[i] = v.meaning.isEmpty() ? cur.label : v.meaning; cred[i] = v.credit; d2[i] = v.d2; }
        keepOpen = true;
        startActivity(new Intent(this, FullscreenActivity.class).putExtra("src", src).putExtra("emb", emb)
                .putExtra("mean", mean).putExtra("cred", cred).putExtra("d2", d2).putExtra("i", idx));
    }

    /** Opens the word in the full app (the Trusted Web Activity), not in a separate browser tab. Bookmarked and seen words
     * ride along (?lisaa= / ?seen= with ?sana=; the page accepts both together since the fix for version 7). */
    private void openWord() {
        if (cur == null) return;
        Uri u = Uri.parse(SITE).buildUpon().appendQueryParameter("sana", cur.word).appendQueryParameter("from", "pikahaku")
                .appendQueryParameter("src", "app").appendQueryParameter("av", String.valueOf(BuildConfig.VERSION_CODE)).build();
        Uri full = Handover.build(this, u);
        try {
            startActivity(new Intent(this, AppLauncher.class).setAction(Intent.ACTION_VIEW).setData(Handover.withFree(this, full))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            Handover.sent(this, full);  // counted as handed over only once the app really was started
        } catch (Exception e) { Toast.makeText(this, "Sovellus ei avautunut", Toast.LENGTH_SHORT).show(); return; }
        finish();
    }

    @Override protected void onDestroy() {
        if (WordIndex.onFresh != null) WordIndex.onFresh = null;
        if (sr != null) { sr.destroy(); sr = null; }
        release();
        for (Item it : items) if (it.web != null) it.web.destroy();
        super.onDestroy();
    }
}
