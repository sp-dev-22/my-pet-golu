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

/**
 * Themes screen (v0.12.0, Home > Themes). Replaces the old
 * primary/accent colour picker: pick a preset colour wallpaper as
 * the global theme, and/or a separate wallpaper for Talk, Live,
 * Play and the new-chat default. Every preset card shows mini live
 * previews of the Chats / Talk / Live / Play screens in that
 * wallpaper's derived colours, so the user sees the result before
 * choosing. Per-chat wallpapers are set from the chat header's
 * palette button.
 */
public class ThemesActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        Ui.applyStatusBar(this);

        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, "Themes"), Ui.matchWrap());

        ScrollView sv = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 16));
        sv.addView(body, Ui.matchWrap());
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        body.addView(Ui.section(this, "App theme"));
        TextView note = new TextView(this);
        note.setText("Tap a theme to apply it everywhere. Colours are derived "
                + "from the wallpaper, like SP Launcher. Screen wallpapers "
                + "below override the theme for that screen only.");
        note.setTextSize(13f);
        note.setTextColor(Ui.MUTED);
        note.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), Ui.dp(this, 8));
        body.addView(note);

        String current = ThemeWallpaper.globalThemeId(this);
        for (final ThemeWallpaper.Preset p : ThemeWallpaper.PRESETS) {
            body.addView(presetCard(p, p.id.equals(current),
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            ThemeWallpaper.setGlobalTheme(ThemesActivity.this, p.id);
                            Ui.toast(ThemesActivity.this, "Theme: " + p.name);
                            recreate();
                        }
                    }));
        }

        body.addView(Ui.section(this, "Screen wallpapers"));
        body.addView(screenRow("Talk screen", "talk"));
        body.addView(screenRow("Live screen", "live"));
        body.addView(screenRow("Play screen", "play"));
        body.addView(screenRow("New chat default", "chat_default"));
        TextView note2 = new TextView(this);
        note2.setText("Each existing chat can also have its own wallpaper - "
                + "open the chat and tap the palette button in its header.");
        note2.setTextSize(13f);
        note2.setTextColor(Ui.MUTED);
        note2.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4), 0);
        body.addView(note2);
    }

    private LinearLayout screenRow(final String label, final String screen) {
        LinearLayout row = Ui.card(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.bottomMargin = Ui.dp(this, 8);
        row.setLayoutParams(lp);

        String id = ThemeWallpaper.screenWallpaperId(this, screen);
        TextView name = new TextView(this);
        name.setText(label);
        name.setTextSize(15f);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(Ui.INK);
        row.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // colour swatch of the effective wallpaper
        ThemeWallpaper.Preset eff = ThemeWallpaper.presetForScreen(this, screen);
        View swatch = new View(this);
        swatch.setBackground(ThemeWallpaper.gradient(eff, eff.dark));
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 34), Ui.dp(this, 24));
        swLp.rightMargin = Ui.dp(this, 10);
        row.addView(swatch, swLp);

        TextView value = new TextView(this);
        value.setText(id.isEmpty() ? "Follow theme" : ThemeWallpaper.byId(id).name);
        value.setTextSize(13f);
        value.setTextColor(Ui.MUTED);
        row.addView(value, Ui.wrapWrap());

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickScreenWallpaper(label, screen);
            }
        });
        return row;
    }

    private void pickScreenWallpaper(String label, final String screen) {
        final String[] names = new String[ThemeWallpaper.PRESETS.length + 1];
        names[0] = "Follow theme";
        for (int i = 0; i < ThemeWallpaper.PRESETS.length; i++) {
            names[i + 1] = ThemeWallpaper.PRESETS[i].name;
        }
        String cur = ThemeWallpaper.screenWallpaperId(this, screen);
        int checked = 0;
        for (int i = 0; i < ThemeWallpaper.PRESETS.length; i++) {
            if (ThemeWallpaper.PRESETS[i].id.equals(cur)) checked = i + 1;
        }
        Ui.singleChoice(this, label + " wallpaper", names, checked,
                new Ui.ChoiceCallback() {
                    @Override
                    public void onChoice(int index) {
                        String id = index == 0 ? ""
                                : ThemeWallpaper.PRESETS[index - 1].id;
                        ThemeWallpaper.setScreenWallpaper(
                                ThemesActivity.this, screen, id);
                        recreate();
                    }
                });
    }

    /** One preset card: name + selected mark + 4 mini screen previews. */
    private LinearLayout presetCard(ThemeWallpaper.Preset p, boolean selected,
                                    View.OnClickListener onClick) {
        LinearLayout card = Ui.card(this);
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.bottomMargin = Ui.dp(this, 10);
        card.setLayoutParams(lp);
        if (selected) {
            card.setBackground(Ui.pill(this, Ui.CARD, Ui.ACCENT, 14));
        }

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = new TextView(this);
        name.setText(p.name);
        name.setTextSize(15f);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setTextColor(Ui.INK);
        head.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (selected) {
            TextView tick = new TextView(this);
            tick.setText("Applied");
            tick.setTextSize(12f);
            tick.setTypeface(Typeface.DEFAULT_BOLD);
            tick.setTextColor(Ui.ON_ACCENT);
            tick.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
            tick.setBackground(Ui.pill(this, Ui.ACCENT, 0, 12));
            head.addView(tick, Ui.wrapWrap());
        }
        card.addView(head);

        LinearLayout previews = new LinearLayout(this);
        previews.setOrientation(LinearLayout.HORIZONTAL);
        previews.setPadding(0, Ui.dp(this, 8), 0, 0);
        String[] screens = {"Chats", "Talk", "Live", "Play"};
        for (String s : screens) {
            LinearLayout mini = miniPreview(p, s);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0,
                    Ui.dp(this, 92), 1f);
            mlp.leftMargin = Ui.dp(this, 3);
            mlp.rightMargin = Ui.dp(this, 3);
            previews.addView(mini, mlp);
        }
        card.addView(previews);
        card.setOnClickListener(onClick);
        return card;
    }

    /**
     * Mini live preview of one screen in this preset's derived
     * colours: wallpaper gradient, header bar, logo dot, message
     * bubbles and an accent button - computed from the seed without
     * touching the live Ui palette.
     */
    private LinearLayout miniPreview(ThemeWallpaper.Preset p, String label) {
        boolean night = p.dark;
        int panel = ThemeWallpaper.isNone(p.id)
                ? (night ? 0xFF2E2118 : 0xFFFFFBF2)
                : ThemeWallpaper.tone(p.seed, night ? 0.14f : 0.97f, 0.45f);
        int ink = ThemeWallpaper.isNone(p.id)
                ? (night ? 0xFFFFEFD6 : 0xFF4E342E)
                : ThemeWallpaper.tone(p.seed, night ? 0.93f : 0.16f, 0.35f);
        int accent = ThemeWallpaper.tone(p.seed, night ? 0.72f : 0.42f, 1.0f);
        int bubbleUser = ThemeWallpaper.tone(p.seed, night ? 0.28f : 0.86f, 0.65f);
        int bubbleAi = night ? ThemeWallpaper.tone(p.seed, 0.18f, 0.4f) : 0xFFFFFFFF;

        LinearLayout mini = new LinearLayout(this);
        mini.setOrientation(LinearLayout.VERTICAL);
        mini.setBackground(ThemeWallpaper.gradient(p, night));
        mini.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));

        // logo dot (top strip, centred)
        TextView dot = new TextView(this);
        dot.setText("\u25CF");
        dot.setTextSize(10f);
        dot.setTextColor(accent);
        dot.setGravity(Gravity.CENTER);
        mini.addView(dot, Ui.matchWrap());

        // header bar
        TextView header = new TextView(this);
        header.setText(label);
        header.setTextSize(9f);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setTextColor(ink);
        header.setBackgroundColor(panel);
        header.setPadding(Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2));
        mini.addView(header, Ui.matchWrap());

        // bubbles
        mini.addView(bubble(bubbleAi, ink, "Namaste!"), bubbleLp(false));
        mini.addView(bubble(bubbleUser, ink, "Quiz?"), bubbleLp(true));

        // accent button pinned to bottom
        View spacer = new View(this);
        mini.addView(spacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        TextView btn = new TextView(this);
        btn.setText("Send");
        btn.setTextSize(8f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setTextColor(night ? ThemeWallpaper.tone(p.seed, 0.12f, 0.6f) : 0xFFFFFFFF);
        btn.setBackground(Ui.pill(this, accent, 0, 8));
        btn.setPadding(0, Ui.dp(this, 3), 0, Ui.dp(this, 3));
        mini.addView(btn, Ui.matchWrap());
        return mini;
    }

    private TextView bubble(int bg, int ink, String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(8f);
        t.setTextColor(ink);
        t.setBackground(Ui.pill(this, bg, 0, 8));
        t.setPadding(Ui.dp(this, 5), Ui.dp(this, 3), Ui.dp(this, 5), Ui.dp(this, 3));
        return t;
    }

    private LinearLayout.LayoutParams bubbleLp(boolean right) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = right ? Gravity.END : Gravity.START;
        lp.topMargin = Ui.dp(this, 4);
        return lp;
    }
}
