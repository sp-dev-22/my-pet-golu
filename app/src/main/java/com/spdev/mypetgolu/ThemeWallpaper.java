package com.spdev.mypetgolu;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;

import org.json.JSONObject;

import java.util.Iterator;

/**
 * Preset colour wallpapers + themes (v0.12.0).
 *
 * One catalogue serves both: a global theme (Home > Themes), a
 * per-screen wallpaper (Talk / Live / Play / new-chat default, also
 * set from Themes) and a per-chat wallpaper (palette button in that
 * chat's header). Following the SP Launcher logic, the whole colour
 * scheme of a place is derived from its wallpaper's seed colour
 * (tonal palette roles: background, surface, card, ink, accent...);
 * no wallpaper = the neutral warm Golu palette.
 *
 * Presets are pure colours/gradients - no image assets, so they stay
 * light on Android 12 Go. Choices live in the "golu_study" prefs and
 * are included in backups via Prefs.exportSettings.
 */
public final class ThemeWallpaper {

    public static final class Preset {
        public final String id;
        public final String name;
        /** Gradient ends shown as the wallpaper background. */
        public final int start;
        public final int end;
        /** Seed colour the palette is derived from. */
        public final int seed;
        /** True for presets that are dark by design. */
        public final boolean dark;

        Preset(String id, String name, int start, int end, int seed, boolean dark) {
            this.id = id;
            this.name = name;
            this.start = start;
            this.end = end;
            this.seed = seed;
            this.dark = dark;
        }
    }

    public static final String NONE = "none";

    public static final Preset[] PRESETS = {
            new Preset(NONE, "Neutral (no wallpaper)",
                    0xFFFFF3D9, 0xFFFFE8C2, 0xFFEF6C00, false),
            new Preset("warm_cream", "Warm Cream",
                    0xFFFFF6E0, 0xFFFFD9A0, 0xFFEF6C00, false),
            new Preset("ocean", "Ocean Blue",
                    0xFFE3F2FD, 0xFF90CAF9, 0xFF1565C0, false),
            new Preset("forest", "Forest Green",
                    0xFFE8F5E9, 0xFFA5D6A7, 0xFF2E7D32, false),
            new Preset("sunset", "Sunset",
                    0xFFFFF3E0, 0xFFFFAB91, 0xFFE64A19, false),
            new Preset("lavender", "Lavender",
                    0xFFF3E5F5, 0xFFCE93D8, 0xFF7B1FA2, false),
            new Preset("rose", "Rose Pink",
                    0xFFFCE4EC, 0xFFF48FB1, 0xFFC2185B, false),
            new Preset("sky_mint", "Sky Mint",
                    0xFFE0F7FA, 0xFF80DEEA, 0xFF00838F, false),
            new Preset("lemon", "Lemon",
                    0xFFFFFDE7, 0xFFFFF59D, 0xFFF9A825, false),
            new Preset("midnight", "Midnight",
                    0xFF10182E, 0xFF1D2B4F, 0xFF64B5F6, true),
            new Preset("deep_forest", "Deep Forest",
                    0xFF0E2118, 0xFF1B3A2A, 0xFF81C784, true),
            new Preset("plum_night", "Plum Night",
                    0xFF21102E, 0xFF3A1C4F, 0xFFBA68C8, true),
            new Preset("charcoal", "Charcoal",
                    0xFF161616, 0xFF2B2B2B, 0xFFFFB74D, true),
            new Preset("warm_dark", "Warm Dark",
                    0xFF241A12, 0xFF3A2A1B, 0xFFFF9E40, true),
    };

    // Pref keys (same file as Prefs; backed up there).
    public static final String K_THEME = "theme_preset";
    public static final String K_WP_TALK = "wallpaper_talk";
    public static final String K_WP_LIVE = "wallpaper_live";
    public static final String K_WP_PLAY = "wallpaper_play";
    public static final String K_WP_CHAT_DEFAULT = "wallpaper_chat_default";
    public static final String K_WP_CHATS = "wallpaper_chats";

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("golu_study", Context.MODE_PRIVATE);
    }

    public static Preset byId(String id) {
        if (id != null) {
            for (Preset p : PRESETS) if (p.id.equals(id)) return p;
        }
        return PRESETS[0];
    }

    public static boolean isNone(String id) {
        return id == null || id.isEmpty() || NONE.equals(id);
    }

    /**
     * The global theme preset id. Migration: installs that had picked
     * an accent colour (picker removed in v0.12.0) start on the
     * matching theme so their look does not jump.
     */
    public static String globalThemeId(Context c) {
        String id = sp(c).getString(K_THEME, "");
        if (id != null && !id.isEmpty()) return id;
        int accent = Prefs.getAccentIndex(c);
        String[] map = {NONE, "forest", "ocean", "lavender"};
        return accent >= 0 && accent < map.length ? map[accent] : NONE;
    }

    public static void setGlobalTheme(Context c, String id) {
        sp(c).edit().putString(K_THEME, id == null ? NONE : id).apply();
    }

    /** Screen wallpaper id for "talk" / "live" / "play" / "chat_default" ("" = follow theme). */
    public static String screenWallpaperId(Context c, String screen) {
        String key = keyForScreen(screen);
        if (key == null) return "";
        String id = sp(c).getString(key, "");
        return id == null ? "" : id;
    }

    public static void setScreenWallpaper(Context c, String screen, String id) {
        String key = keyForScreen(screen);
        if (key == null) return;
        sp(c).edit().putString(key, id == null ? "" : id).apply();
    }

    private static String keyForScreen(String screen) {
        if ("talk".equals(screen)) return K_WP_TALK;
        if ("live".equals(screen)) return K_WP_LIVE;
        if ("play".equals(screen)) return K_WP_PLAY;
        if ("chat_default".equals(screen)) return K_WP_CHAT_DEFAULT;
        return null;
    }

    /** Per-chat wallpaper id ("" = follow new-chat default / theme). */
    public static String chatWallpaperId(Context c, long chatId) {
        try {
            JSONObject o = new JSONObject(sp(c).getString(K_WP_CHATS, "{}"));
            return o.optString(String.valueOf(chatId), "");
        } catch (Exception e) {
            return "";
        }
    }

    public static void setChatWallpaper(Context c, long chatId, String id) {
        try {
            JSONObject o = new JSONObject(sp(c).getString(K_WP_CHATS, "{}"));
            if (id == null || id.isEmpty()) o.remove(String.valueOf(chatId));
            else o.put(String.valueOf(chatId), id);
            sp(c).edit().putString(K_WP_CHATS, o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** Drops wallpaper entries for chats that no longer exist (backup restore safety). */
    public static void pruneChatWallpapers(Context c, java.util.Set<Long> liveChatIds) {
        try {
            JSONObject o = new JSONObject(sp(c).getString(K_WP_CHATS, "{}"));
            Iterator<String> it = o.keys();
            boolean changed = false;
            while (it.hasNext()) {
                String k = it.next();
                long id;
                try {
                    id = Long.parseLong(k);
                } catch (NumberFormatException e) {
                    id = -1;
                }
                if (!liveChatIds.contains(id)) {
                    it.remove();
                    changed = true;
                }
            }
            if (changed) sp(c).edit().putString(K_WP_CHATS, o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** Effective preset for a screen: its wallpaper, else the global theme. */
    public static Preset presetForScreen(Context c, String screen) {
        String id = screenWallpaperId(c, screen);
        if (!id.isEmpty()) return byId(id);
        return byId(globalThemeId(c));
    }

    /** Effective preset for one chat: chat wallpaper, else new-chat default, else theme. */
    public static Preset presetForChat(Context c, long chatId) {
        String id = chatWallpaperId(c, chatId);
        if (!id.isEmpty()) return byId(id);
        id = screenWallpaperId(c, "chat_default");
        if (!id.isEmpty()) return byId(id);
        return byId(globalThemeId(c));
    }

    /** Gradient drawable for a preset wallpaper background. */
    public static GradientDrawable gradient(Preset p, boolean night) {
        int s = p.start;
        int e = p.end;
        if (night && !p.dark) {
            // A light wallpaper in night mode: darken the same hues so
            // the screen stays a night screen (SP Launcher-style role
            // derivation keeps the wallpaper identity, flips lightness).
            s = tone(p.seed, 0.10f, 0.35f);
            e = tone(p.seed, 0.16f, 0.40f);
        }
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{s, e});
        g.setShape(GradientDrawable.RECTANGLE);
        return g;
    }

    /**
     * A tonal colour from a seed: same hue, given HSL lightness and
     * saturation scale. This is the core of the wallpaper-derived
     * scheme (like SP Launcher deriving Material roles from the
     * wallpaper colours).
     */
    public static int tone(int seed, float lightness, float satScale) {
        float[] hsl = new float[3];
        Color.colorToHSV(seed, hsl);
        float h = hsl[0];
        float s = Math.min(1f, hsl[1] * satScale);
        float l = Math.max(0f, Math.min(1f, lightness));
        // HSL -> HSV conversion for Color.HSVToColor
        float v = l + s * Math.min(l, 1f - l);
        float sv = v == 0f ? 0f : 2f * (1f - l / v);
        return Color.HSVToColor(new float[]{h, Math.max(0f, Math.min(1f, sv)), v});
    }

    /** Relative luminance 0..1 (for status-bar icon contrast). */
    public static double luminance(int color) {
        double r = Color.red(color) / 255.0;
        double g = Color.green(color) / 255.0;
        double b = Color.blue(color) / 255.0;
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private ThemeWallpaper() {
    }
}
