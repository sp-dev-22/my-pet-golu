package com.spdev.mypetgolu;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * SP Launcher-style daily auto backup: once a day (about 03:00) the full
 * backup zip is written into a folder the user picked with the system
 * folder picker (SAF tree Uri, persisted permission). State lives in the
 * shared "golu_study" preferences: autobackup_on, autobackup_folder_uri,
 * autobackup_last, autobackup_last_error.
 *
 * Failures are never silent: the error is stored for the Settings status
 * line and a notification (channel "golu_system") tells the user, with a
 * specific "folder missing - pick again" message when the picked folder
 * is gone or its permission was revoked.
 *
 * Manifest (registered by the parent): declare the nested receiver as
 * android:name=".AutoBackup$Receiver", exported=false.
 */
public final class AutoBackup {

    private static final String PREFS = "golu_study";
    private static final String K_ON = "autobackup_on";
    private static final String K_FOLDER = "autobackup_folder_uri";
    private static final String K_LAST = "autobackup_last";
    private static final String K_ERROR = "autobackup_last_error";

    private static final int REQUEST_CODE = 7301;
    private static final int NOTIFICATION_ID = 7301;
    private static final String CHANNEL_ID = "golu_system";

    private static final int BACKUP_HOUR = 3;
    private static final int BACKUP_MINUTE = 0;

    private AutoBackup() {
    }

    /** Result callback for {@link #runNow}; called on the main thread. */
    public interface Callback {
        void onDone(boolean ok, String message);
    }

    // ------------------------------------------------------------------ state

    public static boolean isOn(Context c) {
        return c != null && prefs(c).getBoolean(K_ON, false);
    }

    /** Switches auto backup on/off and arms or cancels the daily alarm. */
    public static void setOn(Context c, boolean on) {
        if (c == null) return;
        prefs(c).edit().putBoolean(K_ON, on).apply();
        schedule(c);
    }

    /** The picked folder's tree Uri, or null when none was picked. */
    public static Uri getFolderUri(Context c) {
        if (c == null) return null;
        String raw = prefs(c).getString(K_FOLDER, "");
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            return Uri.parse(raw.trim());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Stores the folder picked in Settings and takes the persistable
     * read/write permission so the daily alarm can use it after reboots.
     * Clears any previous folder error and (re)arms the alarm.
     */
    public static void setFolderUri(Context c, Uri uri) {
        if (c == null || uri == null) return;
        try {
            int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            c.getContentResolver().takePersistableUriPermission(uri, flags);
        } catch (Exception ignored) {
            // some providers only grant one of read/write; the backup run
            // itself checks the persisted permission and reports clearly
            try {
                c.getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignoredAgain) {
            }
        }
        prefs(c).edit()
                .putString(K_FOLDER, uri.toString())
                .putString(K_ERROR, "")
                .apply();
        schedule(c);
    }

    /** When the last successful auto backup finished (0 = never). */
    public static long getLastBackupMillis(Context c) {
        return c == null ? 0L : prefs(c).getLong(K_LAST, 0L);
    }

    /** Last failure in plain words ("" = no error). */
    public static String getLastError(Context c) {
        if (c == null) return "";
        String e = prefs(c).getString(K_ERROR, "");
        return e == null ? "" : e;
    }

    // -------------------------------------------------------------- scheduling

    /**
     * Arms the next daily ~03:00 alarm when auto backup is on, cancels
     * it when off. Exact when allowed, inexact while-idle fallback
     * otherwise (same pattern as ReminderReceiver).
     */
    public static void schedule(Context c) {
        if (c == null) return;
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            PendingIntent pi = alarmIntent(c);
            if (!isOn(c)) {
                am.cancel(pi);
                pi.cancel();
                return;
            }
            Calendar trigger = Calendar.getInstance();
            trigger.set(Calendar.HOUR_OF_DAY, BACKUP_HOUR);
            trigger.set(Calendar.MINUTE, BACKUP_MINUTE);
            trigger.set(Calendar.SECOND, 0);
            trigger.set(Calendar.MILLISECOND, 0);
            if (trigger.getTimeInMillis() <= System.currentTimeMillis()) {
                trigger.add(Calendar.DAY_OF_YEAR, 1);
            }
            long at = trigger.getTimeInMillis();
            if (Build.VERSION.SDK_INT >= 23) {
                if (canScheduleExact(am)) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                }
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (Exception ignored) {
        }
    }

    /** Boot / restore entry point: same as {@link #schedule}. */
    public static void rescheduleAll(Context c) {
        schedule(c);
    }

    private static PendingIntent alarmIntent(Context c) {
        Intent intent = new Intent(c, Receiver.class);
        intent.setAction("com.spdev.mypetgolu.ACTION_AUTO_BACKUP");
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, REQUEST_CODE, intent, flags);
    }

    private static boolean canScheduleExact(AlarmManager am) {
        if (Build.VERSION.SDK_INT < 31) return true;
        return am != null && am.canScheduleExactAlarms();
    }

    // ------------------------------------------------------------------- run

    /**
     * Runs a backup right now on a background thread (Settings "Back up
     * now" / test). The callback fires on the main thread with a plain
     * result message. Folder problems also raise the system
     * notification, same as the daily run.
     */
    public static void runNow(final Context c, final Callback cb) {
        if (c == null) {
            if (cb != null) cb.onDone(false, "No context.");
            return;
        }
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String[] result = doBackup(app);
                final boolean ok = result[0] == null;
                final String message = ok ? result[1] : result[0];
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        if (cb != null) cb.onDone(ok, message);
                    }
                });
            }
        }).start();
    }

    /**
     * Writes one backup into the picked folder. Returns
     * {errorOrNull, successMessage}. Blocking: call off the main thread.
     * On failure the error is stored and notified, never silent.
     */
    private static String[] doBackup(Context c) {
        Uri folder = getFolderUri(c);
        if (folder == null) {
            return fail(c, "Auto backup folder missing — pick again in Settings",
                    true);
        }
        if (!hasPersistedWritePermission(c, folder)) {
            return fail(c, "Auto backup folder missing — pick again in Settings",
                    true);
        }
        OutputStream out = null;
        try {
            ContentResolver resolver = c.getContentResolver();
            String treeDocId = DocumentsContract.getTreeDocumentId(folder);
            Uri parentDoc = DocumentsContract.buildDocumentUriUsingTree(
                    folder, treeDocId);
            Uri fileUri = DocumentsContract.createDocument(resolver, parentDoc,
                    "application/zip", Backup.backupFileName());
            if (fileUri == null) {
                return fail(c, "Auto backup could not create a file in the "
                        + "picked folder — pick the folder again in Settings", true);
            }
            out = resolver.openOutputStream(fileUri, "w");
            if (out == null) {
                return fail(c, "Auto backup could not open the backup file "
                        + "for writing.", false);
            }
            Backup.Summary summary = Backup.writeBackup(c, out);
            out.flush();
            if (summary == null || !summary.ok) {
                String why = summary == null ? "" : summary.error;
                return fail(c, "Auto backup failed"
                        + (why == null || why.trim().isEmpty()
                                ? "." : ": " + why.trim()), false);
            }
            prefs(c).edit()
                    .putLong(K_LAST, System.currentTimeMillis())
                    .putString(K_ERROR, "")
                    .apply();
            return new String[]{null,
                    "Auto backup saved (" + Backup.describe(summary) + ")."};
        } catch (SecurityException e) {
            return fail(c, "Auto backup folder missing — pick again in Settings",
                    true);
        } catch (Exception e) {
            String why = e.getMessage();
            return fail(c, "Auto backup failed"
                    + (why == null || why.trim().isEmpty()
                            ? "." : ": " + why.trim()), false);
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** Stores + notifies a failure and returns it in doBackup's shape. */
    private static String[] fail(Context c, String message, boolean folderProblem) {
        try {
            prefs(c).edit().putString(K_ERROR, message).apply();
        } catch (Exception ignored) {
        }
        notifyFailure(c, message, folderProblem);
        return new String[]{message, null};
    }

    private static boolean hasPersistedWritePermission(Context c, Uri folder) {
        try {
            List<UriPermission> perms =
                    c.getContentResolver().getPersistedUriPermissions();
            for (UriPermission p : perms) {
                if (p.isWritePermission() && folder.equals(p.getUri())) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    // ----------------------------------------------------------------- status

    /** Multi-line status for the Settings UI (English). */
    public static String statusText(Context c) {
        if (c == null) return "Auto backup: Off";
        StringBuilder b = new StringBuilder();
        b.append("Auto backup: ").append(isOn(c) ? "On (daily, about 3:00 AM)" : "Off");
        Uri folder = getFolderUri(c);
        b.append("\nFolder: ");
        if (folder == null) {
            b.append("Not picked");
        } else {
            b.append(folderDisplayName(c, folder));
            if (!hasPersistedWritePermission(c, folder)) {
                b.append(" (access lost — pick again)");
            }
        }
        long last = getLastBackupMillis(c);
        b.append("\nLast backup: ");
        if (last <= 0) {
            b.append("Never");
        } else {
            b.append(new SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US)
                    .format(new Date(last)));
        }
        String error = getLastError(c);
        if (!error.trim().isEmpty()) {
            b.append("\nLast error: ").append(error.trim());
        }
        return b.toString();
    }

    /** Human folder name from the provider, falling back to the Uri tail. */
    private static String folderDisplayName(Context c, Uri folder) {
        Cursor cursor = null;
        try {
            Uri doc = DocumentsContract.buildDocumentUriUsingTree(folder,
                    DocumentsContract.getTreeDocumentId(folder));
            cursor = c.getContentResolver().query(doc,
                    new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null && !name.trim().isEmpty()) return name.trim();
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) {
                try {
                    cursor.close();
                } catch (Exception ignored) {
                }
            }
        }
        String tail = folder.getLastPathSegment();
        if (tail == null || tail.trim().isEmpty()) return "Picked folder";
        int colon = tail.lastIndexOf(':');
        if (colon >= 0 && colon < tail.length() - 1) tail = tail.substring(colon + 1);
        return tail;
    }

    // ------------------------------------------------------------ notification

    private static void notifyFailure(Context c, String message,
                                      boolean folderProblem) {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                            != PackageManager.PERMISSION_GRANTED) {
                return; // error is still stored for the Settings status line
            }
            NotificationManager nm = (NotificationManager)
                    c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                        "System alerts", NotificationManager.IMPORTANCE_DEFAULT);
                channel.setDescription("Update and auto-backup alerts");
                nm.createNotificationChannel(channel);
            }
            Intent open = new Intent(c, SettingsActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent contentIntent = PendingIntent.getActivity(
                    c, NOTIFICATION_ID, open, flags);

            Notification.Builder builder;
            if (Build.VERSION.SDK_INT >= 26) {
                builder = new Notification.Builder(c, CHANNEL_ID);
            } else {
                builder = new Notification.Builder(c);
            }
            builder.setContentTitle(folderProblem
                            ? "Golu auto backup needs a folder"
                            : "Golu auto backup failed")
                    .setContentText(message)
                    .setStyle(new Notification.BigTextStyle().bigText(message))
                    .setSmallIcon(android.R.drawable.stat_sys_warning)
                    .setContentIntent(contentIntent)
                    .setAutoCancel(true);
            nm.notify(NOTIFICATION_ID, builder.build());
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- receiver

    /**
     * Daily alarm receiver. Manifest name: ".AutoBackup$Receiver".
     * Runs the backup, then re-arms for tomorrow even when it failed,
     * so one bad night does not stop auto backup for good.
     */
    public static class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            try {
                if (context == null) return;
                final Context app = context.getApplicationContext();
                if (!isOn(app)) return;
                final PendingResult pending = goAsync();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            doBackup(app);
                        } catch (Exception ignored) {
                        } finally {
                            schedule(app);
                            try {
                                pending.finish();
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }).start();
            } catch (Exception ignored) {
            }
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
