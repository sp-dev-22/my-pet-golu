package com.spdev.mypetgolu;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Play: offline voice quiz. No internet, no API key, ever.
 *
 * There is NO default quiz (v0.11.1): the Play screen first asks
 * the student to choose a premade quiz from the Library (quizzes
 * saved there by the Quiz Maker skill in Chats, AiDb KIND_QUIZ).
 * Only the chosen quiz runs. Two voice buttons (v0.12.0): a
 * listen toggle (question/answer read aloud by TTS, on/off,
 * persisted as "play_listen_on") and a tap-to-speak mic. The mic
 * NEVER auto-starts - not after the question, not on resume; it
 * opens only when the student taps it, and if no speech is heard
 * it turns itself off again (VoiceEngine no-speech timeout),
 * leaving the always-visible tap-an-option fallback.
 *
 * Recognition uses the exact same configuration as Talk/Chats
 * (preferOffline OFF). Play used to force on-device recognition,
 * which on a phone with no downloaded offline Hindi pack failed
 * with a false "voice pack nahi hai" even though the mic worked
 * everywhere else; VoiceEngine additionally falls back from
 * offline to online before ever reporting a pack missing.
 * Spoken answers are matched by letter (A/B/C/D), number (1-4,
 * ek/do/teen/chaar, pehla/dusra/...), or fuzzy option text.
 * When the Library has no quiz, Play shows a clear empty state
 * guiding the student to the Library instead of inventing one.
 *
 * The Jarvis logo strip sits at the very top, full width, mirroring
 * the VoiceEngine state (speaking the question, listening for the
 * answer). Mic is fully off while TTS speaks (see VoiceEngine), so
 * the quiz can never hear its own question as the answer.
 */
public class PlayActivity extends Activity {

    private static final int REQ_MIC = 4301;

    // Quiz phases. The phase (not the engine state) decides what a
    // tap or a voice result means, and what onResume must restore.
    private static final int PHASE_MENU = 0;
    private static final int PHASE_SPEAKING_QUESTION = 1;
    private static final int PHASE_AWAITING_ANSWER = 2;
    private static final int PHASE_SPEAKING_FEEDBACK = 3;
    private static final int PHASE_END = 4;

    /** One question of the chosen Library quiz. */
    static class Question {
        String topic;
        String question;
        String[] options;
        int correctIndex;
        String explanation;

        Question(String topic, String question, String[] options,
                 int correctIndex) {
            this.topic = topic;
            this.question = question;
            this.options = options;
            this.correctIndex = correctIndex;
        }
    }

    private AiDb aiDb;
    private VoiceEngine engine;
    private JarvisLogoView logo;
    private LinearLayout body;
    private TextView statusView;
    private TextView micBtn;
    private TextView listenBtn;
    /** TTS question/answer readout on/off ("play_listen_on"). */
    private boolean listenOn = true;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView scoreView;
    private final List<TextView> optionBtns = new ArrayList<>();

    private boolean destroyed = false;
    private boolean paused = false;
    private int phase = PHASE_MENU;
    /** Mic tap is waiting on the permission dialog. */
    private boolean pendingMicStart = false;

    private List<Question> questions = new ArrayList<>();
    private String quizSource = "";
    /** The Library quiz the student explicitly picked; -1 = none yet. */
    private long selectedQuizId = -1;
    private String selectedQuizTitle = "";
    private int pos = 0;
    private int score = 0;
    private int streak = 0;
    private int bestStreak = 0;
    private boolean endRecorded = false;
    /** Guards stale TTS-done runnables from an earlier question. */
    private int turnSeq = 0;

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(this, "play");
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        aiDb = new AiDb(this);
        listenOn = getSharedPreferences("golu_study", Context.MODE_PRIVATE)
                .getBoolean("play_listen_on", true);
        engine = new VoiceEngine(this, engineListener);
        // Same STT config as Talk/Chats. Forcing offline recognition
        // here was the false "voice pack nahi hai" bug: no offline
        // Hindi pack is downloaded on this phone, while online
        // recognition works fine.
        engine.setPreferOffline(false);
        // Tap-to-speak only, and silence turns the mic back off.
        engine.setNoSpeechTimeoutMs(8000L);
        setContentView(buildUi());
        renderMenu();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean wasPaused = paused;
        paused = false;
        if (logo != null) {
            logo.refreshFromPrefs();
            logo.onResume();
        }
        if (!wasPaused || destroyed) return;
        if (pendingMicStart) {
            // Permission was granted while paused; honour the mic
            // tap that asked for it.
            pendingMicStart = false;
            if (phase == PHASE_AWAITING_ANSWER) {
                beginListening();
                return;
            }
        }
        if (phase == PHASE_MENU) {
            // Back from the Library (or anywhere): a quiz may have
            // been added meanwhile, so rebuild the picker.
            renderMenu();
            return;
        }
        // Restore the interrupted turn instead of wedging: re-ask a
        // question that was being spoken, move on from feedback that
        // was cut off, otherwise just refresh the controls.
        if (phase == PHASE_SPEAKING_QUESTION && pos < questions.size()) {
            speakCurrentQuestion();
        } else if (phase == PHASE_SPEAKING_FEEDBACK) {
            nextQuestion();
        } else {
            refreshControls();
        }
    }

    @Override
    protected void onPause() {
        paused = true;
        handler.removeCallbacksAndMessages(null);
        if (engine != null) engine.stopAll();
        if (logo != null) logo.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        if (engine != null) engine.shutdown();
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_MIC) return;
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            pendingMicStart = false;
            Ui.toast(this, "Mic off hai - option tap karke khelo");
            if (phase == PHASE_AWAITING_ANSWER) {
                setStatus("Option tap karke jawab do");
            }
            refreshControls();
            return;
        }
        if (pendingMicStart) {
            // The student tapped the mic before the dialog; honour
            // that tap now (this is not an auto-start). If the
            // permission dialog paused us, onResume honours it.
            if (phase == PHASE_SPEAKING_QUESTION) {
                turnSeq++;
                engine.stopAll();
                phase = PHASE_AWAITING_ANSWER;
            }
            if (!paused) {
                pendingMicStart = false;
                if (phase == PHASE_AWAITING_ANSWER) beginListening();
            }
        }
    }

    // -------------------------------------------------------------------- UI

    private View buildUi() {
        LinearLayout root = Ui.column(this);

        // Jarvis logo strip at the very top, full width.
        logo = new JarvisLogoView(this);
        root.addView(logo, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                JarvisLogoView.stripHeightPx(this)));

        root.addView(Ui.topBar(this, "Play"), Ui.matchWrap());

        ScrollView scroll = new ScrollView(this);
        // Empty/menu content centres in the remaining space; the
        // status + mic row below stay pinned to the bottom.
        scroll.setFillViewport(true);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 14), Ui.dp(this, 8),
                Ui.dp(this, 14), Ui.dp(this, 14));
        scroll.addView(body, Ui.matchWrap());
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        statusView = new TextView(this);
        statusView.setTextSize(14f);
        statusView.setTypeface(Typeface.DEFAULT_BOLD);
        statusView.setTextColor(Ui.MUTED);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(Ui.dp(this, 16), Ui.dp(this, 6),
                Ui.dp(this, 16), Ui.dp(this, 2));
        root.addView(statusView, Ui.matchWrap());

        LinearLayout micRow = new LinearLayout(this);
        micRow.setOrientation(LinearLayout.HORIZONTAL);
        micRow.setGravity(Gravity.CENTER);
        micRow.setPadding(Ui.dp(this, 14), Ui.dp(this, 4),
                Ui.dp(this, 14), Ui.dp(this, 18));

        // (a) Listen toggle: TTS reads the question/answer aloud.
        listenBtn = Ui.button(this, "\uD83D\uDD0A  Awaaz: ON", Ui.ACCENT);
        listenBtn.setContentDescription("Question sunna on ya off");
        listenBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onListenToggled();
            }
        });
        LinearLayout.LayoutParams listenLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        listenLp.rightMargin = Ui.dp(this, 12);
        micRow.addView(listenBtn, listenLp);

        // (b) Tap-to-speak mic. Never auto-starts.
        micBtn = new TextView(this);
        micBtn.setText("\uD83C\uDFA4");
        micBtn.setTextSize(28f);
        micBtn.setGravity(Gravity.CENTER);
        micBtn.setBackground(Ui.pill(this, Ui.ACCENT, 0, 40));
        micBtn.setContentDescription("Mic dabakar jawab bolo");
        micBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onMicTapped();
            }
        });
        micRow.addView(micBtn, new LinearLayout.LayoutParams(
                Ui.dp(this, 76), Ui.dp(this, 76)));
        root.addView(micRow, Ui.matchWrap());

        return root;
    }

    private void setStatus(String s) {
        if (statusView != null) statusView.setText(s);
    }

    // ------------------------------------------------------------------ menu

    /**
     * Play home = quiz picker. No quiz ever starts by itself: the
     * student taps a premade Library quiz, or is guided to the
     * Library when there is none.
     */
    private void renderMenu() {
        phase = PHASE_MENU;
        turnSeq++;
        body.removeAllViews();
        optionBtns.clear();
        scoreView = null;

        body.addView(Ui.section(this, "Choose a quiz from Library"),
                Ui.matchWrap());

        TextView prompt = new TextView(this);
        prompt.setText("Play me koi default quiz nahi hai. Library me "
                + "saved apna premade quiz chuno - wahi quiz awaaz se "
                + "kheloge, bina internet ke.");
        prompt.setTextSize(13f);
        prompt.setTextColor(Ui.MUTED);
        prompt.setPadding(Ui.dp(this, 4), Ui.dp(this, 2),
                Ui.dp(this, 4), Ui.dp(this, 8));
        body.addView(prompt, Ui.matchWrap());

        List<AiDb.Item> quizzes = new ArrayList<>();
        try {
            quizzes = aiDb.listItemSummaries(AiDb.KIND_QUIZ, null, null);
        } catch (Exception ignored) {
        }

        if (quizzes.isEmpty()) {
            LinearLayout emptyCard = Ui.card(this);
            TextView emptyTitle = new TextView(this);
            emptyTitle.setText("Library me abhi koi quiz nahi hai");
            emptyTitle.setTextSize(16f);
            emptyTitle.setTypeface(Typeface.DEFAULT_BOLD);
            emptyTitle.setTextColor(Ui.INK);
            emptyTitle.setGravity(Gravity.CENTER);
            emptyCard.addView(emptyTitle, Ui.matchWrap());

            TextView emptySub = new TextView(this);
            emptySub.setText("Pehle Chats me Quiz Maker skill se ek quiz "
                    + "banao - wo Library me save ho jayega. Phir yahan "
                    + "Play me wahi quiz chun kar awaaz se khelo.");
            emptySub.setTextSize(13f);
            emptySub.setTextColor(Ui.MUTED);
            emptySub.setGravity(Gravity.CENTER);
            emptySub.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 12));
            emptyCard.addView(emptySub, Ui.matchWrap());

            TextView libraryBtn = Ui.button(this, "Open Library", Ui.ACCENT);
            libraryBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(PlayActivity.this,
                            LibraryActivity.class));
                }
            });
            emptyCard.addView(libraryBtn, Ui.matchWrap());

            LinearLayout.LayoutParams emptyLp = Ui.matchWrap();
            emptyLp.topMargin = Ui.dp(this, 10);
            body.addView(emptyCard, emptyLp);
            setStatus("Library me quiz banao, phir yahan khelo");
            refreshControls();
            return;
        }

        for (final AiDb.Item quiz : quizzes) {
            LinearLayout card = Ui.card(this);

            TextView title = new TextView(this);
            title.setText(quiz.title == null || quiz.title.trim().isEmpty()
                    ? "Untitled quiz" : quiz.title);
            title.setTextSize(16f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setTextColor(Ui.INK);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(title, Ui.matchWrap());

            String sub = "Library quiz";
            if (quiz.folder != null && !quiz.folder.trim().isEmpty()) {
                sub += "  •  " + quiz.folder.trim();
            }
            if (quiz.source != null && !quiz.source.trim().isEmpty()) {
                sub += "  •  " + quiz.source.trim();
            }
            TextView subView = new TextView(this);
            subView.setText(sub);
            subView.setTextSize(12f);
            subView.setTextColor(Ui.MUTED);
            subView.setSingleLine(true);
            subView.setEllipsize(TextUtils.TruncateAt.END);
            subView.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 10));
            card.addView(subView, Ui.matchWrap());

            TextView playBtn = Ui.button(this, "\u25B6  Ye quiz khelo", Ui.ACCENT);
            playBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onStartQuizTapped(quiz);
                }
            });
            card.addView(playBtn, Ui.matchWrap());
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onStartQuizTapped(quiz);
                }
            });

            LinearLayout.LayoutParams cardLp = Ui.matchWrap();
            cardLp.topMargin = Ui.dp(this, 10);
            body.addView(card, cardLp);
        }

        setStatus("Ek quiz chuno - sab kuch offline chalta hai");
        refreshControls();
    }

    private void onStartQuizTapped(AiDb.Item quiz) {
        if (quiz == null) return;
        selectedQuizId = quiz.id;
        selectedQuizTitle = quiz.title == null ? "" : quiz.title;
        // No mic permission prompt here: the mic only opens on an
        // explicit mic tap, and permission is asked at that point.
        startQuiz();
    }

    private boolean hasMicPermission() {
        if (Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    // ------------------------------------------------------------------ quiz

    /** Starts the explicitly chosen Library quiz - and only that one. */
    private void startQuiz() {
        if (destroyed || paused) return;
        if (selectedQuizId <= 0) {
            renderMenu();
            return;
        }
        questions = loadChosenQuiz();
        pos = 0;
        score = 0;
        streak = 0;
        bestStreak = 0;
        endRecorded = false;
        if (questions.isEmpty()) {
            Ui.toast(this, "Ye quiz khali hai ya Library se hat gaya hai");
            selectedQuizId = -1;
            selectedQuizTitle = "";
            renderMenu();
            return;
        }
        renderQuestion();
        speakCurrentQuestion();
    }

    /**
     * Loads the chosen premade quiz from the Library (AiDb KIND_QUIZ,
     * QuizUtil JSON). Questions with fewer than two usable options,
     * or whose correct option is blank, are skipped. All remaining
     * questions of the chosen quiz are played, in order.
     */
    private List<Question> loadChosenQuiz() {
        List<Question> out = new ArrayList<>();
        AiDb.Item item = null;
        try {
            item = aiDb.getItem(selectedQuizId);
        } catch (Exception ignored) {
        }
        if (item == null || !AiDb.KIND_QUIZ.equals(item.kind)) return out;
        quizSource = item.title == null || item.title.trim().isEmpty()
                ? "Library quiz" : item.title.trim();
        for (QuizUtil.Question q : QuizUtil.parseQuiz(item.content)) {
            if (q.question == null || q.question.trim().isEmpty()) continue;
            List<String> options = new ArrayList<>();
            int correct = -1;
            if (q.options != null) {
                for (int i = 0; i < q.options.length; i++) {
                    String o = q.options[i] == null ? "" : q.options[i].trim();
                    if (o.isEmpty()) continue;
                    if (i == q.correctIndex) correct = options.size();
                    options.add(o);
                }
            }
            if (options.size() < 2 || correct < 0) continue;
            Question question = new Question(
                    item.folder == null || item.folder.trim().isEmpty()
                            ? "Library quiz" : item.folder.trim(),
                    q.question.trim(),
                    options.toArray(new String[0]), correct);
            question.explanation = q.explanation;
            out.add(question);
        }
        return out;
    }
    private void renderQuestion() {
        Question q = questions.get(pos);
        body.removeAllViews();
        optionBtns.clear();

        scoreView = new TextView(this);
        scoreView.setTextSize(13f);
        scoreView.setTypeface(Typeface.DEFAULT_BOLD);
        scoreView.setTextColor(Ui.MUTED);
        scoreView.setGravity(Gravity.CENTER);
        scoreView.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 2));
        body.addView(scoreView, Ui.matchWrap());
        refreshScore();

        TextView topic = Ui.chip(this, quizSource + "  •  " + q.topic, false);
        LinearLayout topicRow = new LinearLayout(this);
        topicRow.setOrientation(LinearLayout.HORIZONTAL);
        topicRow.setGravity(Gravity.CENTER);
        topicRow.addView(topic, Ui.wrapWrap());
        LinearLayout.LayoutParams topicLp = Ui.matchWrap();
        topicLp.topMargin = Ui.dp(this, 6);
        topicLp.bottomMargin = Ui.dp(this, 6);
        body.addView(topicRow, topicLp);

        LinearLayout qCard = Ui.card(this);
        TextView qText = new TextView(this);
        qText.setText(q.question);
        qText.setTextSize(18f);
        qText.setTypeface(Typeface.DEFAULT_BOLD);
        qText.setTextColor(Ui.INK);
        qText.setPadding(Ui.dp(this, 4), Ui.dp(this, 6),
                Ui.dp(this, 4), Ui.dp(this, 6));
        qCard.addView(qText, Ui.matchWrap());
        body.addView(qCard, Ui.matchWrap());

        for (int i = 0; i < q.options.length; i++) {
            final int index = i;
            TextView btn = new TextView(this);
            btn.setText("ABCD".charAt(i) + ".  " + q.options[i]);
            btn.setTextSize(16f);
            btn.setTypeface(Typeface.DEFAULT_BOLD);
            btn.setTextColor(Ui.INK);
            btn.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                    Ui.dp(this, 16), Ui.dp(this, 14));
            btn.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 14));
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onOptionTapped(index);
                }
            });
            LinearLayout.LayoutParams lp = Ui.matchWrap();
            lp.topMargin = Ui.dp(this, 10);
            body.addView(btn, lp);
            optionBtns.add(btn);
        }
        refreshControls();
    }

    private void refreshScore() {
        if (scoreView == null) return;
        scoreView.setText("Sawal " + Math.min(pos + 1, questions.size())
                + " / " + questions.size()
                + "   •   Score: " + score
                + "   •   Streak: " + streak
                + (bestStreak > 1 ? "  (best " + bestStreak + ")" : ""));
    }

    private void speakCurrentQuestion() {
        if (destroyed || paused || pos >= questions.size()) return;
        final Question q = questions.get(pos);
        final int turn = ++turnSeq;
        if (!listenOn) {
            // Readout off: straight to answering, mic stays off
            // until tapped.
            phase = PHASE_AWAITING_ANSWER;
            setStatus("Sawal padho, phir mic dabakar jawab do "
                    + "ya option tap karo");
            refreshControls();
            return;
        }
        phase = PHASE_SPEAKING_QUESTION;
        setStatus("Sawal suno... (mic dabao = seedha jawab do)");
        refreshControls();

        StringBuilder spoken = new StringBuilder();
        spoken.append("Sawal ").append(pos + 1).append(". ")
                .append(q.question);
        for (int i = 0; i < q.options.length; i++) {
            spoken.append(". Option ").append("ABCD".charAt(i))
                    .append(", ").append(q.options[i]);
        }
        spoken.append(". Jawab dene ke liye mic dabao, ya option tap karo.");

        engine.speak(spoken.toString(), new Runnable() {
            @Override
            public void run() {
                if (destroyed || paused || turn != turnSeq) return;
                if (phase != PHASE_SPEAKING_QUESTION) return;
                phase = PHASE_AWAITING_ANSWER;
                // Mic does NOT auto-start: tap-to-speak only.
                setStatus("Mic dabakar jawab do - A, B, C ya D - "
                        + "ya option tap karo");
                refreshControls();
            }
        });
    }

    /** Listen toggle: TTS readout of question/answer on or off. */
    private void onListenToggled() {
        listenOn = !listenOn;
        getSharedPreferences("golu_study", Context.MODE_PRIVATE)
                .edit().putBoolean("play_listen_on", listenOn).apply();
        refreshControls();
        if (!listenOn) {
            if (phase == PHASE_SPEAKING_QUESTION) {
                // Stop reading; wait for a mic tap / option tap.
                turnSeq++;
                engine.stopAll();
                phase = PHASE_AWAITING_ANSWER;
                setStatus("Awaaz band. Mic dabakar jawab do "
                        + "ya option tap karo");
                refreshControls();
            } else if (phase == PHASE_SPEAKING_FEEDBACK) {
                turnSeq++;
                engine.stopAll();
                nextQuestion();
            } else if (phase == PHASE_END) {
                turnSeq++;
                engine.stopAll();
                refreshControls();
            } else {
                setStatus("Awaaz band hai - sawal padhkar jawab do");
            }
            return;
        }
        // Turning readout on: read the current question aloud,
        // unless the mic is live (never talk over the student).
        if (phase == PHASE_AWAITING_ANSWER
                && engine.getState() == VoiceEngine.STATE_IDLE
                && pos < questions.size()) {
            speakCurrentQuestion();
        } else if (phase == PHASE_MENU) {
            setStatus("Awaaz on hai - quiz chuno, sawal sunaya jayega");
        } else if (phase == PHASE_END) {
            setStatus("Awaaz on hai");
        }
    }

    /** Opens the mic for an answer. Only ever called from a tap. */
    private void beginListening() {
        if (destroyed || paused) return;
        if (!hasMicPermission()) {
            if (Build.VERSION.SDK_INT >= 23) {
                pendingMicStart = true;
                requestPermissions(
                        new String[]{Manifest.permission.RECORD_AUDIO},
                        REQ_MIC);
            } else {
                setStatus("Option tap karke jawab do");
            }
            refreshControls();
            return;
        }
        phase = PHASE_AWAITING_ANSWER;
        setStatus("Jawab bolo - A, B, C ya D");
        engine.startListening();
        refreshControls();
    }

    private void onMicTapped() {
        if (phase == PHASE_MENU || phase == PHASE_END) {
            Ui.toast(this, phase == PHASE_MENU
                    ? "Pehle Library se ek quiz chuno" : "Phir se khelo ya menu jao");
            return;
        }
        int state = engine.getState();
        if (state == VoiceEngine.STATE_LISTENING) {
            engine.stopListening();
            setStatus("Samajh raha hoon...");
            return;
        }
        if (phase == PHASE_SPEAKING_QUESTION) {
            // Skip the rest of the question, answer now.
            turnSeq++;
            engine.stopAll();
            phase = PHASE_AWAITING_ANSWER;
            beginListening();
            return;
        }
        if (phase == PHASE_SPEAKING_FEEDBACK) {
            turnSeq++;
            engine.stopAll();
            nextQuestion();
            return;
        }
        if (phase == PHASE_AWAITING_ANSWER
                && state == VoiceEngine.STATE_IDLE) {
            beginListening();
        }
    }

    private void onOptionTapped(int index) {
        if (phase != PHASE_SPEAKING_QUESTION
                && phase != PHASE_AWAITING_ANSWER) return;
        // Tap wins over voice: silence mic/TTS without callbacks,
        // then grade immediately.
        turnSeq++;
        engine.stopAll();
        answer(index);
    }

    private void handleVoiceAnswer(String text) {
        if (phase != PHASE_AWAITING_ANSWER || pos >= questions.size()) return;
        Question q = questions.get(pos);
        int index = matchAnswer(text, q.options);
        if (index < 0) {
            setStatus("Samajh nahi aaya. Mic dabakar A, B, C ya D bolo, "
                    + "ya option tap karo.");
            refreshControls();
            return;
        }
        answer(index);
    }

    private void answer(int index) {
        if (pos >= questions.size()) return;
        final Question q = questions.get(pos);
        final int turn = ++turnSeq;
        phase = PHASE_SPEAKING_FEEDBACK;
        boolean correct = index == q.correctIndex;
        if (correct) {
            score++;
            streak++;
            if (streak > bestStreak) bestStreak = streak;
        } else {
            streak = 0;
        }
        // Colour the options: green = correct, red = wrong pick.
        for (int i = 0; i < optionBtns.size(); i++) {
            TextView btn = optionBtns.get(i);
            if (i == q.correctIndex) {
                btn.setBackground(Ui.pill(this, Ui.GREEN, 0, 14));
                btn.setTextColor(Color.WHITE);
            } else if (i == index) {
                btn.setBackground(Ui.pill(this, Ui.RED, 0, 14));
                btn.setTextColor(Color.WHITE);
            } else {
                btn.setTextColor(Ui.MUTED);
            }
        }
        refreshScore();
        refreshControls();

        String feedback;
        if (correct) {
            feedback = streak >= 3
                    ? "Bilkul sahi! " + streak + " sahi lagataar, shabash!"
                    : "Sahi jawab! Shabash.";
            setStatus("Sahi jawab! Score: " + score);
        } else {
            feedback = "Galat. Sahi jawab hai option "
                    + "ABCD".charAt(q.correctIndex) + ", "
                    + q.options[q.correctIndex] + ".";
            if (q.explanation != null && !q.explanation.trim().isEmpty()) {
                feedback += " " + q.explanation.trim();
            }
            setStatus("Galat. Sahi: " + "ABCD".charAt(q.correctIndex)
                    + ". " + q.options[q.correctIndex]);
        }
        if (!listenOn) {
            // No readout: show the coloured result briefly, then
            // move on. Mic tap during the pause skips ahead.
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (destroyed || paused || turn != turnSeq) return;
                    if (phase != PHASE_SPEAKING_FEEDBACK) return;
                    nextQuestion();
                }
            }, 1500L);
            return;
        }
        engine.speak(feedback, new Runnable() {
            @Override
            public void run() {
                if (destroyed || paused || turn != turnSeq) return;
                if (phase != PHASE_SPEAKING_FEEDBACK) return;
                nextQuestion();
            }
        });
    }

    private void nextQuestion() {
        pos++;
        if (pos >= questions.size()) {
            renderEnd();
            return;
        }
        renderQuestion();
        speakCurrentQuestion();
    }

    private void renderEnd() {
        phase = PHASE_END;
        final int turn = ++turnSeq;
        body.removeAllViews();
        optionBtns.clear();
        scoreView = null;
        int total = questions.size();
        int wrong = total - score;
        if (!endRecorded) {
            endRecorded = true;
            try {
                Stats.recordQuizFinished(this, score, wrong);
            } catch (Exception ignored) {
                Stats.recordStudyDay(this);
            }
        }
        int percent = total == 0 ? 0 : Math.round(score * 100f / total);

        LinearLayout card = Ui.card(this);
        TextView title = new TextView(this);
        title.setText(percent >= 80 ? "\uD83C\uDFC6  Bahut badhiya!"
                : percent >= 50 ? "\uD83D\uDC4D  Achha khela!"
                : "\uD83D\uDCAA  Practice karte raho!");
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Ui.INK);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 6));
        card.addView(title, Ui.matchWrap());

        TextView result = new TextView(this);
        result.setText("Score: " + score + " / " + total
                + "  (" + percent + "%)\n"
                + "Best streak: " + bestStreak + "\n"
                + quizSource);
        result.setTextSize(16f);
        result.setTextColor(Ui.MUTED);
        result.setGravity(Gravity.CENTER);
        result.setPadding(0, 0, 0, Ui.dp(this, 14));
        card.addView(result, Ui.matchWrap());

        TextView restartBtn = Ui.button(this, "\u25B6  Phir se khelo", Ui.ACCENT);
        restartBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                engine.stopAll();
                startQuiz();
            }
        });
        card.addView(restartBtn, Ui.matchWrap());

        TextView menuBtn = Ui.button(this, "Menu", Ui.MUTED);
        menuBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                engine.stopAll();
                renderMenu();
            }
        });
        LinearLayout.LayoutParams menuLp = Ui.matchWrap();
        menuLp.topMargin = Ui.dp(this, 10);
        card.addView(menuBtn, menuLp);

        LinearLayout.LayoutParams cardLp = Ui.matchWrap();
        cardLp.topMargin = Ui.dp(this, 10);
        body.addView(card, cardLp);

        setStatus("Quiz khatm. Score: " + score + " / " + total);
        refreshControls();
        if (listenOn && !paused && !destroyed) {
            engine.speak("Quiz khatm! Tumhara score hai " + score
                    + " out of " + total + ". "
                    + (percent >= 80 ? "Bahut badhiya!"
                    : percent >= 50 ? "Achha khela!"
                    : "Practice karte raho, ho jayega."),
                    new Runnable() {
                        @Override
                        public void run() {
                            if (turn == turnSeq) refreshControls();
                        }
                    });
        }
    }

    private void refreshControls() {
        if (listenBtn != null) {
            listenBtn.setText(listenOn
                    ? "\uD83D\uDD0A  Awaaz: ON" : "\uD83D\uDD07  Awaaz: OFF");
            listenBtn.setBackground(Ui.pill(this,
                    listenOn ? Ui.ACCENT : Ui.MUTED, 0, 14));
        }
        if (micBtn == null || engine == null) return;
        int state = engine.getState();
        if (phase == PHASE_MENU || phase == PHASE_END) {
            micBtn.setBackground(Ui.pill(this, Ui.MUTED, 0, 40));
            micBtn.setText("\uD83C\uDFA4");
        } else if (state == VoiceEngine.STATE_LISTENING) {
            micBtn.setBackground(Ui.pill(this, Ui.RED, 0, 40));
            micBtn.setText("\u25A0");
        } else if (state == VoiceEngine.STATE_PROCESSING
                || phase == PHASE_SPEAKING_QUESTION
                || phase == PHASE_SPEAKING_FEEDBACK) {
            micBtn.setBackground(Ui.pill(this, Ui.MUTED, 0, 40));
            micBtn.setText(state == VoiceEngine.STATE_PROCESSING
                    ? "\u23F3" : "\u25A0");
        } else {
            micBtn.setBackground(Ui.pill(this, Ui.ACCENT, 0, 40));
            micBtn.setText("\uD83C\uDFA4");
        }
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
                        logo.setState(JarvisLogoView.STATE_IDLE);
                        break;
                }
            }
            refreshControls();
        }

        @Override
        public void onPartial(String text) {
            // Not shown: options are on screen, voice is the input.
        }

        @Override
        public void onResult(String text) {
            if (destroyed || paused) return;
            handleVoiceAnswer(text);
        }

        @Override
        public void onError(String message) {
            if (destroyed || paused) return;
            // Engine is IDLE again (incl. no-speech timeout): the
            // student can tap the mic again or tap an option.
            if (phase == PHASE_AWAITING_ANSWER
                    && !message.contains("Option tap")) {
                setStatus(message + " Option tap bhi kar sakte ho.");
            } else {
                setStatus(message);
            }
            refreshControls();
        }

        @Override
        public void onLevel(float level) {
            if (logo != null) logo.setLevel(level);
        }

        @Override
        public void onSpeakingDone() {
            if (destroyed) return;
            if (logo != null) logo.setState(JarvisLogoView.STATE_IDLE);
            refreshControls();
        }
    };

    // --------------------------------------------------------- answer match

    /**
     * Matches a spoken answer to an option index, or -1.
     * Order: explicit letter, number/ordinal word, exact-ish option
     * text containment, then token overlap. Short Hindi number words
     * (ek/do) only count in short utterances, so "kar do" style
     * phrases cannot accidentally pick option B.
     */
    static int matchAnswer(String spoken, String[] options) {
        if (spoken == null || options == null || options.length == 0) return -1;
        String norm = normalize(spoken);
        if (norm.isEmpty()) return -1;
        String[] tokens = norm.split(" ");

        // 1) Letter: "b", "option b", "jawab c", "optionb", ए/बी/सी/डी
        for (int i = 0; i < tokens.length; i++) {
            String t = tokens[i];
            int idx = letterIndex(t);
            if (idx >= 0 && idx < options.length) {
                boolean explicit = tokens.length <= 3
                        || (i > 0 && isAnswerCue(tokens[i - 1]));
                if (explicit) return idx;
            }
            if (t.startsWith("option") && t.length() == 7) {
                idx = letterIndex(t.substring(6));
                if (idx >= 0 && idx < options.length) return idx;
            }
        }

        // 2) Number / ordinal: 1-4, one..four, ek..chaar, pehla..chautha
        for (int i = 0; i < tokens.length; i++) {
            int idx = numberIndex(tokens[i]);
            if (idx < 0 || idx >= options.length) continue;
            boolean ordinal = isOrdinal(tokens[i]);
            boolean explicit = ordinal || tokens.length <= 3
                    || (i > 0 && isAnswerCue(tokens[i - 1]));
            if (explicit) return idx;
        }

        // 3) Option text containment, longest match wins.
        int best = -1;
        int bestLen = 0;
        for (int i = 0; i < options.length; i++) {
            String opt = normalize(options[i]);
            if (opt.length() < 2) continue;
            boolean hit = norm.contains(opt)
                    || (norm.length() >= 3 && opt.contains(norm));
            if (hit && opt.length() > bestLen) {
                best = i;
                bestLen = opt.length();
            }
        }
        if (best >= 0) return best;

        // 4) Token overlap (partial option text spoken).
        double bestScore = 0;
        for (int i = 0; i < options.length; i++) {
            String[] optTokens = normalize(options[i]).split(" ");
            int total = 0;
            int matched = 0;
            for (String ot : optTokens) {
                if (ot.length() < 3) continue;
                total++;
                if ((" " + norm + " ").contains(" " + ot + " ")) matched++;
            }
            if (total == 0) continue;
            double score = (double) matched / total;
            if (score >= 0.6 && score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

    private static boolean isAnswerCue(String token) {
        return token.equals("option") || token.equals("answer")
                || token.equals("jawab") || token.equals("vikalp")
                || token.equals("number") || token.equals("विकल्प")
                || token.equals("जवाब");
    }

    private static int letterIndex(String token) {
        // Devanagari letter names are 1-2 chars (बी = ब + ी sign).
        if (token.equals("ए")) return 0;
        if (token.equals("बी")) return 1;
        if (token.equals("सी")) return 2;
        if (token.equals("डी")) return 3;
        if (token.length() != 1) return -1;
        char c = token.charAt(0);
        if (c >= 'a' && c <= 'd') return c - 'a';
        return -1;
    }

    private static int numberIndex(String token) {
        if (token.equals("1") || token.equals("one") || token.equals("ek")
                || token.equals("एक") || token.equals("१")) return 0;
        if (token.equals("2") || token.equals("two") || token.equals("do")
                || token.equals("दो") || token.equals("२")) return 1;
        if (token.equals("3") || token.equals("three") || token.equals("teen")
                || token.equals("तीन") || token.equals("३")) return 2;
        if (token.equals("4") || token.equals("four") || token.equals("chaar")
                || token.equals("char") || token.equals("चार")
                || token.equals("४")) return 3;
        if (isOrdinal(token)) {
            if (token.equals("pehla") || token.equals("first")
                    || token.equals("पहला")) return 0;
            if (token.equals("dusra") || token.equals("second")
                    || token.equals("दूसरा")) return 1;
            if (token.equals("teesra") || token.equals("third")
                    || token.equals("तीसरा")) return 2;
            return 3;
        }
        return -1;
    }

    private static boolean isOrdinal(String token) {
        return token.equals("pehla") || token.equals("dusra")
                || token.equals("teesra") || token.equals("chautha")
                || token.equals("first") || token.equals("second")
                || token.equals("third") || token.equals("fourth")
                || token.equals("पहला") || token.equals("दूसरा")
                || token.equals("तीसरा") || token.equals("चौथा");
    }

    /** Lowercase, punctuation to spaces, collapsed whitespace. */
    static String normalize(String s) {
        if (s == null) return "";
        String lower = s.toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            int type = Character.getType(c);
            // Keep combining marks: Devanagari vowel signs (ी, ि, ु)
            // are marks, not letters - dropping them would shred
            // Hindi words like बी / पहला / विकल्प into pieces.
            if (Character.isLetterOrDigit(c)
                    || type == Character.NON_SPACING_MARK
                    || type == Character.COMBINING_SPACING_MARK
                    || type == Character.ENCLOSING_MARK) {
                b.append(c);
            } else {
                b.append(' ');
            }
        }
        return b.toString().trim().replaceAll("\\s+", " ");
    }

}
