package com.spdev.mypetgolu;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Talk: voice-to-voice conversation ONLY.
 *
 * This is deliberately NOT the Gemini Live screen: speech goes
 * phone STT (VoiceEngine) -> normal Gemini generateContent with the
 * saved conversation history + memory -> phone TTS. That keeps Talk
 * working on any model/API key the student already has, and every
 * turn is saved in the single "conversation" chat as kind
 * "voice_user" / "voice_ai".
 *
 * The conversation is shown as voice-note widgets only - play button,
 * waveform bars and an estimated duration. The text itself is NOT
 * shown by default; the code-drawn note icon on a widget toggles
 * its text (v0.11.1), and long-press opens a menu (copy / delete).
 * Tapping play re-speaks the note through TTS.
 *
 * The Jarvis logo strip sits at the very top, full width, and mirrors
 * the VoiceEngine state: listening (mic level drives the waves),
 * thinking (while Gemini answers), speaking (while TTS talks; the
 * mic is fully off then, see VoiceEngine).
 *
 * Two kinds of commands are handled locally, instantly, without an
 * API call:
 *  - Logo edits ("logo neela kar do", "animation band karo") via
 *    LogoConfig.parseLocalEdit / applyEdit. The model can also emit a
 *    [[LOGO: {...}]] marker for anything the local parser misses; the
 *    marker is stripped before the reply is saved or spoken.
 *  - Reminders ("5 baje yaad dilana ...") via
 *    ScheduleStore.scheduleFromText, confirmed by voice.
 */
public class TalkActivity extends Activity {

    private static final int REQ_MIC = 4201;
    private static final int HISTORY_TURNS = 12;
    private static final int SHOWN_NOTES = 60;

    private AppDb db;
    private long chatId = -1;
    private VoiceEngine engine;
    private JarvisLogoView logo;
    private TextView statusView;
    private TextView micBtn;
    private LinearLayout notesBox;
    private ScrollView notesScroll;

    private boolean destroyed = false;
    private boolean paused = false;
    /** True while waiting for Gemini (logo shows THINKING). */
    private boolean thinking = false;
    /** Token of the note currently being spoken, 0 = none. */
    private int playingToken = 0;
    private int playTokenSeq = 0;
    /** Play buttons by token, to flip ▶/■ without rebuilding the list. */
    private final List<NoteWidgets> noteWidgets = new ArrayList<>();

    private static class NoteWidgets {
        int token;
        TextView playBtn;
        String text;
    }

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(this, "talk");
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        db = new AppDb(this);
        AppDb.Chat chat = db.getOrCreateSingleChat(
                AppDb.CHAT_CONVERSATION, "Talk", Prefs.getTaskModel(this, Prefs.TASK_TALK));
        chatId = chat == null ? -1 : chat.id;
        engine = new VoiceEngine(this, engineListener);
        setContentView(buildUi());
        loadNotes();
        refreshStatus();
        refreshMicButton();
    }

    @Override
    protected void onResume() {
        super.onResume();
        paused = false;
        if (logo != null) {
            logo.refreshFromPrefs();
            logo.onResume();
        }
        refreshStatus();
        refreshMicButton();
    }

    @Override
    protected void onPause() {
        paused = true;
        // No background mic, no TTS talking to an empty room.
        if (engine != null) engine.stopAll();
        playingToken = 0;
        refreshPlayButtons();
        if (logo != null) logo.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        if (engine != null) engine.shutdown();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_MIC) return;
        if (grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startListening();
        } else {
            setStatus("Mic permission ke bina Talk nahi chalega. "
                    + "Mic dabakar allow karo, ya phone Settings > Apps mein on karo.");
            Ui.toast(this, "Mic permission denied");
        }
    }

    // -------------------------------------------------------------------- UI

    private View buildUi() {
        LinearLayout root = Ui.column(this);

        // Jarvis logo strip at the very top: full width, waves span
        // the whole strip, logo centred inside it.
        logo = new JarvisLogoView(this);
        root.addView(logo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                JarvisLogoView.stripHeightPx(this)));

        root.addView(Ui.topBar(this, "Talk"), Ui.matchWrap());

        // Voice notes.
        notesScroll = new ScrollView(this);
        // v0.11.1: fillViewport lets the empty-state text centre in
        // the remaining space; the mic row below stays pinned to
        // the bottom whether or not there are notes.
        notesScroll.setFillViewport(true);
        notesBox = new LinearLayout(this);
        notesBox.setOrientation(LinearLayout.VERTICAL);
        notesBox.setPadding(Ui.dp(this, 12), Ui.dp(this, 10),
                Ui.dp(this, 12), Ui.dp(this, 10));
        notesScroll.addView(notesBox, Ui.matchWrap());
        root.addView(notesScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        statusView = new TextView(this);
        statusView.setTextSize(14f);
        statusView.setTypeface(Typeface.DEFAULT_BOLD);
        statusView.setTextColor(Ui.MUTED);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(Ui.dp(this, 16), Ui.dp(this, 6),
                Ui.dp(this, 16), Ui.dp(this, 2));
        root.addView(statusView, Ui.matchWrap());

        TextView hint = new TextView(this);
        hint.setText("Note icon = text dekho/chhupao  •  Long-press = copy / delete");
        hint.setTextSize(11f);
        hint.setTextColor(Ui.MUTED);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 4));
        root.addView(hint, Ui.matchWrap());

        // Big mic button, centred.
        LinearLayout micRow = new LinearLayout(this);
        micRow.setOrientation(LinearLayout.HORIZONTAL);
        micRow.setGravity(Gravity.CENTER);
        micRow.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 18));
        micBtn = new TextView(this);
        micBtn.setText("\uD83C\uDFA4");
        micBtn.setTextSize(30f);
        micBtn.setGravity(Gravity.CENTER);
        micBtn.setBackground(Ui.pill(this, Ui.ACCENT, 0, 40));
        micBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onMicTapped();
            }
        });
        micRow.addView(micBtn, new LinearLayout.LayoutParams(
                Ui.dp(this, 80), Ui.dp(this, 80)));
        root.addView(micRow, Ui.matchWrap());

        return root;
    }

    /** Rebuilds the note list from saved voice messages. */
    private void loadNotes() {
        notesBox.removeAllViews();
        noteWidgets.clear();
        playingToken = 0;
        if (chatId <= 0) return;
        List<AppDb.Msg> all = db.listMessages(chatId);
        List<AppDb.Msg> voice = new ArrayList<>();
        for (AppDb.Msg m : all) {
            if ("voice_user".equals(m.kind) || "voice_ai".equals(m.kind)) {
                voice.add(m);
            }
        }
        int from = Math.max(0, voice.size() - SHOWN_NOTES);
        if (voice.isEmpty()) {
            TextView empty = Ui.empty(this,
                    "Mic dabao aur " + buddyName() + " se baat karo.\n"
                            + "Try: \"Photosynthesis samjhao\", "
                            + "\"Logo neela kar do\", "
                            + "\"5 baje yaad dilana revision karna hai\"");
            empty.setGravity(Gravity.CENTER);
            notesBox.addView(empty, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            return;
        }
        for (int i = from; i < voice.size(); i++) {
            AppDb.Msg m = voice.get(i);
            addNoteWidget(m.text, AppDb.ROLE_USER.equals(m.role), false, m.id);
        }
        scrollToBottom();
    }

    /**
     * One voice-note widget: play button + waveform bars + duration
     * + note icon. Text stays hidden until the note icon toggles it
     * (v0.11.1); long-press opens the copy/delete menu instead.
     * msgId is the saved message id (for delete), or -1 if unsaved.
     */
    private void addNoteWidget(final String text, final boolean fromUser,
                               boolean scroll, final long msgId) {
        if (notesBox.getChildCount() == 1
                && noteWidgets.isEmpty()) {
            notesBox.removeAllViews(); // drop the "empty" placeholder
        }
        final String safeText = text == null ? "" : text;
        final int token = ++playTokenSeq;

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(fromUser ? Gravity.END : Gravity.START);
        LinearLayout.LayoutParams rowLp = Ui.matchWrap();
        rowLp.topMargin = Ui.dp(this, 4);
        rowLp.bottomMargin = Ui.dp(this, 4);

        LinearLayout bubble = new LinearLayout(this);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setBackground(Ui.pill(this,
                fromUser ? Ui.ACCENT : Ui.CARD,
                fromUser ? 0 : Ui.LINE, 18));
        bubble.setPadding(Ui.dp(this, 10), Ui.dp(this, 8),
                Ui.dp(this, 12), Ui.dp(this, 8));

        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);

        final TextView playBtn = new TextView(this);
        playBtn.setText("\u25B6");
        playBtn.setTextSize(15f);
        playBtn.setTypeface(Typeface.DEFAULT_BOLD);
        playBtn.setTextColor(fromUser ? Ui.ACCENT : Color.WHITE);
        playBtn.setGravity(Gravity.CENTER);
        playBtn.setBackground(Ui.pill(this,
                fromUser ? Color.WHITE : Ui.ACCENT, 0, 20));
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onPlayNoteTapped(token, safeText);
            }
        });
        line.addView(playBtn, new LinearLayout.LayoutParams(
                Ui.dp(this, 40), Ui.dp(this, 40)));

        line.addView(waveform(safeText, fromUser));

        TextView duration = new TextView(this);
        duration.setText(durationLabel(safeText));
        duration.setTextSize(12f);
        duration.setTypeface(Typeface.DEFAULT_BOLD);
        duration.setTextColor(fromUser ? Color.WHITE : Ui.MUTED);
        duration.setPadding(Ui.dp(this, 8), 0, 0, 0);
        line.addView(duration, Ui.wrapWrap());

        final TextView revealed = new TextView(this);
        revealed.setText(safeText);
        revealed.setTextSize(14f);
        revealed.setTextColor(fromUser ? Color.WHITE : Ui.INK);
        revealed.setPadding(Ui.dp(this, 4), Ui.dp(this, 8),
                Ui.dp(this, 4), Ui.dp(this, 2));
        revealed.setVisibility(View.GONE);

        // Code-drawn note icon: tap toggles the hidden text.
        final NoteIconView noteIcon = new NoteIconView(this,
                fromUser ? Color.WHITE : Ui.ACCENT_DARK);
        noteIcon.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = revealed.getVisibility() != View.VISIBLE;
                revealed.setVisibility(show ? View.VISIBLE : View.GONE);
                noteIcon.setTextShown(show);
            }
        });
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 36), Ui.dp(this, 36));
        iconLp.leftMargin = Ui.dp(this, 4);
        line.addView(noteIcon, iconLp);

        bubble.addView(line, Ui.wrapWrap());
        bubble.addView(revealed, new LinearLayout.LayoutParams(
                Ui.dp(this, 230), ViewGroup.LayoutParams.WRAP_CONTENT));

        // Long-press = menu (copy / delete), never text reveal.
        // Set on the clickable children too, or they would swallow
        // the gesture before it reaches the bubble.
        View.OnLongClickListener menuLongPress =
                new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        showNoteMenu(safeText, msgId);
                        return true;
                    }
                };
        bubble.setOnLongClickListener(menuLongPress);
        playBtn.setOnLongClickListener(menuLongPress);
        noteIcon.setOnLongClickListener(menuLongPress);

        row.addView(bubble, Ui.wrapWrap());
        notesBox.addView(row, rowLp);

        NoteWidgets w = new NoteWidgets();
        w.token = token;
        w.playBtn = playBtn;
        w.text = safeText;
        noteWidgets.add(w);
        if (scroll) scrollToBottom();
    }

    /** Deterministic pseudo-waveform bars from the text itself. */
    private View waveform(String text, boolean fromUser) {
        LinearLayout bars = new LinearLayout(this);
        bars.setOrientation(LinearLayout.HORIZONTAL);
        bars.setGravity(Gravity.CENTER_VERTICAL);
        bars.setPadding(Ui.dp(this, 8), 0, 0, 0);
        int seed = text == null ? 7 : text.hashCode();
        int count = 22;
        for (int i = 0; i < count; i++) {
            seed = seed * 1103515245 + 12345;
            int h = 6 + ((seed >>> 16) & 0x7FFF) % 18; // 6..23 dp
            View bar = new View(this);
            bar.setBackground(Ui.pill(this,
                    fromUser ? Color.WHITE : Ui.ACCENT, 0, 2));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Ui.dp(this, 3), Ui.dp(this, h));
            lp.leftMargin = Ui.dp(this, 1);
            lp.rightMargin = Ui.dp(this, 1);
            bars.addView(bar, lp);
        }
        return bars;
    }

    /** Spoken-duration estimate: ~13 chars/sec, at least 1 second. */
    static String durationLabel(String text) {
        int chars = text == null ? 0 : text.trim().length();
        int seconds = Math.max(1, Math.round(chars / 13f));
        return String.format(Locale.ROOT, "%d:%02d",
                seconds / 60, seconds % 60);
    }

    private void refreshPlayButtons() {
        for (NoteWidgets w : noteWidgets) {
            w.playBtn.setText(w.token == playingToken ? "\u25A0" : "\u25B6");
        }
    }

    private void scrollToBottom() {
        if (notesScroll == null) return;
        notesScroll.post(new Runnable() {
            @Override
            public void run() {
                notesScroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private void copyToClipboard(String text) {
        try {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Golu voice note", text));
            }
        } catch (Exception ignored) {
        }
    }

    /** Long-press menu for a voice note: copy, and delete when saved. */
    private void showNoteMenu(final String text, final long msgId) {
        final String[] items = msgId > 0
                ? new String[]{"Copy text", "Delete voice note"}
                : new String[]{"Copy text"};
        new AlertDialog.Builder(this)
                .setTitle("Voice note")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if ("Copy text".equals(items[which])) {
                            copyToClipboard(text);
                            Ui.toast(TalkActivity.this, "Text copy ho gaya");
                        } else if ("Delete voice note".equals(items[which])) {
                            Ui.confirm(TalkActivity.this,
                                    "Delete voice note?",
                                    "Ye voice note delete ho jayega.",
                                    new Ui.ConfirmCallback() {
                                        @Override
                                        public void onYes() {
                                            if (engine != null) {
                                                engine.stopSpeaking();
                                            }
                                            db.deleteMessage(msgId);
                                            loadNotes();
                                            Ui.toast(TalkActivity.this,
                                                    "Voice note deleted");
                                        }
                                    });
                        }
                    }
                })
                .show();
    }

    // ------------------------------------------------------------- mic flow

    private void onMicTapped() {
        if (thinking) {
            Ui.toast(this, buddyName() + " soch raha hai, ek second...");
            return;
        }
        int state = engine.getState();
        if (state == VoiceEngine.STATE_LISTENING) {
            engine.stopListening(); // tap again = stop and send
            setStatus("Samajh raha hoon...");
            return;
        }
        if (state == VoiceEngine.STATE_SPEAKING) {
            engine.stopSpeaking();
            return;
        }
        if (state != VoiceEngine.STATE_IDLE) return;
        if (!hasMicPermission()) {
            if (Build.VERSION.SDK_INT >= 23) {
                requestPermissions(
                        new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            }
            return;
        }
        startListening();
    }

    private void startListening() {
        if (destroyed || paused || thinking) return;
        // A fresh turn replaces any note playback bookkeeping.
        playingToken = 0;
        refreshPlayButtons();
        engine.startListening();
    }

    private boolean hasMicPermission() {
        if (Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void onPlayNoteTapped(int token, String text) {
        if (thinking) {
            Ui.toast(this, buddyName() + " soch raha hai, ek second...");
            return;
        }
        if (playingToken == token
                && engine.getState() == VoiceEngine.STATE_SPEAKING) {
            engine.stopSpeaking();
            return;
        }
        if (engine.getState() == VoiceEngine.STATE_LISTENING
                || engine.getState() == VoiceEngine.STATE_PROCESSING) {
            Ui.toast(this, "Pehle bolna khatm karo, phir suno");
            return;
        }
        speakNote(token, text);
    }

    /** Speaks a note (or a fresh reply) and tracks its play button. */
    private void speakNote(final int token, String text) {
        playingToken = token;
        refreshPlayButtons();
        engine.speak(text, new Runnable() {
            @Override
            public void run() {
                if (playingToken == token) {
                    playingToken = 0;
                    refreshPlayButtons();
                }
                refreshStatus();
                refreshMicButton();
            }
        });
    }

    /** Saves an AI reply, shows its note and speaks it. */
    private void replyByVoice(String text) {
        String clean = text == null ? "" : text.trim();
        if (clean.isEmpty()) clean = "Theek hai.";
        long msgId = -1;
        if (chatId > 0) {
            msgId = db.addMessage(chatId, AppDb.ROLE_AI, clean, "voice_ai");
        }
        addNoteWidget(clean, false, true, msgId);
        int token = noteWidgets.isEmpty()
                ? 0 : noteWidgets.get(noteWidgets.size() - 1).token;
        if (!paused && !destroyed) speakNote(token, clean);
    }

    // ------------------------------------------------------------ user turn

    private void handleUserText(String rawText) {
        final String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty() || destroyed) {
            refreshStatus();
            return;
        }
        // History BEFORE saving this turn, so it is not sent twice.
        final List<AppDb.Msg> history = chatId > 0
                ? db.lastMessages(chatId, HISTORY_TURNS)
                : new ArrayList<AppDb.Msg>();
        long msgId = -1;
        if (chatId > 0) {
            msgId = db.addMessage(chatId, AppDb.ROLE_USER, text, "voice_user");
        }
        Stats.recordStudyDay(this);
        addNoteWidget(text, true, true, msgId);

        // 1) Logo command: apply instantly, confirm by voice, no API.
        try {
            JSONObject logoEdit = LogoConfig.parseLocalEdit(text);
            if (logoEdit != null) {
                String summary = LogoConfig.applyEdit(this, logoEdit);
                if (logo != null) logo.refreshFromPrefs();
                replyByVoice(summary == null || summary.trim().isEmpty()
                        ? "Ye setting pehle se hi aisi hai."
                        : "Ho gaya! " + summary);
                return;
            }
        } catch (Exception ignored) {
            // fall through to the model, which has the marker too
        }

        // 2) Reminder command: schedule locally, confirm by voice.
        try {
            if (ScheduleStore.scheduleFromText(this, text)) {
                replyByVoice("Theek hai, yaad dila dunga.");
                return;
            }
        } catch (Exception ignored) {
            // fall through to the model
        }

        // 3) Normal voice chat through Gemini.
        if (!Prefs.hasApiKey(this)) {
            replyByVoice("Pehle Settings mein apni Gemini API key add karo, "
                    + "phir main baat kar paunga.");
            Ui.toast(this, "Add your Gemini API key in Settings");
            return;
        }
        thinking = true;
        if (logo != null) logo.setState(JarvisLogoView.STATE_THINKING);
        setStatus(buddyName() + " soch raha hai...");
        refreshMicButton();

        JSONArray contents = new JSONArray();
        for (AppDb.Msg m : history) {
            if (m.text == null || m.text.trim().isEmpty()) continue;
            List<JSONObject> parts = new ArrayList<>();
            parts.add(GeminiClient.textPart(m.text));
            contents.put(GeminiClient.content(
                    AppDb.ROLE_AI.equals(m.role) ? "model" : "user", parts));
        }
        List<JSONObject> userParts = new ArrayList<>();
        userParts.add(GeminiClient.textPart(text));
        contents.put(GeminiClient.content("user", userParts));

        GeminiClient.generate(
                Prefs.getTaskApiKey(this, Prefs.TASK_TALK),
                Prefs.getTaskModel(this, Prefs.TASK_TALK),
                systemPrompt(),
                contents,
                false,
                new GeminiClient.Callback() {
                    @Override
                    public void onOk(String reply) {
                        thinking = false;
                        if (destroyed) return;
                        String clean = applyLogoMarker(reply);
                        // [SCHEDULE:]/[REMINDER:] markers are acted on,
                        // never spoken or saved as text. The scheduled
                        // message is the one Golu composed in the marker,
                        // not the student's instruction echoed back.
                        Skills.ReminderParse schedParsed =
                                Skills.extractSchedules(clean);
                        Skills.ReminderParse remParsed =
                                Skills.extractReminders(schedParsed.cleaned);
                        clean = remParsed.cleaned;
                        int scheduledCount = 0;
                        for (Skills.Reminder sched : schedParsed.reminders) {
                            if (ScheduleStore.schedule(TalkActivity.this,
                                    sched.triggerMillis, sched.text) != null) {
                                scheduledCount++;
                            }
                        }
                        ReminderReceiver.scheduleCustomReminders(
                                TalkActivity.this, remParsed.reminders);
                        if (clean.isEmpty() && scheduledCount > 0) {
                            clean = "Theek hai, schedule kar diya. Us samay "
                                    + "main chat me message bhejunga.";
                        }
                        if (clean.isEmpty()) clean = "Ho gaya!";
                        replyByVoice(clean);
                        refreshMicButton();
                    }

                    @Override
                    public void onError(String message) {
                        thinking = false;
                        if (destroyed) return;
                        if (logo != null) {
                            logo.setState(JarvisLogoView.STATE_IDLE);
                        }
                        setStatus("Kuch gadbad ho gayi. Mic dabakar phir try karo.");
                        Ui.toast(TalkActivity.this,
                                message == null ? "Gemini error" : message);
                        refreshMicButton();
                    }
                });
    }

    /**
     * Strips [[LOGO: {...}]] markers from a model reply (via
     * LogoConfig.extractMarker) and applies them. The marker is
     * never saved or spoken.
     */
    private String applyLogoMarker(String reply) {
        if (reply == null) return "";
        LogoConfig.MarkerParse parsed = LogoConfig.extractMarker(reply);
        if (parsed.edit != null) {
            try {
                LogoConfig.applyEdit(this, parsed.edit);
                if (logo != null) logo.refreshFromPrefs();
            } catch (Exception ignored) {
            }
        }
        return parsed.cleaned == null ? "" : parsed.cleaned.trim();
    }

    private String systemPrompt() {
        String name = buddyName();
        StringBuilder b = new StringBuilder();
        b.append("You are ").append(name)
                .append(", a friendly study buddy talking with a student ")
                .append("by VOICE. Your reply will be read aloud by text-to-speech.\n")
                .append("- Reply in the same language the student used ")
                .append("(Hindi, Hinglish or English).\n")
                .append("- Keep it short and spoken: usually 2-4 sentences. ")
                .append("Only go longer when the student asks for detail.\n")
                .append("- No markdown, no bullet lists, no emojis, no headings. ")
                .append("Plain spoken sentences only.\n")
                .append("- Be warm and encouraging; ask a small follow-up ")
                .append("question when it helps learning.\n")
                .append("- If the student asks for a reminder, say you will ")
                .append("remind them (the app schedules it).\n")
                .append("- If the student asks you to message/remind them ")
                .append("at a specific date and time that the app has not ")
                .append("already scheduled, also write it on its own line ")
                .append("as [SCHEDULE: YYYY-MM-DD HH:mm | your message] ")
                .append("(24-hour, Asia/Kolkata, from the Today line ")
                .append("below). The text after the | is the finished ")
                .append("message YOU will send them then, composed by you ")
                .append("in their language - e.g. for '5 baje yaad dilana ")
                .append("ki RRB form bharna hai' write 'Bhai! 5 baj gaye ")
                .append("hain, RRB form bhar diya kya? Aapne isi samay ")
                .append("yaad dilane ko bola tha.' NEVER copy the ")
                .append("student's instruction and never write meta text ")
                .append("like 'Prompt for messages - ...'. The marker ")
                .append("line itself is not spoken.\n");
        java.text.SimpleDateFormat df = new java.text.SimpleDateFormat(
                "EEEE, dd MMMM yyyy, HH:mm", java.util.Locale.US);
        df.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Kolkata"));
        b.append("Today is ").append(df.format(new java.util.Date()))
                .append(" IST.\n");
        String memory = db == null ? "" : db.memoryBlock();
        if (memory != null && !memory.trim().isEmpty()) {
            b.append(memory);
        }
        b.append(LogoConfig.markerInstruction(this));
        b.append("\nScheduled-message composition rules:\n")
                .append(ScheduleStore.effectiveScheduleInstructions(this));
        return b.toString();
    }

    private String buddyName() {
        String name = Prefs.getBuddyName(this);
        return name == null || name.trim().isEmpty() ? "Golu" : name.trim();
    }

    // --------------------------------------------------------- engine events

    private final VoiceEngine.Listener engineListener = new VoiceEngine.Listener() {
        @Override
        public void onState(int state) {
            if (destroyed) return;
            if (logo != null) {
                switch (state) {
                    case VoiceEngine.STATE_LISTENING:
                        logo.setState(JarvisLogoView.STATE_LISTENING);
                        break;
                    case VoiceEngine.STATE_PROCESSING:
                        logo.setState(JarvisLogoView.STATE_THINKING);
                        break;
                    case VoiceEngine.STATE_SPEAKING:
                        logo.setState(JarvisLogoView.STATE_SPEAKING);
                        break;
                    default:
                        logo.setState(thinking
                                ? JarvisLogoView.STATE_THINKING
                                : JarvisLogoView.STATE_IDLE);
                        break;
                }
            }
            if (state == VoiceEngine.STATE_LISTENING) {
                setStatus("Sun raha hoon... bolo, phir mic dabao ya ruk jao");
            } else if (state == VoiceEngine.STATE_PROCESSING) {
                setStatus("Samajh raha hoon...");
            } else if (state == VoiceEngine.STATE_SPEAKING) {
                setStatus(buddyName() + " bol raha hai... (mic dabao = roko)");
            } else if (!thinking) {
                refreshStatus();
            }
            refreshMicButton();
        }

        @Override
        public void onPartial(String text) {
            // Voice-only screen: the transcript is not shown. The
            // logo waves already show that the mic is hearing.
        }

        @Override
        public void onResult(String text) {
            if (destroyed || paused) return;
            handleUserText(text);
        }

        @Override
        public void onError(String message) {
            if (destroyed) return;
            setStatus(message);
            Ui.toast(TalkActivity.this, message);
            refreshMicButton();
        }

        @Override
        public void onLevel(float level) {
            if (logo != null) logo.setLevel(level);
        }

        @Override
        public void onSpeakingDone() {
            if (destroyed) return;
            if (logo != null && !thinking) {
                logo.setState(JarvisLogoView.STATE_IDLE);
            }
            refreshStatus();
            refreshMicButton();
        }
    };

    private void setStatus(String s) {
        if (statusView != null) statusView.setText(s);
    }

    private void refreshStatus() {
        if (statusView == null || thinking) return;
        if (engine != null
                && engine.getState() != VoiceEngine.STATE_IDLE) return;
        if (!Prefs.hasApiKey(this)) {
            setStatus("Settings mein Gemini API key add karo, "
                    + "phir mic dabakar baat karo.");
        } else if (!hasMicPermission()) {
            setStatus("Mic dabao - Talk ko microphone chahiye.");
        } else {
            setStatus("Mic dabao aur " + buddyName() + " se baat karo");
        }
    }

    private void refreshMicButton() {
        if (micBtn == null || engine == null) return;
        int state = engine.getState();
        if (thinking || state == VoiceEngine.STATE_PROCESSING) {
            micBtn.setBackground(Ui.pill(this, Ui.MUTED, 0, 40));
            micBtn.setText("\u23F3");
        } else if (state == VoiceEngine.STATE_LISTENING) {
            micBtn.setBackground(Ui.pill(this, Ui.RED, 0, 40));
            micBtn.setText("\u25A0");
        } else if (state == VoiceEngine.STATE_SPEAKING) {
            micBtn.setBackground(Ui.pill(this, Ui.MUTED, 0, 40));
            micBtn.setText("\u25A0");
        } else {
            micBtn.setBackground(Ui.pill(this, Ui.ACCENT, 0, 40));
            micBtn.setText("\uD83C\uDFA4");
        }
    }
}
