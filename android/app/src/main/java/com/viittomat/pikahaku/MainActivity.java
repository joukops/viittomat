package com.viittomat.pikahaku;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Launcher icon: starts the floating window at once. Shows a setup card only while a permission is missing. */
public class MainActivity extends Activity {
    private TextView info;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (ready()) { go(); return; }
        setup();
    }

    @Override protected void onResume() {
        super.onResume();
        if (info != null && ready()) go();
    }

    private boolean micOk() { return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED; }
    private boolean overlayOk() { return Settings.canDrawOverlays(this); }
    private boolean ready() { return micOk() && overlayOk(); }

    private void go() {
        Intent i = new Intent(this, OverlayService.class).setAction(OverlayService.LISTEN);
        startForegroundService(i);
        finish();
        overridePendingTransition(0, 0);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void setup() {
        LinearLayout root = new LinearLayout(this);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(0x99000000);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(20), dp(20), dp(20));
        GradientDrawable bg = new GradientDrawable(); bg.setColor(Color.WHITE); bg.setCornerRadius(dp(22));
        card.setBackground(bg);
        TextView t = new TextView(this);
        t.setText("Viittomat pikahaku");
        t.setTextSize(24); t.setTextColor(0xff1d2140); t.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(t);
        info = new TextView(this);
        info.setTextSize(17); info.setTextColor(0xff444444);
        info.setText("Viittomat Pikahaku tarvitsee kaksi lupaa: mikrofonin, jotta se kuulee sanan, ja näkymisen muiden sovellusten päällä, jotta video näkyy pienessä ikkunassa kotinäytön päällä.");
        info.setPadding(0, dp(10), 0, dp(14));
        card.addView(info);
        Button mic = new Button(this); mic.setText("1. Salli mikrofoni"); mic.setAllCaps(false); mic.setTextSize(18);
        mic.setOnClickListener(v -> { if (!micOk()) requestPermissions(Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.RECORD_AUDIO}, 1); });
        card.addView(mic);
        Button ov = new Button(this); ov.setText("2. Salli näkyminen muiden päällä"); ov.setAllCaps(false); ov.setTextSize(18);
        ov.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        card.addView(ov);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(16), 0, dp(16), 0);
        root.addView(card, lp);
        setContentView(root);
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (ready()) go();
        else if (micOk()) info.setText("Mikrofoni on sallittu. Salli vielä näkyminen muiden sovellusten päällä (Viittomat Pikahaku → päälle).");
    }
}
