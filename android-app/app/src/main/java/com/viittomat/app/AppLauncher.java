package com.viittomat.app;

import android.net.Uri;

import com.google.androidbrowserhelper.trusted.LauncherActivity;

/** The Viittomat icon: the TWA launcher, plus Pikahaku's waiting words (Handover) and free space (vkfree) on the launch URL. */
public class AppLauncher extends LauncherActivity {
    private Uri url;

    @Override protected Uri getLaunchingUrl() {
        if (url == null) {
            url = Handover.withFree(this, Handover.attach(this, super.getLaunchingUrl()));
            // the page learns the installed app version (shows "update available" in Asetukset)
            if (url != null && "viittomat.com".equals(url.getHost()) && url.getQueryParameter("av") == null)
                url = url.buildUpon().appendQueryParameter("av", String.valueOf(BuildConfig.VERSION_CODE)).build();
        }
        return url;
    }
}
