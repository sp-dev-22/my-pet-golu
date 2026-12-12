package com.spdev.mypetgolu;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Home screen of Golu Study Buddy: the 3D buddy on top, fully visible
 * above the bottom panel, and a bottom panel with the study screens.
 *
 * v0.10.0: the old Buddy look panel, the home banner and the Pomodoro
 * timer are gone. The avatar is edited by ASKING - in Chats or in Talk
 * (Gemini Live) - never from a settings panel here. Home only shows
 * the avatar; tapping him makes him happy.
 */
public class MainActivity extends Activity {

    private JarvisLogoView avatar;
    private TextView status;

    // Night mode / accent this Home instance was built with, so onResume
    // can rebuild it when Settings changed them while Home sat in the
    // back stack (Ui's palette is process-wide, hence per-instance flags).
    private boolean nightAtCreate = false;
    private String themeAtCreate = "";

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        nightAtCreate = Ui.isNight(this);
        themeAtCreate = ThemeWallpaper.globalThemeId(this);
        super.onCreate(savedInstanceState);
        // v0.12.0 status-bar fix: no fullscreen flag (it hid/mismatched
        // the bar); bar matches theme with correct icon contrast.
        Ui.applyStatusBar(this);

        // seed the built-in skills once, off the UI thread (the version
        // flags re-run seeding once on existing installs for new skills
        // and prompt updates; the v0.9.4 flag removes the built-in
        // SP Ai Agent web app from the Library once)
        if (!Prefs.isSkillsSeeded(this) || !Prefs.isSkillsSeededV60(this)
                || !Prefs.isSkillsSeededV70(this) || !Prefs.isSkillsSeededV80(this)
                || !Prefs.isSpAiAgentRemovedV94(this) || !Prefs.isSkillsSeededV92(this)
                || !Prefs.isSkillsSeededV93(this)) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    Skills.seed(new AppDb(MainActivity.this));
                    Prefs.setSkillsSeeded(MainActivity.this);
                    Prefs.setSkillsSeededV60(MainActivity.this);
                    Prefs.setSkillsSeededV70(MainActivity.this);
                    Prefs.setSkillsSeededV80(MainActivity.this);
                    Prefs.setSkillsSeededV92(MainActivity.this);
                    Prefs.setSkillsSeededV93(MainActivity.this);
                    BuiltinWebApps.removeSpAiAgent(MainActivity.this);
                }
            }).start();
        }

        setContentView(buildUi());
        status.setText(Prefs.getBuddyName(this) + " is happy");
        try { ScheduleStore.rescheduleAll(this); } catch (Exception ignored) { }
        try { AutoBackup.schedule(this); } catch (Exception ignored) { }
        try { SystemAlerts.schedule(this); } catch (Exception ignored) { }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Night mode or accent may have changed while this home screen
        // sat in the back stack: rebuild it in the new palette.
        if (avatar != null && (Ui.isNight(this) != nightAtCreate
                || !ThemeWallpaper.globalThemeId(this).equals(themeAtCreate))) {
            recreate();
            return;
        }
        if (avatar != null) {
            avatar.onResume();
            // the avatar may have been edited in Chats/Talk meanwhile
            avatar.refreshFromPrefs();
        }
        if (status != null) status.setText(Prefs.getBuddyName(this));
    }

    @Override
    protected void onPause() {
        if (avatar != null) avatar.onPause();
        super.onPause();
    }

    // -------------------------------------------------------------------- UI

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackground(ThemeWallpaper.isNone(Ui.currentPreset.id) ? new android.graphics.drawable.ColorDrawable(Ui.BG) : ThemeWallpaper.gradient(Ui.currentPreset, Ui.isPaletteNight()));

        // Column: the avatar gets all the space ABOVE the bottom panel,
        // so he is never hidden under the buttons.
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        // v0.11.0: Jarvis logo at the very top, within the top 10%
        // strip, exactly centered; waves use the full width.
        avatar = new JarvisLogoView(this);
        column.addView(avatar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                JarvisLogoView.stripHeightPx(this)));
        TextView homeHint = new TextView(this);
        homeHint.setText(Prefs.getBuddyName(this)
                + " — Talk, Live ya Play, kuch bhi chuno!");
        homeHint.setTextSize(15f);
        homeHint.setTextColor(Ui.MUTED);
        homeHint.setGravity(Gravity.CENTER);
        homeHint.setPadding(dp(16), dp(10), dp(16), dp(10));
        column.addView(homeHint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        column.addView(buildBottomArea(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // status pill
        status = new TextView(this);
        status.setText(Prefs.getBuddyName(this));
        status.setTextSize(14f);
        status.setTextColor(Ui.INK);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(16), dp(8), dp(16), dp(8));
        status.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 20));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        slp.topMargin = JarvisLogoView.stripHeightPx(this) + dp(6);
        root.addView(status, slp);

        return root;
    }

    /** Bottom area holding the navigation grid. */
    private LinearLayout buildBottomArea() {
        LinearLayout area = new LinearLayout(this);
        area.setOrientation(LinearLayout.VERTICAL);
        area.setPadding(dp(10), dp(10), dp(10), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadii(new float[]{dp(22), dp(22), dp(22), dp(22), 0, 0, 0, 0});
        bg.setColor(Ui.PANEL);
        area.setBackground(bg);
        area.addView(buildNavPanel());
        return area;
    }

    private LinearLayout buildNavPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.addView(navButton("Chats", ChatListActivity.class));
        row1.addView(navButton("Talk", TalkActivity.class));
        row1.addView(navButton("Live", ConversationActivity.class));
        panel.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.addView(navButton("Play", PlayActivity.class));
        row2.addView(navButton("Library", LibraryActivity.class));
        row2.addView(navButton("Files", FilesActivity.class));
        panel.addView(row2);

        LinearLayout row3 = new LinearLayout(this);
        row3.setOrientation(LinearLayout.HORIZONTAL);
        row3.addView(navButton("Skills", SkillsActivity.class));
        row3.addView(navButton("Memory", MemoryActivity.class));
        row3.addView(navButton("Themes", ThemesActivity.class));
        panel.addView(row3);

        // v0.12.0: Stats / Doubts / Revision moved Library -> Home;
        // "Review" renamed "Revision" everywhere user-facing.
        LinearLayout row4 = new LinearLayout(this);
        row4.setOrientation(LinearLayout.HORIZONTAL);
        row4.addView(navButton("Revision", ReviewActivity.class));
        row4.addView(navButton("Stats", StatsActivity.class));
        row4.addView(navButton("Doubts", DoubtsActivity.class));
        panel.addView(row4);

        LinearLayout row5 = new LinearLayout(this);
        row5.setOrientation(LinearLayout.HORIZONTAL);
        row5.addView(navButton("Reminders", RemindersActivity.class));
        row5.addView(navButton("Schedules", SchedulesActivity.class));
        row5.addView(navButton("Settings", SettingsActivity.class));
        panel.addView(row5);

        return panel;
    }

    private TextView navButton(String label, final Class<?> target) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(12f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Ui.CHIP_INK);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(4), dp(11), dp(4), dp(11));
        tv.setBackground(Ui.pill(this, Ui.CHIP_BG, Ui.LINE, 14));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, target));
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = dp(5);
        lp.leftMargin = dp(5);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(4);
        tv.setLayoutParams(lp);
        return tv;
    }
}
