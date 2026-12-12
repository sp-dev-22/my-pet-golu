package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Shared programmatic-UI helpers. The whole app builds its UI in code
 * (no XML layouts), so every screen uses these helpers for one look.
 */
public final class Ui {

    // ------------------------------------------------------------ palette
    //
    // The whole app builds its UI in code, so every screen reads its
    // colours from the public fields below. They are deliberately NOT
    // static finals: a static final freezes at class-load time, so a
    // night-mode toggle would never take effect. Instead every
    // Activity calls Ui.applyTheme(this) as the first line of
    // onCreate (before super.onCreate, so the dark platform theme
    // applies too), which re-assigns these fields from the Light or
    // Dark palette below.
    //
    // Restart behaviour: the palette is fixed for the lifetime of one
    // activity instance. Toggling night mode in Settings recreates
    // Settings at once; every other screen picks the new palette up
    // the next time it is started (MainActivity also recreates itself
    // from onResume if it comes back with a stale palette).

    // Light palette: the original warm Golu theme (unchanged values,
    // so Light mode looks exactly as before this change).
    private static final int LIGHT_BG = 0xFFFFF3D9;
    private static final int LIGHT_PANEL = 0xFFFFFBF2;
    private static final int LIGHT_CARD = 0xFFFFFFFF;
    private static final int LIGHT_INK = 0xFF4E342E;
    private static final int LIGHT_MUTED = 0xFF8A7360;
    // Accent colours (v0.9.5 C): one {accent, accentDark} pair per
    // Prefs.ACCENT_NAMES entry, for the light palette and the dark
    // palette. Orange (index 0) is the pre-v0.9.5 look, so a fresh
    // install looks exactly as before. ON_ACCENT is unchanged: white
    // text on the light fills, dark-brown text on the brightened dark
    // fills - both stay readable for all four accents.
    // {Orange, Green, Blue, Purple}
    private static final int[][] ACCENTS_LIGHT = {
            {0xFFEF6C00, 0xFFE65100},
            {0xFF2E7D32, 0xFF1B5E20},
            {0xFF1565C0, 0xFF0D47A1},
            {0xFF7B1FA2, 0xFF6A1B9A}
    };
    private static final int[][] ACCENTS_DARK = {
            {0xFFFF9E40, 0xFFFFB74D},
            {0xFF81C784, 0xFF66BB6A},
            {0xFF64B5F6, 0xFF42A5F5},
            {0xFFBA68C8, 0xFFAB47BC}
    };

    private static final int LIGHT_GREEN = 0xFF2E7D32;
    private static final int LIGHT_BLUE = 0xFF1565C0;
    private static final int LIGHT_RED = 0xFFC62828;
    private static final int LIGHT_LINE = 0xFFE0C08A;
    private static final int LIGHT_BUBBLE_USER = 0xFFFFE0B2;
    private static final int LIGHT_BUBBLE_AI = 0xFFFFFFFF;
    private static final int LIGHT_BUBBLE_SELECTED = 0xFFBBDEFB;
    private static final int LIGHT_CHIP_BG = 0xFFFFF3E0;
    private static final int LIGHT_CHIP_INK = 0xFF6B4A22;
    private static final int LIGHT_SECTION = 0xFFB26A00;
    private static final int LIGHT_ON_ACCENT = 0xFFFFFFFF;

    // Dark palette: warm dark browns (no pure black), keeping the
    // cream/orange identity. Text on dark surfaces is warm off-white;
    // the filled orange/green/blue/red controls are brightened so the
    // dark ON_ACCENT text on them stays readable.
    private static final int DARK_BG = 0xFF241A12;
    private static final int DARK_PANEL = 0xFF2E2118;
    private static final int DARK_CARD = 0xFF3A2A1B;
    private static final int DARK_INK = 0xFFFFEFD6;
    private static final int DARK_MUTED = 0xFFC9A98B;
    private static final int DARK_GREEN = 0xFF81C784;
    private static final int DARK_BLUE = 0xFF64B5F6;
    private static final int DARK_RED = 0xFFE57373;
    private static final int DARK_LINE = 0xFF6B5138;
    private static final int DARK_BUBBLE_USER = 0xFF6D4C41;
    private static final int DARK_BUBBLE_AI = 0xFF3A2A1B;
    private static final int DARK_BUBBLE_SELECTED = 0xFF274B63;
    private static final int DARK_CHIP_BG = 0xFF43301F;
    private static final int DARK_CHIP_INK = 0xFFFFD9A0;
    private static final int DARK_SECTION = 0xFFFFB74D;
    private static final int DARK_ON_ACCENT = 0xFF2A1602;

    // Current palette (assigned by applyTheme; see the note above).
    public static int BG = LIGHT_BG;
    public static int PANEL = LIGHT_PANEL;
    public static int CARD = LIGHT_CARD;
    public static int INK = LIGHT_INK;
    public static int MUTED = LIGHT_MUTED;
    public static int ACCENT = ACCENTS_LIGHT[0][0];
    public static int ACCENT_DARK = ACCENTS_LIGHT[0][1];
    public static int GREEN = LIGHT_GREEN;
    public static int BLUE = LIGHT_BLUE;
    public static int RED = LIGHT_RED;
    public static int LINE = LIGHT_LINE;
    public static int BUBBLE_USER = LIGHT_BUBBLE_USER;
    public static int BUBBLE_AI = LIGHT_BUBBLE_AI;
    public static int BUBBLE_SELECTED = LIGHT_BUBBLE_SELECTED;
    public static int CHIP_BG = LIGHT_CHIP_BG;
    /** Text on an unselected chip / nav button (brown on light, pale amber on dark). */
    public static int CHIP_INK = LIGHT_CHIP_INK;
    /** Section-heading amber (darker on light, lighter on dark). */
    public static int SECTION = LIGHT_SECTION;
    /** Text on a filled ACCENT/GREEN/BLUE/RED control (white on light, dark brown on dark). */
    public static int ON_ACCENT = LIGHT_ON_ACCENT;

    /** True when the palette currently in the fields above is the dark one. */
    private static boolean paletteNight = false;

    /** True when the dark palette is the one currently assigned. */
    public static boolean isPaletteNight() {
        return paletteNight;
    }

    /**
     * Is night mode in effect for this context? Resolves the
     * Light/Dark/System preference; System follows the phone's own
     * dark mode (Configuration.UI_MODE_NIGHT_YES, API 8+). Safe to
     * call from anywhere, including a View's draw path.
     */
    public static boolean isNight(Context c) {
        int mode = Prefs.getNightMode(c);
        if (mode == Prefs.NIGHT_DARK) return true;
        if (mode == Prefs.NIGHT_SYSTEM) {
            int night = c.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            return night == Configuration.UI_MODE_NIGHT_YES;
        }
        return false;
    }

    /**
     * Applies the night-mode palette and platform theme. Call this as
     * the FIRST line of every Activity's onCreate, before
     * super.onCreate: setTheme only takes effect before the activity's
     * window is created, and the palette fields must be assigned
     * before any view reads them. In dark mode the activity gets the
     * AppTheme.Dark platform theme (dark window background, status and
     * navigation bars, and dark AlertDialogs); in light mode the
     * manifest's AppTheme stays as-is.
     */
    /** Preset whose palette is currently assigned (for gradients). */
    public static ThemeWallpaper.Preset currentPreset = ThemeWallpaper.PRESETS[0];

    public static void applyTheme(Activity a) {
        applyPreset(a, ThemeWallpaper.byId(ThemeWallpaper.globalThemeId(a)));
    }

    /** Theme for a single screen (talk/live/play/chat_default wallpaper). */
    public static void applyTheme(Activity a, String screen) {
        applyPreset(a, ThemeWallpaper.presetForScreen(a, screen));
    }

    /** Theme for one chat (its own wallpaper, else default/theme). */
    public static void applyChatTheme(Activity a, long chatId) {
        applyPreset(a, ThemeWallpaper.presetForChat(a, chatId));
    }

    /**
     * Derives the whole palette from the preset wallpaper seed
     * (SP Launcher logic). A dark preset is always a dark screen; a
     * light preset follows the day/night setting with darkened tones
     * at night. Neutral keeps the original warm palettes.
     */
    public static void applyPreset(Activity a, ThemeWallpaper.Preset preset) {
        if (preset == null) preset = ThemeWallpaper.PRESETS[0];
        currentPreset = preset;
        boolean night = preset.dark || isNight(a);
        if (night) a.setTheme(R.style.AppTheme_Dark);
        if (ThemeWallpaper.isNone(preset.id)) {
            applyPalette(night, 0);
        } else {
            applyDerivedPalette(preset, night);
        }
        applyStatusBar(a);
    }

    private static void applyDerivedPalette(ThemeWallpaper.Preset p, boolean night) {
        int seed = p.seed;
        if (night) {
            BG = ThemeWallpaper.tone(seed, 0.10f, 0.45f);
            PANEL = ThemeWallpaper.tone(seed, 0.14f, 0.42f);
            CARD = ThemeWallpaper.tone(seed, 0.18f, 0.38f);
            INK = ThemeWallpaper.tone(seed, 0.93f, 0.25f);
            MUTED = ThemeWallpaper.tone(seed, 0.72f, 0.30f);
            ACCENT = ThemeWallpaper.tone(seed, 0.72f, 0.95f);
            ACCENT_DARK = ThemeWallpaper.tone(seed, 0.80f, 0.90f);
            LINE = ThemeWallpaper.tone(seed, 0.32f, 0.40f);
            BUBBLE_USER = ThemeWallpaper.tone(seed, 0.28f, 0.55f);
            BUBBLE_AI = CARD;
            BUBBLE_SELECTED = ThemeWallpaper.tone(seed, 0.30f, 0.70f);
            CHIP_BG = ThemeWallpaper.tone(seed, 0.22f, 0.45f);
            CHIP_INK = ThemeWallpaper.tone(seed, 0.88f, 0.35f);
            SECTION = ACCENT_DARK;
            ON_ACCENT = ThemeWallpaper.tone(seed, 0.12f, 0.60f);
            GREEN = DARK_GREEN; BLUE = DARK_BLUE; RED = DARK_RED;
        } else {
            BG = ThemeWallpaper.tone(seed, 0.93f, 0.55f);
            PANEL = ThemeWallpaper.tone(seed, 0.97f, 0.45f);
            CARD = 0xFFFFFFFF;
            INK = ThemeWallpaper.tone(seed, 0.16f, 0.45f);
            MUTED = ThemeWallpaper.tone(seed, 0.42f, 0.35f);
            ACCENT = ThemeWallpaper.tone(seed, 0.42f, 1.0f);
            ACCENT_DARK = ThemeWallpaper.tone(seed, 0.34f, 1.0f);
            LINE = ThemeWallpaper.tone(seed, 0.78f, 0.55f);
            BUBBLE_USER = ThemeWallpaper.tone(seed, 0.86f, 0.70f);
            BUBBLE_AI = 0xFFFFFFFF;
            BUBBLE_SELECTED = ThemeWallpaper.tone(seed, 0.82f, 0.80f);
            CHIP_BG = ThemeWallpaper.tone(seed, 0.92f, 0.60f);
            CHIP_INK = ThemeWallpaper.tone(seed, 0.30f, 0.60f);
            SECTION = ACCENT_DARK;
            ON_ACCENT = 0xFFFFFFFF;
            GREEN = LIGHT_GREEN; BLUE = LIGHT_BLUE; RED = LIGHT_RED;
        }
        paletteNight = night;
    }

    /**
     * Status/navigation bar fix (v0.12.0): bar colour matches the
     * current theme/wallpaper panel, icon contrast follows its
     * luminance (dark icons on light bars, light icons on dark), in
     * day, night and per-screen themes. Safe before super.onCreate
     * and re-applied from topBar()/column roots once window exists.
     */
    public static void applyStatusBar(Activity a) {
        try {
            android.view.Window w = a.getWindow();
            if (w == null) return;
            w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
            w.addFlags(android.view.WindowManager.LayoutParams
                    .FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(PANEL);
            w.setNavigationBarColor(PANEL);
            View decor = w.getDecorView();
            int flags = decor.getSystemUiVisibility();
            boolean lightBar = ThemeWallpaper.luminance(PANEL) > 0.55;
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                if (lightBar) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                if (lightBar) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            decor.setSystemUiVisibility(flags);
        } catch (Exception ignored) {
        }
    }

    private static void applyPalette(boolean night, int accent) {
        if (accent < 0 || accent >= Prefs.ACCENT_NAMES.length) accent = 0;
        int[] pair = (night ? ACCENTS_DARK : ACCENTS_LIGHT)[accent];
        BG = night ? DARK_BG : LIGHT_BG;
        PANEL = night ? DARK_PANEL : LIGHT_PANEL;
        CARD = night ? DARK_CARD : LIGHT_CARD;
        INK = night ? DARK_INK : LIGHT_INK;
        MUTED = night ? DARK_MUTED : LIGHT_MUTED;
        ACCENT = pair[0];
        ACCENT_DARK = pair[1];
        GREEN = night ? DARK_GREEN : LIGHT_GREEN;
        BLUE = night ? DARK_BLUE : LIGHT_BLUE;
        RED = night ? DARK_RED : LIGHT_RED;
        LINE = night ? DARK_LINE : LIGHT_LINE;
        BUBBLE_USER = night ? DARK_BUBBLE_USER : LIGHT_BUBBLE_USER;
        BUBBLE_AI = night ? DARK_BUBBLE_AI : LIGHT_BUBBLE_AI;
        BUBBLE_SELECTED = night ? DARK_BUBBLE_SELECTED : LIGHT_BUBBLE_SELECTED;
        CHIP_BG = night ? DARK_CHIP_BG : LIGHT_CHIP_BG;
        CHIP_INK = night ? DARK_CHIP_INK : LIGHT_CHIP_INK;
        SECTION = night ? DARK_SECTION : LIGHT_SECTION;
        ON_ACCENT = night ? DARK_ON_ACCENT : LIGHT_ON_ACCENT;
        paletteNight = night;
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable pill(Context c, int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, radiusDp));
        g.setColor(fillColor);
        if (strokeColor != 0) g.setStroke(dp(c, 1.5f), strokeColor);
        return g;
    }

    public static void toast(Context c, String msg) {
        Toast.makeText(c, msg, Toast.LENGTH_SHORT).show();
    }

    /** Vertical full-screen root with the app background colour. */
    public static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        if (ThemeWallpaper.isNone(currentPreset.id)) {
            l.setBackgroundColor(BG);
        } else {
            l.setBackground(ThemeWallpaper.gradient(currentPreset, paletteNight));
        }
        if (c instanceof Activity) applyStatusBar((Activity) c);
        return l;
    }

    /** Top bar: back arrow + title. Back finishes the activity. */
    public static LinearLayout topBar(final Activity a, String title) {
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(PANEL);
        bar.setPadding(dp(a, 8), dp(a, 10), dp(a, 12), dp(a, 10));

        TextView back = new TextView(a);
        back.setText("\u2190");
        back.setTextSize(22f);
        back.setTypeface(Typeface.DEFAULT_BOLD);
        back.setTextColor(ACCENT_DARK);
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(a, 8), dp(a, 2), dp(a, 8), dp(a, 2));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.finish();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView t = new TextView(a);
        t.setTag("topbar_title");
        t.setText(title);
        // v0.11.1: a header title is ONE line, ellipsised - never
        // word-wrapped into fragments like "Test/ing/Only".
        t.setSingleLine(true);
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTextSize(18f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(INK);
        t.setPadding(dp(a, 6), 0, 0, 0);
        bar.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return bar;
    }

    /** Rounded filled button (a TextView). */
    public static TextView button(Context c, String label, int bgColor) {
        TextView b = new TextView(c);
        b.setText(label);
        b.setTextSize(14f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(ON_ACCENT);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 14), dp(c, 11), dp(c, 14), dp(c, 11));
        b.setBackground(pill(c, bgColor, 0, 14));
        return b;
    }

    /** Small outlined chip. */
    public static TextView chip(Context c, String label, boolean selected) {
        TextView tv = new TextView(c);
        tv.setText(label);
        tv.setTextSize(12f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(selected ? ON_ACCENT : CHIP_INK);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
        tv.setBackground(pill(c, selected ? ACCENT : CHIP_BG,
                selected ? 0 : LINE, 14));
        return tv;
    }

    /** Small section heading. */
    public static TextView section(Context c, String s) {
        TextView tv = new TextView(c);
        tv.setText(s);
        tv.setTextSize(14f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(SECTION);
        tv.setPadding(dp(c, 4), dp(c, 12), dp(c, 4), dp(c, 4));
        return tv;
    }

    /** Centered muted "nothing here yet" text. */
    public static TextView empty(Context c, String s) {
        TextView tv = new TextView(c);
        tv.setText(s);
        tv.setTextSize(14f);
        tv.setTextColor(MUTED);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(c, 24), dp(c, 32), dp(c, 24), dp(c, 32));
        return tv;
    }

    /** Card row: white rounded box with padding, for list items. */
    public static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(pill(c, CARD, LINE, 14));
        l.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
        return l;
    }

    public static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    public static LinearLayout.LayoutParams wrapWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    // ---------------------------------------------------------------- dialogs

    public interface ConfirmCallback {
        void onYes();
    }

    public static void confirm(Context c, String title, String msg, final ConfirmCallback cb) {
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton("Yes", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        cb.onYes();
                    }
                })
                .setNegativeButton("No", null)
                .show();
    }

    public interface InputCallback {
        void onInput(String text);
    }

    /** Single-line text input dialog. */
    public static void input(Context c, String title, String hint, String initial,
                             final InputCallback cb) {
        final EditText et = new EditText(c);
        et.setHint(hint);
        et.setText(initial == null ? "" : initial);
        et.setTextColor(INK);
        et.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(et)
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        cb.onInput(et.getText().toString().trim());
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Password-style input dialog (used for the API key). */
    public static void passwordInput(Context c, String title, String hint, String initial,
                                     final InputCallback cb) {
        final EditText et = new EditText(c);
        et.setHint(hint);
        et.setText(initial == null ? "" : initial);
        et.setTextColor(INK);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        et.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(et)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        cb.onInput(et.getText().toString().trim());
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Multi-line text input dialog (used for skill prompts and memory facts). */
    public static void longInput(Context c, String title, String hint, String initial,
                                 final InputCallback cb) {
        final EditText et = new EditText(c);
        et.setHint(hint);
        et.setText(initial == null ? "" : initial);
        et.setTextColor(INK);
        et.setMinLines(4);
        et.setGravity(Gravity.TOP);
        et.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(et)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        cb.onInput(et.getText().toString().trim());
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public interface ChoiceCallback {
        void onChoice(int index);
    }

    /** Single-choice list dialog. */
    public static void singleChoice(Context c, String title, String[] items, int checked,
                                    final ChoiceCallback cb) {
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setSingleChoiceItems(items, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        d.dismiss();
                        cb.onChoice(which);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public interface MultiChoiceCallback {
        void onPicked(boolean[] checked);
    }

    /** Multi-choice list dialog (OK returns the checked flags). */
    public static void multiChoice(Context c, String title, String[] items,
                                   boolean[] checked, final MultiChoiceCallback cb) {
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setMultiChoiceItems(items, checked,
                        new DialogInterface.OnMultiChoiceClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which, boolean isChecked) {
                                checked[which] = isChecked;
                            }
                        })
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        cb.onPicked(checked);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Scrollable dialog for detailed error reports (model, status, detail). */
    public static void showErrorDialog(final Context c, String title, String detail) {
        TextView tv = new TextView(c);
        tv.setText(detail == null ? "Unknown error" : detail);
        tv.setTextSize(13f);
        tv.setTextColor(INK);
        tv.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        tv.setTextIsSelectable(true);
        android.widget.ScrollView sv = new android.widget.ScrollView(c);
        sv.addView(tv);
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton("OK", null)
                .setNeutralButton("Copy", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        android.content.ClipboardManager cm =
                                (android.content.ClipboardManager) c.getSystemService(
                                        Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(android.content.ClipData.newPlainText(
                                    "Golu error", detail == null ? "" : detail));
                            toast(c, "Error copied");
                        }
                    }
                })
                .show();
    }

    /** Single-line search field used above lists (chats, files, library). */
    public static EditText searchBox(Context c) {
        EditText et = new EditText(c);
        et.setHint("Search...");
        et.setTextSize(14f);
        et.setTextColor(INK);
        et.setHintTextColor(MUTED);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT);
        et.setBackground(pill(c, CARD, LINE, 12));
        et.setPadding(dp(c, 12), dp(c, 9), dp(c, 12), dp(c, 9));
        return et;
    }

    /** Simple scrolling text dialog (used to view library items). */
    public static void showText(Context c, String title, String text) {
        TextView tv = new TextView(c);
        tv.setText(text);
        tv.setTextSize(14f);
        tv.setTextColor(INK);
        tv.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        android.widget.ScrollView sv = new android.widget.ScrollView(c);
        sv.addView(tv);
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton("Close", null)
                .show();
    }

    private Ui() {
    }
}
