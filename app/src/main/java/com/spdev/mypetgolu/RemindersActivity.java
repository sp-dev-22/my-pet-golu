package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.DatePicker;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.TimePicker;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Reminders: every reminder in one place (v0.9.4).
 *
 * - Exact alarms: shows whether Golu may use exact alarms and opens the
 *   system setting when it may not. Without exact alarms every reminder
 *   falls back to an inexact while-idle alarm, which Android may defer
 *   by minutes in Doze - that is why reminders used to arrive 1-2
 *   minutes late, and it is surfaced here instead of failing silently.
 * - Daily study reminder: the global daily reminder, moved here out of
 *   Settings (same time + on/off, same exact scheduling, request code
 *   7001 - only its screen moved).
 * - My reminders: every custom reminder the AI set with [REMINDER:]
 *   markers (title + date + time), each with edit (title / date & time),
 *   delete, and its own on/off switch. A switched-off reminder stays
 *   listed but has no alarm. Times are stored with :00 seconds.
 * All rows rebuild on resume, and opening this screen re-arms every
 * alarm, so an exact-alarm permission granted in system settings takes
 * effect on the reminders already set.
 */
public class RemindersActivity extends Activity {

    private LinearLayout body;
    private boolean destroyed = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);

        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, "Reminders"), Ui.matchWrap());

        ScrollView sv = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 16));
        sv.addView(body, Ui.matchWrap());
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Coming back from system settings (exact alarms) re-arms every
        // alarm with the permission as it now stands - exact when allowed.
        if (Prefs.isReminderOn(this)) ReminderReceiver.schedule(this);
        ReminderReceiver.rescheduleAllCustom(this);
        refresh();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    // ------------------------------------------------------------------ build

    private void refresh() {
        if (destroyed || body == null) return;
        body.removeAllViews();

        // ---------------------------------------------------------- exact alarms
        body.addView(Ui.section(this, "Exact alarms"));
        final boolean exact = ReminderReceiver.canScheduleExact(this);
        body.addView(row("Exact alarms", exact ? "Allowed" : "Not allowed - tap to allow",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (Build.VERSION.SDK_INT >= 31) {
                            Intent i = new Intent(
                                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                            i.setData(Uri.fromParts("package", getPackageName(), null));
                            startActivity(i);
                        } else {
                            Ui.toast(RemindersActivity.this,
                                    "Exact alarms are always allowed on this Android version");
                        }
                    }
                }));
        if (!exact) {
            body.addView(note("Exact alarms are not allowed for Golu, so every "
                    + "reminder below fires as an inexact alarm and may arrive "
                    + "a few minutes late. Tap the row above and turn on "
                    + "\"Alarms & reminders\" for Golu to get reminders on time."));
        }

        // ------------------------------------------------- daily study reminder
        body.addView(Ui.section(this, "Daily study reminder"));
        body.addView(row("Daily study reminder", onOff(Prefs.isReminderOn(this)),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        onToggleGlobal();
                    }
                }));
        String timeLabel = String.format(Locale.US, "%02d:%02d",
                Prefs.getReminderHour(this), Prefs.getReminderMinute(this));
        body.addView(row("Time", timeLabel, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new TimePickerDialog(RemindersActivity.this,
                        new TimePickerDialog.OnTimeSetListener() {
                            @Override
                            public void onTimeSet(TimePicker view, int hourOfDay, int minute) {
                                Prefs.setReminderTime(RemindersActivity.this, hourOfDay, minute);
                                if (Prefs.isReminderOn(RemindersActivity.this)) {
                                    ReminderReceiver.schedule(RemindersActivity.this);
                                }
                                refresh();
                            }
                        },
                        Prefs.getReminderHour(RemindersActivity.this),
                        Prefs.getReminderMinute(RemindersActivity.this), true).show();
            }
        }));

        // --------------------------------------------------------- my reminders
        body.addView(Ui.section(this, "My reminders"));
        List<Skills.Reminder> all = Prefs.getCustomReminders(this);
        java.util.Collections.sort(all, new java.util.Comparator<Skills.Reminder>() {
            @Override
            public int compare(Skills.Reminder a, Skills.Reminder b) {
                return a.triggerMillis < b.triggerMillis ? -1
                        : (a.triggerMillis > b.triggerMillis ? 1 : 0);
            }
        });
        if (all.isEmpty()) {
            body.addView(Ui.empty(this, "No reminders yet\nAsk "
                    + Prefs.getBuddyName(this)
                    + " in Talk or Chat to remind you, e.g. \"Remind me tomorrow "
                    + "at 7:30 to revise Hindi\""));
        } else {
            for (final Skills.Reminder r : all) {
                body.addView(reminderRow(r));
            }
        }
        body.addView(note("Reminders are set by " + Prefs.getBuddyName(this)
                + " when you ask for one in Talk or Chat. Tap a reminder to "
                + "edit its title or time, or to delete it."));
    }

    // ------------------------------------------------------------------ actions

    /** Flips the global daily reminder; same scheduling as Settings used to do. */
    private void onToggleGlobal() {
        boolean on = !Prefs.isReminderOn(this);
        Prefs.setReminderOn(this, on);
        if (on) {
            ReminderReceiver.schedule(this);
            if (!ReminderReceiver.canScheduleExact(this)) {
                Ui.toast(this, "Exact alarms are not allowed for Golu - the reminder "
                        + "may arrive late. Allow it in system settings.");
            }
        } else {
            ReminderReceiver.cancel(this);
        }
        refresh();
    }

    /** Flips one custom reminder's own switch (alarm cancelled / re-armed). */
    private void onToggleReminder(final Skills.Reminder r) {
        if (r.enabled) {
            Prefs.updateCustomReminder(this, r.id, r.triggerMillis, r.text, false);
            ReminderReceiver.cancelCustomAlarm(this, r);
            refresh();
            return;
        }
        if (r.triggerMillis <= System.currentTimeMillis()) {
            Ui.toast(this, "That time has already passed - change the time first");
            return;
        }
        Prefs.updateCustomReminder(this, r.id, r.triggerMillis, r.text, true);
        ReminderReceiver.scheduleCustomAlarm(this, r);
        if (!ReminderReceiver.canScheduleExact(this)) {
            Ui.toast(this, "Reminder on, but exact alarms are not allowed - it may be late");
        }
        refresh();
    }

    private void onEditMenu(final Skills.Reminder r) {
        new AlertDialog.Builder(this)
                .setTitle(r.text)
                .setItems(new String[]{"Edit title", "Change date & time", "Delete"},
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                if (which == 0) onEditReminderTitle(r);
                                else if (which == 1) onChangeReminderTime(r);
                                else onDeleteReminder(r);
                            }
                        })
                .show();
    }

    private void onEditReminderTitle(final Skills.Reminder r) {
        Ui.input(this, "Edit reminder", "Reminder text", r.text, new Ui.InputCallback() {
            @Override
            public void onInput(String text) {
                if (text == null || text.isEmpty()) return;
                Prefs.updateCustomReminder(RemindersActivity.this,
                        r.id, r.triggerMillis, text, r.enabled);
                if (r.enabled && r.triggerMillis > System.currentTimeMillis()) {
                    // the alarm carries the old title in its extras:
                    // re-arm it so the notification shows the new one
                    ReminderReceiver.cancelCustomAlarm(RemindersActivity.this, r);
                    ReminderReceiver.scheduleCustomAlarm(RemindersActivity.this,
                            new Skills.Reminder(r.id, r.triggerMillis, text, r.enabled));
                }
                refresh();
            }
        });
    }

    /** Date picker, then time picker; the new trigger keeps :00 seconds. */
    private void onChangeReminderTime(final Skills.Reminder r) {
        Calendar current = Calendar.getInstance();
        current.setTimeInMillis(r.triggerMillis);
        new DatePickerDialog(this,
                new DatePickerDialog.OnDateSetListener() {
                    @Override
                    public void onDateSet(DatePicker view, final int year,
                                          final int month, final int day) {
                        new TimePickerDialog(RemindersActivity.this,
                                new TimePickerDialog.OnTimeSetListener() {
                                    @Override
                                    public void onTimeSet(TimePicker view,
                                                          int hourOfDay, int minute) {
                                        Calendar c = Calendar.getInstance();
                                        c.set(year, month, day, hourOfDay, minute, 0);
                                        c.set(Calendar.MILLISECOND, 0);
                                        if (c.getTimeInMillis()
                                                <= System.currentTimeMillis()) {
                                            Ui.toast(RemindersActivity.this,
                                                    "Pick a future date and time");
                                            return;
                                        }
                                        Prefs.updateCustomReminder(RemindersActivity.this,
                                                r.id, c.getTimeInMillis(), r.text, r.enabled);
                                        if (r.enabled) {
                                            ReminderReceiver.cancelCustomAlarm(
                                                    RemindersActivity.this, r);
                                            ReminderReceiver.scheduleCustomAlarm(
                                                    RemindersActivity.this,
                                                    new Skills.Reminder(r.id,
                                                            c.getTimeInMillis(), r.text,
                                                            r.enabled));
                                            if (!ReminderReceiver.canScheduleExact(
                                                    RemindersActivity.this)) {
                                                Ui.toast(RemindersActivity.this,
                                                        "Reminder moved, but exact alarms "
                                                        + "are not allowed - it may be late");
                                            }
                                        }
                                        refresh();
                                    }
                                },
                                current.get(Calendar.HOUR_OF_DAY),
                                current.get(Calendar.MINUTE), true).show();
                    }
                },
                current.get(Calendar.YEAR),
                current.get(Calendar.MONTH),
                current.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void onDeleteReminder(final Skills.Reminder r) {
        Ui.confirm(this, "Delete reminder?",
                "\"" + r.text + "\" (" + formatTime(r.triggerMillis) + ")",
                new Ui.ConfirmCallback() {
                    @Override
                    public void onYes() {
                        ReminderReceiver.cancelCustomAlarm(RemindersActivity.this, r);
                        Prefs.removeCustomReminder(RemindersActivity.this, r.id);
                        refresh();
                    }
                });
    }

    // -------------------------------------------------------------------- rows

    /** One custom reminder: title + date/time, its ON/OFF switch, delete. */
    private LinearLayout reminderRow(final Skills.Reminder r) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 12));
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 11), Ui.dp(this, 12), Ui.dp(this, 11));
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.bottomMargin = Ui.dp(this, 8);
        row.setLayoutParams(lp);

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(r.text);
        title.setTextSize(15f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(r.enabled ? Ui.INK : Ui.MUTED);
        text.addView(title, Ui.matchWrap());
        TextView sub = new TextView(this);
        String when = formatTime(r.triggerMillis);
        if (!r.enabled) {
            when += "  •  Off";
        } else if (r.triggerMillis <= System.currentTimeMillis()) {
            when += "  •  Passed";
        }
        sub.setText(when);
        sub.setTextSize(12f);
        sub.setTextColor(Ui.MUTED);
        text.addView(sub, Ui.matchWrap());
        text.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onEditMenu(r);
            }
        });
        row.addView(text, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView toggle = new TextView(this);
        toggle.setText(r.enabled ? "ON" : "OFF");
        toggle.setTextSize(14f);
        toggle.setTypeface(Typeface.DEFAULT_BOLD);
        toggle.setTextColor(r.enabled ? Ui.GREEN : Ui.MUTED);
        toggle.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        toggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onToggleReminder(r);
            }
        });
        row.addView(toggle, Ui.wrapWrap());

        TextView x = new TextView(this);
        x.setText("✕");
        x.setTextSize(16f);
        x.setTypeface(Typeface.DEFAULT_BOLD);
        x.setTextColor(Ui.RED);
        x.setPadding(Ui.dp(this, 10), Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2));
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onDeleteReminder(r);
            }
        });
        row.addView(x, Ui.wrapWrap());
        return row;
    }

    /** Tappable card row: label on the left, value on the right (as in Settings). */
    private LinearLayout row(String label, String value, View.OnClickListener click) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 12));
        r.setPadding(Ui.dp(this, 12), Ui.dp(this, 13), Ui.dp(this, 12), Ui.dp(this, 13));
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.bottomMargin = Ui.dp(this, 8);
        r.setLayoutParams(lp);

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(15f);
        l.setTextColor(Ui.INK);
        r.addView(l, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(14f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setTextColor(Ui.MUTED);
        v.setGravity(Gravity.RIGHT);
        r.addView(v, Ui.wrapWrap());

        if (click != null) r.setOnClickListener(click);
        return r;
    }

    private TextView note(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12f);
        tv.setTextColor(Ui.MUTED);
        tv.setPadding(Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 4));
        return tv;
    }

    private static String onOff(boolean on) {
        return on ? "ON" : "OFF";
    }

    /** "07 Dec 2026, 07:30" in Asia/Kolkata, as in ReminderReceiver toasts. */
    private static String formatTime(long triggerMillis) {
        SimpleDateFormat f = new SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Kolkata"));
        return f.format(new Date(triggerMillis));
    }
}
