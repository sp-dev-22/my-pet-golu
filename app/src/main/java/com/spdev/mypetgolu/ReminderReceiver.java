package com.spdev.mypetgolu;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Daily study reminder (SettingsActivity schedules/cancels it via the
 * static methods below) plus one-off custom reminders the AI sets with
 * [REMINDER:] markers. When an alarm fires, a notification invites the
 * student back to Golu Study Buddy; the global reminder then re-schedules
 * itself for the next day, and a custom reminder deletes itself after
 * firing. Alarms are exact (setExactAndAllowWhileIdle) when the system
 * allows exact alarms, and fall back to inexact while-idle alarms when
 * it does not. BootReceiver re-schedules both after a reboot.
 * (Manifest registration is done separately.)
 */
public class ReminderReceiver extends BroadcastReceiver {

    /** Global daily reminder: fixed request code and notification id. */
    private static final int REQUEST_CODE = 7001;
    private static final int NOTIFICATION_ID = 7001;
    private static final String CHANNEL_ID = "golu_reminder";

    /** Custom reminders: distinct action + extras, one alarm per reminder id. */
    private static final String ACTION_CUSTOM =
            "com.spdev.mypetgolu.ACTION_CUSTOM_REMINDER";
    private static final String EXTRA_CUSTOM_ID = "custom_id";
    private static final String EXTRA_CUSTOM_TEXT = "custom_text";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && ACTION_CUSTOM.equals(intent.getAction())) {
            // a custom reminder fired: show its own text, then forget it
            int id = intent.getIntExtra(EXTRA_CUSTOM_ID, 0);
            String text = intent.getStringExtra(EXTRA_CUSTOM_TEXT);
            if (text == null) text = "";
            if (id != 0) Prefs.removeCustomReminder(context, id);
            showNotification(context, "Golu reminder", text,
                    id != 0 ? id : NOTIFICATION_ID);
            return;
        }
        // the global daily reminder: fixed text, then tomorrow again
        showNotification(context, "Time to study with Golu!",
                "Open Golu Study Buddy to revise with Golu.", NOTIFICATION_ID);
        if (Prefs.isReminderOn(context)) schedule(context);
    }

    private static void showNotification(Context context, String title, String text,
                                         int notificationId) {
        NotificationManager nm = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    "Study reminders", NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("Daily reminder to study with Golu");
            nm.createNotificationChannel(channel);
        }

        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentIntent = PendingIntent.getActivity(
                context, notificationId, open, pendingIntentFlags());

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            builder = new Notification.Builder(context, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(context);
        }
        builder.setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(contentIntent)
                .setAutoCancel(true);

        nm.notify(notificationId, builder.build());
    }

    /** Schedules the daily reminder at the time saved in Settings. */
    public static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        Calendar trigger = Calendar.getInstance();
        trigger.set(Calendar.HOUR_OF_DAY, Prefs.getReminderHour(c));
        trigger.set(Calendar.MINUTE, Prefs.getReminderMinute(c));
        trigger.set(Calendar.SECOND, 0);
        trigger.set(Calendar.MILLISECOND, 0);
        if (trigger.getTimeInMillis() <= System.currentTimeMillis()) {
            trigger.add(Calendar.DAY_OF_YEAR, 1);
        }

        setExactOrFallback(c, am, trigger.getTimeInMillis(), broadcastIntent(c));
    }

    /** Cancels the daily reminder. Custom reminders are left alone. */
    public static void cancel(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = broadcastIntent(c);
        if (am != null) am.cancel(pi);
        pi.cancel();
    }

    /** Cancels the daily reminder and every stored custom reminder (data wipe / restore). */
    public static void cancelAll(Context c) {
        cancel(c);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        for (Skills.Reminder r : Prefs.getCustomReminders(c)) {
            PendingIntent custom = customIntent(c, r);
            if (am != null) am.cancel(custom);
            custom.cancel();
        }
    }

    /**
     * True when this app may use exact alarms: always true before API 31
     * (no permission existed), and AlarmManager.canScheduleExactAlarms()
     * from API 31, where the user can switch it off in system settings.
     */
    public static boolean canScheduleExact(Context c) {
        if (Build.VERSION.SDK_INT < 31) return true;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        return am != null && am.canScheduleExactAlarms();
    }

    /**
     * One-shot exact alarm when allowed, inexact while-idle alarm when
     * exact alarms are not permitted (API 31+). Before API 23 there is no
     * while-idle variant, so plain setExact is used.
     */
    private static void setExactOrFallback(Context c, AlarmManager am,
                                           long triggerMillis, PendingIntent pi) {
        if (Build.VERSION.SDK_INT >= 23) {
            if (canScheduleExact(c)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pi);
            }
        } else {
            am.setExact(AlarmManager.RTC_WAKEUP, triggerMillis, pi);
        }
    }

    // ------------------------------------------------------- custom reminders

    /**
     * Stores one custom reminder and arms its exact alarm. Returns the
     * stored reminder (with its id).
     */
    public static Skills.Reminder scheduleCustom(Context c, long triggerMillis, String text) {
        Skills.Reminder r = Prefs.addCustomReminder(c, triggerMillis, text);
        scheduleCustomAlarm(c, r);
        return r;
    }

    /** Arms (or re-arms) the alarm for one stored custom reminder. */
    public static void scheduleCustomAlarm(Context c, Skills.Reminder r) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        setExactOrFallback(c, am, r.triggerMillis, customIntent(c, r));
    }

    /** Cancels the alarm for one stored custom reminder (toggle off / delete / edit). */
    public static void cancelCustomAlarm(Context c, Skills.Reminder r) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent custom = customIntent(c, r);
        if (am != null) am.cancel(custom);
        custom.cancel();
    }

    /**
     * Re-schedules every stored custom reminder (boot, restore). Reminders
     * whose time already passed while the phone was off are dropped - they
     * can no longer fire on time. Switched-off reminders are never armed,
     * so toggling one off in the Reminders screen survives a reboot.
     */
    public static void scheduleAllCustom(Context c) {
        long now = System.currentTimeMillis();
        for (Skills.Reminder r : Prefs.getCustomReminders(c)) {
            if (!r.enabled) continue;
            if (r.triggerMillis > now) {
                scheduleCustomAlarm(c, r);
            } else {
                Prefs.removeCustomReminder(c, r.id);
            }
        }
    }

    /**
     * Re-arms every stored custom reminder that is switched on and still
     * in the future - used when the Reminders screen is opened, so an
     * exact-alarm permission granted in system settings takes effect on
     * the alarms already set. Unlike scheduleAllCustom this never deletes
     * anything: a reminder whose time passed stays listed so the user can
     * see it, edit it to a new time, or delete it.
     */
    public static void rescheduleAllCustom(Context c) {
        long now = System.currentTimeMillis();
        for (Skills.Reminder r : Prefs.getCustomReminders(c)) {
            if (!r.enabled) continue;
            if (r.triggerMillis > now) scheduleCustomAlarm(c, r);
        }
    }

    /**
     * Schedules each parsed [REMINDER:] marker and returns a short summary
     * for a confirmation toast, or null when there is nothing to schedule.
     * Chat and Talk both use this, so the confirmation reads the same.
     * Every reminder gets its own stored id (7100+) and its own alarm
     * (see scheduleCustom / customIntent), so several pending at once
     * neither overwrite nor cancel each other.
     */
    public static String scheduleCustomReminders(Context c, List<Skills.Reminder> reminders) {
        if (c == null || reminders == null || reminders.isEmpty()) return null;
        java.util.List<Skills.Reminder> scheduled = new java.util.ArrayList<>();
        for (Skills.Reminder r : reminders) {
            if (r == null) continue;
            scheduled.add(scheduleCustom(c, r.triggerMillis, r.text));
        }
        if (scheduled.isEmpty()) return null;
        String late = canScheduleExact(c) ? "" : " (may be late: exact alarms off)";
        if (scheduled.size() == 1) {
            Skills.Reminder first = scheduled.get(0);
            return "Reminder set: " + formatReminderTime(first.triggerMillis)
                    + " - " + first.text + late;
        }
        // several at once: list each time + title so the user can check
        // every one was understood, e.g. "2 reminders set: 07 Dec 07:30 -
        // Revise Hindi; 07 Dec 19:00 - Maths practice"
        StringBuilder b = new StringBuilder();
        b.append(scheduled.size()).append(" reminders set: ");
        for (int i = 0; i < scheduled.size(); i++) {
            if (i > 0) b.append("; ");
            Skills.Reminder r = scheduled.get(i);
            b.append(formatShortTime(r.triggerMillis)).append(" - ").append(r.text);
        }
        b.append(late);
        return b.toString();
    }

    /** "07 Dec 07:30" in Asia/Kolkata, for the multi-reminder toast. */
    private static String formatShortTime(long triggerMillis) {
        SimpleDateFormat f = new SimpleDateFormat("dd MMM HH:mm", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        return f.format(new Date(triggerMillis));
    }

    /** "06 Dec 2026, 07:30" in Asia/Kolkata, for toasts. */
    private static String formatReminderTime(long triggerMillis) {
        SimpleDateFormat f = new SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        return f.format(new Date(triggerMillis));
    }

    private static PendingIntent broadcastIntent(Context c) {
        Intent intent = new Intent(c, ReminderReceiver.class);
        return PendingIntent.getBroadcast(c, REQUEST_CODE, intent, pendingIntentFlags());
    }

    private static PendingIntent customIntent(Context c, Skills.Reminder r) {
        Intent intent = new Intent(c, ReminderReceiver.class);
        intent.setAction(ACTION_CUSTOM);
        intent.putExtra(EXTRA_CUSTOM_ID, r.id);
        intent.putExtra(EXTRA_CUSTOM_TEXT, r.text);
        return PendingIntent.getBroadcast(c, r.id, intent, pendingIntentFlags());
    }

    /** FLAG_IMMUTABLE exists from API 23; older versions just use UPDATE_CURRENT. */
    private static int pendingIntentFlags() {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return flags;
    }
}
