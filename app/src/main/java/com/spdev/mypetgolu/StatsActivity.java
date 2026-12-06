package com.spdev.mypetgolu;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Stats + Streak (v0.9.5 workstream B): the study streak (consecutive
 * days with a finished quiz or a chat / Talk message), total quizzes,
 * total correct / wrong answers and accuracy. Weak topics come from
 * Memory: any saved fact mentioning "weak" is listed (the AI saves
 * weak topics via [MEMORY:] when it notices them). Reached from
 * Library ("Stats").
 */
public class StatsActivity extends Activity {

    private AppDb db;
    private boolean destroyed = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        db = new AppDb(this);

        LinearLayout loading = Ui.column(this);
        loading.addView(Ui.empty(this, "Loading..."), Ui.matchWrap());
        setContentView(loading);

        new Thread(new Runnable() {
            @Override
            public void run() {
                final Stats.Data data = Stats.load(StatsActivity.this);
                final List<String> weak = weakTopics();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        buildUi(data, weak);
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

    /** Memory facts that mention being weak in something. */
    private List<String> weakTopics() {
        List<String> out = new ArrayList<>();
        for (AppDb.Fact f : db.listMemory()) {
            if (f.fact != null && f.fact.toLowerCase().contains("weak")) {
                out.add(f.fact);
            }
        }
        return out;
    }

    private void buildUi(Stats.Data d, List<String> weak) {
        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, "My Stats"), Ui.matchWrap());

        ScrollView sv = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 16));
        sv.addView(body, Ui.matchWrap());
        root.addView(sv, new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        // streak, big
        LinearLayout streakCard = Ui.card(this);
        TextView streakNum = new TextView(this);
        streakNum.setText(String.valueOf(d.streak));
        streakNum.setTextSize(44f);
        streakNum.setTypeface(Typeface.DEFAULT_BOLD);
        streakNum.setTextColor(Ui.ACCENT_DARK);
        streakNum.setGravity(Gravity.CENTER);
        streakCard.addView(streakNum, Ui.matchWrap());
        TextView streakLabel = new TextView(this);
        streakLabel.setText(d.streak == 1 ? "day in a row" : "days in a row");
        streakLabel.setTextSize(16f);
        streakLabel.setTypeface(Typeface.DEFAULT_BOLD);
        streakLabel.setTextColor(Ui.INK);
        streakLabel.setGravity(Gravity.CENTER);
        streakCard.addView(streakLabel, Ui.matchWrap());
        TextView streakHint = new TextView(this);
        streakHint.setText("Study every day to keep it going - a quiz or a chat counts.");
        streakHint.setTextSize(13f);
        streakHint.setTextColor(Ui.MUTED);
        streakHint.setGravity(Gravity.CENTER);
        streakHint.setPadding(0, Ui.dp(this, 4), 0, 0);
        streakCard.addView(streakHint, Ui.matchWrap());
        body.addView(streakCard, Ui.matchWrap());
        body.addView(spacer(), Ui.matchWrap());

        // totals
        LinearLayout totalsCard = Ui.card(this);
        totalsCard.addView(statRow("Quizzes taken", String.valueOf(d.quizzes)), Ui.matchWrap());
        totalsCard.addView(statRow("Correct answers", String.valueOf(d.correct)), Ui.matchWrap());
        totalsCard.addView(statRow("Wrong answers", String.valueOf(d.wrong)), Ui.matchWrap());
        totalsCard.addView(statRow("Accuracy", d.accuracy() + "%"), Ui.matchWrap());
        body.addView(totalsCard, Ui.matchWrap());

        // weak topics from Memory
        body.addView(Ui.section(this, "Weak topics"), Ui.matchWrap());
        if (weak.isEmpty()) {
            TextView none = new TextView(this);
            none.setText("No weak topics saved yet. When " + Prefs.getBuddyName(this)
                    + " notices a weak topic, it is remembered here.");
            none.setTextSize(14f);
            none.setTextColor(Ui.MUTED);
            body.addView(none, Ui.matchWrap());
        } else {
            for (String w : weak) {
                LinearLayout card = Ui.card(this);
                TextView tv = new TextView(this);
                tv.setText("\u2022  " + w);
                tv.setTextSize(14f);
                tv.setTextColor(Ui.INK);
                card.addView(tv, Ui.matchWrap());
                body.addView(card, Ui.matchWrap());
                body.addView(spacer(), Ui.matchWrap());
            }
        }
    }

    private LinearLayout statRow(String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(15f);
        l.setTextColor(Ui.INK);
        row.addView(l, new LinearLayout.LayoutParams(0,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(15f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setTextColor(Ui.INK);
        row.addView(v, Ui.wrapWrap());
        return row;
    }

    private android.view.View spacer() {
        android.view.View v = new android.view.View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 4)));
        return v;
    }
}
