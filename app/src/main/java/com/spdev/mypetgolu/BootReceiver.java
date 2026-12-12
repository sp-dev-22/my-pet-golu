package com.spdev.mypetgolu;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * After a reboot, alarms are gone - re-schedule the daily study reminder
 * (when it is on) and every stored custom reminder.
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        if (Prefs.isReminderOn(context)) ReminderReceiver.schedule(context);
        ReminderReceiver.scheduleAllCustom(context);
        // v0.11.0: scheduled messages, daily auto backup, system alerts
        try { ScheduleStore.rescheduleAll(context); } catch (Exception ignored) { }
        try { AutoBackup.schedule(context); } catch (Exception ignored) { }
        try { SystemAlerts.schedule(context); } catch (Exception ignored) { }
    }
}
