package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.TimePicker;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Schedules (v0.11.1): every pending scheduled message in one place,
 * opened from the Home "Schedules" button. Schedules can be created
 * manually here ("New scheduled message": date picker + time picker +
 * message text, delivered exactly as typed), edited by tapping one
 * (prefilled form, alarm re-armed), viewed and cancelled - and they
 * can still be created by asking in Chats, Talk or Live ("5 baje yaad
 * dilana RRB form"), where Golu composes the delivery message itself.
 * The alarm, notification and Direct Notification Reply flow are
 * untouched (ScheduleStore / ScheduleReceiver). It replaces the
 * scheduled-messages list that used to live inside Settings.
 */
public class SchedulesActivity extends Activity {

    private LinearLayout body;
    private boolean destroyed = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);

        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, "Schedules"), Ui.matchWrap());

        ScrollView sv = new ScrollView(this);
        // fillViewport + a weighted empty view keep the empty state
        // centred in the space below the header, never floating up.
        sv.setFillViewport(true);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 12), Ui.dp(this, 4),
                Ui.dp(this, 12), Ui.dp(this, 16));
        sv.addView(body, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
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

        // Manual creation is always available, empty list or not.
        TextView newBtn = Ui.button(this, "+ New scheduled message", Ui.ACCENT);
        newBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showScheduleForm(null);
            }
        });
        LinearLayout.LayoutParams newLp = Ui.matchWrap();
        newLp.topMargin = Ui.dp(this, 8);
        body.addView(newBtn, newLp);

        List<ScheduleStore.Item> pending = new ArrayList<>();
        for (ScheduleStore.Item item : ScheduleStore.list(this)) {
            if (!item.done) pending.add(item);
        }

        if (pending.isEmpty()) {
            TextView empty = Ui.empty(this,
                    "No scheduled messages yet.\n"
                            + "Tap \"New scheduled message\" to write one "
                            + "yourself, or chat, Talk ya Live me bolo: "
                            + "\"5 baje yaad dilana RRB form bharna hai\" - "
                            + "us samay message chat me aayega aur "
                            + "notification se seedha reply bhi de sakte ho.");
            empty.setGravity(Gravity.CENTER);
            body.addView(empty, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            return;
        }

        body.addView(Ui.section(this, "Scheduled Messages"), Ui.matchWrap());
        for (final ScheduleStore.Item item : pending) {
            body.addView(scheduleCard(item));
        }
        TextView note = new TextView(this);
        note.setText("Tap a schedule to edit it. New schedules can be "
                + "written here, or made by asking in Chats, Talk or Live.");
        note.setTextSize(12f);
        note.setTextColor(Ui.MUTED);
        note.setPadding(Ui.dp(this, 4), Ui.dp(this, 8),
                Ui.dp(this, 4), Ui.dp(this, 4));
        body.addView(note, Ui.matchWrap());
    }

    /** One scheduled message: text, when, Edit and Cancel buttons. */
    private View scheduleCard(final ScheduleStore.Item item) {
        LinearLayout card = Ui.card(this);

        TextView text = new TextView(this);
        text.setText(item.text == null || item.text.trim().isEmpty()
                ? "(no text)" : item.text);
        text.setTextSize(15f);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setTextColor(Ui.INK);
        card.addView(text, Ui.matchWrap());

        TextView when = new TextView(this);
        String whenText = formatWhen(item.trigger);
        if ("manual".equals(item.source)) {
            whenText += "  •  Manual";
        } else if ("ai".equals(item.source)) {
            whenText += "  •  " + Prefs.getBuddyName(this);
        }
        if (item.chatTitle != null && !item.chatTitle.trim().isEmpty()) {
            whenText += "  •  " + item.chatTitle.trim();
        }
        when.setText(whenText);
        when.setTextSize(13f);
        when.setTextColor(Ui.MUTED);
        when.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 10));
        card.addView(when, Ui.matchWrap());

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);

        TextView editBtn = Ui.button(this, "Edit", Ui.ACCENT);
        editBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showScheduleForm(item);
            }
        });
        buttons.addView(editBtn, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView cancelBtn = Ui.button(this, "Cancel schedule", Ui.RED);
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmCancel(item);
            }
        });
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cancelLp.leftMargin = Ui.dp(this, 8);
        buttons.addView(cancelBtn, cancelLp);

        card.addView(buttons, Ui.matchWrap());

        // Tap the card itself = edit, prefilled (same as the Edit button).
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showScheduleForm(item);
            }
        });

        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(this, 8);
        card.setLayoutParams(lp);
        return card;
    }

    private void confirmCancel(final ScheduleStore.Item item) {
        Ui.confirm(SchedulesActivity.this,
                "Cancel scheduled message?",
                item.text,
                new Ui.ConfirmCallback() {
                    @Override
                    public void onYes() {
                        ScheduleStore.cancel(
                                SchedulesActivity.this, item.id);
                        Ui.toast(SchedulesActivity.this,
                                "Schedule cancelled");
                        refresh();
                    }
                });
    }

    // ------------------------------------------------------- create / edit

    /**
     * The manual schedule form: message text + date + time. With
     * {@code existing} null it creates a new schedule; otherwise it is
     * prefilled from that item and saving updates it in place (same
     * id, alarm re-armed). The text is stored exactly as typed - a
     * manual message is never rewritten by the AI. Invalid input
     * (blank message, past time) keeps the form open with a toast.
     */
    private void showScheduleForm(final ScheduleStore.Item existing) {
        final Calendar when = Calendar.getInstance();
        if (existing != null && existing.trigger > System.currentTimeMillis()) {
            when.setTimeInMillis(existing.trigger);
        } else {
            // Default: one hour from now, on the minute.
            when.add(Calendar.HOUR_OF_DAY, 1);
        }
        when.set(Calendar.SECOND, 0);
        when.set(Calendar.MILLISECOND, 0);

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(Ui.dp(this, 20), Ui.dp(this, 8),
                Ui.dp(this, 20), Ui.dp(this, 4));

        final EditText messageInput = new EditText(this);
        messageInput.setHint("Message - exactly this will be delivered");
        messageInput.setTextSize(15f);
        messageInput.setTextColor(Ui.INK);
        messageInput.setHintTextColor(Ui.MUTED);
        messageInput.setMinLines(3);
        messageInput.setGravity(Gravity.TOP);
        messageInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        messageInput.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 12));
        messageInput.setPadding(Ui.dp(this, 12), Ui.dp(this, 10),
                Ui.dp(this, 12), Ui.dp(this, 10));
        if (existing != null && existing.text != null) {
            messageInput.setText(existing.text);
            messageInput.setSelection(messageInput.getText().length());
        }
        form.addView(messageInput, Ui.matchWrap());

        final TextView dateBtn = Ui.chip(this, "", false);
        final TextView timeBtn = Ui.chip(this, "", false);
        Runnable updateLabels = new Runnable() {
            @Override
            public void run() {
                dateBtn.setText("Date: " + new SimpleDateFormat(
                        "EEE, dd MMM yyyy", Locale.US)
                        .format(new Date(when.getTimeInMillis())));
                timeBtn.setText("Time: " + new SimpleDateFormat(
                        "HH:mm", Locale.US)
                        .format(new Date(when.getTimeInMillis())));
            }
        };
        updateLabels.run();

        dateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new DatePickerDialog(SchedulesActivity.this,
                        new DatePickerDialog.OnDateSetListener() {
                            @Override
                            public void onDateSet(DatePicker view, int year,
                                                  int month, int day) {
                                when.set(Calendar.YEAR, year);
                                when.set(Calendar.MONTH, month);
                                when.set(Calendar.DAY_OF_MONTH, day);
                                updateLabels.run();
                            }
                        },
                        when.get(Calendar.YEAR),
                        when.get(Calendar.MONTH),
                        when.get(Calendar.DAY_OF_MONTH)).show();
            }
        });
        timeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new TimePickerDialog(SchedulesActivity.this,
                        new TimePickerDialog.OnTimeSetListener() {
                            @Override
                            public void onTimeSet(TimePicker view,
                                                  int hourOfDay, int minute) {
                                when.set(Calendar.HOUR_OF_DAY, hourOfDay);
                                when.set(Calendar.MINUTE, minute);
                                when.set(Calendar.SECOND, 0);
                                when.set(Calendar.MILLISECOND, 0);
                                updateLabels.run();
                            }
                        },
                        when.get(Calendar.HOUR_OF_DAY),
                        when.get(Calendar.MINUTE), true).show();
            }
        });

        LinearLayout pickers = new LinearLayout(this);
        pickers.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams dateLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dateLp.topMargin = Ui.dp(this, 12);
        pickers.addView(dateBtn, dateLp);
        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        timeLp.topMargin = Ui.dp(this, 12);
        timeLp.leftMargin = Ui.dp(this, 8);
        pickers.addView(timeBtn, timeLp);
        form.addView(pickers, Ui.matchWrap());

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(existing == null
                        ? "New scheduled message" : "Edit scheduled message")
                .setView(form)
                .setPositiveButton(existing == null ? "Save schedule" : "Save changes",
                        null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface d) {
                // Override after show so invalid input keeps the form
                // open instead of dismissing it.
                dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                        .setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                String text = messageInput.getText()
                                        .toString().trim();
                                if (text.isEmpty()) {
                                    Ui.toast(SchedulesActivity.this,
                                            "Message likho pehle");
                                    return;
                                }
                                long trigger = when.getTimeInMillis();
                                if (trigger <= System.currentTimeMillis()) {
                                    Ui.toast(SchedulesActivity.this,
                                            "Pick a future date and time");
                                    return;
                                }
                                ScheduleStore.Item saved = existing == null
                                        ? ScheduleStore.scheduleManual(
                                                SchedulesActivity.this,
                                                trigger, text)
                                        : ScheduleStore.update(
                                                SchedulesActivity.this,
                                                existing.id, trigger, text);
                                if (saved == null) {
                                    Ui.toast(SchedulesActivity.this,
                                            existing == null
                                                    ? "Schedule save nahi hua"
                                                    : "Ye schedule ab nahi hai");
                                    dialog.dismiss();
                                    refresh();
                                    return;
                                }
                                Ui.toast(SchedulesActivity.this,
                                        existing == null
                                                ? "Scheduled message saved"
                                                : "Schedule updated");
                                dialog.dismiss();
                                refresh();
                            }
                        });
            }
        });
        dialog.show();
    }

    private static String formatWhen(long triggerMillis) {
        return new SimpleDateFormat("EEE, dd MMM yyyy, HH:mm", Locale.US)
                .format(new Date(triggerMillis));
    }
}
