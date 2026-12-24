package com.viittomat.app;

import android.net.Uri;

import com.google.androidbrowserhelper.trusted.LauncherActivity;

/** The Viittomat icon: the TWA launcher, plus Pikahaku's waiting words (Handover) and free space (vkfree) on the launch URL. */
public class AppLauncher extends LauncherActivity {
    private Uri url;

    @Override protected Uri getLaunchingUrl() {
        if (url == null) url = Handover.withFree(this, Handover.attach(this, super.getLaunchingUrl()));
        return url;
    }
}
