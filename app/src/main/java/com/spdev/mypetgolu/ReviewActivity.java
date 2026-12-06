package com.spdev.mypetgolu;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The SRS Revision Bank (v0.9.5 workstream B). Two modes in one screen:
 * - Review: DUE cards only, one at a time. The question is shown, tap
 *   to reveal the answer (correct answer, your wrong answer, why), then
 *   grade Know / Don't Know. Grading sets the next due date (see
 *   AppDb.gradeSrs: Know +3 days, +7 on a second consecutive Know;
 *   Don't Know tomorrow).
 * - Revision Quiz: "Revision Quiz" re-asks the due cards as a
 *   one-by-one quiz (same tap-an-answer play as the Reader quiz).
 *   A right answer grades Know, a wrong one Don't Know.
 * Reached from Library ("Revision") and from Home ("Review").
 */
public class ReviewActivity extends Activity {

    private AppDb db;
    private LinearLayout body;
    private boolean destroyed = false;

    // ------------------------------------------------------------ review mode
    private List<AppDb.ReviewItem> due = new ArrayList<>();
    private List<AppDb.ReviewItem> allSrs = new ArrayList<>();
    private int index;
    private boolean revealed;

    // -------------------------------------------------------------- quiz mode
    private boolean quizMode = false;
    private List<AppDb.ReviewItem> quizItems;
    private List<QuizUtil.Question> quizQs;
    private int quizIndex;
    private int quizScore;
    private int[] quizPicked;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        db = new AppDb(this);

        LinearLayout loading = Ui.column(this);
        loading.addView(Ui.empty(this, "Loading..."), Ui.matchWrap());
        setContentView(loading);

        loadDue();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    /** Loads the due list (and the whole bank, for counts) off the UI thread. */
    private void loadDue() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AppDb.ReviewItem> loadedDue = db.listDueSrs();
                final List<AppDb.ReviewItem> loadedAll = db.listSrsAll();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        due = loadedDue;
                        allSrs = loadedAll;
                        index = 0;
                        revealed = false;
                        quizMode = false;
                        buildUi();
                    }
                });
            }
        }).start();
    }

    private void buildUi() {
        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, "Revision"), Ui.matchWrap());

        // header: due count + Revision Quiz action
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 2));
        header.setGravity(Gravity.CENTER_VERTICAL);
        final TextView count = new TextView(this);
        count.setText(due.size() + " due to revise");
        count.setTextSize(14f);
        count.setTypeface(Typeface.DEFAULT_BOLD);
        count.setTextColor(Ui.INK);
        header.addView(count, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView quizBtn = Ui.button(this, "Revision Quiz", Ui.BLUE);
        quizBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startRevisionQuiz();
            }
        });
        quizBtn.setVisibility(due.isEmpty() ? View.GONE : View.VISIBLE);
        header.addView(quizBtn, Ui.wrapWrap());
        root.addView(header, Ui.matchWrap());

        ScrollView sv = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 16));
        sv.addView(body, Ui.matchWrap());
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        render();
    }

    private void render() {
        if (quizMode) {
            renderQuizQuestion();
        } else {
            renderReviewCard();
        }
    }

    // ------------------------------------------------------------ review mode

    /** One due card: question, tap to reveal, then Know / Don't Know. */
    private void renderReviewCard() {
        if (body == null) return;
        body.removeAllViews();
        if (index >= due.size()) {
            renderEmptyState();
            return;
        }
        final AppDb.ReviewItem item = due.get(index);

        TextView progress = new TextView(this);
        progress.setText("Card " + (index + 1) + " of " + due.size());
        progress.setTextSize(13f);
        progress.setTypeface(Typeface.DEFAULT_BOLD);
        progress.setTextColor(Ui.MUTED);
        progress.setGravity(Gravity.CENTER);
        progress.setPadding(0, 0, 0, Ui.dp(this, 8));
        body.addView(progress, Ui.matchWrap());

        LinearLayout card = Ui.card(this);
        if (item.topic != null && !item.topic.isEmpty()) {
            TextView topic = new TextView(this);
            topic.setText(item.topic);
            topic.setTextSize(12f);
            topic.setTypeface(Typeface.DEFAULT_BOLD);
            topic.setTextColor(Ui.MUTED);
            card.addView(topic, Ui.matchWrap());
        }
        TextView qv = new TextView(this);
        qv.setText(item.question);
        qv.setTextSize(16f);
        qv.setTypeface(Typeface.DEFAULT_BOLD);
        qv.setTextColor(Ui.INK);
        qv.setPadding(0, Ui.dp(this, 6), 0, 0);
        card.addView(qv, Ui.matchWrap());

        // the answer block: hidden until the student taps to reveal
        final TextView answer = new TextView(this);
        StringBuilder ab = new StringBuilder();
        ab.append("\u2713 Correct: ").append(item.answer == null ? "" : item.answer);
        if (item.userAnswer != null && !item.userAnswer.isEmpty()) {
            ab.append("\nYour answer: ").append(item.userAnswer);
        }
        if (item.explanation != null && !item.explanation.isEmpty()) {
            ab.append("\nWhy: ").append(item.explanation);
        }
        answer.setText(ab.toString());
        answer.setTextSize(15f);
        answer.setTextColor(Ui.GREEN);
        answer.setPadding(0, Ui.dp(this, 10), 0, 0);
        answer.setVisibility(revealed ? View.VISIBLE : View.GONE);
        card.addView(answer, Ui.matchWrap());

        final TextView revealBtn = Ui.button(this, "Tap to reveal answer", Ui.BLUE);
        revealBtn.setVisibility(revealed ? View.GONE : View.VISIBLE);
        revealBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                revealed = true;
                renderReviewCard();
            }
        });
        LinearLayout.LayoutParams rlp = Ui.matchWrap();
        rlp.topMargin = Ui.dp(this, 10);
        card.addView(revealBtn, rlp);

        // grading row: only after the answer is revealed
        LinearLayout gradeRow = new LinearLayout(this);
        gradeRow.setOrientation(LinearLayout.HORIZONTAL);
        gradeRow.setVisibility(revealed ? View.VISIBLE : View.GONE);
        gradeRow.setPadding(0, Ui.dp(this, 10), 0, 0);
        TextView knowBtn = Ui.button(this, "Know", Ui.GREEN);
        knowBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                db.gradeSrs(item.id, true);
                nextCard();
            }
        });
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        klp.rightMargin = Ui.dp(this, 6);
        gradeRow.addView(knowBtn, klp);
        TextView dontBtn = Ui.button(this, "Don't Know", Ui.RED);
        dontBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                db.gradeSrs(item.id, false);
                nextCard();
            }
        });
        gradeRow.addView(dontBtn, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(gradeRow, Ui.matchWrap());

        body.addView(card, Ui.matchWrap());
    }

    private void nextCard() {
        index++;
        revealed = false;
        renderReviewCard();
    }

    /** Nothing due: how big the bank is and when the next card comes due. */
    private void renderEmptyState() {
        String msg;
        if (allSrs.isEmpty()) {
            msg = "Nothing to revise yet.\nAnswer a quiz question wrong and it "
                    + "will appear here for revision.";
        } else {
            long nextDue = Long.MAX_VALUE;
            for (AppDb.ReviewItem r : allSrs) {
                if (r.due < nextDue) nextDue = r.due;
            }
            String when = nextDue == Long.MAX_VALUE ? "later"
                    : new SimpleDateFormat("dd MMM yyyy", Locale.US)
                            .format(new Date(nextDue));
            msg = "All caught up - nothing due right now.\n"
                    + allSrs.size() + " card(s) in the bank, next due " + when + ".";
        }
        body.addView(Ui.empty(this, msg), Ui.matchWrap());
    }

    // -------------------------------------------------------------- quiz mode

    /** Rebuilds a quiz question from a stored SRS row (options JSON + answer). */
    private static QuizUtil.Question questionFromReview(AppDb.ReviewItem item) {
        QuizUtil.Question q = new QuizUtil.Question();
        q.question = item.question == null ? "" : item.question;
        q.explanation = item.explanation == null ? "" : item.explanation;
        String[] opts = new String[]{"", "", "", ""};
        try {
            JSONArray arr = new JSONArray(item.options == null ? "" : item.options);
            for (int k = 0; k < 4 && k < arr.length(); k++) {
                opts[k] = arr.optString(k, "");
            }
        } catch (Exception ignored) {
            return null; // no usable options stored: skip this card
        }
        q.options = opts;
        int correct = 0;
        if (item.answer != null) {
            for (int k = 0; k < 4; k++) {
                if (item.answer.equals(opts[k])) {
                    correct = k;
                    break;
                }
            }
        }
        q.correctIndex = correct;
        return q;
    }

    private void startRevisionQuiz() {
        List<AppDb.ReviewItem> items = new ArrayList<>();
        List<QuizUtil.Question> qs = new ArrayList<>();
        for (AppDb.ReviewItem r : due) {
            QuizUtil.Question q = questionFromReview(r);
            if (q == null) continue;
            items.add(r);
            qs.add(q);
        }
        if (qs.isEmpty()) {
            Ui.toast(this, "No due cards with options to quiz");
            return;
        }
        quizItems = items;
        quizQs = qs;
        quizIndex = 0;
        quizScore = 0;
        quizPicked = new int[qs.size()];
        for (int i = 0; i < quizPicked.length; i++) quizPicked[i] = -1;
        quizMode = true;
        renderQuizQuestion();
    }

    /** One question at a time, same play as the Reader quiz. */
    private void renderQuizQuestion() {
        if (body == null || quizQs == null) return;
        if (quizIndex >= quizQs.size()) {
            renderQuizResult();
            return;
        }
        final int index = quizIndex;
        final QuizUtil.Question q = quizQs.get(index);
        final AppDb.ReviewItem item = quizItems.get(index);
        final int correct = q.correctIndex < 0 || q.correctIndex > 3 ? 0 : q.correctIndex;
        body.removeAllViews();

        TextView progress = new TextView(this);
        progress.setText("Question " + (index + 1) + " of " + quizQs.size()
                + "  •  Score: " + quizScore);
        progress.setTextSize(13f);
        progress.setTypeface(Typeface.DEFAULT_BOLD);
        progress.setTextColor(Ui.MUTED);
        progress.setGravity(Gravity.CENTER);
        progress.setPadding(0, 0, 0, Ui.dp(this, 8));
        body.addView(progress, Ui.matchWrap());

        LinearLayout card = Ui.card(this);
        TextView qv = new TextView(this);
        qv.setText("Q" + (index + 1) + ". " + q.question);
        qv.setTextSize(16f);
        qv.setTypeface(Typeface.DEFAULT_BOLD);
        qv.setTextColor(Ui.INK);
        card.addView(qv, Ui.matchWrap());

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
                    boolean right = opt == correct;
                    if (right) {
                        quizScore++;
                        db.gradeSrs(item.id, true);
                    } else {
                        db.gradeSrs(item.id, false);
                    }
                    for (int j = 0; j < 4; j++) {
                        optionBtns[j].setClickable(false);
                        if (j == correct) {
                            optionBtns[j].setBackground(Ui.pill(ReviewActivity.this,
                                    Ui.GREEN, 0, 14));
                        } else if (j == opt) {
                            optionBtns[j].setBackground(Ui.pill(ReviewActivity.this,
                                    Ui.RED, 0, 14));
                        } else {
                            optionBtns[j].setBackground(Ui.pill(ReviewActivity.this,
                                    Ui.MUTED, 0, 14));
                        }
                    }
                    answer.setVisibility(View.VISIBLE);
                    nextBtn.setVisibility(View.VISIBLE);
                    // refresh the progress line with the new score
                    View first = body.getChildAt(0);
                    if (first instanceof TextView) {
                        ((TextView) first).setText("Question " + (quizIndex + 1)
                                + " of " + quizQs.size() + "  •  Score: " + quizScore);
                    }
                }
            });
            optionBtns[k] = ob;
            LinearLayout.LayoutParams lp = Ui.matchWrap();
            lp.topMargin = Ui.dp(this, 8);
            card.addView(ob, lp);
        }
        card.addView(answer, Ui.matchWrap());

        LinearLayout.LayoutParams nlp = Ui.matchWrap();
        nlp.topMargin = Ui.dp(this, 10);
        card.addView(nextBtn, nlp);
        body.addView(card, Ui.matchWrap());
    }

    /** End-of-quiz score card; counts as a finished quiz in Stats. */
    private void renderQuizResult() {
        if (body == null || quizQs == null) return;
        body.removeAllViews();
        int total = quizQs.size();
        int pct = total == 0 ? 0 : Math.round(quizScore * 100f / total);
        Stats.recordQuizFinished(this, quizScore, total - quizScore);

        LinearLayout card = Ui.card(this);
        TextView done = new TextView(this);
        done.setText("Revision quiz complete!");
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
        msg.setText("Cards you knew move to a later due date; "
                + "the ones you missed are due again tomorrow.");
        msg.setTextSize(14f);
        msg.setTextColor(Ui.MUTED);
        msg.setGravity(Gravity.CENTER);
        msg.setPadding(0, Ui.dp(this, 6), 0, 0);
        card.addView(msg, Ui.matchWrap());
        body.addView(card, Ui.matchWrap());

        TextView backBtn = Ui.button(this, "Back to review", Ui.BLUE);
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadDue();
            }
        });
        LinearLayout.LayoutParams blp = Ui.matchWrap();
        blp.topMargin = Ui.dp(this, 8);
        body.addView(backBtn, blp);
    }
}
