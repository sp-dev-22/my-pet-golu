package com.spdev.mypetgolu;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * System alerts, SP Launcher style. Currently one alert: a new Golu
 * build on GitHub. The "golu-latest" release is a rolling release, so
 * instead of comparing version tags this fetches the release JSON and
 * watches the APK asset's updated_at + size. The first successful check
 * only records a baseline (no notification); when the asset later
 * changes, one notification is posted for that build and never repeated
 * for the same asset (prefs sysalert_alerted_key).
 *
 * Checks are throttled to about once a day (sysalert_last_check), run
 * from a daily alarm, and are silent when offline - errors are ignored,
 * no toast, and the throttle timestamp is only stored on success so the
 * next alarm retries. Settings can force a check with
 * {@link #checkNow} and show the plain-words result.
 *
 * Manifest (registered by the parent): declare the nested receiver as
 * android:name=".SystemAlerts$Receiver", exported=false.
 * (Auto-backup failure alerts live in AutoBackup; both share the
 * "golu_system" notification channel.)
 */
public final class SystemAlerts {

    private static final String PREFS = "golu_study";
    private static final String K_ON = "sysalert_on";
    private static final String K_LAST_CHECK = "sysalert_last_check";
    private static final String K_SEEN_KEY = "sysalert_seen_key";
    private static final String K_ALERTED_KEY = "sysalert_alerted_key";

    private static final String RELEASE_API =
            "https://api.github.com/repos/sp-dev-22/my-pet-golu/releases/tags/golu-latest";
    private static final String RELEASE_PAGE =
            "https://github.com/sp-dev-22/my-pet-golu/releases/tag/golu-latest";

    private static final int REQUEST_CODE = 7401;
    private static final int NOTIFICATION_ID = 7401;
    private static final String CHANNEL_ID = "golu_system";

    /** Daily alarm time and the minimum gap between automatic checks. */
    private static final int CHECK_HOUR = 10;
    private static final long THROTTLE_MILLIS = 20L * 60L * 60L * 1000L;

    private SystemAlerts() {
    }

    /** Result callback for {@link #checkNow}; called on the main thread. */
    public interface Callback {
        void onResult(String message);
    }

    // ------------------------------------------------------------------ state

    /** Update alerts on/off (default on). */
    public static boolean isOn(Context c) {
        return c != null && prefs(c).getBoolean(K_ON, true);
    }

    /** Switches update alerts on/off and arms or cancels the daily alarm. */
    public static void setOn(Context c, boolean on) {
        if (c == null) return;
        prefs(c).edit().putBoolean(K_ON, on).apply();
        schedule(c);
    }

    /** Installed versionName, for Settings / notification text. */
    public static String currentVersion(Context c) {
        try {
            PackageInfo info = c.getPackageManager()
                    .getPackageInfo(c.getPackageName(), 0);
            if (info != null && info.versionName != null
                    && !info.versionName.trim().isEmpty()) {
                return info.versionName.trim();
            }
        } catch (Exception ignored) {
        }
        return "unknown";
    }

    // -------------------------------------------------------------- scheduling

    /**
     * Arms the next daily ~10:00 check when alerts are on, cancels it
     * when off. Exact when allowed, inexact while-idle fallback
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
            trigger.set(Calendar.HOUR_OF_DAY, CHECK_HOUR);
            trigger.set(Calendar.MINUTE, 0);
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
        intent.setAction("com.spdev.mypetgolu.ACTION_SYSTEM_ALERTS_CHECK");
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, REQUEST_CODE, intent, flags);
    }

    private static boolean canScheduleExact(AlarmManager am) {
        if (Build.VERSION.SDK_INT < 31) return true;
        return am != null && am.canScheduleExactAlarms();
    }

    // ------------------------------------------------------------------ check

    /**
     * Manual check for a Settings button: ignores the daily throttle and
     * the on/off switch (the user asked), posts the update notification
     * too when a new build is found, and reports a plain-words result on
     * the main thread.
     */
    public static void checkNow(final Context c, final Callback cb) {
        if (c == null) {
            if (cb != null) cb.onResult("Could not check for updates.");
            return;
        }
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String message = check(app, true);
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        if (cb != null) cb.onResult(message);
                    }
                });
            }
        }).start();
    }

    /**
     * One check, blocking: call off the main thread. Returns a
     * plain-words result for manual checks; automatic checks ignore it.
     * Offline / GitHub errors are silent for automatic checks and only
     * described in the returned string for manual ones.
     */
    private static String check(Context c, boolean manual) {
        long now = System.currentTimeMillis();
        if (!manual) {
            if (!isOn(c)) return "";
            long last = prefs(c).getLong(K_LAST_CHECK, 0L);
            if (last > 0 && now - last < THROTTLE_MILLIS) return "";
        }

        JSONObject release;
        try {
            release = fetchRelease();
        } catch (Exception e) {
            // silent offline: do not stamp last_check, next alarm retries
            return manual
                    ? "Could not check for updates (no internet, or GitHub "
                            + "did not answer). Try again later."
                    : "";
        }
        if (release == null) {
            return manual ? "Could not check for updates. Try again later." : "";
        }

        try {
            String releaseName = release.optString("name", "").trim();
            String pageUrl = release.optString("html_url", "").trim();
            if (pageUrl.isEmpty()) pageUrl = RELEASE_PAGE;

            // the APK asset is the build identity for a rolling release
            String assetName = "";
            String assetUpdated = "";
            long assetSize = 0L;
            JSONArray assets = release.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.optJSONObject(i);
                    if (asset == null) continue;
                    String name = asset.optString("name", "");
                    if (assetName.isEmpty()
                            || name.toLowerCase(Locale.US).endsWith(".apk")) {
                        assetName = name;
                        assetUpdated = asset.optString("updated_at", "");
                        assetSize = asset.optLong("size", 0L);
                        if (name.toLowerCase(Locale.US).endsWith(".apk")) break;
                    }
                }
            }
            String key;
            if (!assetUpdated.isEmpty() || assetSize > 0) {
                key = assetName + "|" + assetUpdated + "|" + assetSize;
            } else {
                key = release.optString("tag_name", "") + "|"
                        + release.optString("published_at", "") + "|" + releaseName;
            }

            SharedPreferences sp = prefs(c);
            String seen = sp.getString(K_SEEN_KEY, "");
            String alerted = sp.getString(K_ALERTED_KEY, "");
            boolean firstRun = seen == null || seen.isEmpty();
            boolean changed = !firstRun && !key.equals(seen);
            boolean alreadyAlerted = key.equals(alerted);

            SharedPreferences.Editor editor = sp.edit()
                    .putLong(K_LAST_CHECK, now)
                    .putString(K_SEEN_KEY, key);
            if (firstRun) {
                // baseline only: whatever is on GitHub now is treated as
                // already known, so existing users are not told to
                // "update" to the build they may already have
                editor.putString(K_ALERTED_KEY, key);
            }
            editor.apply();

            String version = currentVersion(c);
            if (changed && !alreadyAlerted) {
                sp.edit().putString(K_ALERTED_KEY, key).apply();
                String title = "Golu update available";
                String text = (releaseName.isEmpty() ? "A new Golu build"
                        : releaseName)
                        + " is on GitHub. You have v" + version
                        + " — tap to download the new APK.";
                notifyUpdate(c, title, text, pageUrl);
                return "Update available: "
                        + (releaseName.isEmpty() ? "a new Golu build" : releaseName)
                        + " is on GitHub. You have v" + version + ".";
            }

            if (manual && firstRun && assetNewerThanInstall(c, assetUpdated)) {
                // No baseline to compare with, but the APK on GitHub was
                // uploaded after this copy was installed: worth saying so
                // on a manual check (still no surprise notification).
                return "A Golu build newer than your installed v" + version
                        + " may be on GitHub"
                        + (releaseName.isEmpty() ? "" : " (" + releaseName + ")")
                        + ". Open the release page to compare.";
            }
            return "You are on the latest Golu build (v" + version + ").";
        } catch (Exception e) {
            return manual ? "Could not check for updates. Try again later." : "";
        }
    }

    /** True when the GitHub asset was uploaded well after this install. */
    private static boolean assetNewerThanInstall(Context c, String assetUpdated) {
        try {
            if (assetUpdated == null || assetUpdated.trim().isEmpty()) return false;
            SimpleDateFormat format =
                    new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date uploaded = format.parse(assetUpdated.trim());
            if (uploaded == null) return false;
            PackageInfo info = c.getPackageManager()
                    .getPackageInfo(c.getPackageName(), 0);
            long installedAt = Math.max(info.firstInstallTime, info.lastUpdateTime);
            // an hour of slack: installing the very build that was just
            // uploaded must not look like an update
            return uploaded.getTime() > installedAt + 3600000L;
        } catch (Exception e) {
            return false;
        }
    }

    /** GETs the golu-latest release JSON. Throws on any failure. */
    private static JSONObject fetchRelease() throws Exception {
        HttpURLConnection conn = null;
        BufferedReader reader = null;
        try {
            conn = (HttpURLConnection) new URL(RELEASE_API).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "Golu-Android");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("GitHub HTTP " + code);
            }
            InputStream in = conn.getInputStream();
            reader = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder body = new StringBuilder();
            char[] buffer = new char[4096];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                body.append(buffer, 0, read);
                if (body.length() > 1024 * 1024) break; // release JSON is small
            }
            return new JSONObject(body.toString());
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Exception ignored) {
                }
            }
            if (conn != null) conn.disconnect();
        }
    }

    // ------------------------------------------------------------ notification

    private static void notifyUpdate(Context c, String title, String text,
                                     String pageUrl) {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                            != PackageManager.PERMISSION_GRANTED) {
                return;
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
            Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse(pageUrl));
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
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
            builder.setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentIntent(contentIntent)
                    .setAutoCancel(true);
            nm.notify(NOTIFICATION_ID, builder.build());
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- receiver

    /**
     * Daily check receiver. Manifest name: ".SystemAlerts$Receiver".
     * Runs the throttled check, then re-arms for tomorrow.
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
                            check(app, false);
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
