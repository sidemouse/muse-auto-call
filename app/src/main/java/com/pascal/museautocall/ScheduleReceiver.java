package com.pascal.museautocall;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.util.Log;

import java.util.Calendar;

// v1.3.0 items 1 + 4: call reminders and scheduled auto-calls.
// Reminders are stored one per line as "epochMs|name" in prefs;
// the scheduled auto-call is a time-of-day plus a recurrence
// (0 = once, 1 = daily, 2 = weekly) and an opt-in switch that is
// OFF by default. Alarms use exact-and-allow-while-idle when the
// system allows it, else the inexact allow-while-idle form (no
// SCHEDULE_EXACT_ALARM permission is declared). BOOT_COMPLETED
// re-arms everything still in the future.
public class ScheduleReceiver extends BroadcastReceiver {
    private static final String TAG = "MuseAutoCall";
    public static final String ACTION_REMINDER =
            "com.pascal.museautocall.ACTION_REMINDER";
    public static final String ACTION_SCHEDULED_CALL =
            "com.pascal.museautocall.ACTION_SCHEDULED_CALL";

    public static final String KEY_REMINDERS = "call_reminders";
    public static final String KEY_SCHED_ENABLED = "sched_enabled";
    public static final String KEY_SCHED_HOUR = "sched_hour";
    public static final String KEY_SCHED_MINUTE = "sched_minute";
    // 0 = once, 1 = daily, 2 = weekly.
    public static final String KEY_SCHED_REPEAT = "sched_repeat";
    public static final String KEY_SCHED_NEXT_MS = "sched_next_ms";

    private static final int REQ_SCHEDULED = 7001;
    private static final String CHANNEL_ID = "call_reminders";

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(MuseCallService.PREFS, Context.MODE_PRIVATE);
    }

    // Next epoch ms for a time-of-day: today if still ahead,
    // otherwise tomorrow.
    public static long nextTimeOfDay(int hour, int minute) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, hour);
        cal.set(Calendar.MINUTE, minute);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
        return cal.getTimeInMillis();
    }

    private static void arm(Context ctx, long whenMs, Intent intent, int requestCode) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(ctx, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                    || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi);
            }
        } catch (Exception e) {
            Log.w(TAG, "Alarm arm failed", e);
        }
    }

    private static void cancel(Context ctx, Intent intent, int requestCode) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(ctx, requestCode, intent,
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (pi != null) am.cancel(pi);
    }

    // ---- Item 1: call reminders ----

    public static void addReminder(Context ctx, long whenMs, String name) {
        SharedPreferences p = prefs(ctx);
        String all = p.getString(KEY_REMINDERS, "");
        String line = whenMs + "|" + name.replace("\n", " ").replace("|", "/");
        p.edit().putString(KEY_REMINDERS,
                all.isEmpty() ? line : all + "\n" + line).apply();
        armReminder(ctx, whenMs, name);
    }

    private static void armReminder(Context ctx, long whenMs, String name) {
        Intent intent = new Intent(ctx, ScheduleReceiver.class)
                .setAction(ACTION_REMINDER)
                .putExtra("when", whenMs)
                .putExtra("name", name);
        arm(ctx, whenMs, intent, reminderCode(whenMs, name));
    }

    public static void clearReminders(Context ctx) {
        SharedPreferences p = prefs(ctx);
        for (String line : p.getString(KEY_REMINDERS, "").split("\n")) {
            int bar = line.indexOf('|');
            if (bar <= 0) continue;
            try {
                long when = Long.parseLong(line.substring(0, bar));
                cancel(ctx, new Intent(ctx, ScheduleReceiver.class)
                        .setAction(ACTION_REMINDER),
                        reminderCode(when, line.substring(bar + 1)));
            } catch (NumberFormatException ignored) {
            }
        }
        p.edit().putString(KEY_REMINDERS, "").apply();
    }

    private static int reminderCode(long whenMs, String name) {
        return 1000 + Math.abs((int) (whenMs % 100000)
                + name.hashCode() % 100000) % 200000;
    }

    // ---- Item 4: scheduled auto-call ----

    // Arm (or cancel) from current prefs. Returns next fire ms,
    // or 0 when disabled.
    public static long armScheduled(Context ctx) {
        SharedPreferences p = prefs(ctx);
        Intent intent = new Intent(ctx, ScheduleReceiver.class)
                .setAction(ACTION_SCHEDULED_CALL);
        if (!p.getBoolean(KEY_SCHED_ENABLED, false)) {
            cancel(ctx, intent, REQ_SCHEDULED);
            p.edit().putLong(KEY_SCHED_NEXT_MS, 0L).apply();
            return 0L;
        }
        long next = nextTimeOfDay(p.getInt(KEY_SCHED_HOUR, 9),
                p.getInt(KEY_SCHED_MINUTE, 0));
        p.edit().putLong(KEY_SCHED_NEXT_MS, next).apply();
        arm(ctx, next, intent, REQ_SCHEDULED);
        return next;
    }

    public static void rearmAll(Context ctx) {
        SharedPreferences p = prefs(ctx);
        long now = System.currentTimeMillis();
        StringBuilder keep = new StringBuilder();
        for (String line : p.getString(KEY_REMINDERS, "").split("\n")) {
            int bar = line.indexOf('|');
            if (bar <= 0) continue;
            try {
                long when = Long.parseLong(line.substring(0, bar));
                if (when <= now) continue; // missed while off: drop
                if (keep.length() > 0) keep.append('\n');
                keep.append(line);
                armReminder(ctx, when, line.substring(bar + 1));
            } catch (NumberFormatException ignored) {
            }
        }
        p.edit().putString(KEY_REMINDERS, keep.toString()).apply();
        armScheduled(ctx);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent == null ? null : intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            rearmAll(context);
            return;
        }
        if (ACTION_REMINDER.equals(action)) {
            long when = intent.getLongExtra("when", 0L);
            String name = intent.getStringExtra("name");
            if (name == null || name.isEmpty()) name = "Muse";
            // Only fire for a reminder that is still stored, so a
            // stray broadcast cannot fake one.
            SharedPreferences p = prefs(context);
            String all = p.getString(KEY_REMINDERS, "");
            String line = when + "|" + name;
            if (!all.contains(line)) return;
            if (when > System.currentTimeMillis() + 120_000L) return;
            StringBuilder keep = new StringBuilder();
            for (String l : all.split("\n")) {
                if (l.equals(line)) continue;
                if (keep.length() > 0) keep.append('\n');
                keep.append(l);
            }
            p.edit().putString(KEY_REMINDERS, keep.toString()).apply();
            notify(context, "Call " + name, "Reminder: time to call " + name + ".");
            return;
        }
        if (ACTION_SCHEDULED_CALL.equals(action)) {
            SharedPreferences p = prefs(context);
            if (!p.getBoolean(KEY_SCHED_ENABLED, false)) return;
            long nextMs = p.getLong(KEY_SCHED_NEXT_MS, 0L);
            if (nextMs <= 0L
                    || nextMs > System.currentTimeMillis() + 120_000L) return;
            // Fire through the same stamped-voice-open path as the
            // Test button: all service guards (enabled, Bluetooth,
            // signature, cooldown) still apply.
            boolean ok = MuseCallService.testVoiceOpen();
            Log.i(TAG, "Scheduled auto-call fired, opened=" + ok);
            int repeat = p.getInt(KEY_SCHED_REPEAT, 0);
            if (repeat == 0) {
                p.edit().putBoolean(KEY_SCHED_ENABLED, false)
                        .putLong(KEY_SCHED_NEXT_MS, 0L).apply();
            } else {
                // Daily/weekly: armScheduled picks the next
                // time-of-day (tomorrow); weekly pushes 6 more days.
                long next = armScheduled(context);
                if (repeat == 2 && next > 0L) {
                    long weekly = next + 6L * 24 * 60 * 60 * 1000;
                    p.edit().putLong(KEY_SCHED_NEXT_MS, weekly).apply();
                    arm(context, weekly, new Intent(context, ScheduleReceiver.class)
                            .setAction(ACTION_SCHEDULED_CALL), REQ_SCHEDULED);
                }
            }
        }
    }

    private void notify(Context ctx, String title, String text) {
        try {
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(new NotificationChannel(
                        CHANNEL_ID, "Call reminders",
                        NotificationManager.IMPORTANCE_HIGH));
            }
            Intent open = new Intent(ctx, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent pi = PendingIntent.getActivity(ctx, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(ctx, CHANNEL_ID)
                    : new Notification.Builder(ctx);
            Notification n = b.setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify((int) (System.currentTimeMillis() % 100000), n);
        } catch (Exception e) {
            Log.w(TAG, "Reminder notification failed", e);
        }
    }
}
