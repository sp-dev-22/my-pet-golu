package com.spdev.mypetgolu;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Jarvis-type animated logo (v0.11.0, replacing the 3D avatar).
 *
 * The logo sits centred in the top strip of Chats / Talk. It can be
 * edited from Settings AND by asking in chat: a conservative local
 * Hindi / Hinglish / English parser ({@link #parseLocalEdit}) handles
 * common commands instantly, and the chat model can emit a
 * [[LOGO:{...}]] marker ({@link #extractMarker} /
 * {@link #markerInstruction}) for everything else. Both paths end up
 * in {@link #applyEdit} as a partial JSON edit, e.g.
 * {"color":"blue","style":"orbit"} - only the named fields change.
 *
 * Storage is the shared "golu_study" SharedPreferences. The buddy
 * name and live voice keep their existing keys (buddy_name /
 * live_voice) so prompts, Talk and Backup keep working unchanged;
 * on the first load they are migrated from the old avatar_config
 * JSON when the existing keys were never written.
 */
public class LogoConfig {

    // ------------------------------------------------------------ options

    /** Style keys, in Settings order. Stored in logo_style. */
    public static final String[] STYLE_KEYS = {
            "arc", "orbit", "wave", "particle", "dot"};
    /** Style display names, same order as {@link #STYLE_KEYS}. */
    public static final String[] STYLE_NAMES = {
            "Arc Reactor", "Orbit Rings", "Waveform Orb",
            "Particle Sphere", "Minimal Dot"};

    /** Colour presets (ARGB), in Settings order. */
    public static final int[] COLOR_PRESETS = {
            0xFF2196F3, // Blue
            0xFF00ACC1, // Cyan
            0xFF43A047, // Green
            0xFFFB8C00, // Orange
            0xFFEC407A, // Pink
            0xFF8E24AA, // Purple
            0xFFF9A825, // Gold
            0xFFE53935  // Red
    };
    /** Colour preset names, same order as {@link #COLOR_PRESETS}. */
    public static final String[] COLOR_NAMES = {
            "Blue", "Cyan", "Green", "Orange",
            "Pink", "Purple", "Gold", "Red"};

    /** Day/night keys, in Settings order. Stored in logo_theme. */
    public static final String[] THEME_KEYS = {"auto", "day", "night"};
    /** Day/night display names, same order as {@link #THEME_KEYS}. */
    public static final String[] THEME_NAMES = {"Auto", "Day", "Night"};

    /** Gemini Live prebuilt voices the user can ask for by name. */
    public static final String[] LIVE_VOICES = {
            "Puck", "Charon", "Kore", "Fenrir",
            "Aoede", "Leda", "Orus", "Zephyr"};

    private static final String PREFS = "golu_study";
    private static final String K_ANIMATION = "logo_animation";
    private static final String K_LOGO_ON = "logo_on";
    private static final String K_COLOR = "logo_color";
    private static final String K_STYLE = "logo_style";
    private static final String K_THEME = "logo_theme";
    private static final String K_NAME = "buddy_name";   // existing key
    private static final String K_LIVE_VOICE = "live_voice"; // existing key
    private static final String K_AVATAR_CONFIG = "avatar_config"; // old, read-only

    // -------------------------------------------------------------- fields

    /** Animation on/off. Off = one static frame (battery saver). */
    public boolean animationOn = true;
    /** Logo shown/hidden. Off = the strip draws nothing. */
    public boolean logoOn = true;
    /** Logo colour (ARGB, always opaque). Preset or custom #RRGGBB. */
    public int color = COLOR_PRESETS[0];
    /** One of {@link #STYLE_KEYS}: arc / orbit / wave / particle / dot. */
    public String style = "arc";
    /** Day/night: "auto" (follow the app theme), "day" or "night". */
    public String theme = "auto";
    /** The buddy's display name. Default "Golu". */
    public String name = "Golu";
    /** Gemini Live voice name; "" = auto. */
    public String liveVoice = "";

    public LogoConfig() {
    }

    // --------------------------------------------------------- load / save

    /**
     * Loads the saved logo config. Never returns null; damaged or
     * out-of-range stored values fall back to defaults. Name and live
     * voice migrate from the old avatar_config JSON only when their
     * existing keys were never written, so a name/voice the user
     * later changed (or cleared) is never resurrected from the old
     * avatar config.
     */
    public static LogoConfig load(Context c) {
        LogoConfig cfg = new LogoConfig();
        if (c == null) return cfg;
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        cfg.animationOn = p.getBoolean(K_ANIMATION, true);
        cfg.logoOn = p.getBoolean(K_LOGO_ON, true);
        int col = p.getInt(K_COLOR, COLOR_PRESETS[0]);
        cfg.color = col == 0 ? COLOR_PRESETS[0] : (col | 0xFF000000);
        String st = normStyle(p.getString(K_STYLE, "arc"));
        cfg.style = st == null ? "arc" : st;
        String th = normTheme(p.getString(K_THEME, "auto"));
        cfg.theme = th == null ? "auto" : th;

        boolean hasName = p.contains(K_NAME);
        boolean hasVoice = p.contains(K_LIVE_VOICE);
        String savedName = p.getString(K_NAME, "");
        if (savedName != null && !savedName.trim().isEmpty()) {
            cfg.name = trimName(savedName);
        }
        String savedVoice = p.getString(K_LIVE_VOICE, "");
        String v = normLiveVoice(savedVoice);
        cfg.liveVoice = v == null ? "" : v;

        if (!hasName || !hasVoice) {
            // First run after the avatar era: carry name / voice over.
            String raw = p.getString(K_AVATAR_CONFIG, "");
            if (raw != null && !raw.isEmpty()) {
                try {
                    JSONObject o = new JSONObject(raw);
                    if (!hasName) {
                        String n = o.optString("name", "").trim();
                        if (!n.isEmpty()) cfg.name = trimName(n);
                    }
                    if (!hasVoice) {
                        String av = firstOf(o, "liveVoice", "live_voice", "voice");
                        String nv = normLiveVoice(av);
                        if (nv != null) cfg.liveVoice = nv;
                    }
                } catch (Exception ignored) {
                    // damaged old config: keep defaults / existing keys
                }
            }
        }
        return cfg;
    }

    /** Persists this config (normalising fields first). */
    public void save(Context c) {
        if (c == null) return;
        String st = normStyle(style);
        style = st == null ? "arc" : st;
        String th = normTheme(theme);
        theme = th == null ? "auto" : th;
        color = color == 0 ? COLOR_PRESETS[0] : (color | 0xFF000000);
        name = name == null || name.trim().isEmpty() ? "Golu" : trimName(name);
        String v = normLiveVoice(liveVoice);
        liveVoice = v == null ? "" : v;
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(K_ANIMATION, animationOn)
                .putBoolean(K_LOGO_ON, logoOn)
                .putInt(K_COLOR, color)
                .putString(K_STYLE, style)
                .putString(K_THEME, theme)
                .putString(K_NAME, name)
                .putString(K_LIVE_VOICE, liveVoice)
                .apply();
    }

    /**
     * Is the logo in its night look? "night" / "day" are manual;
     * "auto" follows the app theme via {@link Ui#isNight(Context)}.
     */
    public boolean isNight(Context c) {
        if ("night".equals(theme)) return true;
        if ("day".equals(theme)) return false;
        return c != null && Ui.isNight(c);
    }

    /** Display name for a style key ("arc" -&gt; "Arc Reactor"). */
    public static String styleName(String key) {
        String st = normStyle(key);
        if (st != null) {
            for (int i = 0; i < STYLE_KEYS.length; i++) {
                if (STYLE_KEYS[i].equals(st)) return STYLE_NAMES[i];
            }
        }
        return STYLE_NAMES[0];
    }

    /** Preset name for a colour, or its "#RRGGBB" when custom. */
    public static String colorName(int argb) {
        int opaque = argb | 0xFF000000;
        for (int i = 0; i < COLOR_PRESETS.length; i++) {
            if (COLOR_PRESETS[i] == opaque) return COLOR_NAMES[i];
        }
        return hex(opaque);
    }

    /** One-line description for prompts and Settings summaries. */
    public String describe() {
        return name + " logo: " + (logoOn ? "on" : "hidden")
                + ", " + styleName(style) + " style"
                + ", colour " + colorName(color) + " (" + hex(color) + ")"
                + ", animation " + (animationOn ? "on" : "off")
                + ", day/night " + theme
                + ", live voice " + (liveVoice == null || liveVoice.isEmpty()
                        ? "auto" : liveVoice);
    }

    // -------------------------------------------------------------- editing

    /**
     * Loads, applies a partial edit and saves, in one step (Settings,
     * chat marker, local parse). Returns a short summary of what
     * changed, or "" when nothing valid / nothing different was in
     * the edit. Unknown fields and values are ignored, never fatal.
     *
     * Accepted keys: animation / animationOn (bool or "on"/"off"),
     * logo / logoOn (bool or "on"/"off"/"show"/"hide"),
     * color / colour (preset or Hindi/Hinglish name, or "#RRGGBB"),
     * style (arc/orbit/wave/particle/dot or the display name),
     * theme / dayNight (auto/day/night), name, liveVoice / voice.
     */
    public static String applyEdit(Context c, JSONObject edit) {
        if (c == null || edit == null) return "";
        LogoConfig cfg = load(c);
        List<String> changed = new ArrayList<>();

        Boolean b = optBool(edit, "animation", "animationOn", "logoAnimation");
        if (b != null && b.booleanValue() != cfg.animationOn) {
            cfg.animationOn = b.booleanValue();
            changed.add("animation " + (cfg.animationOn ? "on" : "off"));
        }
        b = optBool(edit, "logo", "logoOn", "showLogo", "visible");
        if (b != null && b.booleanValue() != cfg.logoOn) {
            cfg.logoOn = b.booleanValue();
            changed.add(cfg.logoOn ? "logo shown" : "logo hidden");
        }
        Integer col = optColor(edit, "color", "colour", "logoColor",
                "logo_color", "rang");
        if (col != null && col.intValue() != cfg.color) {
            cfg.color = col.intValue();
            changed.add("logo colour: " + colorName(cfg.color));
        }
        String st = normStyle(firstOf(edit, "style", "logoStyle", "logo_style"));
        if (st != null && !st.equals(cfg.style)) {
            cfg.style = st;
            changed.add("logo style: " + styleName(st));
        }
        String th = normTheme(firstOf(edit, "theme", "dayNight",
                "day_night", "logoTheme", "logo_theme"));
        if (th != null && !th.equals(cfg.theme)) {
            cfg.theme = th;
            changed.add("logo day/night: " + th);
        }
        String n = firstOf(edit, "name", "buddyName", "buddy_name");
        if (n != null && !n.trim().isEmpty()) {
            n = trimName(n);
            if (!n.equals(cfg.name)) {
                cfg.name = n;
                changed.add("name is now " + n);
            }
        }
        String voiceRaw = firstOf(edit, "liveVoice", "live_voice", "voice");
        if (voiceRaw != null) {
            String v = normLiveVoice(voiceRaw);
            if (v != null && !v.equals(cfg.liveVoice)) {
                cfg.liveVoice = v;
                changed.add("live voice: " + (v.isEmpty() ? "auto" : v));
            }
        }

        if (changed.isEmpty()) return "";
        cfg.save(c);
        StringBuilder sb = new StringBuilder();
        for (String s : changed) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(s);
        }
        return sb.toString();
    }

    // ------------------------------------------------- [[LOGO:]] marker

    private static final Pattern MARKER_PATTERN =
            Pattern.compile("\\[\\[LOGO:\\s*(\\{.*?\\})\\s*\\]\\]",
                    Pattern.DOTALL);

    /** What extractMarker found: cleaned text + the merged edit (or null). */
    public static final class MarkerParse {
        public final String cleaned;
        public final JSONObject edit;

        public MarkerParse(String cleaned, JSONObject edit) {
            this.cleaned = cleaned;
            this.edit = edit;
        }
    }

    /**
     * Pulls [[LOGO: {...}]] markers out of a chat reply. Every marker
     * is stripped from the returned text (even a malformed one), so it
     * is never displayed or saved; valid JSON edits are merged.
     */
    public static MarkerParse extractMarker(String reply) {
        if (reply == null) return new MarkerParse("", null);
        JSONObject merged = null;
        Matcher m = MARKER_PATTERN.matcher(reply);
        while (m.find()) {
            try {
                JSONObject o = new JSONObject(m.group(1));
                if (merged == null) merged = new JSONObject();
                java.util.Iterator<String> keys = o.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    merged.put(k, o.get(k));
                }
            } catch (Exception ignored) {
                // malformed marker JSON: still stripped below
            }
        }
        String cleaned = MARKER_PATTERN.matcher(reply).replaceAll("");
        cleaned = cleaned.replaceAll("\\n{3,}", "\n\n").trim();
        return new MarkerParse(cleaned, merged);
    }

    /**
     * The instruction block that teaches the chat model the marker.
     * Append it to non-strict chat prompts (and Talk Live's system
     * instruction, where the same JSON shape can ride a tool call).
     */
    public static String markerInstruction(Context c) {
        return "\n\nLOGO: You have a Jarvis-type animated logo the student "
                + "sees at the top of Chats and Talk. Current logo: "
                + load(c).describe() + ". "
                + "When the student asks you to change the logo, its "
                + "animation, colour, style, day/night look, your name, "
                + "or your live voice (in Hindi, Hinglish or English), "
                + "do it: reply warmly in their language AND add one line "
                + "exactly like [[LOGO:{\"color\":\"blue\","
                + "\"style\":\"orbit\"}]] with ONLY the fields that change. "
                + "Allowed fields and values: "
                + "animation (true|false), logo (true|false, show/hide), "
                + "color (blue|cyan|green|orange|pink|purple|gold|red, "
                + "another colour name, or #RRGGBB), "
                + "style (arc|orbit|wave|particle|dot), "
                + "theme (auto|day|night), "
                + "name (any short name), "
                + "liveVoice (Puck|Charon|Kore|Fenrir|Aoede|Leda|Orus|"
                + "Zephyr|auto). "
                + "Only add the marker when the student actually asks for "
                + "a change to the logo or to you - never for study "
                + "content, and never explain the marker itself.";
    }

    // ------------------------------------------- local natural-language edit

    private static final Pattern HEX_PATTERN =
            Pattern.compile("#([0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{3})\\b");
    private static final Pattern NAME_PATTERN = Pattern.compile(
            "(?:logo|avatar)(?:\\s+ka|\\s+ki)?\\s+(?:naam|name)\\s+(.+?)"
                    + "\\s+(?:kar do|rakh lo|rakho|bana do|set kar do)",
            Pattern.CASE_INSENSITIVE);

    /**
     * Parses a logo command straight from the student's message
     * (Hindi / Hinglish / English), so common edits work instantly
     * and reliably even if the model forgets the marker. Returns a
     * partial edit JSON for {@link #applyEdit}, or null when the
     * message is not a logo command.
     *
     * Conservative on purpose: the message must mention logo /
     * avatar / animation / style / rang / colour / color (or the
     * Devanagari equivalents), and questions ("logo ka rang neela
     * kyun hai?") and negations ("logo neela mat karo") never edit.
     * Examples: "logo neela kar do", "animation band karo",
     * "logo chhupa do", "logo dikhao", "style orbit karo",
     * "night mode logo", "logo ka rang #FF8800".
     */
    public static JSONObject parseLocalEdit(String message) {
        if (message == null) return null;
        String raw = message.trim();
        if (raw.isEmpty() || raw.length() > 300) return null;
        String s = " " + raw.toLowerCase(Locale.ROOT) + " ";

        boolean gate = containsAny(s, "logo", "avatar", "animation",
                "style", "rang", "colour", "color",
                "लोगो", "अवतार", "एनिमेशन", "स्टाइल", "रंग", "कलर");
        if (!gate) return null;

        boolean imperative = containsAny(s, "kar do", "karo", "karna",
                "bana do", "banao", "badal", "change", "make", "set",
                "lagao", "laga do", "chahiye", "please", "dikhao",
                "chhupa", "band", "chalu",
                "कर दो", "करो", "बना दो", "बदल", "चाहिए", "दिखाओ",
                "छुपा", "बंद", "चालू");
        boolean question = raw.contains("?")
                || containsAny(s, "kya", "kyun", "kyon", "kaise", "what",
                        "why", "how", "batao", "samjhao", "explain",
                        "क्या", "क्यों", "कैसे", "बताओ", "समझाओ");
        if (question && !imperative) return null;
        if (containsAny(s, "mat kar", "mat karo", "nahi kar", "nahi karo",
                "don't", "do not", "never",
                "मत कर", "मत करो", "नहीं कर")) {
            return null;
        }

        JSONObject edit = new JSONObject();
        try {
            boolean hasAnimation = containsAny(s, "animation", "एनिमेशन");
            boolean hasLogo = containsAny(s, "logo", "avatar",
                    "लोगो", "अवतार");

            // ---- animation on/off ("animation band karo")
            if (hasAnimation) {
                if (containsAny(s, "band", "off", "roko", "rok do", "stop",
                        "hata", "बंद", "रोको", "हटा")) {
                    edit.put("animation", false);
                } else if (containsAny(s, "chalu", "on", "shuru", "start",
                        "chalao", "चालू", "शुरू", "चलाओ")) {
                    edit.put("animation", true);
                }
            }

            // ---- logo show/hide ("logo chhupa do", "logo dikhao").
            // Plain band/chalu/on/off only counts for the logo itself
            // when animation is not mentioned, so "logo ka animation
            // band karo" never hides the whole logo.
            if (hasLogo) {
                if (containsAny(s, "chhupa", "chhupao", "hide", "gayab",
                        "छुपा", "छुपाओ", "गायब")
                        || (!hasAnimation && containsAny(s, "band", "off",
                                "बंद"))) {
                    edit.put("logo", false);
                } else if (containsAny(s, "dikhao", "dikha do", "show",
                        "wapas", "दिखाओ", "दिखा दो", "वापस")
                        || (!hasAnimation && containsAny(s, "chalu", "on",
                                "चालू"))) {
                    edit.put("logo", true);
                }
            }

            // ---- colour: #hex first, else a named colour
            Matcher hm = HEX_PATTERN.matcher(raw);
            if (hm.find()) {
                Integer col = parseColor("#" + hm.group(1));
                if (col != null) edit.put("color", hex(col.intValue()));
            } else {
                Integer col = findColor(s);
                if (col != null) edit.put("color", hex(col.intValue()));
            }

            // ---- style (longest phrase first)
            String style = null;
            if (containsAny(s, "arc reactor", "reactor", "arc")) {
                style = "arc";
            } else if (containsAny(s, "orbit rings", "orbit ring", "orbit")) {
                style = "orbit";
            } else if (containsAny(s, "waveform orb", "waveform", "wave",
                    "lehar", "लहर")) {
                style = "wave";
            } else if (containsAny(s, "particle sphere", "particle",
                    "particles")) {
                style = "particle";
            } else if (containsAny(s, "minimal dot", "minimal", "dot",
                    "bindu", "बिंदु")) {
                style = "dot";
            }
            if (style != null) edit.put("style", style);

            // ---- day/night theme ("night mode logo", "raat wala logo")
            String theme = null;
            if (containsAny(s, "night", "raat", "रात", "dark mode",
                    "dark theme")) {
                theme = "night";
            } else if (containsAny(s, "day mode", "day theme", "light mode",
                    "light theme", "din wala", "din ka", "दिन वाला")
                    || (containsAny(s, "day", "din", "दिन")
                            && containsAny(s, "mode", "theme", "logo",
                                    "लोगो"))) {
                theme = "day";
            } else if (containsAny(s, "auto", "system")
                    && containsAny(s, "mode", "theme", "logo", "day",
                            "night", "लोगो")) {
                theme = "auto";
            }
            if (theme != null) edit.put("theme", theme);

            // ---- name ("logo ka naam Chintu kar do")
            Matcher nm = NAME_PATTERN.matcher(raw);
            if (nm.find()) {
                String n = nm.group(1).trim().replaceAll("[.!?,]+$", "").trim();
                String[] words = n.split("\\s+");
                if (words.length > 2) n = words[0] + " " + words[1];
                if (!n.isEmpty() && n.length() <= 20) edit.put("name", n);
            }

            // ---- live voice ("logo ki voice Kore kar do")
            if (hasLogo && containsAny(s, "voice", "awaaz", "aawaz",
                    "आवाज़", "आवाज")) {
                for (String voice : LIVE_VOICES) {
                    if (containsWord(s, voice.toLowerCase(Locale.ROOT))) {
                        edit.put("liveVoice", voice);
                        break;
                    }
                }
            }
        } catch (Exception ignored) {
            return null;
        }
        return edit.length() == 0 ? null : edit;
    }

    // ------------------------------------------------------------ colours

    /**
     * Colour names (English + Hinglish + Hindi) -&gt; ARGB. The eight
     * preset colours map to the exact preset values, so describe()
     * can name them back.
     */
    private static final Object[][] COLOR_WORDS = {
            {"blue", COLOR_PRESETS[0]}, {"neela", COLOR_PRESETS[0]},
            {"neeli", COLOR_PRESETS[0]}, {"नीला", COLOR_PRESETS[0]},
            {"नीली", COLOR_PRESETS[0]},
            {"cyan", COLOR_PRESETS[1]}, {"teal", COLOR_PRESETS[1]},
            {"aasmaani", COLOR_PRESETS[1]}, {"आसमानी", COLOR_PRESETS[1]},
            {"sky", COLOR_PRESETS[1]},
            {"green", COLOR_PRESETS[2]}, {"hara", COLOR_PRESETS[2]},
            {"hari", COLOR_PRESETS[2]}, {"हरा", COLOR_PRESETS[2]},
            {"हरी", COLOR_PRESETS[2]},
            {"orange", COLOR_PRESETS[3]}, {"narangi", COLOR_PRESETS[3]},
            {"नारंगी", COLOR_PRESETS[3]}, {"kesariya", COLOR_PRESETS[3]},
            {"केसरिया", COLOR_PRESETS[3]},
            {"pink", COLOR_PRESETS[4]}, {"gulabi", COLOR_PRESETS[4]},
            {"गुलाबी", COLOR_PRESETS[4]},
            {"purple", COLOR_PRESETS[5]}, {"violet", COLOR_PRESETS[5]},
            {"baingani", COLOR_PRESETS[5]}, {"बैंगनी", COLOR_PRESETS[5]},
            {"gold", COLOR_PRESETS[6]}, {"golden", COLOR_PRESETS[6]},
            {"sunehra", COLOR_PRESETS[6]}, {"सुनहरा", COLOR_PRESETS[6]},
            {"red", COLOR_PRESETS[7]}, {"laal", COLOR_PRESETS[7]},
            {"लाल", COLOR_PRESETS[7]},
            {"yellow", 0xFFFFC107}, {"peela", 0xFFFFC107},
            {"peeli", 0xFFFFC107}, {"पीला", 0xFFFFC107},
            {"पीली", 0xFFFFC107},
            {"black", 0xFF263238}, {"kala", 0xFF263238},
            {"kali", 0xFF263238}, {"काला", 0xFF263238},
            {"काली", 0xFF263238},
            {"white", 0xFFFFFFFF}, {"safed", 0xFFFFFFFF},
            {"सफेद", 0xFFFFFFFF},
            {"brown", 0xFF6D4C41}, {"bhoora", 0xFF6D4C41},
            {"भूरा", 0xFF6D4C41},
            {"grey", 0xFF9E9E9E}, {"gray", 0xFF9E9E9E},
            {"navy", 0xFF283593}, {"maroon", 0xFF7B1F2A},
            {"lime", 0xFF9CCC65}, {"coral", 0xFFFF8A65},
            {"mint", 0xFF9FE8C8}, {"lavender", 0xFFC9B6FF},
            {"peach", 0xFFFFC49A}, {"silver", 0xFFD9D9E0},
            {"chandi", 0xFFD9D9E0}, {"rose", 0xFFF48FB1},
            {"indigo", 0xFF9FA8DA}, {"cream", 0xFFF3E0B5},
            {"aqua", 0xFF8EE6E0}
    };

    /**
     * Parses "#RRGGBB" / "#AARRGGBB" / "#RGB" / "RRGGBB" or a colour
     * name (English / Hinglish / Hindi); null when unknown. The
     * result is always opaque.
     */
    public static Integer parseColor(String v) {
        if (v == null) return null;
        String s = v.trim();
        if (s.isEmpty()) return null;
        String hexPart = s.startsWith("#") ? s.substring(1) : s;
        try {
            if (hexPart.matches("[0-9a-fA-F]{3}")) {
                int r = Integer.parseInt(hexPart.substring(0, 1), 16);
                int g = Integer.parseInt(hexPart.substring(1, 2), 16);
                int b = Integer.parseInt(hexPart.substring(2, 3), 16);
                return 0xFF000000 | (r * 17 << 16) | (g * 17 << 8) | (b * 17);
            }
            if (hexPart.matches("[0-9a-fA-F]{6}")) {
                return 0xFF000000 | Integer.parseInt(hexPart, 16);
            }
            if (hexPart.matches("[0-9a-fA-F]{8}")) {
                return 0xFF000000
                        | (int) (Long.parseLong(hexPart, 16) & 0xFFFFFFL);
            }
        } catch (NumberFormatException ignored) {
            return null;
        }
        return findColor(" " + s.toLowerCase(Locale.ROOT) + " ");
    }

    /** "#RRGGBB" (uppercase, alpha dropped). */
    public static String hex(int argb) {
        return String.format(Locale.US, "#%06X", argb & 0xFFFFFF);
    }

    /** First colour named in the text (longest name wins), or null. */
    private static Integer findColor(String text) {
        Integer best = null;
        int bestLen = -1;
        for (Object[] row : COLOR_WORDS) {
            String word = (String) row[0];
            if (word.length() > bestLen && containsWord(text, word)) {
                best = (Integer) row[1];
                bestLen = word.length();
            }
        }
        return best;
    }

    // ------------------------------------------------------------ helpers

    private static String trimName(String n) {
        n = n.trim();
        if (n.length() > 20) n = n.substring(0, 20).trim();
        return n.isEmpty() ? "Golu" : n;
    }

    /** Normalises a style value (key, display name or synonym). */
    private static String normStyle(String v) {
        if (v == null) return null;
        String s = " " + v.toLowerCase(Locale.ROOT).trim() + " ";
        if (containsAny(s, "arc reactor", "reactor", "arc")) return "arc";
        if (containsAny(s, "orbit")) return "orbit";
        if (containsAny(s, "waveform", "wave", "lehar")) return "wave";
        if (containsAny(s, "particle")) return "particle";
        if (containsAny(s, "minimal", "dot", "bindu")) return "dot";
        return null;
    }

    /** Normalises a day/night value (auto/day/night or synonym). */
    private static String normTheme(String v) {
        if (v == null) return null;
        String s = " " + v.toLowerCase(Locale.ROOT).trim() + " ";
        if (containsAny(s, "night", "raat", "dark", "रात")) return "night";
        if (containsAny(s, "day", "din", "light", "दिन")) return "day";
        if (containsAny(s, "auto", "system", "automatic")) return "auto";
        return null;
    }

    /** Canonical live voice name, "" for auto, null when unknown. */
    private static String normLiveVoice(String v) {
        if (v == null) return null;
        String s = v.trim();
        if (s.isEmpty() || s.equalsIgnoreCase("auto")) return "";
        for (String voice : LIVE_VOICES) {
            if (voice.equalsIgnoreCase(s)) return voice;
        }
        return null;
    }

    private static String opt(JSONObject o, String key) {
        if (o == null || !o.has(key) || o.isNull(key)) return null;
        String v = o.optString(key, null);
        return v == null ? null : v.trim();
    }

    private static String firstOf(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = opt(o, k);
            if (v != null && !v.isEmpty()) return v;
        }
        return null;
    }

    /**
     * Boolean from any of the keys: a JSON bool/number, or a string
     * like "on"/"off"/"show"/"hide"/"band"/"chalu". Null when absent
     * or unrecognised.
     */
    private static Boolean optBool(JSONObject o, String... keys) {
        for (String k : keys) {
            if (!o.has(k) || o.isNull(k)) continue;
            Object raw = o.opt(k);
            if (raw instanceof Boolean) return (Boolean) raw;
            if (raw instanceof Number) {
                return ((Number) raw).doubleValue() != 0
                        ? Boolean.TRUE : Boolean.FALSE;
            }
            String s = String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
            if (s.equals("true") || s.equals("on") || s.equals("yes")
                    || s.equals("show") || s.equals("chalu")
                    || s.equals("dikhao")) {
                return Boolean.TRUE;
            }
            if (s.equals("false") || s.equals("off") || s.equals("no")
                    || s.equals("hide") || s.equals("band")
                    || s.equals("chhupa")) {
                return Boolean.FALSE;
            }
        }
        return null;
    }

    /** Colour from any of the keys: a name/#hex string or an ARGB number. */
    private static Integer optColor(JSONObject o, String... keys) {
        for (String k : keys) {
            if (!o.has(k) || o.isNull(k)) continue;
            Object raw = o.opt(k);
            if (raw instanceof Number) {
                int v = ((Number) raw).intValue();
                if (v != 0) return v | 0xFF000000;
                continue;
            }
            Integer col = parseColor(String.valueOf(raw));
            if (col != null) return col;
        }
        return null;
    }

    private static boolean containsAny(String s, String... needles) {
        for (String n : needles) {
            if (containsWord(s, n)) return true;
        }
        return false;
    }

    /**
     * Substring test with word boundaries for plain ASCII words, so
     * "arc" does not match "search", "rang" does not match "range"
     * and "on" does not match "orbit". Phrases and Devanagari
     * needles are matched as plain substrings. The text is expected
     * lowercased and space-padded by the caller.
     */
    private static boolean containsWord(String s, String needle) {
        if (!needle.matches("[a-z0-9]+")) return s.contains(needle);
        int from = 0;
        while (true) {
            int i = s.indexOf(needle, from);
            if (i < 0) return false;
            int end = i + needle.length();
            boolean leftOk = i == 0 || !isWordChar(s.charAt(i - 1));
            boolean rightOk = end >= s.length() || !isWordChar(s.charAt(end));
            if (leftOk && rightOk) return true;
            from = i + 1;
        }
    }

    private static boolean isWordChar(char ch) {
        return (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9');
    }
}
