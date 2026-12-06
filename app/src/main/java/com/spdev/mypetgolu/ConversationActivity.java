package com.spdev.mypetgolu;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Single persistent voice conversation with Golu ("Talk").
 * Talk by typing or by mic, Golu replies with text and voice (TTS)
 * with lip-sync. The big Mic button is the ONLY mic control (v0.9.4:
 * the Mic chip gate is gone - it could silently veto the button, so
 * the button does nothing but toast when the chip was off). The mic is
 * single-shot: one tap starts one listening pass, which ends as soon
 * as Golu hears a result, hears nothing, or hits an error - the user
 * taps Mic again for the next turn. Nothing re-starts listening on
 * its own, not after Golu finishes speaking and not on silence.
 * Up to 10 files can be attached from folders or the Library.
 * Talk modes (v0.9.5 C): Normal (free chat, as before), Quiz (Riya
 * asks one MCQ at a time from the Quiz Maker skill, marks each answer
 * and gives a score at the end) and Q&A (Riya asks Questions Asker
 * questions one by one and judges each answer). The mode is picked
 * with chips at the top and remembered in Prefs. In Quiz/Q&A mode a
 * typed or spoken message is an answer (or a topic), not a free chat
 * message - it never reaches the Tutor prompt.
 */
public class ConversationActivity extends Activity {

    private static final int REQ_AUDIO = 101;
    private static final int MAX_ATTACHMENTS = 10;

    private AppDb db;
    private AiDb aiDb;
    private UserDb userDb;
    private AppDb.Chat chat;
    private GoluVoice voice;

    private PetView pet;
    private TextView status;
    private ListView list;
    private MsgAdapter adapter;
    private List<AppDb.Msg> messages = new ArrayList<>();

    // Talk mode (v0.9.5 C): Normal / Quiz / Q&A, picked with the chips
    // at the top and remembered in Prefs (survives reopening Talk).
    private int talkMode = Prefs.TALK_NORMAL;
    private TextView modeTitle;
    private TextView modeChipNormal;
    private TextView modeChipQuiz;
    private TextView modeChipQa;

    // Quiz session state (v0.9.5 C): Riya asks one MCQ at a time from
    // the Quiz Maker skill and marks each answer; score at the end.
    private boolean quizAwaitingTopic = false;
    private boolean quizAwaitingAnswer = false;
    private List<QuizUtil.Question> quizQuestions = null;
    private int quizIndex = 0;
    private int quizScore = 0;

    // Q&A session state (v0.9.5 C): Riya asks Questions Asker
    // questions one by one and judges each answer with one short
    // Gemini call (correct answer + Why line are in the prompt).
    private boolean qaAwaitingTopic = false;
    private boolean qaAwaitingAnswer = false;
    private List<QaItem> qaQuestions = null;
    private int qaIndex = 0;

    /** One Questions Asker question: question + answer + Why line. */
    private static class QaItem {
        String question = "";
        String answer = "";
        String why = "";
    }

    private TextView voiceChip;
    private TextView micButton;
    private EditText input;
    private TextView attachChip;
    private LinearLayout selectionBar;
    private TextView deleteSelectedBtn;

    // message selection (delete several pairs at once)
    private boolean selectionMode = false;
    private final java.util.Set<Long> selectedPairs = new java.util.HashSet<>();

    private final List<UserDb.UserFile> attachedFiles = new ArrayList<>();
    private final List<AiDb.Item> attachedItems = new ArrayList<>();

    private boolean busy = false;
    private boolean destroyed = false;

    // Generation of the current listen pass: every start/stop bumps
    // it, so a late STT callback from a previous pass is ignored.
    // This is only a stale-callback guard - nothing auto-restarts.
    private int listenGeneration = 0;

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        db = new AppDb(this);
        aiDb = new AiDb(this);
        userDb = new UserDb(this);
        chat = db.getOrCreateSingleChat(AppDb.CHAT_CONVERSATION, "Talk",
                Prefs.getConversationModel(this));
        talkMode = Prefs.getTalkType(this);
        setContentView(buildUi());

        // v0.8.0: map a saved pre-v0.8.0 accessory into the new hat and
        // glasses slots, before the look is read (MainActivity already
        // does this, but Talk can also be reached first after a restore)
        Prefs.migrateLookIfNeeded(this);
        pet.setLook(Prefs.getPalette(this), Prefs.getGender(this),
                Prefs.getOutfit(this), Prefs.getAccessory(this), Prefs.getClothesColor(this),
                Prefs.getHat(this), Prefs.getGlasses(this));

        voice = new GoluVoice(this);
        voice.initTts(Prefs.getTtsLocale(this), null);
        voice.setTtsListener(new GoluVoice.TtsListener() {
            @Override
            public void onStart(String id) {
                pet.setSpeaking(true);
            }

            @Override
            public void onDone(String id) {
                pet.setSpeaking(false);
            }

            @Override
            public void onError(String id) {
                pet.setSpeaking(false);
            }
        });

        refreshTranscript();
        refreshVoiceToggle();

        // reopening Talk in Quiz/Q&A mode: no live session survives,
        // so a typed message is a fresh topic (no intro spam - the
        // chips above already show the mode; tapping one restarts it)
        if (talkMode == Prefs.TALK_QUIZ) quizAwaitingTopic = true;
        else if (talkMode == Prefs.TALK_QA) qaAwaitingTopic = true;
        refreshModeHeader();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (voice != null) {
            voice.setTtsLanguage(Prefs.getTtsLocale(this));
            // the gender / voice settings may have changed in the Buddy
            // panel or Settings while Talk sat in the back stack:
            // re-apply the full voice setup (rate, picked voice, pitch)
            voice.applyVoiceSettings();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Leaving Talk (Home, Back, another screen, a call) stops the
        // mic: a paused Talk must not keep listening in the background.
        // The user taps Mic again when they return.
        // (The permission dialog also pauses us; granting the mic
        // starts one pass via onRequestPermissionsResult.)
        stopMic();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        if (voice != null) voice.shutdownAll();
        super.onDestroy();
    }

    /** The idle status line, with the buddy's current name. */
    private String idleStatusText() {
        return "Talk to " + Prefs.getBuddyName(this) + " - tap the mic or type below";
    }

    // -------------------------------------------------------------------- UI

    private View buildUi() {
        LinearLayout root = Ui.column(this);
        LinearLayout topBar = Ui.topBar(this, "Talk");
        root.addView(topBar);
        // the title is the top bar's second child (back arrow first) -
        // the Talk mode (Quiz / Q&A) is shown here, next to "Talk"
        modeTitle = (TextView) topBar.getChildAt(1);

        // compact header: the pet fills the short header instead of leaving
        // a large empty sky area below him - the freed space goes to chatting
        pet = new PetView(this);
        pet.setCompact(true);
        root.addView(pet, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 140)));

        status = new TextView(this);
        status.setText(idleStatusText());
        status.setTextSize(13f);
        status.setTextColor(Ui.MUTED);
        status.setGravity(Gravity.CENTER);
        status.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        root.addView(status, Ui.matchWrap());

        // Talk mode picker (v0.9.5 C): Normal / Quiz / Q&A. Tapping
        // the already-selected mode starts a fresh session of it
        // (asks for a topic again); tapping another mode switches.
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setGravity(Gravity.CENTER);
        modeRow.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 4));
        modeChipNormal = Ui.chip(this, "Normal", talkMode == Prefs.TALK_NORMAL);
        modeChipNormal.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTalkMode(Prefs.TALK_NORMAL);
            }
        });
        modeRow.addView(modeChipNormal, chipLp());
        modeChipQuiz = Ui.chip(this, "Quiz", talkMode == Prefs.TALK_QUIZ);
        modeChipQuiz.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTalkMode(Prefs.TALK_QUIZ);
            }
        });
        modeRow.addView(modeChipQuiz, chipLp());
        modeChipQa = Ui.chip(this, "Q&A", talkMode == Prefs.TALK_QA);
        modeChipQa.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTalkMode(Prefs.TALK_QA);
            }
        });
        modeRow.addView(modeChipQa, chipLp());
        root.addView(modeRow, Ui.matchWrap());
        refreshModeHeader();

        adapter = new MsgAdapter();
        list = new ListView(this);
        list.setAdapter(adapter);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        TextView listEmpty = Ui.empty(this,
                "No messages yet\nSay hello to " + Prefs.getBuddyName(this)
                        + " to start talking");
        list.setEmptyView(listEmpty);
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= messages.size()) return true;
                showMessageMenu(messages.get(position));
                return true;
            }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (selectionMode && position >= 0 && position < messages.size()) {
                    togglePair(AppDb.pairKey(messages, position));
                }
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(listEmpty, Ui.matchWrap());

        // voice toggle row: the Mic button below is the only mic
        // control, so this row holds just the Voice chip (v0.9.4: the
        // Mic chip is gone - it was a second gate that could silently
        // veto the Mic button, so tapping Mic did nothing but toast)
        LinearLayout toggles = new LinearLayout(this);
        toggles.setOrientation(LinearLayout.HORIZONTAL);
        toggles.setGravity(Gravity.CENTER);
        toggles.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        voiceChip = Ui.chip(this, "Voice ON", true);
        voiceChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.setConvTtsOn(ConversationActivity.this,
                        !Prefs.isConvTtsOn(ConversationActivity.this));
                if (!Prefs.isConvTtsOn(ConversationActivity.this) && voice != null) {
                    voice.stopTts();
                    pet.setSpeaking(false);
                }
                refreshVoiceToggle();
            }
        });
        toggles.addView(voiceChip, chipLp());
        root.addView(toggles, Ui.matchWrap());

        // attachment chip (tap to clear)
        attachChip = new TextView(this);
        attachChip.setTextSize(12f);
        attachChip.setTypeface(Typeface.DEFAULT_BOLD);
        attachChip.setTextColor(Ui.ACCENT_DARK);
        attachChip.setGravity(Gravity.CENTER);
        attachChip.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
        attachChip.setBackground(Ui.pill(this, Ui.CHIP_BG, Ui.LINE, 12));
        attachChip.setVisibility(View.GONE);
        attachChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearAttachments();
            }
        });
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setGravity(Gravity.CENTER);
        chipRow.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        chipRow.addView(attachChip, Ui.wrapWrap());
        root.addView(chipRow, Ui.matchWrap());

        // input row
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.PANEL);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));

        TextView attachBtn = new TextView(this);
        attachBtn.setText("+");
        attachBtn.setTextSize(22f);
        attachBtn.setTypeface(Typeface.DEFAULT_BOLD);
        attachBtn.setTextColor(Ui.ACCENT_DARK);
        attachBtn.setGravity(Gravity.CENTER);
        attachBtn.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2));
        attachBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onAttach();
            }
        });
        bar.addView(attachBtn, Ui.wrapWrap());

        micButton = Ui.button(this, "Mic", Ui.ACCENT);
        micButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onMicClicked();
            }
        });
        bar.addView(micButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(14f);
        input.setHint("Type to " + Prefs.getBuddyName(this) + "...");
        input.setHintTextColor(Ui.MUTED);
        input.setTextColor(Ui.INK);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 14));
        input.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                sendText(input.getText().toString());
                return true;
            }
        });
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        inputLp.leftMargin = Ui.dp(this, 8);
        inputLp.rightMargin = Ui.dp(this, 8);
        bar.addView(input, inputLp);

        TextView send = Ui.button(this, "Send", Ui.GREEN);
        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendText(input.getText().toString());
            }
        });
        bar.addView(send, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(bar, Ui.matchWrap());

        // selection bar (delete several message pairs at once)
        selectionBar = new LinearLayout(this);
        selectionBar.setOrientation(LinearLayout.HORIZONTAL);
        selectionBar.setBackgroundColor(Ui.PANEL);
        selectionBar.setGravity(Gravity.CENTER);
        selectionBar.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        selectionBar.setVisibility(View.GONE);
        deleteSelectedBtn = Ui.button(this, "Delete (0)", Ui.RED);
        deleteSelectedBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                deleteSelected();
            }
        });
        selectionBar.addView(deleteSelectedBtn, chipLp());
        TextView cancelSel = Ui.button(this, "Cancel", Ui.MUTED);
        cancelSel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exitSelectionMode();
            }
        });
        selectionBar.addView(cancelSel, chipLp());
        root.addView(selectionBar, Ui.matchWrap());
        return root;
    }

    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 4);
        lp.rightMargin = Ui.dp(this, 4);
        return lp;
    }

    private void refreshVoiceToggle() {
        setChip(voiceChip, "Voice", Prefs.isConvTtsOn(this));
    }

    private void setChip(TextView chip, String name, boolean on) {
        chip.setText(name + (on ? " ON" : " OFF"));
        chip.setTextColor(on ? Ui.ON_ACCENT : Ui.CHIP_INK);
        chip.setBackground(Ui.pill(this, on ? Ui.ACCENT : Ui.CHIP_BG,
                on ? 0 : Ui.LINE, 14));
    }

    // ------------------------------------------------------- talk modes (v0.9.5 C)

    /** Header title, mode chips and status line for the current mode. */
    private void refreshModeHeader() {
        if (modeTitle != null) {
            modeTitle.setText(talkMode == Prefs.TALK_NORMAL ? "Talk"
                    : talkMode == Prefs.TALK_QUIZ ? "Talk \u2022 Quiz" : "Talk \u2022 Q&A");
        }
        setModeChip(modeChipNormal, "Normal", talkMode == Prefs.TALK_NORMAL);
        setModeChip(modeChipQuiz, "Quiz", talkMode == Prefs.TALK_QUIZ);
        setModeChip(modeChipQa, "Q&A", talkMode == Prefs.TALK_QA);
        if (status != null && !busy) status.setText(modeStatusText());
    }

    private String modeStatusText() {
        if (talkMode == Prefs.TALK_QUIZ) {
            if (quizAwaitingTopic) return "Quiz mode - type or say a topic to start";
            if (quizAwaitingAnswer) return "Quiz mode - answer A, B, C or D";
            return idleStatusText();
        }
        if (talkMode == Prefs.TALK_QA) {
            if (qaAwaitingTopic) return "Q&A mode - type or say a topic to start";
            if (qaAwaitingAnswer) return "Q&A mode - answer in your own words";
            return idleStatusText();
        }
        return idleStatusText();
    }

    private void setModeChip(TextView chip, String label, boolean selected) {
        if (chip == null) return;
        chip.setText(label);
        chip.setTextColor(selected ? Ui.ON_ACCENT : Ui.CHIP_INK);
        chip.setBackground(Ui.pill(this, selected ? Ui.ACCENT : Ui.CHIP_BG,
                selected ? 0 : Ui.LINE, 14));
    }

    /** Drops any live Quiz/Q&A session (switching mode abandons it). */
    private void resetModeState() {
        quizAwaitingTopic = false;
        quizAwaitingAnswer = false;
        quizQuestions = null;
        quizIndex = 0;
        quizScore = 0;
        qaAwaitingTopic = false;
        qaAwaitingAnswer = false;
        qaQuestions = null;
        qaIndex = 0;
    }

    /**
     * Switches mode (persisted in Prefs). Tapping the already-selected
     * Quiz/Q&A chip starts a fresh session of that mode - Riya asks
     * for a topic again. Switching to Normal just resumes free chat.
     */
    private void setTalkMode(int mode) {
        talkMode = mode;
        Prefs.setTalkType(this, mode);
        resetModeState();
        refreshModeHeader();
        if (mode == Prefs.TALK_QUIZ) {
            quizAwaitingTopic = true;
            refreshModeHeader();
            postAiMessage("Quiz mode! \uD83C\uDFAF Which topic should I quiz you on? "
                    + "Type it below or tap Mic and say it.");
        } else if (mode == Prefs.TALK_QA) {
            qaAwaitingTopic = true;
            refreshModeHeader();
            postAiMessage("Q&A mode! \u2753 Which topic should I ask you about? "
                    + "Type it below or tap Mic and say it - I'll ask one question "
                    + "at a time and tell you how you did.");
        }
    }

    /** Saves an AI message to the Talk transcript and speaks it (when TTS is on). */
    private void postAiMessage(String text) {
        db.addMessage(chat.id, AppDb.ROLE_AI, text, "text");
        refreshTranscript();
        if (Prefs.isConvTtsOn(this) && voice != null) voice.speak(text, "conv");
    }

    /** A typed/spoken message while in Quiz or Q&A mode: topic or answer. */
    private void handleModeMessage(String text) {
        if (text == null || text.isEmpty()) {
            Ui.toast(this, "Type or say your answer");
            return;
        }
        if (talkMode == Prefs.TALK_QUIZ) {
            if (quizAwaitingTopic) startQuizGeneration(text);
            else if (quizAwaitingAnswer) gradeQuizAnswer(text);
        } else if (talkMode == Prefs.TALK_QA) {
            if (qaAwaitingTopic) startQaGeneration(text);
            else if (qaAwaitingAnswer) judgeQaAnswer(text);
        }
    }

    /** Asks Gemini (Quiz Maker skill) for 5 MCQs on the topic. */
    private void startQuizGeneration(final String topic) {
        if (busy) return;
        if (!Prefs.hasApiKey(this)) {
            Ui.toast(this, "Add your Gemini API key in Settings first");
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        busy = true;
        status.setText(Prefs.getBuddyName(this) + " is making your quiz...");
        AppDb.Skill skill = db.getSkillByName(Skills.NAME_QUIZ_MAKER);
        String system = skill == null
                ? Skills.quizMakerPrompt()
                : Skills.effectivePrompt(this, db, skill);
        GeminiClient.generateSimple(Prefs.getApiKey(this),
                Prefs.getConversationModel(this), system,
                "Create a quiz of 5 questions on: " + topic, true,
                new GeminiClient.Callback() {
                    @Override
                    public void onOk(String reply) {
                        busy = false;
                        if (destroyed) return;
                        // the user may have left Quiz mode while Gemini worked
                        if (talkMode != Prefs.TALK_QUIZ || !quizAwaitingTopic) {
                            status.setText(modeStatusText());
                            return;
                        }
                        List<QuizUtil.Question> qs = QuizUtil.parseQuiz(reply);
                        if (qs == null || qs.isEmpty()) {
                            status.setText(modeStatusText());
                            postAiMessage("I couldn't make a quiz on \"" + topic
                                    + "\" - try another topic.");
                            return;
                        }
                        quizQuestions = qs;
                        quizIndex = 0;
                        quizScore = 0;
                        quizAwaitingTopic = false;
                        quizAwaitingAnswer = true;
                        askQuizQuestion();
                    }

                    @Override
                    public void onError(String message) {
                        busy = false;
                        if (destroyed) return;
                        status.setText(modeStatusText());
                        Ui.showErrorDialog(ConversationActivity.this, "Gemini error", message);
                    }
                });
    }

    /** Asks the next quiz question as a normal Talk message (typed + spoken). */
    private void askQuizQuestion() {
        if (quizQuestions == null || quizIndex < 0 || quizIndex >= quizQuestions.size()) {
            finishQuiz();
            return;
        }
        QuizUtil.Question q = quizQuestions.get(quizIndex);
        StringBuilder b = new StringBuilder();
        b.append("Q").append(quizIndex + 1).append("/").append(quizQuestions.size())
                .append(": ").append(q.question);
        char letter = 'A';
        for (int k = 0; k < 4; k++) {
            b.append("\n").append(letter).append(") ").append(q.options[k]);
            letter++;
        }
        postAiMessage(b.toString());
        refreshModeHeader();
    }

    /** Marks one quiz answer (right/wrong + explanation), then moves on. */
    private void gradeQuizAnswer(String text) {
        if (quizQuestions == null || quizIndex < 0 || quizIndex >= quizQuestions.size()) {
            finishQuiz();
            return;
        }
        QuizUtil.Question q = quizQuestions.get(quizIndex);
        int picked = parseAnswerLetter(text, q);
        if (picked < 0) {
            postAiMessage("Please answer with A, B, C or D - or type the full answer.");
            refreshModeHeader();
            return;
        }
        boolean correct = picked == q.correctIndex;
        if (correct) quizScore++;
        StringBuilder b = new StringBuilder();
        if (correct) {
            b.append("\u2705 Correct! ");
        } else {
            b.append("\u274C Not quite - the right answer is ")
                    .append((char) ('A' + q.correctIndex)).append(") ")
                    .append(q.options[q.correctIndex]).append(". ");
        }
        if (q.explanation != null && !q.explanation.trim().isEmpty()) {
            b.append(q.explanation.trim());
        }
        postAiMessage(b.toString());
        quizIndex++;
        if (quizIndex < quizQuestions.size()) {
            askQuizQuestion();
        } else {
            finishQuiz();
        }
    }

    /** A/B/C/D (also "a)", "B."), or the full option text - else -1. */
    private static int parseAnswerLetter(String text, QuizUtil.Question q) {
        if (text == null) return -1;
        String t = text.trim();
        if (t.isEmpty()) return -1;
        char c = Character.toUpperCase(t.charAt(0));
        if (c >= 'A' && c <= 'D') {
            // a bare letter, or a letter followed by ")" / "." / space / ":"
            if (t.length() == 1) return c - 'A';
            char second = t.charAt(1);
            if (second == ')' || second == '.' || second == ' ' || second == ':') {
                return c - 'A';
            }
        }
        for (int k = 0; k < 4; k++) {
            if (q.options[k] != null && !q.options[k].trim().isEmpty()
                    && t.equalsIgnoreCase(q.options[k].trim())) {
                return k;
            }
        }
        return -1;
    }

    private void finishQuiz() {
        int total = quizQuestions == null ? 0 : quizQuestions.size();
        quizAwaitingAnswer = false;
        quizQuestions = null;
        quizIndex = 0;
        String msg = "\uD83C\uDFC1 Quiz over! Your score: " + quizScore + "/" + total + ". "
                + (total > 0 && quizScore == total ? "Perfect - well done! "
                : total > 0 && quizScore * 2 >= total ? "Good work - keep practising! "
                : "Keep practising - tap Quiz to try again!");
        postAiMessage(msg);
        quizScore = 0;
        refreshModeHeader();
    }

    /** Asks Gemini (Questions Asker skill) for 5 questions on the topic. */
    private void startQaGeneration(final String topic) {
        if (busy) return;
        if (!Prefs.hasApiKey(this)) {
            Ui.toast(this, "Add your Gemini API key in Settings first");
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        busy = true;
        status.setText(Prefs.getBuddyName(this) + " is thinking of questions...");
        AppDb.Skill skill = db.getSkillByName(Skills.NAME_ASKER);
        String system = skill == null
                ? Skills.askerPrompt()
                : Skills.effectivePrompt(this, db, skill);
        GeminiClient.generateSimple(Prefs.getApiKey(this),
                Prefs.getConversationModel(this), system,
                "Ask me 5 questions, one by one, on: " + topic, false,
                new GeminiClient.Callback() {
                    @Override
                    public void onOk(String reply) {
                        busy = false;
                        if (destroyed) return;
                        // the user may have left Q&A mode while Gemini worked
                        if (talkMode != Prefs.TALK_QA || !qaAwaitingTopic) {
                            status.setText(modeStatusText());
                            return;
                        }
                        List<QaItem> qs = parseQaQuestions(reply);
                        if (qs == null || qs.isEmpty()) {
                            status.setText(modeStatusText());
                            postAiMessage("I couldn't think of questions on \"" + topic
                                    + "\" - try another topic.");
                            return;
                        }
                        qaQuestions = qs;
                        qaIndex = 0;
                        qaAwaitingTopic = false;
                        qaAwaitingAnswer = true;
                        askQaQuestion();
                    }

                    @Override
                    public void onError(String message) {
                        busy = false;
                        if (destroyed) return;
                        status.setText(modeStatusText());
                        Ui.showErrorDialog(ConversationActivity.this, "Gemini error", message);
                    }
                });
    }

    /** Asks the next Q&A question as a normal Talk message (typed + spoken). */
    private void askQaQuestion() {
        if (qaQuestions == null || qaIndex < 0 || qaIndex >= qaQuestions.size()) {
            finishQa();
            return;
        }
        QaItem q = qaQuestions.get(qaIndex);
        postAiMessage("Q" + (qaIndex + 1) + "/" + qaQuestions.size() + ": " + q.question);
        refreshModeHeader();
    }

    /**
     * Judges one Q&A answer with a short Gemini call (correct answer +
     * Why line in the prompt, 1-2 sentences back), then moves on. If
     * judging fails, the stored correct answer is the feedback instead.
     */
    private void judgeQaAnswer(final String answer) {
        if (qaQuestions == null || qaIndex < 0 || qaIndex >= qaQuestions.size()) {
            finishQa();
            return;
        }
        if (busy) return;
        final QaItem q = qaQuestions.get(qaIndex);
        busy = true;
        status.setText(Prefs.getBuddyName(this) + " is checking your answer...");
        String system = "You are " + Prefs.getBuddyName(this)
                + ", a friendly study buddy. The student just answered a study question. "
                + "Correct answer: " + q.answer
                + (q.why == null || q.why.isEmpty() ? "" : " Why: " + q.why)
                + " Reply in 1-2 short sentences in the student's language "
                + "(Hindi, English or Hinglish): say whether their answer was right, "
                + "wrong or partly right, and correct it briefly if needed. "
                + "No new question, no quiz - just the feedback.";
        GeminiClient.generateSimple(Prefs.getApiKey(this),
                Prefs.getConversationModel(this), system,
                "My answer: " + answer, false,
                new GeminiClient.Callback() {
                    @Override
                    public void onOk(String reply) {
                        busy = false;
                        if (destroyed) return;
                        if (talkMode != Prefs.TALK_QA || !qaAwaitingAnswer) {
                            status.setText(modeStatusText());
                            return;
                        }
                        postAiMessage(reply == null || reply.trim().isEmpty()
                                ? "The correct answer is: " + q.answer : reply.trim());
                        advanceQa();
                    }

                    @Override
                    public void onError(String message) {
                        busy = false;
                        if (destroyed) return;
                        if (talkMode != Prefs.TALK_QA || !qaAwaitingAnswer) {
                            status.setText(modeStatusText());
                            return;
                        }
                        postAiMessage("I couldn't check that just now - the correct answer is: "
                                + q.answer
                                + (q.why == null || q.why.isEmpty() ? "" : " (" + q.why + ")"));
                        advanceQa();
                    }
                });
    }

    private void advanceQa() {
        qaIndex++;
        if (qaQuestions != null && qaIndex < qaQuestions.size()) {
            askQaQuestion();
        } else {
            finishQa();
        }
    }

    private void finishQa() {
        qaAwaitingAnswer = false;
        qaQuestions = null;
        qaIndex = 0;
        postAiMessage("That's all the questions! \uD83C\uDF89 Tap Q&A to practise another topic.");
        refreshModeHeader();
    }

    /** Parses the Questions Asker format: "1. question" / "Answer: ..." / "Why: ...". */
    private static List<QaItem> parseQaQuestions(String raw) {
        List<QaItem> out = new ArrayList<>();
        if (raw == null) return out;
        java.util.regex.Pattern num =
                java.util.regex.Pattern.compile("^(?:Q)?\\d+[.)]\\s*(.*)$");
        QaItem cur = null;
        for (String line : raw.split("\n")) {
            String l = line.trim();
            if (l.isEmpty()) continue;
            java.util.regex.Matcher m = num.matcher(l);
            if (m.matches()) {
                cur = new QaItem();
                cur.question = m.group(1).trim();
                out.add(cur);
            } else if (cur != null && l.regionMatches(true, 0, "Answer:", 0, 7)) {
                cur.answer = l.substring(7).trim();
            } else if (cur != null && l.regionMatches(true, 0, "Why:", 0, 4)) {
                cur.why = l.substring(4).trim();
            } else if (cur != null && cur.answer.isEmpty() && cur.why.isEmpty()) {
                cur.question = cur.question + " " + l; // wrapped question line
            }
        }
        // drop entries with no question text
        for (int i = out.size() - 1; i >= 0; i--) {
            if (out.get(i).question == null || out.get(i).question.trim().isEmpty()) {
                out.remove(i);
            }
        }
        return out;
    }

    // ------------------------------------------------------------- transcript

    private void refreshTranscript() {
        messages = db.listMessages(chat.id);
        adapter.notifyDataSetChanged();
        if (!messages.isEmpty()) list.setSelection(messages.size() - 1);
    }

    private void showMessageMenu(final AppDb.Msg m) {
        final String[] items = {"Copy", "Delete pair", "Select pairs", "Clear whole chat"};
        new AlertDialog.Builder(this)
                .setTitle("Message")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            ClipboardManager cm = (ClipboardManager)
                                    getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) {
                                cm.setPrimaryClip(ClipData.newPlainText("Golu message", m.text));
                                Ui.toast(ConversationActivity.this, "Copied");
                            }
                        } else if (which == 1) {
                            db.deleteMessagePair(chat.id, m.id);
                            refreshTranscript();
                        } else if (which == 2) {
                            enterSelectionMode(AppDb.pairKey(messages, messages.indexOf(m)));
                        } else {
                            clearWholeChat();
                        }
                    }
                })
                .show();
    }

    // ------------------------------------------------- message selection

    /** Starts multi-select delete with the long-pressed pair pre-selected. */
    private void enterSelectionMode(long pairKey) {
        selectionMode = true;
        selectedPairs.clear();
        if (pairKey >= 0) selectedPairs.add(pairKey);
        selectionBar.setVisibility(View.VISIBLE);
        updateSelectionBar();
    }

    private void exitSelectionMode() {
        selectionMode = false;
        selectedPairs.clear();
        selectionBar.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void togglePair(long pairKey) {
        if (pairKey < 0) return;
        if (selectedPairs.contains(pairKey)) selectedPairs.remove(pairKey);
        else selectedPairs.add(pairKey);
        updateSelectionBar();
    }

    private void updateSelectionBar() {
        deleteSelectedBtn.setText("Delete (" + selectedPairs.size() + ")");
        adapter.notifyDataSetChanged();
    }

    /** Deletes the selected pairs (each pair = one user message + its AI reply). */
    private void deleteSelected() {
        if (selectedPairs.isEmpty()) {
            exitSelectionMode();
            return;
        }
        final java.util.Set<Long> keys = new java.util.HashSet<>(selectedPairs);
        Ui.confirm(this, "Delete selected?",
                "Delete " + keys.size() + " selected pair" + (keys.size() == 1 ? "" : "s") + "?",
                new Ui.ConfirmCallback() {
                    @Override
                    public void onYes() {
                        db.deletePairs(chat.id, keys);
                        exitSelectionMode();
                        refreshTranscript();
                    }
                });
    }

    /** Deletes every message in this chat (the Talk chat itself stays). */
    private void clearWholeChat() {
        Ui.confirm(this, "Clear whole chat?",
                "All Talk messages will be deleted.",
                new Ui.ConfirmCallback() {
                    @Override
                    public void onYes() {
                        db.deleteAllMessages(chat.id);
                        exitSelectionMode();
                        refreshTranscript();
                    }
                });
    }

    private class MsgAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return messages.size();
        }

        @Override
        public Object getItem(int position) {
            return messages.get(position);
        }

        @Override
        public long getItemId(int position) {
            return messages.get(position).id;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            AppDb.Msg m = messages.get(position);
            boolean mine = AppDb.ROLE_USER.equals(m.role);
            boolean selected = selectionMode
                    && selectedPairs.contains(AppDb.pairKey(messages, position));

            LinearLayout row = new LinearLayout(ConversationActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, Ui.dp(ConversationActivity.this, 3),
                    0, Ui.dp(ConversationActivity.this, 3));

            TextView bubble = new TextView(ConversationActivity.this);
            bubble.setText((selected ? "\u2611 " : selectionMode ? "\u2610 " : "") + m.text);
            bubble.setTextSize(14f);
            bubble.setTextColor(Ui.INK);
            bubble.setPadding(Ui.dp(ConversationActivity.this, 12),
                    Ui.dp(ConversationActivity.this, 9),
                    Ui.dp(ConversationActivity.this, 12),
                    Ui.dp(ConversationActivity.this, 9));
            bubble.setBackground(Ui.pill(ConversationActivity.this,
                    selected ? Ui.BUBBLE_SELECTED : (mine ? Ui.BUBBLE_USER : Ui.BUBBLE_AI),
                    Ui.LINE, 14));
            LinearLayout.LayoutParams bubbleLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bubbleLp.weight = 0;

            View spacer = new View(ConversationActivity.this);
            LinearLayout.LayoutParams spacerLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);

            if (mine) {
                row.addView(spacer, spacerLp);
                row.addView(bubble, bubbleLp);
            } else {
                row.addView(bubble, bubbleLp);
                row.addView(spacer, spacerLp);
            }
            return row;
        }
    }

    // ------------------------------------------------------------------- send

    private void onAttach() {
        AttachPicker.show(this, userDb, aiDb, MAX_ATTACHMENTS,
                attachedFiles, attachedItems, new AttachPicker.Listener() {
                    @Override
                    public void onPicked(List<UserDb.UserFile> files, List<AiDb.Item> items) {
                        attachedFiles.clear();
                        attachedFiles.addAll(files);
                        attachedItems.clear();
                        attachedItems.addAll(items);
                        updateAttachChip();
                    }
                });
    }

    private void updateAttachChip() {
        int n = attachedFiles.size() + attachedItems.size();
        if (n == 0) {
            attachChip.setVisibility(View.GONE);
        } else {
            attachChip.setText("Attached: " + n + " (tap to clear)");
            attachChip.setVisibility(View.VISIBLE);
        }
    }

    private void clearAttachments() {
        attachedFiles.clear();
        attachedItems.clear();
        updateAttachChip();
    }

    private void sendText(String raw) {
        if (raw == null) return;
        final String text = raw.trim();
        int attachCount = attachedFiles.size() + attachedItems.size();
        if (text.isEmpty() && attachCount == 0) return;
        if (busy) {
            Ui.toast(this, "Wait - " + Prefs.getBuddyName(this) + " is still replying");
            return;
        }
        if (!Prefs.hasApiKey(this)) {
            Ui.toast(this, "Add your Gemini API key in Settings first");
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }

        // history first, then append the current message
        final List<AppDb.Msg> history = db.lastMessages(chat.id, 10);
        String userText = text;
        if (userText.isEmpty()) {
            userText = "Attached " + attachCount + " file(s).";
        }
        db.addMessage(chat.id, AppDb.ROLE_USER, userText, "text");
        // v0.9.5 workstream B: a Talk message counts today towards the study streak
        Stats.recordStudyDay(this);
        input.setText("");
        refreshTranscript();

        // v0.9.5 C: in Quiz/Q&A mode the message is an answer (or a
        // topic), handled by the mode state machine - it never reaches
        // the Tutor prompt or the attachment/Gemini path below
        if (talkMode != Prefs.TALK_NORMAL) {
            clearAttachments();
            handleModeMessage(text);
            return;
        }

        busy = true;
        status.setText(Prefs.getBuddyName(this) + " is thinking...");

        final List<UserDb.UserFile> files = new ArrayList<>(attachedFiles);
        final List<AiDb.Item> items = new ArrayList<>(attachedItems);
        final String sendText = text;

        // base64 encoding happens off the UI thread
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<GeminiClient.FilePart> fileParts = new ArrayList<>();
                final List<String> skipped = new ArrayList<>();
                for (UserDb.UserFile f : files) {
                    String b64 = FileStore.base64OfFile(f.path);
                    if (b64 == null) {
                        skipped.add(f.name);
                    } else {
                        String mime = f.mime == null ? "application/octet-stream" : f.mime;
                        fileParts.add(new GeminiClient.FilePart(mime, b64));
                    }
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        for (String name : skipped) {
                            Ui.toast(ConversationActivity.this,
                                    "Skipped (too big or missing): " + name);
                        }
                        JSONArray contents = GeminiClient.historyContents(history);
                        List<JSONObject> parts = new ArrayList<>();
                        String promptText = sendText.isEmpty()
                                ? "Please look at the attached files."
                                : sendText;
                        parts.add(GeminiClient.textPart(promptText));
                        for (GeminiClient.FilePart fp : fileParts) {
                            parts.add(GeminiClient.inlineDataPart(fp.mime, fp.base64));
                        }
                        for (AiDb.Item it : items) {
                            parts.add(GeminiClient.textPart(
                                    "[From library: " + it.title + "]\n" + it.content));
                        }
                        contents.put(GeminiClient.content("user", parts));

                        AppDb.Skill skill = db.getSkillByName(Skills.NAME_DEFAULT);
                        String system = Skills.effectivePrompt(ConversationActivity.this, db, skill);
                        GeminiClient.generate(Prefs.getApiKey(ConversationActivity.this),
                                Prefs.getConversationModel(ConversationActivity.this),
                                system, contents, false, new GeminiClient.Callback() {
                                    @Override
                                    public void onOk(String reply) {
                                        busy = false;
                                        if (destroyed) return;
                                        Skills.ReminderParse remParsed =
                                                Skills.extractReminders(reply);
                                        Skills.MemoryParse parsed =
                                                Skills.extractMemories(remParsed.cleaned);
                                        String clean = parsed.cleaned;
                                        db.addMessage(chat.id, AppDb.ROLE_AI, clean, "text");
                                        int remembered = Skills.saveMemories(
                                                ConversationActivity.this, db, parsed.facts);
                                        String reminderMsg = ReminderReceiver.scheduleCustomReminders(
                                                ConversationActivity.this, remParsed.reminders);
                                        clearAttachments();
                                        refreshTranscript();
                                        status.setText(idleStatusText());
                                        if (remembered > 0) {
                                            Ui.toast(ConversationActivity.this, remembered == 1
                                                    ? "Yaad rakh liya"
                                                    : "Yaad rakh liya (" + remembered + " facts)");
                                        }
                                        if (reminderMsg != null) {
                                            Ui.toast(ConversationActivity.this, reminderMsg);
                                        }
                                        if (Prefs.isConvTtsOn(ConversationActivity.this)
                                                && voice != null) {
                                            voice.speak(clean, "conv");
                                        }
                                    }

                                    @Override
                                    public void onError(String message) {
                                        busy = false;
                                        if (destroyed) return;
                                        status.setText(idleStatusText());
                                        Ui.showErrorDialog(ConversationActivity.this,
                                                "Gemini error", message);
                                    }
                                });
                    }
                });
            }
        }).start();
    }

    // -------------------------------------------------------------------- mic

    private void onMicClicked() {
        // the Mic button is the only mic control: no chip or Settings
        // gate can veto it (v0.9.4 - the old isConvMicOn check meant a
        // Mic chip / Settings row left OFF made this button do nothing
        // but show a toast, so the phone "did not hear" the user)
        if (voice == null) return;
        if (voice.isListening()) {
            // a pass is live: tapping Mic stops it
            stopMic();
            return;
        }
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }
        startSingleListening();
    }

    /**
     * Starts one single-shot listen pass: the mic listens once and
     * stops when Golu hears a result, hears nothing, or hits an
     * error. The next turn needs a fresh tap on Mic - nothing here,
     * in GoluVoice, or in the TTS / Gemini callbacks restarts it.
     */
    private void startSingleListening() {
        if (voice == null || destroyed) return;
        if (voice.isListening()) return;
        if (!GoluVoice.isSttAvailable(this)) {
            Ui.toast(this, "Speech recognition is not available on this device");
            return;
        }
        final int generation = ++listenGeneration;
        status.setText("Listening… speak now");
        micButton.setText("Listening…");
        voice.startListening(Prefs.getSttTag(this),
                new GoluVoice.SttListener() {
                    @Override
                    public void onResult(String text) {
                        // stale callback from an earlier pass: ignore
                        if (generation != listenGeneration || destroyed) return;
                        // pass over: mic back to idle, then send the text
                        micButton.setText("Mic");
                        status.setText(idleStatusText());
                        sendText(text);
                    }

                    @Override
                    public void onError(String message) {
                        // stale callback from an earlier pass: ignore
                        if (generation != listenGeneration || destroyed) return;
                        // pass over: mic back to idle
                        micButton.setText("Mic");
                        // NOMATCH / TIMEOUT used to reset silently, so a
                        // pass that died before the user spoke looked
                        // exactly like a working mic that heard nothing:
                        // say what happened, so the user knows to tap Mic
                        // and speak right away
                        if ("TIMEOUT".equals(message)) {
                            status.setText("Didn't hear you - tap Mic and speak right away");
                            Ui.toast(ConversationActivity.this,
                                    "Didn't hear anything - tap Mic and speak");
                        } else if ("NOMATCH".equals(message)) {
                            status.setText("Couldn't make out the words - tap Mic and try again");
                        } else {
                            status.setText(idleStatusText());
                            Ui.toast(ConversationActivity.this, message);
                        }
                    }
                });
    }

    /** Stops any in-flight listening pass and resets the mic UI. */
    private void stopMic() {
        listenGeneration++;
        if (voice != null) voice.cancelListening();
        if (micButton != null) micButton.setText("Mic");
        if (status != null) status.setText(idleStatusText());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startSingleListening();
            } else {
                Ui.toast(this, "Mic denied - you can still type");
            }
        }
    }
}
