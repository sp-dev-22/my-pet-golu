package com.spdev.mypetgolu;

/**
 * Tiny in-process record of which screen is in the foreground right now.
 *
 * Activities call {@link #setForeground(String)} from onResume() and
 * {@link #clearForeground(String)} from onPause(), using a short stable
 * screen name such as "chats", "chat" or "talk". Background code (for
 * example ScheduleReceiver.showMessageNotification) can then ask
 * {@link #isForeground(String...)} and skip posting a notification for a
 * message the user is already looking at.
 *
 * This is deliberately process-local only: when the app process is dead
 * or in the background, no screen is foreground, which is exactly when
 * notifications should be shown.
 */
public final class AppState {

    /** Screen name currently in the foreground, or null when none is. */
    public static volatile String foregroundScreen;

    private AppState() {
    }

    /** Marks {@code screen} as the foreground screen (call from onResume). */
    public static void setForeground(String screen) {
        foregroundScreen = screen;
    }

    /**
     * Clears the foreground screen, but only if it is still {@code screen}
     * (call from onPause). The check matters when one activity resumes
     * before the previous one pauses: the older screen must not clear the
     * newer screen's mark.
     */
    public static void clearForeground(String screen) {
        if (screen != null && screen.equals(foregroundScreen)) {
            foregroundScreen = null;
        }
    }

    /**
     * True when the foreground screen is one of {@code screens}
     * (case-insensitive), e.g. isForeground("chats", "chat", "talk").
     */
    public static boolean isForeground(String... screens) {
        String current = foregroundScreen;
        if (current == null || screens == null) return false;
        for (String s : screens) {
            if (s != null && s.equalsIgnoreCase(current)) return true;
        }
        return false;
    }
}
