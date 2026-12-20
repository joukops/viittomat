package com.viittomat.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Home-screen search bar: the bar opens Pikahaku for typing, the mic button opens it listening. */
public class SearchWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context c, AppWidgetManager m, int[] ids) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setOnClickPendingIntent(R.id.bar, open(c, QuickActivity.TYPE, 1));
        v.setOnClickPendingIntent(R.id.mic, open(c, QuickActivity.MIC, 2));
        for (int id : ids) m.updateAppWidget(id, v);
    }

    private static PendingIntent open(Context c, String action, int code) {
        Intent i = new Intent(c, QuickActivity.class).setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
