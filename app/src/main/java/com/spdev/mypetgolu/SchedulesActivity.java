package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Schedules (v0.11.1): every pending scheduled message in one place,
 * opened from the Home "Schedules" button. This screen only lists,
 * views and cancels - creation still happens by asking in Chats,
 * Talk or Live ("5 baje yaad dilana RRB form"), and the alarm,
 * notification and Direct Notification Reply flow are untouched
 * (ScheduleStore / ScheduleReceiver). It replaces the scheduled-
 * messages list that used to live inside Settings.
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

        List<ScheduleStore.Item> pending = new ArrayList<>();
        for (ScheduleStore.Item item : ScheduleStore.list(this)) {
            if (!item.done) pending.add(item);
        }

        if (pending.isEmpty()) {
            TextView empty = Ui.empty(this,
                    "No scheduled messages yet.\n"
                            + "Chat, Talk ya Live me bolo: \"5 baje yaad "
                            + "dilana RRB form bharna hai\" - us samay "
                            + "message chat me aayega aur notification se "
                            + "seedha reply bhi de sakte ho.");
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
        note.setText("Tap a schedule to view it in full. "
                + "New schedules are made by asking in Chats, Talk or Live.");
        note.setTextSize(12f);
        note.setTextColor(Ui.MUTED);
        note.setPadding(Ui.dp(this, 4), Ui.dp(this, 8),
                Ui.dp(this, 4), Ui.dp(this, 4));
        body.addView(note, Ui.matchWrap());
    }

    /** One scheduled message: text, when, and a Cancel button. */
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
        if (item.chatTitle != null && !item.chatTitle.trim().isEmpty()) {
            whenText += "  •  " + item.chatTitle.trim();
        }
        when.setText(whenText);
        when.setTextSize(13f);
        when.setTextColor(Ui.MUTED);
        when.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 10));
        card.addView(when, Ui.matchWrap());

        TextView cancelBtn = Ui.button(this, "Cancel schedule", Ui.RED);
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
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
        });
        card.addView(cancelBtn, Ui.matchWrap());

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                viewSchedule(item);
            }
        });

        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.topMargin = Ui.dp(this, 8);
        card.setLayoutParams(lp);
        return card;
    }

    /** Full view of one schedule (the card text may be long). */
    private void viewSchedule(final ScheduleStore.Item item) {
        String message = (item.text == null ? "" : item.text)
                + "\n\nWhen: " + formatWhen(item.trigger)
                + (item.chatTitle == null || item.chatTitle.trim().isEmpty()
                        ? "" : "\nChat: " + item.chatTitle.trim());
        new AlertDialog.Builder(this)
                .setTitle("Scheduled message")
                .setMessage(message)
                .setPositiveButton("Close", null)
                .setNegativeButton("Cancel schedule",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                ScheduleStore.cancel(
                                        SchedulesActivity.this, item.id);
                                Ui.toast(SchedulesActivity.this,
                                        "Schedule cancelled");
                                refresh();
                            }
                        })
                .show();
    }

    private static String formatWhen(long triggerMillis) {
        return new SimpleDateFormat("EEE, dd MMM yyyy, HH:mm", Locale.US)
                .format(new Date(triggerMillis));
    }
}
