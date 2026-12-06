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

import java.util.ArrayList;
import java.util.List;

/**
 * Flashcards player (v0.9.5 workstream B): the Library flashcards list
 * played one card at a time. Tap the card to flip it (front/back),
 * then mark Know / Don't Know. Cards marked Don't Know repeat at the
 * end, until every card is known. Ends with a score card. Reached
 * from the flashcards Reader view ("Play flashcards" button).
 * Reuses ContentUtil.parseFlashcards, so every flashcard shape the
 * reader already accepts plays here too.
 */
public class FlashcardsActivity extends Activity {

    private AiDb db;
    private long itemId;
    private AiDb.Item item;
    private LinearLayout body;
    private boolean destroyed = false;

    // the round being played (first the full set, then the unknowns),
    // the cards marked Don't Know in this round, and the running score
    private List<ContentUtil.Card> round = new ArrayList<>();
    private List<ContentUtil.Card> repeat = new ArrayList<>();
    private int pos;
    private int known;
    private int total;
    private boolean repeatRound = false;
    private boolean flipped = false;
    private boolean done = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        db = new AiDb(this);
        itemId = getIntent().getLongExtra("library_item_id", -1);
        if (itemId <= 0) {
            Ui.toast(this, "Nothing to play");
            finish();
            return;
        }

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
                            Ui.toast(FlashcardsActivity.this, "Item no longer in the Library");
                            finish();
                            return;
                        }
                        item = loaded;
                        List<ContentUtil.Card> cards =
                                ContentUtil.parseFlashcards(item.content);
                        if (cards.isEmpty()) {
                            Ui.toast(FlashcardsActivity.this, "No flashcards in this item");
                            finish();
                            return;
                        }
                        round = new ArrayList<>(cards);
                        total = cards.size();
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

    private void buildUi() {
        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, "Flashcards"), Ui.matchWrap());

        TextView sub = new TextView(this);
        sub.setText(item.title == null ? "" : item.title);
        sub.setTextSize(12f);
        sub.setTypeface(Typeface.DEFAULT_BOLD);
        sub.setTextColor(Ui.MUTED);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 2));
        root.addView(sub, Ui.matchWrap());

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

    /** One card: progress, the card (tap to flip), Know / Don't Know. */
    private void render() {
        if (body == null) return;
        body.removeAllViews();
        if (done) {
            renderEnd();
            return;
        }
        final ContentUtil.Card card = round.get(pos);
        final String front = card.prompt;
        final String back = card.reveal == null || card.reveal.isEmpty()
                ? "(no answer saved)" : card.reveal;

        TextView progress = new TextView(this);
        progress.setText("Card " + (pos + 1) + " of " + round.size()
                + (repeatRound ? "  •  Repeat round" : "")
                + "  •  Known: " + known + " / " + total);
        progress.setTextSize(13f);
        progress.setTypeface(Typeface.DEFAULT_BOLD);
        progress.setTextColor(Ui.MUTED);
        progress.setGravity(Gravity.CENTER);
        progress.setPadding(0, 0, 0, Ui.dp(this, 8));
        body.addView(progress, Ui.matchWrap());

        final LinearLayout cardView = Ui.card(this);
        cardView.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14));
        final TextView face = new TextView(this);
        face.setText(flipped ? back : front);
        face.setTextSize(17f);
        face.setTypeface(flipped ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
        face.setTextColor(Ui.INK);
        face.setGravity(Gravity.CENTER);
        face.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        cardView.addView(face, Ui.matchWrap());
        TextView hint = new TextView(this);
        hint.setText(flipped ? "Tap to see the front" : "Tap to flip");
        hint.setTextSize(12f);
        hint.setTextColor(Ui.MUTED);
        hint.setGravity(Gravity.CENTER);
        cardView.addView(hint, Ui.matchWrap());
        cardView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                flipped = !flipped;
                face.setText(flipped ? back : front);
                face.setTypeface(flipped ? Typeface.DEFAULT : Typeface.DEFAULT_BOLD);
                hint.setText(flipped ? "Tap to see the front" : "Tap to flip");
            }
        });
        body.addView(cardView, Ui.matchWrap());

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(this, 12), 0, 0);
        TextView knowBtn = Ui.button(this, "Know", Ui.GREEN);
        knowBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                known++;
                advance();
            }
        });
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        klp.rightMargin = Ui.dp(this, 6);
        row.addView(knowBtn, klp);
        TextView dontBtn = Ui.button(this, "Don't Know", Ui.RED);
        dontBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                repeat.add(card);
                advance();
            }
        });
        row.addView(dontBtn, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(row, Ui.matchWrap());
    }

    /** Next card; when the round ends, replay the unknowns or finish. */
    private void advance() {
        flipped = false;
        pos++;
        if (pos < round.size()) {
            render();
            return;
        }
        if (!repeat.isEmpty()) {
            round = new ArrayList<>(repeat);
            repeat = new ArrayList<>();
            pos = 0;
            repeatRound = true;
            Ui.toast(this, "Repeating the cards you didn't know");
            render();
            return;
        }
        done = true;
        render();
    }

    /** End screen with the score. */
    private void renderEnd() {
        LinearLayout card = Ui.card(this);
        TextView doneTv = new TextView(this);
        doneTv.setText("All done!");
        doneTv.setTextSize(18f);
        doneTv.setTypeface(Typeface.DEFAULT_BOLD);
        doneTv.setTextColor(Ui.INK);
        doneTv.setGravity(Gravity.CENTER);
        card.addView(doneTv, Ui.matchWrap());

        TextView score = new TextView(this);
        score.setText("You knew " + known + " of " + total + " cards");
        score.setTextSize(16f);
        score.setTypeface(Typeface.DEFAULT_BOLD);
        score.setTextColor(Ui.GREEN);
        score.setGravity(Gravity.CENTER);
        score.setPadding(0, Ui.dp(this, 8), 0, 0);
        card.addView(score, Ui.matchWrap());
        body.addView(card, Ui.matchWrap());

        TextView againBtn = Ui.button(this, "Play again", Ui.BLUE);
        againBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<ContentUtil.Card> cards = ContentUtil.parseFlashcards(item.content);
                round = new ArrayList<>(cards);
                repeat = new ArrayList<>();
                pos = 0;
                known = 0;
                total = cards.size();
                repeatRound = false;
                flipped = false;
                done = false;
                render();
            }
        });
        LinearLayout.LayoutParams alp = Ui.matchWrap();
        alp.topMargin = Ui.dp(this, 8);
        body.addView(againBtn, alp);

        TextView backBtn = Ui.button(this, "Back to reader", Ui.ACCENT);
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        LinearLayout.LayoutParams blp = Ui.matchWrap();
        blp.topMargin = Ui.dp(this, 8);
        body.addView(backBtn, blp);
    }
}
