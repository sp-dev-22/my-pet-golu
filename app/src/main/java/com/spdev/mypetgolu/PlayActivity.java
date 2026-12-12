package com.spdev.mypetgolu;

import android.Manifest;
import android.app.Activity;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Play: offline voice games. No internet, no API key, ever.
 *
 * First game: Offline Quiz. Questions come from the SRS Revision
 * Bank (due cards first, then all cards for practice); when the bank
 * is empty a built-in offline question bank (GK / science / maths,
 * Hindi-English mix) is used instead. The question and options are
 * read aloud by TTS, the student answers by voice (on-device
 * recognition preferred) or by tapping an option - the tap fallback
 * is always visible, so the game works even with no mic permission
 * and no voice pack. Spoken answers are matched by letter (A/B/C/D),
 * number (1-4, ek/do/teen/chaar, pehla/dusra/...), or fuzzy option
 * text. SRS cards are graded with AppDb.gradeSrs, so playing feeds
 * the same revision schedule as the Review screen.
 *
 * Structure for future games: a menu lists the games, each game is a
 * small screen rendered into the same body container, and quiz
 * content is just a List&lt;Question&gt;. Adding a game later means
 * one more menu card + one more render method, nothing else moves.
 *
 * The Jarvis logo strip sits at the very top, full width, mirroring
 * the VoiceEngine state (speaking the question, listening for the
 * answer). Mic is fully off while TTS speaks (see VoiceEngine), so
 * the quiz can never hear its own question as the answer.
 */
public class PlayActivity extends Activity {

    private static final int REQ_MIC = 4301;
    private static final int QUIZ_LENGTH = 10;

    // Quiz phases. The phase (not the engine state) decides what a
    // tap or a voice result means, and what onResume must restore.
    private static final int PHASE_MENU = 0;
    private static final int PHASE_SPEAKING_QUESTION = 1;
    private static final int PHASE_AWAITING_ANSWER = 2;
    private static final int PHASE_SPEAKING_FEEDBACK = 3;
    private static final int PHASE_END = 4;

    /** One quiz question, whatever its source. srsId &lt;= 0 = built-in. */
    static class Question {
        String topic;
        String question;
        String[] options;
        int correctIndex;
        long srsId = -1;
        String explanation;

        Question(String topic, String question, String[] options,
                 int correctIndex) {
            this.topic = topic;
            this.question = question;
            this.options = options;
            this.correctIndex = correctIndex;
        }
    }

    private AppDb db;
    private VoiceEngine engine;
    private JarvisLogoView logo;
    private LinearLayout body;
    private TextView statusView;
    private TextView micBtn;
    private TextView scoreView;
    private final List<TextView> optionBtns = new ArrayList<>();

    private boolean destroyed = false;
    private boolean paused = false;
    private int phase = PHASE_MENU;
    private boolean pendingQuizStart = false;

    private List<Question> questions = new ArrayList<>();
    private String quizSource = "";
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
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        db = new AppDb(this);
        engine = new VoiceEngine(this, engineListener);
        engine.setPreferOffline(true); // offline game: on-device STT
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
        if (engine != null) engine.stopAll();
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
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            Ui.toast(this, "Mic off hai - option tap karke khelo");
        }
        if (pendingQuizStart) {
            pendingQuizStart = false;
            startQuiz();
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
        micRow.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 18));
        micBtn = new TextView(this);
        micBtn.setText("\uD83C\uDFA4");
        micBtn.setTextSize(28f);
        micBtn.setGravity(Gravity.CENTER);
        micBtn.setBackground(Ui.pill(this, Ui.ACCENT, 0, 40));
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

    private void renderMenu() {
        phase = PHASE_MENU;
        turnSeq++;
        body.removeAllViews();
        optionBtns.clear();
        scoreView = null;

        body.addView(Ui.section(this, "Offline Games"), Ui.matchWrap());

        int due = 0;
        int total = 0;
        try {
            due = db.listDueSrs().size();
            total = db.listSrsAll().size();
        } catch (Exception ignored) {
        }

        LinearLayout quizCard = Ui.card(this);
        TextView quizTitle = new TextView(this);
        quizTitle.setText("\uD83C\uDFA4  Offline Quiz");
        quizTitle.setTextSize(17f);
        quizTitle.setTypeface(Typeface.DEFAULT_BOLD);
        quizTitle.setTextColor(Ui.INK);
        quizCard.addView(quizTitle, Ui.matchWrap());

        TextView quizSub = new TextView(this);
        quizSub.setText(due > 0
                ? "Revision Bank ke " + due + " due sawal awaaz se khelo. "
                + "Internet ki zaroorat nahi."
                : total > 0
                ? "Revision Bank ke sawal awaaz se khelo (practice). "
                + "Internet ki zaroorat nahi."
                : "GK, Science aur Maths ke sawal awaaz se khelo. "
                + "Internet ki zaroorat nahi.");
        quizSub.setTextSize(13f);
        quizSub.setTextColor(Ui.MUTED);
        quizSub.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 10));
        quizCard.addView(quizSub, Ui.matchWrap());

        TextView startBtn = Ui.button(this, "\u25B6  Quiz shuru karo", Ui.ACCENT);
        startBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onStartQuizTapped();
            }
        });
        quizCard.addView(startBtn, Ui.matchWrap());
        LinearLayout.LayoutParams cardLp = Ui.matchWrap();
        cardLp.topMargin = Ui.dp(this, 6);
        body.addView(quizCard, cardLp);

        LinearLayout soonCard = Ui.card(this);
        TextView soonTitle = new TextView(this);
        soonTitle.setText("More games coming soon");
        soonTitle.setTextSize(15f);
        soonTitle.setTypeface(Typeface.DEFAULT_BOLD);
        soonTitle.setTextColor(Ui.MUTED);
        soonCard.addView(soonTitle, Ui.matchWrap());
        TextView soonSub = new TextView(this);
        soonSub.setText("Naye offline voice games jald aa rahe hain.");
        soonSub.setTextSize(13f);
        soonSub.setTextColor(Ui.MUTED);
        soonSub.setPadding(0, Ui.dp(this, 4), 0, 0);
        soonCard.addView(soonSub, Ui.matchWrap());
        soonCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.toast(PlayActivity.this, "More games coming soon");
            }
        });
        LinearLayout.LayoutParams soonLp = Ui.matchWrap();
        soonLp.topMargin = Ui.dp(this, 12);
        body.addView(soonCard, soonLp);

        setStatus("Game chuno - sab kuch offline chalta hai");
        refreshControls();
    }

    private void onStartQuizTapped() {
        if (!hasMicPermission() && Build.VERSION.SDK_INT >= 23) {
            // Voice is the main input, but a denial must not block
            // the game: onRequestPermissionsResult starts it anyway
            // and the tap fallback takes over.
            pendingQuizStart = true;
            requestPermissions(
                    new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        startQuiz();
    }

    private boolean hasMicPermission() {
        if (Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    // ------------------------------------------------------------------ quiz

    private void startQuiz() {
        if (destroyed || paused) return;
        questions = loadQuestions();
        pos = 0;
        score = 0;
        streak = 0;
        bestStreak = 0;
        endRecorded = false;
        if (questions.isEmpty()) {
            Ui.toast(this, "Sawal nahi mile");
            renderMenu();
            return;
        }
        renderQuestion();
        speakCurrentQuestion();
    }

    /**
     * SRS due cards first, then all SRS cards, then the built-in
     * bank. Capped at QUIZ_LENGTH so one game stays short.
     */
    private List<Question> loadQuestions() {
        List<Question> out = new ArrayList<>();
        try {
            List<AppDb.ReviewItem> due = db.listDueSrs();
            List<AppDb.ReviewItem> source = !due.isEmpty()
                    ? due : db.listSrsAll();
            for (AppDb.ReviewItem item : source) {
                Question q = fromReviewItem(item);
                if (q != null) out.add(q);
                if (out.size() >= QUIZ_LENGTH) break;
            }
            if (!out.isEmpty()) {
                quizSource = !due.isEmpty()
                        ? "Revision Bank (due)" : "Revision Bank (practice)";
                return out;
            }
        } catch (Exception ignored) {
            out.clear();
        }
        List<Question> bank = builtinBank();
        Collections.shuffle(bank);
        quizSource = "Offline GK / Science / Maths";
        return new ArrayList<>(
                bank.subList(0, Math.min(QUIZ_LENGTH, bank.size())));
    }

    /** Converts an SRS card; null when its options are unusable. */
    private Question fromReviewItem(AppDb.ReviewItem item) {
        if (item == null || item.question == null
                || item.question.trim().isEmpty()) return null;
        List<String> options = new ArrayList<>();
        try {
            if (item.options != null && !item.options.trim().isEmpty()) {
                JSONArray arr = new JSONArray(item.options);
                for (int i = 0; i < arr.length() && options.size() < 4; i++) {
                    String o = arr.optString(i, "").trim();
                    if (!o.isEmpty()) options.add(o);
                }
            }
        } catch (Exception ignored) {
            return null;
        }
        if (options.size() < 2) return null;
        String answer = item.answer == null ? "" : item.answer.trim();
        int correct = -1;
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).equalsIgnoreCase(answer)) {
                correct = i;
                break;
            }
        }
        if (correct < 0 && answer.length() == 1) {
            int idx = "ABCDabcd".indexOf(answer.charAt(0)) % 4;
            if (idx >= 0 && idx < options.size()) correct = idx;
        }
        if (correct < 0) return null;
        Question q = new Question(
                item.topic == null || item.topic.trim().isEmpty()
                        ? "Revision" : item.topic.trim(),
                item.question.trim(),
                options.toArray(new String[0]),
                correct);
        q.srsId = item.id;
        q.explanation = item.explanation;
        return q;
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
        spoken.append(". Apna jawab bolo, ya option tap karo.");

        engine.speak(spoken.toString(), new Runnable() {
            @Override
            public void run() {
                if (destroyed || paused || turn != turnSeq) return;
                if (phase != PHASE_SPEAKING_QUESTION) return;
                phase = PHASE_AWAITING_ANSWER;
                if (hasMicPermission()) {
                    setStatus("Ab jawab bolo - A, B, C ya D");
                    engine.startListening();
                } else {
                    setStatus("Option tap karke jawab do");
                }
                refreshControls();
            }
        });
    }

    private void onMicTapped() {
        if (phase == PHASE_MENU || phase == PHASE_END) {
            Ui.toast(this, phase == PHASE_MENU
                    ? "Pehle quiz shuru karo" : "Phir se khelo ya menu jao");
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
            if (hasMicPermission()) {
                setStatus("Ab jawab bolo - A, B, C ya D");
                engine.startListening();
            } else if (Build.VERSION.SDK_INT >= 23) {
                requestPermissions(
                        new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            }
            refreshControls();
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
            if (!hasMicPermission()) {
                if (Build.VERSION.SDK_INT >= 23) {
                    requestPermissions(new String[]{
                            Manifest.permission.RECORD_AUDIO}, REQ_MIC);
                }
                return;
            }
            setStatus("Jawab bolo - A, B, C ya D");
            engine.startListening();
            refreshControls();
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
            setStatus("Samajh nahi aaya. A, B, C ya D bolo, "
                    + "ya option tap karo. Mic dabakar phir bolo.");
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
        if (q.srsId > 0) {
            try {
                db.gradeSrs(q.srsId, correct);
            } catch (Exception ignored) {
            }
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
        if (!paused && !destroyed) {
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
            if (phase == PHASE_AWAITING_ANSWER) {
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

    // ------------------------------------------------------- built-in bank

    /**
     * Offline fallback bank: GK / science / maths, Hindi-English mix.
     * Correct answers are spread across A-D on purpose.
     */
    static List<Question> builtinBank() {
        List<Question> bank = new ArrayList<>();
        bank.add(new Question("GK", "Bharat ki rajdhani kaun si hai?",
                new String[]{"Mumbai", "New Delhi", "Kolkata", "Chennai"}, 1));
        bank.add(new Question("Science", "Paani ka chemical formula kya hai?",
                new String[]{"CO2", "O2", "H2O", "NaCl"}, 2));
        bank.add(new Question("Maths", "15 guna 4 kitna hota hai?",
                new String[]{"45", "50", "55", "60"}, 3));
        bank.add(new Question("GK", "Suraj kis disha se nikalta hai?",
                new String[]{"Purab", "Paschim", "Uttar", "Dakshin"}, 0));
        bank.add(new Question("Science",
                "Sabse bada grah (planet) kaun sa hai?",
                new String[]{"Mars", "Earth", "Jupiter", "Saturn"}, 2));
        bank.add(new Question("GK", "Taj Mahal kis shahar mein hai?",
                new String[]{"Delhi", "Agra", "Jaipur", "Lucknow"}, 1));
        bank.add(new Question("Maths", "100 ko 4 se bhaag dein to kya milega?",
                new String[]{"20", "40", "25", "50"}, 2));
        bank.add(new Question("Science",
                "Ped-paudhe suraj ki roshni se khana banate hain, "
                        + "is process ko kya kehte hain?",
                new String[]{"Respiration", "Photosynthesis",
                        "Evaporation", "Digestion"}, 1));
        bank.add(new Question("GK", "Bharat ko azaadi kis saal mili?",
                new String[]{"1945", "1946", "1947", "1950"}, 2));
        bank.add(new Question("Maths", "Sabse chhoti prime number kaun si hai?",
                new String[]{"1", "2", "3", "5"}, 1));
        bank.add(new Question("Maths",
                "Ek triangle ke teeno konon ka yog kitna hota hai?",
                new String[]{"90 degree", "180 degree",
                        "270 degree", "360 degree"}, 1));
        bank.add(new Question("Science",
                "Hum saans mein kaun si gas andar lete hain?",
                new String[]{"Carbon dioxide", "Nitrogen",
                        "Oxygen", "Hydrogen"}, 2));
        bank.add(new Question("GK",
                "Bharat ke pehle Pradhan Mantri kaun the?",
                new String[]{"Mahatma Gandhi", "Jawaharlal Nehru",
                        "Sardar Patel", "Dr Rajendra Prasad"}, 1));
        bank.add(new Question("Maths", "81 ka vargmool (square root) kya hai?",
                new String[]{"7", "8", "9", "11"}, 2));
        bank.add(new Question("Science",
                "Laal grah (Red Planet) kisey kehte hain?",
                new String[]{"Venus", "Mars", "Mercury", "Neptune"}, 1));
        bank.add(new Question("GK", "Japan ki mudra (currency) kya hai?",
                new String[]{"Won", "Yuan", "Yen", "Ringgit"}, 2));
        bank.add(new Question("Science",
                "Paani kitne degree Celsius par ubalta hai?",
                new String[]{"80 degree", "90 degree",
                        "100 degree", "120 degree"}, 2));
        bank.add(new Question("Maths", "7 guna 8 kitna hota hai?",
                new String[]{"54", "56", "63", "48"}, 1));
        bank.add(new Question("GK",
                "Duniya ka sabse bada mahasagar (ocean) kaun sa hai?",
                new String[]{"Atlantic", "Indian", "Arctic", "Pacific"}, 3));
        bank.add(new Question("Science",
                "Sone (Gold) ka chemical symbol kya hai?",
                new String[]{"Gd", "Au", "Ag", "Go"}, 1));
        bank.add(new Question("GK", "Rajasthan ki rajdhani kaun si hai?",
                new String[]{"Jodhpur", "Udaipur", "Jaipur", "Kota"}, 2));
        bank.add(new Question("Maths", "45 aur 37 ka yog kitna hai?",
                new String[]{"72", "82", "92", "78"}, 1));
        bank.add(new Question("Science",
                "Dharti ka ekmatra prakritik upagrah (satellite) kaun sa hai?",
                new String[]{"Mars", "Chand (Moon)", "Suraj", "ISS"}, 1));
        bank.add(new Question("GK",
                "Bharat ki sabse lambi nadi kaun si hai?",
                new String[]{"Yamuna", "Godavari", "Ganga", "Brahmaputra"}, 2));
        bank.add(new Question("Science",
                "Suraj ki roshni se kaun sa vitamin milta hai?",
                new String[]{"Vitamin A", "Vitamin B",
                        "Vitamin C", "Vitamin D"}, 3));
        bank.add(new Question("GK",
                "Computer ka dimaag kisey kehte hain?",
                new String[]{"Monitor", "CPU", "Keyboard", "Mouse"}, 1));
        return bank;
    }
}
