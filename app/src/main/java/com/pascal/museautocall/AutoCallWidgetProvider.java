package com.pascal.museautocall;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.widget.RemoteViews;

// v1.194 item 5 (home-screen widget): shows whether the service is
// on. v1.3.0 item 3 (one-tap favorites): tapping the widget now
// places the call - it stamps the voice gate and opens Muse via
// MuseCallService.testVoiceOpen(), the same path as the Test
// button, labelled with the first typed voice name (the favorite)
// or "Muse". If the service is not running, the tap opens the app
// instead so setup is one tap away. The state is read the same way
// MainActivity reads it - the accessibility service list in
// Settings.Secure. The app pushes an update whenever the status
// refreshes (MainActivity.refreshStatus calls updateAllWidgets);
// there is no periodic update, so the widget never wakes the phone
// on its own.
public class AutoCallWidgetProvider extends AppWidgetProvider {
    public static final String ACTION_WIDGET_CALL =
            "com.pascal.museautocall.ACTION_WIDGET_CALL";

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent != null && ACTION_WIDGET_CALL.equals(intent.getAction())) {
            if (!MuseCallService.testVoiceOpen()) {
                Intent open = new Intent(context, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(open);
            }
        }
    }

    public static void updateAllWidgets(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(
                new ComponentName(context, AutoCallWidgetProvider.class));
        if (ids == null || ids.length == 0) return;
        Intent intent = new Intent(context, AutoCallWidgetProvider.class)
                .setAction(ACTION_WIDGET_CALL);
        PendingIntent pending = PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_auto_call);
        boolean on = isServiceEnabled(context);
        String favorite = context.getSharedPreferences(
                        MuseCallService.PREFS, Context.MODE_PRIVATE)
                .getString(MuseCallService.KEY_VOICE_NAME_1, "").trim();
        views.setTextViewText(R.id.widget_title_text,
                "Call " + (favorite.isEmpty() ? "Muse" : favorite));
        views.setTextViewText(R.id.widget_status_text, on ? "Auto Call: ON" : "Auto Call: OFF");
        views.setOnClickPendingIntent(R.id.widget_root, pending);
        manager.updateAppWidget(ids, views);
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        updateAllWidgets(context);
    }

    private static boolean isServiceEnabled(Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        String id = context.getPackageName() + "/" + MuseCallService.class.getName();
        for (String s : enabled.split(":")) {
            if (s.equalsIgnoreCase(id)) return true;
        }
        return false;
    }
}
