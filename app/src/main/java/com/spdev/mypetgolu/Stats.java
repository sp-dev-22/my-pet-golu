package com.spdev.mypetgolu;

import android.content.Context;

/**
 * Study stats (v0.9.5 workstream B), kept in the AppDb settings
 * table so they ride along with the normal backup for free.
 * - streak: consecutive days studied. A day counts when the user
 *   finishes a quiz or sends a chat / Talk message. Stored as the
 *   last studied epoch-day (millis / 86400000, UTC) plus the streak
 *   count: same day = no change, yesterday = +1, anything older = 1.
 * - total quizzes taken, total correct answers, total wrong answers.
 * All counters start at 0; nothing here ever resets them.
 */
public final class Stats {

    private static final String K_QUIZZES = "stat_quizzes";
    private static final String K_CORRECT = "stat_correct";
    private static final String K_WRONG = "stat_wrong";
    private static final String K_LAST_DAY = "stat_last_day";
    private static final String K_STREAK = "stat_streak";

    private static final long DAY_MS = 24L * 60L * 60L * 1000L;

    public static class Data {
        public int streak;
        public int quizzes;
        public int correct;
        public int wrong;

        public int accuracy() {
            int total = correct + wrong;
            return total == 0 ? 0 : Math.round(correct * 100f / total);
        }
    }

    public static Data load(Context c) {
        AppDb db = new AppDb(c);
        Data d = new Data();
        d.streak = parseInt(db.getSetting(K_STREAK, "0"));
        d.quizzes = parseInt(db.getSetting(K_QUIZZES, "0"));
        d.correct = parseInt(db.getSetting(K_CORRECT, "0"));
        d.wrong = parseInt(db.getSetting(K_WRONG, "0"));
        return d;
    }

    /** Called when a native quiz finishes (ReaderActivity, ReviewActivity). */
    public static void recordQuizFinished(Context c, int correct, int wrong) {
        AppDb db = new AppDb(c);
        db.setSetting(K_QUIZZES, String.valueOf(parseInt(db.getSetting(K_QUIZZES, "0")) + 1));
        db.setSetting(K_CORRECT, String.valueOf(parseInt(db.getSetting(K_CORRECT, "0")) + correct));
        db.setSetting(K_WRONG, String.valueOf(parseInt(db.getSetting(K_WRONG, "0")) + wrong));
        recordStudyDay(c);
    }

    /** Called when the user sends a chat or Talk message. */
    public static void recordStudyDay(Context c) {
        AppDb db = new AppDb(c);
        long today = System.currentTimeMillis() / DAY_MS;
        long last = parseLong(db.getSetting(K_LAST_DAY, "-1"));
        if (last == today) return; // already counted today
        int streak = (last == today - 1)
                ? parseInt(db.getSetting(K_STREAK, "0")) + 1 : 1;
        db.setSetting(K_LAST_DAY, String.valueOf(today));
        db.setSetting(K_STREAK, String.valueOf(streak));
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return 0;
        }
    }

    private static long parseLong(String s) {
        try {
            return Long.parseLong(s);
        } catch (Exception e) {
            return -1;
        }
    }

    private Stats() {
    }
}
