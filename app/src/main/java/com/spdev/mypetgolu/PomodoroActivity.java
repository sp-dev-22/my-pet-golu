package com.spdev.mypetgolu;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Pomodoro timer (v0.9.5 C): 25-minute focus / 5-minute break cycles,
 * Start / Pause / Reset, big countdown. In-app only: a plain
 * Handler/Runnable on the UI thread, no foreground service - leaving
 * this screen (or the app) pauses the timer, and the screen says so.
 * A toast marks the end of each session; there is no vibration - the
 * app does not vibrate anywhere else either.
 */
public class PomodoroActivity extends Activity {

    private static final long FOCUS_MS = 25 * 60 * 1000L;
    private static final long BREAK_MS = 5 * 60 * 1000L;
    private static final long TICK_MS = 1000L;

    private final Handler handler = new Handler();
    private boolean running = false;
    private boolean isBreak = false;
    private long remainingMs = FOCUS_MS;
    private int completedFocus = 0;
    private boolean destroyed = false;

    private TextView phaseTv;
    private TextView timerTv;
    private TextView countTv;
    private TextView startPauseBtn;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (destroyed || !running) return;
            remainingMs -= TICK_MS;
            if (remainingMs <= 0) {
                onPhaseDone();
                return;
            }
            updateTimer();
            handler.postDelayed(this, TICK_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        updateAll();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // in-app only: leaving this screen pauses the countdown
        pauseTimer();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        handler.removeCallbacks(ticker);
        super.onDestroy();
    }

    private View buildUi() {
        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, "Pomodoro Timer"));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(Ui.dp(this, 20), Ui.dp(this, 24), Ui.dp(this, 20), Ui.dp(this, 16));

        phaseTv = new TextView(this);
        phaseTv.setTextSize(20f);
        phaseTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        phaseTv.setTextColor(Ui.SECTION);
        phaseTv.setGravity(Gravity.CENTER);
        body.addView(phaseTv, Ui.matchWrap());

        timerTv = new TextView(this);
        timerTv.setTextSize(64f);
        timerTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        timerTv.setTextColor(Ui.INK);
        timerTv.setGravity(Gravity.CENTER);
        timerTv.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 4));
        body.addView(timerTv, Ui.matchWrap());

        countTv = new TextView(this);
        countTv.setTextSize(14f);
        countTv.setTextColor(Ui.MUTED);
        countTv.setGravity(Gravity.CENTER);
        countTv.setPadding(0, 0, 0, Ui.dp(this, 20));
        body.addView(countTv, Ui.matchWrap());

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);

        startPauseBtn = Ui.button(this, "Start", Ui.ACCENT);
        startPauseBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (running) pauseTimer();
                else startTimer();
                updateAll();
            }
        });
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnLp.leftMargin = Ui.dp(this, 4);
        btnLp.rightMargin = Ui.dp(this, 4);
        btnRow.addView(startPauseBtn, btnLp);

        TextView resetBtn = Ui.button(this, "Reset", Ui.MUTED);
        resetBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pauseTimer();
                isBreak = false;
                remainingMs = FOCUS_MS;
                updateAll();
            }
        });
        btnRow.addView(resetBtn, btnLp);

        TextView switchBtn = Ui.button(this, "Next phase", Ui.BLUE);
        switchBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pauseTimer();
                isBreak = !isBreak;
                remainingMs = isBreak ? BREAK_MS : FOCUS_MS;
                updateAll();
            }
        });
        btnRow.addView(switchBtn, btnLp);
        body.addView(btnRow, Ui.matchWrap());

        TextView note = new TextView(this);
        note.setText("25 min focus, then a 5 min break, then focus again.\n"
                + "The timer runs only while this screen is open - "
                + "leaving it pauses the countdown.");
        note.setTextSize(12f);
        note.setTextColor(Ui.MUTED);
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, Ui.dp(this, 20), 0, 0);
        body.addView(note, Ui.matchWrap());

        root.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return root;
    }

    private void startTimer() {
        if (running) return;
        running = true;
        handler.postDelayed(ticker, TICK_MS);
    }

    private void pauseTimer() {
        running = false;
        handler.removeCallbacks(ticker);
        if (startPauseBtn != null) startPauseBtn.setText("Start");
    }

    /** A phase ran out: toast, switch to the other phase, wait for Start. */
    private void onPhaseDone() {
        running = false;
        handler.removeCallbacks(ticker);
        if (!isBreak) {
            completedFocus++;
            isBreak = true;
            remainingMs = BREAK_MS;
            Ui.toast(this, "Focus done! Take a 5-minute break.");
        } else {
            isBreak = false;
            remainingMs = FOCUS_MS;
            Ui.toast(this, "Break over! Ready for another focus round?");
        }
        updateAll();
    }

    private void updateAll() {
        updateTimer();
        if (phaseTv != null) {
            phaseTv.setText(isBreak ? "Break time" : "Focus time");
        }
        if (countTv != null) {
            countTv.setText("Completed focus sessions: " + completedFocus);
        }
        if (startPauseBtn != null) {
            startPauseBtn.setText(running ? "Pause" : "Start");
        }
    }

    private void updateTimer() {
        if (timerTv == null) return;
        long totalSeconds = remainingMs / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        timerTv.setText(String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds));
    }
}
