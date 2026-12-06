package com.spdev.mypetgolu;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * The Doubts Bank (v0.9.5 workstream B): every doubt sent with the
 * reader's "Ask Riya - Doubt" button is saved here too (same
 * review_items table as the SRS bank, kind='doubt'), grouped by topic.
 * Each doubt has "Ask AI" (re-opens the Tutor chat with the doubt,
 * via ChatActivity.EXTRA_AUTO_SEND) and "Delete". Reached from
 * Library ("Doubts").
 */
public class DoubtsActivity extends Activity {

    private AppDb db;
    private LinearLayout body;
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

        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // a doubt deleted here stays deleted; a new one asked from the
        // reader while this screen sat in the back stack shows up
        if (body != null) refresh();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    private void refresh() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AppDb.ReviewItem> loaded = db.listDoubts();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        buildUi(loaded);
                    }
                });
            }
        }).start();
    }

    private void buildUi(List<AppDb.ReviewItem> doubts) {
        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, "My Doubts"), Ui.matchWrap());

        ScrollView sv = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 16));
        sv.addView(body, Ui.matchWrap());
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        if (doubts.isEmpty()) {
            body.addView(Ui.empty(this, "No doubts saved yet.\nTap \"Ask "
                    + Prefs.getBuddyName(this) + " - Doubt\" on any quiz "
                    + "question and it will be saved here."), Ui.matchWrap());
            return;
        }

        // group by topic, topics in A-Z order
        TreeMap<String, List<AppDb.ReviewItem>> byTopic = new TreeMap<>();
        for (AppDb.ReviewItem d : doubts) {
            String topic = d.topic == null || d.topic.isEmpty() ? "Quiz" : d.topic;
            List<AppDb.ReviewItem> list = byTopic.get(topic);
            if (list == null) {
                list = new ArrayList<>();
                byTopic.put(topic, list);
            }
            list.add(d);
        }

        for (String topic : byTopic.keySet()) {
            body.addView(Ui.section(this, topic + "  (" + byTopic.get(topic).size() + ")"),
                    Ui.matchWrap());
            for (final AppDb.ReviewItem d : byTopic.get(topic)) {
                LinearLayout card = Ui.card(this);
                TextView qv = new TextView(this);
                qv.setText(d.question);
                qv.setTextSize(15f);
                qv.setTypeface(Typeface.DEFAULT_BOLD);
                qv.setTextColor(Ui.INK);
                card.addView(qv, Ui.matchWrap());
                if (d.answer != null && !d.answer.isEmpty()) {
                    TextView av = new TextView(this);
                    av.setText("Correct answer: " + d.answer);
                    av.setTextSize(14f);
                    av.setTextColor(Ui.MUTED);
                    av.setPadding(0, Ui.dp(this, 4), 0, 0);
                    card.addView(av, Ui.matchWrap());
                }

                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(0, Ui.dp(this, 10), 0, 0);
                TextView askBtn = Ui.button(this, "Ask AI", Ui.ACCENT);
                askBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        askDoubt(d);
                    }
                });
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                alp.rightMargin = Ui.dp(this, 6);
                row.addView(askBtn, alp);
                TextView delBtn = Ui.button(this, "Delete", Ui.RED);
                delBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Ui.confirm(DoubtsActivity.this, "Delete doubt?",
                                "Delete this doubt from the bank?",
                                new Ui.ConfirmCallback() {
                                    @Override
                                    public void onYes() {
                                        db.deleteReviewItem(d.id);
                                        refresh();
                                    }
                                });
                    }
                });
                row.addView(delBtn, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                card.addView(row, Ui.matchWrap());

                body.addView(card, Ui.matchWrap());
                body.addView(spacer(), Ui.matchWrap());
            }
        }
    }

    /**
     * Re-opens the Tutor chat with this doubt (same message shape the
     * reader builds for "Ask Riya - Doubt", minus the options list -
     * the bank only keeps the question and the answers).
     */
    private void askDoubt(AppDb.ReviewItem d) {
        StringBuilder b = new StringBuilder();
        b.append("I have a doubt regarding this:\n\n");
        b.append("Topic: ").append(d.topic == null || d.topic.isEmpty()
                ? "Quiz" : d.topic).append("\n");
        b.append("Question: ").append(d.question).append("\n");
        if (d.userAnswer != null && !d.userAnswer.isEmpty()) {
            b.append("\nMy answer: ").append(d.userAnswer).append("\n");
        }
        if (d.answer != null && !d.answer.isEmpty()) {
            b.append("Correct answer: ").append(d.answer).append("\n");
        }
        b.append("\nPlease explain this logically in detail.");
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
     * skill, or a fresh one when there is none yet. Same lookup as
     * ReaderActivity.findOrCreateTutorChat.
     */
    private AppDb.Chat findOrCreateTutorChat() {
        AppDb.Skill tutor = db.getSkillByName(Skills.NAME_DEFAULT);
        if (tutor != null) {
            List<AppDb.Chat> agents = db.listChats(AppDb.CHAT_AGENT);
            for (AppDb.Chat c : agents) {
                if (c.skillIdList().contains(tutor.id)) return c;
            }
        }
        long skillId = tutor == null ? 0 : tutor.id;
        long id = db.createChat(Prefs.getBuddyName(this) + " Tutor",
                AppDb.CHAT_AGENT, Prefs.getAgentModel(this), skillId);
        return db.getChat(id);
    }

    private View spacer() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 4)));
        return v;
    }
}
