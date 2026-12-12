package com.spdev.mypetgolu;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * Talk (v0.10.0): live voice conversation ONLY, via the Gemini Live
 * API. The old turn-based Talk system (phone STT/TTS, Normal/Quiz/Q&A
 * types, attachments, saved talk chat) is gone.
 *
 * The 3D avatar fills the screen and reacts live: listening, thinking,
 * speaking with lip movement from the actual audio. The buddy can be
 * edited by voice (edit_avatar tool), safe app settings can be changed
 * by voice (change_app_setting), and bigger study tasks are delegated
 * to another model (delegate_task) whose result the Live voice then
 * explains. See GeminiLiveClient for the wire protocol and
 * BuddyActions for the tools.
 *
 * The session stops when the screen pauses - no background mic, no
 * overlay over other apps (skipped for now, by request).
 *
 * v0.12.0: a volume button drops a volume slider down from the top
 * of the screen (auto-hides after 3 seconds; the level persists as
 * "live_volume" and drives GeminiLiveClient's soft-limited gain),
 * and barge-in actually stops Golu mid-sentence (see
 * GeminiLiveClient). Model + API key come from the per-task Live
 * settings (Prefs.TASK_LIVE), defaulting to the Live model and the
 * default key.
 */
public class ConversationActivity extends Activity {

    private static final int REQ_MIC = 4101;

    private JarvisLogoView avatar;
    private TextView statusView;
    private TextView transcriptView;
    private ScrollView transcriptScroll;
    private TextView startStopBtn;
    private TextView muteBtn;
    private TextView volumeBtn;
    private LinearLayout volumePanel;
    private SeekBar volumeSlider;
    private TextView volumeLabel;
    private boolean volumePanelVisible = false;
    private final Handler volumeHandler = new Handler(Looper.getMainLooper());
    private final Runnable hideVolumeRunnable = new Runnable() {
        @Override
        public void run() {
            hideVolumePanel();
        }
    };
    private TextView nameView;

    private GeminiLiveClient live;
    private boolean destroyed = false;

    // transcript: committed lines + the in-progress user/model fragments
    private final StringBuilder committed = new StringBuilder();
    private final StringBuilder userFragment = new StringBuilder();
    private final StringBuilder modelFragment = new StringBuilder();

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(this, "live");
        super.onCreate(savedInstanceState);
        // keep the screen awake while talking (session stops on pause)
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(buildUi());
        refreshIdleStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        AppState.setForeground("talk");
        if (avatar != null) {
            avatar.onResume();
            avatar.refreshFromPrefs();
        }
        if (nameView != null) nameView.setText(Prefs.getBuddyName(this));
        if (live == null || !live.isRunning()) refreshIdleStatus();
    }

    @Override
    protected void onPause() {
        AppState.clearForeground("talk");
        volumeHandler.removeCallbacks(hideVolumeRunnable);
        hideVolumePanelImmediately();
        stopLive();
        if (avatar != null) avatar.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        volumeHandler.removeCallbacks(hideVolumeRunnable);
        stopLive();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_MIC) return;
        if (grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startLive();
        } else {
            statusView.setText("Microphone permission is needed for Live. "
                    + "Tap Start and allow it, or enable it in phone Settings > Apps.");
            Ui.toast(this, "Mic permission denied");
        }
    }

    // -------------------------------------------------------------------- UI

    private View buildUi() {
        LinearLayout root = Ui.column(this);

        // v0.11.1: Jarvis logo strip at the very top, full width
        // (no side padding, so the waves really span the screen),
        // logo centred in the top-10% strip. Header, name and
        // status all sit below it - nothing overlaps the logo.
        avatar = new JarvisLogoView(this);
        root.addView(avatar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                JarvisLogoView.stripHeightPx(this)));

        root.addView(Ui.topBar(this, "Live"), Ui.matchWrap());
        LinearLayout.LayoutParams panelLp = Ui.matchWrap();
        panelLp.leftMargin = Ui.dp(this, 12);
        panelLp.rightMargin = Ui.dp(this, 12);
        panelLp.topMargin = Ui.dp(this, 6);
        root.addView(buildVolumePanel(), panelLp);

        // name + status stage below the header
        LinearLayout stage = new LinearLayout(this);
        stage.setOrientation(LinearLayout.VERTICAL);
        stage.setGravity(Gravity.CENTER_HORIZONTAL);
        stage.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), 0);

        nameView = new TextView(this);
        nameView.setText(Prefs.getBuddyName(this));
        nameView.setTextSize(18f);
        nameView.setTypeface(Typeface.DEFAULT_BOLD);
        nameView.setTextColor(Ui.INK);
        nameView.setGravity(Gravity.CENTER);
        nameView.setSingleLine(true);
        nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        stage.addView(nameView, Ui.matchWrap());

        statusView = new TextView(this);
        statusView.setTextSize(14f);
        statusView.setTypeface(Typeface.DEFAULT_BOLD);
        statusView.setTextColor(Ui.MUTED);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 6));
        stage.addView(statusView, Ui.matchWrap());
        root.addView(stage, Ui.matchWrap());

        // live transcript
        transcriptScroll = new ScrollView(this);
        transcriptScroll.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 14));
        transcriptView = new TextView(this);
        transcriptView.setTextSize(14f);
        transcriptView.setTextColor(Ui.INK);
        transcriptView.setPadding(Ui.dp(this, 12), Ui.dp(this, 10),
                Ui.dp(this, 12), Ui.dp(this, 10));
        transcriptView.setText("Live transcript will appear here.\n\n"
                + "Try: \"Mere liye photosynthesis par 5 sawal banao\", "
                + "\"Tumhare baal neele kar do\", \"Dark mode kar do\".");
        transcriptScroll.addView(transcriptView, Ui.matchWrap());
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        trLp.leftMargin = Ui.dp(this, 12);
        trLp.rightMargin = Ui.dp(this, 12);
        trLp.topMargin = Ui.dp(this, 4);
        trLp.bottomMargin = Ui.dp(this, 8);
        root.addView(transcriptScroll, trLp);

        // controls: Start/Stop + Mic mute
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        controls.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 14));

        startStopBtn = Ui.button(this, "▶  Start talking", Ui.ACCENT);
        startStopBtn.setTextSize(16f);
        startStopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (live != null && live.isRunning()) {
                    stopLive();
                    refreshIdleStatus();
                } else {
                    onStartTapped();
                }
            }
        });
        LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        startLp.rightMargin = Ui.dp(this, 8);
        controls.addView(startStopBtn, startLp);

        volumeBtn = Ui.button(this, "\uD83D\uDD0A", Ui.MUTED);
        volumeBtn.setContentDescription("Live volume");
        volumeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (volumePanelVisible) {
                    volumeHandler.removeCallbacks(hideVolumeRunnable);
                    hideVolumePanel();
                } else {
                    showVolumePanel();
                }
            }
        });
        LinearLayout.LayoutParams volLp = Ui.wrapWrap();
        volLp.rightMargin = Ui.dp(this, 8);
        controls.addView(volumeBtn, volLp);

        muteBtn = Ui.button(this, "Mic: ON", Ui.MUTED);
        muteBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (live == null || !live.isRunning()) {
                    Ui.toast(ConversationActivity.this, "Start talking first");
                    return;
                }
                live.setMuted(!live.isMuted());
                refreshMuteButton();
            }
        });
        controls.addView(muteBtn, Ui.wrapWrap());
        root.addView(controls, Ui.matchWrap());
        if (volumeSlider != null) {
            refreshVolumeLabel(volumeSlider.getProgress());
        }

        return root;
    }

    /**
     * Volume slider panel, hidden until the volume button is
     * tapped; it drops down from the top (just under the header),
     * and auto-hides 3 seconds after the last interaction.
     */
    private View buildVolumePanel() {
        volumePanel = new LinearLayout(this);
        volumePanel.setOrientation(LinearLayout.HORIZONTAL);
        volumePanel.setGravity(Gravity.CENTER_VERTICAL);
        volumePanel.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 14));
        volumePanel.setPadding(Ui.dp(this, 14), Ui.dp(this, 8),
                Ui.dp(this, 14), Ui.dp(this, 8));
        volumePanel.setVisibility(View.GONE);

        TextView icon = new TextView(this);
        icon.setText("\uD83D\uDD0A");
        icon.setTextSize(18f);
        volumePanel.addView(icon, Ui.wrapWrap());

        volumeSlider = new SeekBar(this);
        volumeSlider.setMax(100);
        volumeSlider.setProgress(
                GeminiLiveClient.loadSavedVolumePercent(this));
        volumeSlider.setContentDescription("Live volume");
        try {
            ColorStateList tint = ColorStateList.valueOf(Ui.ACCENT);
            volumeSlider.setProgressTintList(tint);
            volumeSlider.setThumbTintList(tint);
        } catch (Exception ignored) {
        }
        volumeSlider.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
                    @Override
                    public void onProgressChanged(SeekBar seekBar,
                                                  int progress,
                                                  boolean fromUser) {
                        refreshVolumeLabel(progress);
                        if (!fromUser) return;
                        if (live != null) {
                            live.setVolumePercent(progress);
                        } else {
                            GeminiLiveClient.saveVolumePercent(
                                    ConversationActivity.this, progress);
                        }
                    }

                    @Override
                    public void onStartTrackingTouch(SeekBar seekBar) {
                        // Never auto-hide under the user's finger.
                        volumeHandler.removeCallbacks(hideVolumeRunnable);
                    }

                    @Override
                    public void onStopTrackingTouch(SeekBar seekBar) {
                        scheduleVolumeHide();
                    }
                });
        LinearLayout.LayoutParams sliderLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sliderLp.leftMargin = Ui.dp(this, 10);
        sliderLp.rightMargin = Ui.dp(this, 10);
        volumePanel.addView(volumeSlider, sliderLp);

        volumeLabel = new TextView(this);
        volumeLabel.setTextSize(14f);
        volumeLabel.setTypeface(Typeface.DEFAULT_BOLD);
        volumeLabel.setTextColor(Ui.INK);
        volumePanel.addView(volumeLabel, Ui.wrapWrap());
        refreshVolumeLabel(volumeSlider.getProgress());

        return volumePanel;
    }

    private void refreshVolumeLabel(int percent) {
        if (volumeLabel != null) volumeLabel.setText(percent + "%");
        if (volumeBtn != null) {
            volumeBtn.setText(percent == 0 ? "\uD83D\uDD07"
                    : percent < 50 ? "\uD83D\uDD09" : "\uD83D\uDD0A");
        }
    }

    private void showVolumePanel() {
        if (volumePanel == null) return;
        volumePanelVisible = true;
        volumePanel.animate().cancel();
        volumePanel.setVisibility(View.VISIBLE);
        volumePanel.setAlpha(0f);
        volumePanel.setTranslationY(-Ui.dp(this, 28));
        volumePanel.animate().alpha(1f).translationY(0f)
                .setDuration(180).start();
        scheduleVolumeHide();
    }

    private void hideVolumePanel() {
        if (volumePanel == null || !volumePanelVisible) return;
        volumePanelVisible = false;
        volumePanel.animate().cancel();
        volumePanel.animate().alpha(0f)
                .translationY(-Ui.dp(this, 16))
                .setDuration(150)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!volumePanelVisible) {
                            volumePanel.setVisibility(View.GONE);
                            volumePanel.setAlpha(1f);
                            volumePanel.setTranslationY(0f);
                        }
                    }
                }).start();
    }

    /** No animation (onPause): panel must not linger on resume. */
    private void hideVolumePanelImmediately() {
        volumePanelVisible = false;
        if (volumePanel == null) return;
        volumePanel.animate().cancel();
        volumePanel.setVisibility(View.GONE);
        volumePanel.setAlpha(1f);
        volumePanel.setTranslationY(0f);
    }

    private void scheduleVolumeHide() {
        volumeHandler.removeCallbacks(hideVolumeRunnable);
        volumeHandler.postDelayed(hideVolumeRunnable, 3000L);
    }

    private void refreshIdleStatus() {
        if (statusView == null) return;
        if ((Prefs.getTaskApiKey(this, Prefs.TASK_LIVE) == null
                    || Prefs.getTaskApiKey(this, Prefs.TASK_LIVE).trim().isEmpty())) {
            statusView.setText("Add your Gemini API key in Settings, then tap Start.");
        } else if (!hasMicPermission()) {
            statusView.setText("Tap Start - Live needs the microphone.");
        } else {
            statusView.setText("Tap Start and just talk to "
                    + Prefs.getBuddyName(this) + " - live, no buttons per turn.");
        }
        refreshButtons();
    }

    private void refreshButtons() {
        boolean running = live != null && live.isRunning();
        startStopBtn.setText(running ? "■  Stop" : "▶  Start talking");
        startStopBtn.setBackground(Ui.pill(this, running ? Ui.RED : Ui.ACCENT, 0, 14));
        refreshMuteButton();
    }

    private void refreshMuteButton() {
        boolean muted = live != null && live.isMuted();
        muteBtn.setText(muted ? "Mic: OFF" : "Mic: ON");
        muteBtn.setBackground(Ui.pill(this, muted ? Ui.RED : Ui.MUTED, 0, 14));
    }

    // ------------------------------------------------------------- live flow

    private boolean hasMicPermission() {
        // runtime permissions exist from API 23; before that the
        // manifest permission was granted at install time
        if (android.os.Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void onStartTapped() {
        if ((Prefs.getTaskApiKey(this, Prefs.TASK_LIVE) == null
                    || Prefs.getTaskApiKey(this, Prefs.TASK_LIVE).trim().isEmpty())) {
            Ui.toast(this, "Add your Gemini API key in Settings");
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        if (!hasMicPermission()) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        startLive();
    }

    private void startLive() {
        if (live != null && live.isRunning()) return;
        LogoConfig cfg = LogoConfig.load(this);
        avatar.refreshFromPrefs();
        committed.setLength(0);
        userFragment.setLength(0);
        modelFragment.setLength(0);
        renderTranscript();

        live = new GeminiLiveClient(this,
                Prefs.getTaskApiKey(this, Prefs.TASK_LIVE),
                Prefs.getTaskModel(this, Prefs.TASK_LIVE),
                systemInstruction(cfg), (cfg.liveVoice == null || cfg.liveVoice.isEmpty()) ? "Puck" : cfg.liveVoice,
                BuddyActions.toolDeclarations(this),
                new GeminiLiveClient.ToolHandler() {
                    @Override
                    public JSONObject onToolCall(String name, JSONObject args) {
                        // runs on the tool thread; avatar refresh hops to UI
                        return BuddyActions.execute(ConversationActivity.this,
                                name, args, new Runnable() {
                                    @Override
                                    public void run() {
                                        runOnUiThread(new Runnable() {
                                            @Override
                                            public void run() {
                                                if (destroyed) return;
                                                avatar.refreshFromPrefs();
                                                avatar.setState(JarvisLogoView.STATE_SPEAKING);
                                                nameView.setText(Prefs.getBuddyName(
                                                        ConversationActivity.this));
                                            }
                                        });
                                    }
                                });
                    }
                },
                new GeminiLiveClient.Listener() {
                    @Override
                    public void onStatus(String status) {
                        if (!destroyed) statusView.setText(status);
                    }

                    @Override
                    public void onAvatarState(int state) {
                        if (!destroyed) avatar.setState(state);
                    }

                    @Override
                    public void onTranscript(boolean isUser, String text,
                                             boolean turnComplete) {
                        if (destroyed) return;
                        if (isUser) {
                            userFragment.append(text);
                        } else {
                            if (userFragment.length() > 0) {
                                commitLine("You", userFragment);
                            }
                            modelFragment.append(text);
                            if (turnComplete && modelFragment.length() > 0) {
                                commitLine(Prefs.getBuddyName(
                                        ConversationActivity.this), modelFragment);
                            }
                        }
                        renderTranscript();
                    }

                    @Override
                    public void onMouthLevel(float level) {
                        if (!destroyed) avatar.setLevel(level);
                    }

                    @Override
                    public void onError(String message) {
                        if (destroyed) return;
                        avatar.setState(JarvisLogoView.STATE_IDLE);
                        avatar.setLevel(0f);
                        refreshButtons();
                        Ui.showErrorDialog(ConversationActivity.this,
                                "Live", message);
                    }

                    @Override
                    public void onClosed() {
                        if (destroyed) return;
                        avatar.setState(JarvisLogoView.STATE_IDLE);
                        avatar.setLevel(0f);
                        refreshButtons();
                        if (live == null || !live.isRunning()) {
                            // keep an error status if one was just shown;
                            // otherwise fall back to the idle hint
                            String s = statusView.getText().toString();
                            if (s.startsWith("Listening") || s.startsWith("Speaking")
                                    || s.startsWith("Connecting")
                                    || s.startsWith("Connected")
                                    || s.startsWith("Working")
                                    || s.startsWith("Muted")) {
                                refreshIdleStatus();
                            }
                        }
                    }
                });
        if (volumeSlider != null) {
            live.setVolumePercent(volumeSlider.getProgress());
        }
        live.start();
        refreshButtons();
    }

    private void stopLive() {
        if (live != null) {
            live.stop();
            live = null;
        }
        if (avatar != null) {
            avatar.setState(JarvisLogoView.STATE_IDLE);
            avatar.setLevel(0f);
        }
        if (startStopBtn != null) refreshButtons();
    }

    // ------------------------------------------------------------ transcript

    private void commitLine(String who, StringBuilder fragment) {
        String text = fragment.toString().trim();
        fragment.setLength(0);
        if (text.isEmpty()) return;
        if (committed.length() > 0) committed.append("\n\n");
        committed.append(who).append(": ").append(text);
        // keep the transcript bounded on long sessions
        if (committed.length() > 12000) {
            committed.delete(0, committed.length() - 9000);
        }
    }

    private void renderTranscript() {
        StringBuilder b = new StringBuilder(committed);
        if (userFragment.length() > 0) {
            if (b.length() > 0) b.append("\n\n");
            b.append("You: ").append(userFragment);
        }
        if (modelFragment.length() > 0) {
            if (b.length() > 0) b.append("\n\n");
            b.append(Prefs.getBuddyName(this)).append(": ").append(modelFragment);
        }
        transcriptView.setText(b.length() == 0
                ? "Listening... say something!" : b.toString());
        transcriptScroll.post(new Runnable() {
            @Override
            public void run() {
                transcriptScroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    // -------------------------------------------------------- system prompt

    private String systemInstruction(LogoConfig cfg) {
        String name = cfg.name;
        StringBuilder b = new StringBuilder();
        b.append("You are ").append(name)
                .append(", a friendly study buddy talking LIVE by voice with a student. ")
                .append("The student sees your Jarvis-style animated logo while you talk. ");
        b.append("Reply in the student's language - Hindi, Hinglish or English, "
                + "matching what they use. Keep spoken replies short and natural: "
                + "usually 1-3 sentences, no lists read aloud, no markdown. "
                + "Explain study topics simply with a small example. "
                + "Never make up facts; if unsure, say so.\n\n");
        b.append("Current logo: ").append(cfg.describe()).append(".\n");
        b.append("Current app settings: accent ")
                .append(Prefs.ACCENT_NAMES[Prefs.getAccentIndex(this)])
                .append(", night mode ")
                .append(Prefs.getNightMode(this) == Prefs.NIGHT_DARK ? "dark"
                        : Prefs.getNightMode(this) == Prefs.NIGHT_SYSTEM
                        ? "system" : "light")
                .append(", memory ").append(Prefs.isMemoryEnabled(this) ? "on" : "off")
                .append(", daily reminder ")
                .append(Prefs.isReminderOn(this) ? "on" : "off")
                .append(".\n\n");
        b.append("TOOLS - use them, do not just talk about them:\n")
                .append("- edit_logo: whenever the student asks to change your "
                        + "logo colour/style/animation, your name, or your voice. "
                        + "Apply it, then confirm happily in one short line.\n")
                .append("- change_app_setting: when the student asks to change a "
                        + "Golu app setting (accent/theme colour, night/dark mode, "
                        + "memory, web-app sharing, models, daily reminder, your "
                        + "name/voice). You cannot change phone settings - say so "
                        + "kindly if asked.\n")
                .append("- delegate_task: for bigger study work - a quiz, notes, "
                        + "one-liners, flashcards, a long or detailed answer. Send "
                        + "the full task with topic, level and language, wait for "
                        + "the result, then explain it in your own spoken words. "
                        + "For normal questions and chat, answer yourself directly.\n")
                .append("- set_reminder: when the student asks to be reminded "
                        + "about something at a specific date/time.\n")
                .append("- schedule_message: when the student wants you to "
                        + "message/ask them something at a specific date/time "
                        + "(it arrives in chat with a notification they can "
                        + "reply to directly). Compose the text argument "
                        + "yourself as the finished message you will send "
                        + "them when the time comes, in their language - "
                        + "e.g. for '5 baje yaad dilana ki RRB form bharna "
                        + "hai', text is 'Bhai! 5 baj gaye hain, RRB form "
                        + "bhar diya kya? Aapne isi samay yaad dilane ko "
                        + "bola tha.' NEVER copy the student's instruction "
                        + "into text, and never pass meta wording like "
                        + "'Prompt for messages - ...'.\n")
                .append("Never claim something is done before the tool result "
                        + "comes back. If a tool fails, say so simply and offer "
                        + "another way.\n");
        String scheduleInstructions =
                ScheduleStore.effectiveScheduleInstructions(this);
        if (scheduleInstructions != null
                && !scheduleInstructions.trim().isEmpty()) {
            b.append("\nScheduled-message composition rules:\n")
                    .append(scheduleInstructions.trim()).append("\n");
        }
        if (Prefs.isMemoryEnabled(this)) {
            AppDb db = new AppDb(this);
            String mem = db.memoryBlock();
            if (!mem.isEmpty()) b.append(mem);
        }
        java.text.SimpleDateFormat df = new java.text.SimpleDateFormat(
                "EEEE, dd MMMM yyyy, HH:mm", java.util.Locale.US);
        df.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Kolkata"));
        b.append("\nToday is ").append(df.format(new java.util.Date())).append(" IST.");
        return b.toString();
    }
}
