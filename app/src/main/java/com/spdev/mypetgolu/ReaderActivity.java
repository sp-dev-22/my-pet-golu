package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.OutputStream;
import java.util.List;

/**
 * The reader (v0.8.0): opens a Library item from the Library or from a
 * card in an agent chat and shows it for READING - notes as clean text,
 * quizzes as questions played one at a time (tap an answer, the
 * explanation is revealed, then Next - with a Doubt action that
 * sends the question to Golu Tutor in Chat),
 * flashcards as tap-to-flip cards, one-liners as a clean list, and
 * questions with their answers and explanations.
 *
 * Deliberately voice-free: no TTS, no STT, no mic and no speaker button
 * anywhere here. Speech stays in Talk mode only.
 */
public class ReaderActivity extends Activity {

    private static final int REQ_ITEM_PDF = 2301;

    private AiDb db;
    private AppDb appDb;
    private long itemId;
    private AiDb.Item item;
    private boolean destroyed = false;

    // ------------------------------------------------- one-by-one quiz play
    // v0.9.4 (replaces the old "all questions on one page" reader):
    // the native equivalent of the SP Ai Agent quiz - one question at a
    // time, tap an answer, the explanation is revealed, then Next. The
    // picked answer per question (-1 = not answered yet) and the score
    // live here so a re-render never loses them.
    private List<QuizUtil.Question> quizQs;
    private LinearLayout quizBody;
    private int quizIndex;
    private int quizScore;
    private int[] quizPicked;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        db = new AiDb(this);
        appDb = new AppDb(this);
        itemId = getIntent().getLongExtra("library_item_id", -1);
        if (itemId <= 0) {
            Ui.toast(this, "Nothing to read");
            finish();
            return;
        }

        // loading screen while the item is read off the UI thread
        LinearLayout loading = Ui.column(this);
        loading.addView(Ui.empty(this, "Loading..."), Ui.matchWrap());
        setContentView(loading);

        new Thread(new Runnable() {
            @Override
            public void run() {
                final AiDb.Item loaded = db.getItem(itemId);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        if (loaded == null) {
                            new AlertDialog.Builder(ReaderActivity.this)
                                    .setTitle("Can't open this item")
                                    .setMessage("It is no longer in the Library.")
                                    .setPositiveButton("OK",
                                            new DialogInterface.OnClickListener() {
                                                @Override
                                                public void onClick(DialogInterface d, int w) {
                                                    finish();
                                                }
                                            })
                                    .setCancelable(false)
                                    .show();
                            return;
                        }
                        item = loaded;
                        buildUi();
                    }
                });
            }
        }).start();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_ITEM_PDF || resultCode != RESULT_OK
                || data == null || data.getData() == null || item == null) return;
        final Uri uri = data.getData();
        // the PDF is built off the UI thread, like the Library export
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                OutputStream out = null;
                try {
                    out = getContentResolver().openOutputStream(uri);
                    if (out == null) {
                        throw new Exception("Could not write to the selected location.");
                    }
                    DataPort.writeItemPdf(item, out);
                    msg = "PDF saved";
                } catch (Exception e) {
                    String m = e.getMessage();
                    msg = "Export failed: " + (m == null || m.isEmpty() ? "unknown error" : m);
                } finally {
                    if (out != null) {
                        try {
                            out.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
                final String toast = msg;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!destroyed) Ui.toast(ReaderActivity.this, toast);
                    }
                });
            }
        }).start();
    }

    private void buildUi() {
        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, item.title), Ui.matchWrap());

        // kind subtitle
        TextView sub = new TextView(this);
        sub.setText(AiDb.kindLabel(item.kind));
        sub.setTextSize(12f);
        sub.setTypeface(Typeface.DEFAULT_BOLD);
        sub.setTextColor(Ui.MUTED);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 2));
        root.addView(sub, Ui.matchWrap());

        // per-note actions: one note per PDF (DataPort.writeItemPdf),
        // and Share sends the note as text
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 2));
        TextView pdfBtn = Ui.button(this, "Download PDF", Ui.BLUE);
        pdfBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                DataPort.launchCreate(ReaderActivity.this, REQ_ITEM_PDF,
                        DataPort.exportFileName("note", "pdf"), "application/pdf");
            }
        });
        LinearLayout.LayoutParams pdfLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pdfLp.rightMargin = Ui.dp(this, 6);
        actions.addView(pdfBtn, pdfLp);
        TextView shareBtn = Ui.button(this, "Share", Ui.GREEN);
        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shareNote();
            }
        });
        actions.addView(shareBtn, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(actions, Ui.matchWrap());

        ScrollView sv = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 16));
        sv.addView(body, Ui.matchWrap());
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        String kind = item.kind == null ? AiDb.KIND_OTHER : item.kind;
        if (AiDb.KIND_WEBAPP.equals(kind)) {
            // a web app is played, not read: hand over to the player
            TextView note = new TextView(this);
            note.setText("This is a web app made by " + Prefs.getBuddyName(this)
                    + ". Tap Open to play it.");
            note.setTextSize(15f);
            note.setTextColor(Ui.INK);
            body.addView(note, Ui.matchWrap());
            TextView openBtn = Ui.button(this, "Open web app", Ui.ACCENT);
            openBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent i = new Intent(ReaderActivity.this, WebAppActivity.class);
                    i.putExtra("library_item_id", item.id);
                    startActivity(i);
                }
            });
            LinearLayout.LayoutParams lp = Ui.matchWrap();
            lp.topMargin = Ui.dp(this, 12);
            body.addView(openBtn, lp);
        } else if (AiDb.KIND_QUIZ.equals(kind)) {
            showQuiz(body);
        } else if (AiDb.KIND_FLASHCARDS.equals(kind)) {
            showFlashcards(body);
        } else if (AiDb.KIND_ONELINER.equals(kind)) {
            showOneLiners(body);
        } else if (AiDb.KIND_QUESTIONS.equals(kind)) {
            showQuestions(body);
        } else {
            showNotes(body);
        }
    }

    // -------------------------------------------------------------------- quiz

    /**
     * One question at a time (v0.9.4): the native equivalent of the
     * SP Ai Agent quiz player. The student taps an answer, the options
     * lock, the correct answer is marked and the explanation is
     * revealed, and only then does Next appear. A "Doubt" button on
     * every question sends that question to Golu Tutor in Chat for a
     * detailed explanation - the SP Ai Agent "Save Doubt" + "Ask AI"
     * beat, without a doubts bank to maintain. At the end a score card
     * lists the questions answered wrong, with their correct answers.
     */
    private void showQuiz(LinearLayout body) {
        List<QuizUtil.Question> qs = QuizUtil.parseQuiz(item.content);
        if (qs.isEmpty()) {
            showNotes(body);
            return;
        }
        quizQs = qs;
        quizBody = body;
        quizIndex = 0;
        quizScore = 0;
        quizPicked = new int[qs.size()];
        for (int i = 0; i < quizPicked.length; i++) quizPicked[i] = -1;
        renderQuizQuestion();
    }

    /** One question card: progress, question, four tappable options. */
    private void renderQuizQuestion() {
        if (quizBody == null || quizQs == null) return;
        if (quizIndex >= quizQs.size()) {
            renderQuizResult();
            return;
        }
        final int index = quizIndex;
        final QuizUtil.Question q = quizQs.get(index);
        final int correct = q.correctIndex < 0 || q.correctIndex > 3 ? 0 : q.correctIndex;
        quizBody.removeAllViews();

        TextView progress = new TextView(this);
        progress.setText("Question " + (index + 1) + " of " + quizQs.size()
                + "  •  Score: " + quizScore);
        progress.setTextSize(13f);
        progress.setTypeface(Typeface.DEFAULT_BOLD);
        progress.setTextColor(Ui.MUTED);
        progress.setGravity(Gravity.CENTER);
        progress.setPadding(0, 0, 0, Ui.dp(this, 8));
        quizBody.addView(progress, Ui.matchWrap());

        LinearLayout card = Ui.card(this);
        TextView qv = new TextView(this);
        qv.setText("Q" + (index + 1) + ". " + q.question);
        qv.setTextSize(16f);
        qv.setTypeface(Typeface.DEFAULT_BOLD);
        qv.setTextColor(Ui.INK);
        card.addView(qv, Ui.matchWrap());

        // explanation: hidden until the student answers, then revealed
        final TextView answer = new TextView(this);
        StringBuilder ab = new StringBuilder();
        ab.append("\u2713 Correct: ").append((char) ('A' + correct)).append(") ")
                .append(q.options[correct] == null ? "" : q.options[correct]);
        if (q.explanation != null && !q.explanation.isEmpty()) {
            ab.append("\nWhy: ").append(q.explanation);
        }
        answer.setText(ab.toString());
        answer.setTextSize(15f);
        answer.setTypeface(Typeface.DEFAULT_BOLD);
        answer.setTextColor(Ui.GREEN);
        answer.setPadding(0, Ui.dp(this, 10), 0, 0);
        answer.setVisibility(View.GONE);

        // Next / Finish: hidden until the student answers
        final TextView nextBtn = Ui.button(this,
                index == quizQs.size() - 1 ? "Finish Quiz" : "Next Question",
                Ui.GREEN);
        nextBtn.setVisibility(View.GONE);
        nextBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                quizIndex++;
                renderQuizQuestion();
            }
        });

        final TextView[] optionBtns = new TextView[4];
        for (int k = 0; k < 4; k++) {
            final int opt = k;
            TextView ob = Ui.button(this,
                    (char) ('A' + k) + ") " + (q.options[k] == null ? "" : q.options[k]),
                    Ui.BLUE);
            ob.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (quizPicked[index] >= 0) return; // already answered
                    quizPicked[index] = opt;
                    if (opt == correct) quizScore++;
                    // lock the options and mark them: the right one green,
                    // a wrong pick red, the rest dimmed
                    for (int j = 0; j < 4; j++) {
                        optionBtns[j].setClickable(false);
                        if (j == correct) {
                            optionBtns[j].setBackground(Ui.pill(ReaderActivity.this,
                                    Ui.GREEN, 0, 14));
                        } else if (j == opt) {
                            optionBtns[j].setBackground(Ui.pill(ReaderActivity.this,
                                    Ui.RED, 0, 14));
                        } else {
                            optionBtns[j].setBackground(Ui.pill(ReaderActivity.this,
                                    Ui.MUTED, 0, 14));
                        }
                    }
                    answer.setVisibility(View.VISIBLE);
                    nextBtn.setVisibility(View.VISIBLE);
                    // refresh the progress line with the new score
                    renderQuizQuestionKeepAnswer();
                }
            });
            optionBtns[k] = ob;
            LinearLayout.LayoutParams lp = Ui.matchWrap();
            lp.topMargin = Ui.dp(this, 8);
            card.addView(ob, lp);
        }
        card.addView(answer, Ui.matchWrap());

        // actions: Doubt is always available on any question; Next only
        // appears after answering (its visibility is set above)
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, Ui.dp(this, 10), 0, 0);
        TextView doubtBtn = Ui.button(this, "❓ Ask " + Prefs.getBuddyName(this)
                + " — Doubt", Ui.ACCENT);
        doubtBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askDoubt(q, quizPicked[index]);
            }
        });
        LinearLayout.LayoutParams doubtLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        doubtLp.rightMargin = Ui.dp(this, 6);
        actions.addView(doubtBtn, doubtLp);
        actions.addView(nextBtn, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(actions, Ui.matchWrap());

        quizBody.addView(card, Ui.matchWrap());
    }

    /**
     * After an answer is tapped the progress line must show the new
     * score - but re-rendering the whole question would rebuild the
     * card and lose the revealed explanation, so only the progress
     * TextView (the first child of the body) is updated in place.
     */
    private void renderQuizQuestionKeepAnswer() {
        if (quizBody == null || quizBody.getChildCount() == 0) return;
        View first = quizBody.getChildAt(0);
        if (first instanceof TextView && quizQs != null) {
            ((TextView) first).setText("Question " + (quizIndex + 1) + " of "
                    + quizQs.size() + "  •  Score: " + quizScore);
        }
    }

    /** End-of-quiz score card, with the wrong questions to revise. */
    private void renderQuizResult() {
        if (quizBody == null || quizQs == null) return;
        quizBody.removeAllViews();
        int total = quizQs.size();
        int pct = total == 0 ? 0 : Math.round(quizScore * 100f / total);

        LinearLayout card = Ui.card(this);
        TextView done = new TextView(this);
        done.setText("Quiz complete!");
        done.setTextSize(18f);
        done.setTypeface(Typeface.DEFAULT_BOLD);
        done.setTextColor(Ui.INK);
        done.setGravity(Gravity.CENTER);
        card.addView(done, Ui.matchWrap());

        TextView score = new TextView(this);
        score.setText("Score: " + quizScore + " / " + total + "  (" + pct + "%)");
        score.setTextSize(16f);
        score.setTypeface(Typeface.DEFAULT_BOLD);
        score.setTextColor(Ui.GREEN);
        score.setGravity(Gravity.CENTER);
        score.setPadding(0, Ui.dp(this, 8), 0, 0);
        card.addView(score, Ui.matchWrap());

        TextView msg = new TextView(this);
        msg.setText(pct >= 80 ? "Excellent work!"
                : pct >= 50 ? "Good effort - revise the ones below."
                : "Keep practising - revise the ones below and try again.");
        msg.setTextSize(14f);
        msg.setTextColor(Ui.MUTED);
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(0, Ui.dp(this, 6), 0, 0);
        card.addView(msg, Ui.matchWrap());
        quizBody.addView(card, Ui.matchWrap());
        quizBody.addView(spacer(), Ui.matchWrap());

        // v0.9.5 workstream B: finishing a quiz counts in Stats (and
        // counts today towards the streak); the wrong answers are
        // saved to the Revision Bank in the loop below
        Stats.recordQuizFinished(this, quizScore, total - quizScore);

        boolean anyWrong = false;
        for (int i = 0; i < total; i++) {
            if (quizPicked[i] == quizQs.get(i).correctIndex) continue;
            anyWrong = true;
            QuizUtil.Question q = quizQs.get(i);
            int correct = q.correctIndex < 0 || q.correctIndex > 3 ? 0 : q.correctIndex;
            // v0.9.5 workstream B: a wrong answer goes into the Revision
            // Bank (due now) so the Review screen can re-ask it later
            String userAnswer = quizPicked[i] < 0 ? ""
                    : q.options[quizPicked[i]] == null ? "" : q.options[quizPicked[i]];
            appDb.saveSrsItem(item == null ? "" : item.title, q.question, q.options,
                    q.options[correct] == null ? "" : q.options[correct],
                    userAnswer, q.explanation);
            LinearLayout wcard = Ui.card(this);
            TextView wv = new TextView(this);
            StringBuilder wb = new StringBuilder();
            wb.append("Q").append(i + 1).append(". ").append(q.question).append("\n");
            wb.append("Your answer: ").append(quizPicked[i] < 0 ? "(not answered)"
                    : (char) ('A' + quizPicked[i]) + ") " + q.options[quizPicked[i]]);
            wb.append("\nCorrect: ").append((char) ('A' + correct)).append(") ")
                    .append(q.options[correct] == null ? "" : q.options[correct]);
            if (q.explanation != null && !q.explanation.isEmpty()) {
                wb.append("\nWhy: ").append(q.explanation);
            }
            wv.setText(wb.toString());
            wv.setTextSize(14f);
            wv.setTextColor(Ui.INK);
            wcard.addView(wv, Ui.matchWrap());
            final QuizUtil.Question fq = q;
            final int fPicked = quizPicked[i];
            TextView doubtBtn = Ui.button(this, "❓ Ask " + Prefs.getBuddyName(this)
                    + " — Doubt", Ui.ACCENT);
            doubtBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    askDoubt(fq, fPicked);
                }
            });
            LinearLayout.LayoutParams blp = Ui.wrapWrap();
            blp.topMargin = Ui.dp(this, 8);
            wcard.addView(doubtBtn, blp);
            quizBody.addView(wcard, Ui.matchWrap());
            quizBody.addView(spacer(), Ui.matchWrap());
        }
        if (!anyWrong) {
            TextView all = new TextView(this);
            all.setText("Every answer was correct - nothing to revise.");
            all.setTextSize(14f);
            all.setTextColor(Ui.MUTED);
            all.setGravity(Gravity.CENTER);
            quizBody.addView(all, Ui.matchWrap());
        }

        TextView againBtn = Ui.button(this, "Play again", Ui.BLUE);
        againBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                quizIndex = 0;
                quizScore = 0;
                for (int i = 0; i < quizPicked.length; i++) quizPicked[i] = -1;
                renderQuizQuestion();
            }
        });
        LinearLayout.LayoutParams alp = Ui.matchWrap();
        alp.topMargin = Ui.dp(this, 8);
        quizBody.addView(againBtn, alp);
    }

    /**
     * Sends one quiz question to Golu Tutor in Chat as a doubt - the
     * same message the SP Ai Agent built for "Ask AI" on a saved doubt:
     * topic, question, options, the student's answer and the correct
     * answer, asking for a detailed logical explanation. The question
     * is sent at once (ChatActivity.EXTRA_AUTO_SEND), so the answer
     * appears in the Tutor chat without the student retyping anything.
     */
    private void askDoubt(QuizUtil.Question q, int picked) {
        if (q == null) return;
        int correct = q.correctIndex < 0 || q.correctIndex > 3 ? 0 : q.correctIndex;
        StringBuilder b = new StringBuilder();
        b.append("I have a doubt regarding this:\n\n");
        b.append("Topic: ").append(item == null || item.title == null
                ? "Quiz" : item.title).append("\n");
        b.append("Question: ").append(q.question).append("\n");
        b.append("Options:\n");
        for (int k = 0; k < 4; k++) {
            b.append("- ").append(q.options[k] == null ? "" : q.options[k]).append("\n");
        }
        if (picked >= 0 && picked < 4) {
            b.append("\nMy answer: ").append(q.options[picked] == null
                    ? "" : q.options[picked]).append("\n");
        } else {
            b.append("\nMy answer: I haven't answered this yet.\n");
        }
        b.append("Correct answer: ").append(q.options[correct] == null
                ? "" : q.options[correct]).append("\n");
        b.append("\nPlease explain this logically in detail.");
        // v0.9.5 workstream B: the doubt is ALSO saved in the Doubts
        // Bank (same review_items table as the SRS bank, kind='doubt')
        // so it can be re-asked from the Doubts screen later
        String userAnswer = picked >= 0 && picked < 4
                ? (q.options[picked] == null ? "" : q.options[picked]) : "";
        appDb.addDoubt(item == null || item.title == null ? "Quiz" : item.title,
                q.question, q.options[correct] == null ? "" : q.options[correct],
                userAnswer);
        AppDb.Chat tutor = findOrCreateTutorChat();
        if (tutor == null) {
            Ui.toast(this, "Couldn't open a chat with " + Prefs.getBuddyName(this));
            return;
        }
        Intent i = new Intent(this, ChatActivity.class);
        i.putExtra("chat_id", tutor.id);
        i.putExtra(ChatActivity.EXTRA_AUTO_SEND, b.toString());
        startActivity(i);
    }

    /**
     * The Golu Tutor chat: an existing agent chat that uses the Tutor
     * skill, or a fresh one when there is none yet. Reusing the
     * existing Tutor chat keeps all doubts in one place instead of
     * opening a new chat per question.
     */
    private AppDb.Chat findOrCreateTutorChat() {
        AppDb.Skill tutor = appDb.getSkillByName(Skills.NAME_DEFAULT);
        if (tutor != null) {
            List<AppDb.Chat> agents = appDb.listChats(AppDb.CHAT_AGENT);
            for (AppDb.Chat c : agents) {
                if (c.skillIdList().contains(tutor.id)) return c;
            }
        }
        long skillId = tutor == null ? 0 : tutor.id;
        long id = appDb.createChat(Prefs.getBuddyName(this) + " Tutor",
                AppDb.CHAT_AGENT, Prefs.getAgentModel(this), skillId);
        return appDb.getChat(id);
    }

    // -------------------------------------------------------------- flashcards

    /** Front/back cards: tap a card to flip it. */
    private void showFlashcards(LinearLayout body) {
        List<ContentUtil.Card> cards = ContentUtil.parseFlashcards(item.content);
        if (cards.isEmpty()) {
            showNotes(body);
            return;
        }
        TextView hint = new TextView(this);
        hint.setText("Tap a card to flip it.");
        hint.setTextSize(12f);
        hint.setTextColor(Ui.MUTED);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, 0, 0, Ui.dp(this, 8));
        body.addView(hint, Ui.matchWrap());
        // v0.9.5 workstream B: play the set one card at a time, with
        // Know / Don't Know marking and unknown cards repeating
        TextView playBtn = Ui.button(this, "\u25B6 Play flashcards", Ui.GREEN);
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(ReaderActivity.this, FlashcardsActivity.class);
                i.putExtra("library_item_id", item.id);
                startActivity(i);
            }
        });
        LinearLayout.LayoutParams plp = Ui.matchWrap();
        plp.bottomMargin = Ui.dp(this, 10);
        body.addView(playBtn, plp);
        for (int i = 0; i < cards.size(); i++) {
            final ContentUtil.Card c = cards.get(i);
            final LinearLayout card = Ui.card(this);
            card.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));

            TextView count = new TextView(this);
            count.setText("Card " + (i + 1) + " of " + cards.size());
            count.setTextSize(11f);
            count.setTypeface(Typeface.DEFAULT_BOLD);
            count.setTextColor(Ui.MUTED);
            card.addView(count, Ui.matchWrap());

            final TextView face = new TextView(this);
            face.setText(c.prompt);
            face.setTextSize(17f);
            face.setTypeface(Typeface.DEFAULT_BOLD);
            face.setTextColor(Ui.INK);
            face.setGravity(Gravity.CENTER);
            face.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
            card.addView(face, Ui.matchWrap());

            final boolean[] flipped = {false};
            final String front = c.prompt;
            final String back = c.reveal == null || c.reveal.isEmpty()
                    ? "(no answer saved)" : c.reveal;
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    flipped[0] = !flipped[0];
                    face.setText(flipped[0] ? back : front);
                    face.setTypeface(flipped[0] ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
                }
            });

            body.addView(card, Ui.matchWrap());
            body.addView(spacer(), Ui.matchWrap());
        }
    }

    // -------------------------------------------------------------- one-liners

    /** One fact per row, numbered. */
    private void showOneLiners(LinearLayout body) {
        List<ContentUtil.Card> lines = ContentUtil.parseOneLiners(item.content);
        if (lines.isEmpty()) {
            showNotes(body);
            return;
        }
        for (int i = 0; i < lines.size(); i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));

            TextView num = new TextView(this);
            num.setText((i + 1) + ".");
            num.setTextSize(15f);
            num.setTypeface(Typeface.DEFAULT_BOLD);
            num.setTextColor(Ui.ACCENT_DARK);
            num.setPadding(0, 0, Ui.dp(this, 8), 0);
            row.addView(num, Ui.wrapWrap());

            TextView line = new TextView(this);
            line.setText(lines.get(i).prompt);
            line.setTextSize(15f);
            line.setTextColor(Ui.INK);
            row.addView(line, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            body.addView(row, Ui.matchWrap());
        }
    }

    // -------------------------------------------------------------- questions

    /** Each question with its answer and explanation underneath. */
    private void showQuestions(LinearLayout body) {
        List<ContentUtil.Card> qs = ContentUtil.parseQuestions(item.content);
        if (qs.isEmpty()) {
            showNotes(body);
            return;
        }
        for (int i = 0; i < qs.size(); i++) {
            ContentUtil.Card c = qs.get(i);
            LinearLayout card = Ui.card(this);

            TextView qv = new TextView(this);
            qv.setText("Q" + (i + 1) + ". " + c.prompt);
            qv.setTextSize(16f);
            qv.setTypeface(Typeface.DEFAULT_BOLD);
            qv.setTextColor(Ui.INK);
            card.addView(qv, Ui.matchWrap());

            if (c.reveal != null && !c.reveal.isEmpty()) {
                TextView av = new TextView(this);
                av.setText("Answer: " + c.reveal);
                av.setTextSize(15f);
                av.setTextColor(Ui.INK);
                av.setPadding(0, Ui.dp(this, 6), 0, 0);
                card.addView(av, Ui.matchWrap());
            }
            if (c.explanation != null && !c.explanation.isEmpty()) {
                TextView wv = new TextView(this);
                wv.setText("Why: " + c.explanation);
                wv.setTextSize(14f);
                wv.setTextColor(Ui.MUTED);
                wv.setPadding(0, Ui.dp(this, 4), 0, 0);
                card.addView(wv, Ui.matchWrap());
            }

            body.addView(card, Ui.matchWrap());
            body.addView(spacer(), Ui.matchWrap());
        }
    }

    // ------------------------------------------------------------------- notes

    /** Notes and anything else: clean readable text, markdown stripped. */
    private void showNotes(LinearLayout body) {
        TextView tv = new TextView(this);
        String text = ContentUtil.cleanMarkdown(item.content);
        if (text.isEmpty()) text = "(empty)";
        tv.setText(text);
        tv.setTextSize(15f);
        tv.setTextColor(Ui.INK);
        body.addView(tv, Ui.matchWrap());
    }

    /** Shares the note as plain text (title + cleaned content). */
    private void shareNote() {
        if (item == null) return;
        String text = item.title + "\n\n" + ContentUtil.cleanMarkdown(item.content);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, item.title);
        send.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(send, "Share note"));
    }

    private View spacer() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 4)));
        return v;
    }
}
