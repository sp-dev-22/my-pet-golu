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
 * The buddy's 3D avatar appearance (v0.10.0).
 *
 * There is no buddy-settings screen any more: the user edits the avatar
 * by ASKING, in Chats (text) or in Talk Live (voice, via the edit_avatar
 * tool). Both paths end up here as a partial JSON edit, e.g.
 * {"hair_color":"blue","hat":"cap"} - only the named fields change.
 *
 * The config is stored as one JSON string in Prefs (so Backup carries
 * it). On the first run after upgrading, it is migrated once from the
 * old 2D look prefs (palette / gender / outfit / accessory / hat /
 * glasses / clothes colour) so nobody loses their buddy's look.
 */
public final class AvatarConfig {

    // ------------------------------------------------------------ options

    public static final String[] HAIR_STYLES = {
            "short", "spiky", "long", "bun", "curly", "ponytail", "bald"};
    public static final String[] CLOTHES_STYLES = {
            "tshirt", "kurta", "hoodie", "dress", "jacket", "sweater", "saree"};
    public static final String[] HATS = {
            "none", "cap", "sunhat", "beanie", "party", "crown"};
    public static final String[] GLASSES = {
            "none", "round", "square", "sunglasses", "star"};
    public static final String[] ACCESSORIES = {
            "none", "bow", "flower", "starclip", "earmuffs"};

    /** Gemini Live prebuilt voices the user can ask for by name. */
    public static final String[] LIVE_VOICES = {
            "Puck", "Charon", "Kore", "Fenrir", "Aoede", "Leda", "Orus", "Zephyr"};

    // -------------------------------------------------------------- fields

    public String name = "Golu";
    /** "boy" or "girl" - drives the persona and the default live voice. */
    public String presentation = "boy";
    public String hairStyle = "short";
    public int hairColor = 0xFF4E342E;
    /** Skin / fur colour of the buddy's body. */
    public int skinColor = 0xFFFFC94A;
    public String clothesStyle = "tshirt";
    public int clothesColor = 0xFF3D7BE0;
    public String hat = "none";
    public String glasses = "none";
    public String accessory = "none";
    public int backgroundColor = 0xFFFFF3D9;
    /** Gemini Live voice name; "" = auto (by presentation). */
    public String liveVoice = "";

    public boolean isGirl() {
        return "girl".equals(presentation);
    }

    /** The voice Talk Live should use: the picked one, else by presentation. */
    public String effectiveLiveVoice() {
        if (liveVoice != null && !liveVoice.isEmpty()) return liveVoice;
        return isGirl() ? "Kore" : "Puck";
    }

    // --------------------------------------------------------- load / save

    /**
     * Loads the saved avatar, migrating the old 2D look on first run.
     * Never returns null; a damaged stored value falls back to defaults.
     */
    public static AvatarConfig load(Context c) {
        AvatarConfig cfg = new AvatarConfig();
        cfg.name = Prefs.getBuddyName(c);
        String raw = Prefs.getAvatarConfigJson(c);
        if (raw == null || raw.isEmpty()) {
            migrateLegacyLook(c, cfg);
            cfg.liveVoice = Prefs.getLiveVoice(c);
            cfg.save(c);
            return cfg;
        }
        try {
            JSONObject o = new JSONObject(raw);
            cfg.applyJson(o, false);
            String n = o.optString("name", "");
            if (!n.trim().isEmpty()) cfg.name = n.trim();
        } catch (Exception ignored) {
            // damaged value: keep defaults (name already set above)
        }
        if (cfg.liveVoice == null || cfg.liveVoice.isEmpty()) {
            cfg.liveVoice = Prefs.getLiveVoice(c);
        }
        return cfg;
    }

    /** Persists this config (and keeps buddy_name / live_voice in step). */
    public void save(Context c) {
        try {
            JSONObject o = new JSONObject();
            o.put("name", name);
            o.put("presentation", presentation);
            o.put("hair_style", hairStyle);
            o.put("hair_color", hex(hairColor));
            o.put("skin_color", hex(skinColor));
            o.put("clothes_style", clothesStyle);
            o.put("clothes_color", hex(clothesColor));
            o.put("hat", hat);
            o.put("glasses", glasses);
            o.put("accessory", accessory);
            o.put("background_color", hex(backgroundColor));
            o.put("live_voice", liveVoice == null ? "" : liveVoice);
            Prefs.setAvatarConfigJson(c, o.toString());
        } catch (Exception ignored) {
            // org.json only throws for invalid values; these are plain
        }
        Prefs.setBuddyName(c, name);
        Prefs.setLiveVoice(c, liveVoice == null ? "" : liveVoice);
    }

    /**
     * One-time migration from the pre-v0.10.0 2D look prefs. The old
     * keys are read straight from SharedPreferences; they stay on the
     * device harmlessly (an old backup restore can still refill them,
     * and Prefs.restoreSettings drops the new config in that case so
     * this migration runs again from the restored look).
     */
    private static void migrateLegacyLook(Context c, AvatarConfig cfg) {
        SharedPreferences p = c.getSharedPreferences("golu_study", Context.MODE_PRIVATE);
        int palette = p.getInt("palette", 0);
        int gender = p.getInt("gender", 0);
        int outfit = p.getInt("outfit", 0);
        int accessory = p.getInt("accessory", 0);
        int clothesColor = p.getInt("clothes_color", -1);
        int hat = p.getInt("hat", 0);
        int glasses = p.getInt("glasses", 0);

        // old body palettes (body colour of each), same order as before
        int[] bodies = {
                0xFFFFC94A, 0xFFFFB0C4, 0xFF9BD2FF, 0xFF9FE8C8, 0xFFC9B6FF,
                0xFFFFC49A, 0xFFD9D9E0, 0xFFC98B62, 0xFFFFFFFF, 0xFF8EE6E0,
                0xFFFF8A65, 0xFFAED581, 0xFFF48FB1, 0xFF9FA8DA};
        if (palette >= 0 && palette < bodies.length) cfg.skinColor = bodies[palette];

        cfg.presentation = gender == 1 ? "girl" : "boy";
        cfg.hairStyle = gender == 1 ? "long" : "short";

        // old outfit ids: boy None/T-Shirt/Kurta/Hoodie/Dungarees/Night
        // Suit/Jersey/Jacket/Sweater/Blazer/Tracksuit, girl None/Frock/
        // Kurta/Hoodie/Top&Skirt/Night Suit/Jersey/Jacket/Sweater/Gown/Saree
        String[] boyStyles = {"tshirt", "tshirt", "kurta", "hoodie", "tshirt",
                "tshirt", "tshirt", "jacket", "sweater", "jacket", "hoodie"};
        String[] girlStyles = {"dress", "dress", "kurta", "hoodie", "dress",
                "dress", "tshirt", "jacket", "sweater", "dress", "saree"};
        String[] styles = gender == 1 ? girlStyles : boyStyles;
        if (outfit >= 0 && outfit < styles.length) cfg.clothesStyle = styles[outfit];

        int[] clothes = {
                0xFF3D7BE0, 0xFFE91E63, 0xFF2E7D32, 0xFFEF6C00, 0xFF8E24AA,
                0xFFE53935, 0xFF00ACC1, 0xFFFFC107, 0xFF5D4037, 0xFF37474F,
                0xFFFF7043, 0xFF9CCC65, 0xFFF06292, 0xFF283593};
        if (clothesColor >= 0 && clothesColor < clothes.length) {
            cfg.clothesColor = clothes[clothesColor];
        } else if (gender == 1) {
            cfg.clothesColor = 0xFFE91E63;
        }

        String[] hats = {"none", "cap", "sunhat", "beanie", "party", "crown"};
        if (hat >= 0 && hat < hats.length) cfg.hat = hats[hat];
        String[] specs = {"none", "square", "round", "sunglasses", "star"};
        if (glasses >= 0 && glasses < specs.length) cfg.glasses = specs[glasses];
        String[] accs = {"none", "bow", "flower", "starclip", "earmuffs"};
        if (accessory >= 0 && accessory < accs.length) cfg.accessory = accs[accessory];
    }

    // -------------------------------------------------------------- editing

    /**
     * Applies a partial edit (only the fields present change) and
     * returns a short human summary of what changed, or "" when nothing
     * valid was in the edit. Values are normalised: synonyms and
     * Hindi/Hinglish colour names are accepted, colours may also be
     * "#RRGGBB". Unknown fields/values are ignored, never fatal.
     */
    public String applyJson(JSONObject edit, boolean trackChanges) {
        List<String> changed = new ArrayList<>();
        if (edit == null) return "";
        String v;

        v = opt(edit, "name");
        if (v != null && !v.trim().isEmpty()) {
            String n = v.trim();
            if (n.length() > 20) n = n.substring(0, 20).trim();
            if (!n.equals(name)) {
                name = n;
                changed.add("name is now " + n);
            }
        }
        v = normPresentation(opt(edit, "presentation"));
        if (v != null && !v.equals(presentation)) {
            presentation = v;
            // a presentation change also restyles the hair when the edit
            // does not name a hair style itself
            if (opt(edit, "hair_style") == null && opt(edit, "hairStyle") == null) {
                hairStyle = "girl".equals(v) ? "long" : "short";
            }
            changed.add("now a " + v + " buddy");
        }
        v = normChoice(firstOf(edit, "hair_style", "hairStyle"), HAIR_STYLES, HAIR_SYNONYMS);
        if (v != null && !v.equals(hairStyle)) {
            hairStyle = v;
            changed.add("hair style: " + v);
        }
        Integer col = parseColor(firstOf(edit, "hair_color", "hairColor"));
        if (col != null && col != hairColor) {
            hairColor = col;
            changed.add("hair colour changed");
        }
        col = parseColor(firstOf(edit, "skin_color", "skinColor", "body_color", "fur_color"));
        if (col != null && col != skinColor) {
            skinColor = col;
            changed.add("body colour changed");
        }
        v = normChoice(firstOf(edit, "clothes_style", "clothesStyle", "outfit"),
                CLOTHES_STYLES, CLOTHES_SYNONYMS);
        if (v != null && !v.equals(clothesStyle)) {
            clothesStyle = v;
            changed.add("clothes: " + v);
        }
        col = parseColor(firstOf(edit, "clothes_color", "clothesColor"));
        if (col != null && col != clothesColor) {
            clothesColor = col;
            changed.add("clothes colour changed");
        }
        v = normChoice(opt(edit, "hat"), HATS, HAT_SYNONYMS);
        if (v != null && !v.equals(hat)) {
            hat = v;
            changed.add("none".equals(v) ? "hat removed" : "hat: " + v);
        }
        v = normChoice(opt(edit, "glasses"), GLASSES, GLASSES_SYNONYMS);
        if (v != null && !v.equals(glasses)) {
            glasses = v;
            changed.add("none".equals(v) ? "glasses removed" : "glasses: " + v);
        }
        v = normChoice(opt(edit, "accessory"), ACCESSORIES, ACCESSORY_SYNONYMS);
        if (v != null && !v.equals(accessory)) {
            accessory = v;
            changed.add("none".equals(v) ? "accessory removed" : "accessory: " + v);
        }
        col = parseColor(firstOf(edit, "background_color", "backgroundColor", "background"));
        if (col != null && col != backgroundColor) {
            backgroundColor = col;
            changed.add("background colour changed");
        }
        v = normLiveVoice(firstOf(edit, "live_voice", "liveVoice", "voice"));
        if (v != null && !v.equals(liveVoice)) {
            liveVoice = v;
            changed.add("live voice: " + (v.isEmpty() ? "auto" : v));
        }
        if (!trackChanges) return "";
        return join(changed);
    }

    /**
     * Loads, applies and saves an edit in one step (Chats marker, Talk
     * tool). Returns the change summary, "" when nothing changed.
     */
    public static String applyEdit(Context c, JSONObject edit) {
        AvatarConfig cfg = load(c);
        String summary = cfg.applyJson(edit, true);
        if (!summary.isEmpty()) cfg.save(c);
        return summary;
    }

    /** One-line description for prompts ("current avatar: ..."). */
    public String describe() {
        return "name " + name + ", " + presentation + ", hair " + hairStyle
                + " " + hex(hairColor) + ", body " + hex(skinColor)
                + ", clothes " + clothesStyle + " " + hex(clothesColor)
                + ", hat " + hat + ", glasses " + glasses
                + ", accessory " + accessory
                + ", background " + hex(backgroundColor)
                + ", live voice " + effectiveLiveVoice();
    }

    // ------------------------------------------------- [AVATAR:] marker

    private static final Pattern MARKER_PATTERN =
            Pattern.compile("\\[AVATAR:\\s*(\\{[^\\r\\n]*?\\})\\s*\\]");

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
     * Pulls [AVATAR: {...}] markers out of a chat reply. Every marker is
     * stripped from the returned text (even a malformed one), so the
     * marker is never displayed or saved; valid JSON edits are merged.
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
     * Appended to non-strict chat prompts by Skills.effectivePrompt.
     */
    public static String markerInstruction(Context c) {
        return "\n\nAVATAR: You have a 3D avatar the student sees in Chats and Talk. "
                + "Current avatar: " + load(c).describe() + ". "
                + "When the student asks you to change how you look, your name, "
                + "or your live voice (in Hindi, Hinglish or English), do it: "
                + "reply warmly in their language AND add one line exactly like "
                + "[AVATAR: {\"hair_color\":\"blue\",\"hat\":\"cap\"}] with ONLY the "
                + "fields that change. Allowed fields and values: "
                + "name (any short name), presentation (boy|girl), "
                + "hair_style (short|spiky|long|bun|curly|ponytail|bald), "
                + "hair_color, skin_color, clothes_color, background_color "
                + "(a colour name like red/blue/green/pink/purple/orange/black/"
                + "white/brown/golden/teal, or #RRGGBB), "
                + "clothes_style (tshirt|kurta|hoodie|dress|jacket|sweater|saree), "
                + "hat (none|cap|sunhat|beanie|party|crown), "
                + "glasses (none|round|square|sunglasses|star), "
                + "accessory (none|bow|flower|starclip|earmuffs), "
                + "live_voice (Puck|Charon|Kore|Fenrir|Aoede|Leda|Orus|Zephyr). "
                + "Use \"none\" to remove a hat, glasses or accessory. "
                + "Only add the marker when the student actually asks for a "
                + "change to YOU - never for study content, and never explain "
                + "the marker itself.";
    }

    // ------------------------------------------- local natural-language edit

    /**
     * Parses an avatar-edit request straight from the student's message
     * (Hindi / Hinglish / English), so common edits work instantly and
     * reliably even if the model forgets the marker. Returns a partial
     * edit JSON, or null when the message is not an avatar edit.
     *
     * Conservative on purpose: a clause must name an avatar part
     * (hair/clothes/hat/glasses/...) or the avatar itself, so study
     * questions like "neela rang kyun dikhta hai" never restyle Golu.
     */
    public static JSONObject parseLocalEdit(String message) {
        if (message == null) return null;
        String raw = message.trim();
        if (raw.isEmpty() || raw.length() > 300) return null;
        String s = " " + raw.toLowerCase(Locale.ROOT) + " ";

        JSONObject edit = new JSONObject();
        try {
            // ---- name: "tumhara naam Chintu kar do", "rename yourself to X"
            String newName = parseName(raw, s);
            if (newName != null) edit.put("name", newName);

            // ---- presentation
            if (containsAny(s, "ladki ban", "girl ban", "ladki banao", "girl avatar",
                    "लड़की बन", "लड़की बना", "make yourself a girl", "be a girl")) {
                edit.put("presentation", "girl");
            } else if (containsAny(s, "ladka ban", "boy ban", "ladka banao", "boy avatar",
                    "लड़का बन", "लड़का बना", "make yourself a boy", "be a boy")) {
                edit.put("presentation", "boy");
            }

            // ---- clause by clause, so "baal laal aur kapde neele" works.
            // Gated: the message must actually ask for a change (an edit
            // verb, aimed at the buddy or phrased as an imperative), so
            // study questions mentioning clothes/colours never restyle him.
            boolean editVerb = containsAny(s, "kar do", "karo", "bana do", "banao",
                    "badal", "pehna", "laga do", "lagao", "hata", "nikal", "utar",
                    "chahiye", "make", "change", "wear", "put on", "remove",
                    "कर दो", "बना दो", "बदल", "पहना", "लगा", "हटा", "चाहिए");
            boolean aimedAtBuddy = containsAny(s, "tum", "apna", "apne", "tera",
                    "your", "you", "avatar", "buddy", "golu", "तुम", "अपना", "अपने")
                    || containsAny(s, "kar do", "pehnao", "lagao", "hata do",
                    "कर दो", "पहनाओ", "लगाओ", "हटा दो");
            if (editVerb && aimedAtBuddy) {
                String[] clauses = s.split(",|;|\\baur\\b|\\band\\b|और");
                for (String clause : clauses) {
                    parseClause(" " + clause.trim() + " ", edit);
                }
            }

            // ---- whole-message fallbacks that need the full context
            if (!edit.has("hat") && containsAny(s, "topi pehna", "टोपी पहना",
                    "wear a cap", "wear a hat", "cap pehna")) {
                edit.put("hat", "cap");
            }
            if (!edit.has("glasses") && containsAny(s, "chashma pehna", "चश्मा पहना",
                    "wear glasses", "glasses pehna")) {
                edit.put("glasses", "round");
            }
        } catch (Exception ignored) {
            return null;
        }
        return edit.length() == 0 ? null : edit;
    }

    private static void parseClause(String cl, JSONObject edit) throws Exception {
        boolean remove = containsAny(cl, "hata", "nikal", "remove", "utaro", "utar do",
                "हटा", "निकाल", "उतार");
        Integer color = findColor(cl);

        boolean hair = containsAny(cl, "baal", "bal ", "hair", "बाल", "kes ");
        boolean clothes = containsAny(cl, "kapde", "kapda", "clothes", "dress pehna",
                "outfit", "कपड़े", "कपड़ा", "shirt", "kurta", "hoodie", "frock",
                "jacket", "sweater", "saree", "साड़ी", "कुर्ता");
        boolean hat = containsAny(cl, "topi", "hat", "cap", "टोपी", "crown", "taaj",
                "ताज", "beanie", "party hat", "sun hat", "sunhat");
        boolean glasses = containsAny(cl, "chashma", "glasses", "चश्मा", "sunglasses",
                "goggles", "specs");
        boolean accessory = containsAny(cl, "bow", "ribbon", "phool", "flower", "फूल",
                "earmuff", "star clip", "clip laga");
        boolean body = containsAny(cl, "body", "skin", "fur", "shareer", "शरीर",
                "rang badal", "color badal", "colour badal", "avatar", "look badal",
                "look change", "tumhara rang", "apna rang", "रंग बदल");
        boolean background = containsAny(cl, "background", "peechhe ka rang",
                "पीछे का रंग", "bg color", "bg colour");

        if (hair) {
            String style = findChoice(cl, HAIR_SYNONYMS, HAIR_STYLES);
            if (style != null) edit.put("hair_style", style);
            if (containsAny(cl, "ganja", "गंजा", "bald", "baal hata", "बाल हटा")) {
                edit.put("hair_style", "bald");
            }
            if (color != null) edit.put("hair_color", hex(color));
        }
        if (clothes) {
            String style = findChoice(cl, CLOTHES_SYNONYMS, CLOTHES_STYLES);
            if (style != null) edit.put("clothes_style", style);
            if (color != null) edit.put("clothes_color", hex(color));
        }
        if (hat) {
            if (remove) {
                edit.put("hat", "none");
            } else {
                String style = findChoice(cl, HAT_SYNONYMS, HATS);
                edit.put("hat", style != null && !"none".equals(style) ? style : "cap");
            }
        }
        if (glasses) {
            if (remove) {
                edit.put("glasses", "none");
            } else {
                String style = findChoice(cl, GLASSES_SYNONYMS, GLASSES);
                edit.put("glasses",
                        style != null && !"none".equals(style) ? style : "round");
            }
        }
        if (accessory) {
            if (remove) {
                edit.put("accessory", "none");
            } else {
                String style = findChoice(cl, ACCESSORY_SYNONYMS, ACCESSORIES);
                if (style != null && !"none".equals(style)) {
                    edit.put("accessory", style);
                }
            }
        }
        if (background && color != null) {
            edit.put("background_color", hex(color));
        } else if (body && !hair && !clothes && color != null) {
            edit.put("skin_color", hex(color));
        }
    }

    private static String parseName(String raw, String lower) {
        String[] patterns = {
                "(?:tumhara|tumhaara|apna|tera) naam\\s+(.+?)\\s+(?:kar do|rakh lo|rakho|bana do|ho gaya)",
                "naam badal(?:kar| ke| kar)?\\s+(.+?)\\s+(?:kar do|rakh lo|rakho)",
                "rename yourself(?: to)?\\s+(.+)",
                "your name (?:is|should be)\\s+(.+)",
                "change your name to\\s+(.+)",
                "(?:तुम्हारा|अपना) नाम\\s+(.+?)\\s+(?:कर दो|रख लो|रखो)",
                "नाम बदल(?:कर| के)?\\s+(.+?)\\s+(?:कर दो|रख लो|रखो)"
        };
        for (String p : patterns) {
            Matcher m = Pattern.compile(p, Pattern.CASE_INSENSITIVE).matcher(raw);
            if (m.find()) {
                String n = m.group(1).trim();
                n = n.replaceAll("[.!?,]+$", "").trim();
                // keep at most two words - a name, not the rest of a sentence
                String[] words = n.split("\\s+");
                if (words.length > 2) n = words[0] + " " + words[1];
                if (!n.isEmpty() && n.length() <= 20
                        && !containsAny(" " + n.toLowerCase(Locale.ROOT) + " ",
                        " kya ", " hai ", " karo ", " kar ")) {
                    return n;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------ synonyms

    // Each entry: {canonical, synonym, synonym, ...}. Matching is a
    // substring test on the lowercased value/clause, longest first so
    // "sun hat" wins over "hat" and "sunglasses" over "glasses".
    private static final String[][] HAIR_SYNONYMS = {
            {"short", "short", "chhote", "छोटे"},
            {"spiky", "spiky", "spike", "khade baal", "खड़े बाल"},
            {"long", "long", "lambe", "लंबे", "lambi"},
            {"bun", "bun", "juda", "जूड़ा", "joora"},
            {"curly", "curly", "ghunghrale", "घुंघराले", "curls"},
            {"ponytail", "ponytail", "pony tail", "choti", "चोटी"},
            {"bald", "bald", "ganja", "गंजा", "no hair", "baal nahi"}
    };
    private static final String[][] CLOTHES_SYNONYMS = {
            {"tshirt", "tshirt", "t-shirt", "t shirt", "tee"},
            {"kurta", "kurta", "कुर्ता"},
            {"hoodie", "hoodie", "hoody"},
            {"dress", "dress", "frock", "gown"},
            {"jacket", "jacket", "blazer", "coat"},
            {"sweater", "sweater", "jumper"},
            {"saree", "saree", "sari", "साड़ी"}
    };
    private static final String[][] HAT_SYNONYMS = {
            {"cap", "cap", "topi", "टोपी", "hat"},
            {"sunhat", "sunhat", "sun hat", "dhoop wali topi"},
            {"beanie", "beanie", "woolen topi", "ooni topi", "ऊनी टोपी"},
            {"party", "party hat", "party", "birthday hat"},
            {"crown", "crown", "taaj", "ताज", "mukut", "मुकुट"},
            {"none", "none", "no hat", "bina topi"}
    };
    private static final String[][] GLASSES_SYNONYMS = {
            {"sunglasses", "sunglasses", "goggles", "kaala chashma", "काला चश्मा"},
            {"round", "round", "gol chashma", "गोल चश्मा", "gol"},
            {"square", "square", "chaukor", "चौकोर"},
            {"star", "star glasses", "star wala chashma", "taara chashma"},
            {"none", "none", "no glasses", "bina chashma"},
            {"round", "glasses", "chashma", "चश्मा", "specs"}
    };
    private static final String[][] ACCESSORY_SYNONYMS = {
            {"bow", "bow", "ribbon", "dhanush", "धनुष"},
            {"flower", "flower", "phool", "फूल"},
            {"starclip", "starclip", "star clip", "taara clip"},
            {"earmuffs", "earmuffs", "earmuff", "kaan wale", "कान वाले"},
            {"none", "none", "no accessory"}
    };

    /** Colour names (English + Hinglish + Hindi) -> ARGB. */
    private static final Object[][] COLOR_NAMES = {
            {"laal", 0xFFE53935}, {"लाल", 0xFFE53935}, {"red", 0xFFE53935},
            {"neela", 0xFF3D7BE0}, {"neeli", 0xFF3D7BE0}, {"नीला", 0xFF3D7BE0},
            {"नीली", 0xFF3D7BE0}, {"blue", 0xFF3D7BE0},
            {"hara", 0xFF2E7D32}, {"hari", 0xFF2E7D32}, {"हरा", 0xFF2E7D32},
            {"हरी", 0xFF2E7D32}, {"green", 0xFF2E7D32},
            {"peela", 0xFFFFC107}, {"peeli", 0xFFFFC107}, {"पीला", 0xFFFFC107},
            {"पीली", 0xFFFFC107}, {"yellow", 0xFFFFC107},
            {"gulabi", 0xFFF06292}, {"गुलाबी", 0xFFF06292}, {"pink", 0xFFF06292},
            {"baingani", 0xFF8E24AA}, {"बैंगनी", 0xFF8E24AA}, {"purple", 0xFF8E24AA},
            {"violet", 0xFF8E24AA},
            {"narangi", 0xFFEF6C00}, {"नारंगी", 0xFFEF6C00}, {"orange", 0xFFEF6C00},
            {"kesariya", 0xFFEF6C00}, {"केसरिया", 0xFFEF6C00},
            {"kala", 0xFF263238}, {"kali", 0xFF263238}, {"काला", 0xFF263238},
            {"काली", 0xFF263238}, {"black", 0xFF263238},
            {"safed", 0xFFFFFFFF}, {"सफेद", 0xFFFFFFFF}, {"white", 0xFFFFFFFF},
            {"bhoora", 0xFF6D4C41}, {"भूरा", 0xFF6D4C41}, {"brown", 0xFF6D4C41},
            {"sunehra", 0xFFFFC94A}, {"सुनहरा", 0xFFFFC94A}, {"golden", 0xFFFFC94A},
            {"gold", 0xFFFFC94A},
            {"teal", 0xFF00ACC1}, {"aqua", 0xFF8EE6E0},
            {"grey", 0xFF9E9E9E}, {"gray", 0xFF9E9E9E}, {"dhusar", 0xFF9E9E9E},
            {"peach", 0xFFFFC49A}, {"mint", 0xFF9FE8C8}, {"lavender", 0xFFC9B6FF},
            {"coral", 0xFFFF8A65}, {"navy", 0xFF283593}, {"maroon", 0xFF7B1F2A},
            {"cream", 0xFFF3E0B5}, {"silver", 0xFFD9D9E0}, {"chandi", 0xFFD9D9E0},
            {"sky", 0xFF9BD2FF}, {"aasmaani", 0xFF9BD2FF}, {"आसमानी", 0xFF9BD2FF},
            {"lime", 0xFF9CCC65}, {"rose", 0xFFF48FB1}, {"indigo", 0xFF9FA8DA}
    };

    // -------------------------------------------------------------- helpers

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

    private static String normPresentation(String v) {
        if (v == null) return null;
        String s = v.toLowerCase(Locale.ROOT);
        if (containsAny(s, "girl", "ladki", "female", "लड़की")) return "girl";
        if (containsAny(s, "boy", "ladka", "male", "लड़का")) return "boy";
        return null;
    }

    private static String normChoice(String v, String[] allowed, String[][] synonyms) {
        if (v == null) return null;
        String s = " " + v.toLowerCase(Locale.ROOT).trim() + " ";
        for (String a : allowed) {
            if (s.trim().equals(a)) return a;
        }
        return findChoice(s, synonyms, allowed);
    }

    /** Finds the canonical choice named in text, longest synonym first. */
    private static String findChoice(String text, String[][] synonyms, String[] allowed) {
        String best = null;
        int bestLen = -1;
        for (String[] row : synonyms) {
            for (int i = 1; i < row.length; i++) {
                String syn = row[i];
                if (containsWord(text, syn) && syn.length() > bestLen) {
                    best = row[0];
                    bestLen = syn.length();
                }
            }
        }
        if (best != null) return best;
        for (String a : allowed) {
            if (text.contains(a)) return a;
        }
        return null;
    }

    private static String normLiveVoice(String v) {
        if (v == null) return null;
        String s = v.trim();
        if (s.isEmpty() || s.equalsIgnoreCase("auto")) return "";
        for (String voice : LIVE_VOICES) {
            if (voice.equalsIgnoreCase(s)) return voice;
        }
        return null;
    }

    /** Parses "#RRGGBB" / "RRGGBB" or a colour name; null when unknown. */
    public static Integer parseColor(String v) {
        if (v == null) return null;
        String s = v.trim();
        if (s.isEmpty()) return null;
        String hexPart = s.startsWith("#") ? s.substring(1) : s;
        if (hexPart.matches("[0-9a-fA-F]{6}")) {
            try {
                return 0xFF000000 | Integer.parseInt(hexPart, 16);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        if (hexPart.matches("[0-9a-fA-F]{8}")) {
            try {
                return (int) Long.parseLong(hexPart, 16);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return findColor(" " + s.toLowerCase(Locale.ROOT) + " ");
    }

    /** First colour named in the text (longest name wins), or null. */
    private static Integer findColor(String text) {
        Integer best = null;
        int bestLen = -1;
        for (Object[] row : COLOR_NAMES) {
            String name = (String) row[0];
            if (containsWord(text, name) && name.length() > bestLen) {
                best = (Integer) row[1];
                bestLen = name.length();
            }
        }
        return best;
    }

    public static String hex(int argb) {
        return String.format(Locale.US, "#%06X", argb & 0xFFFFFF);
    }

    private static boolean containsAny(String s, String... needles) {
        for (String n : needles) {
            if (containsWord(s, n)) return true;
        }
        return false;
    }

    /**
     * Substring test with word boundaries for plain ASCII words, so
     * "hat" does not match "khatam", "gol" does not match "Golu" and
     * "red" does not match "already". Phrases and Devanagari needles
     * are matched as plain substrings.
     */
    private static boolean containsWord(String s, String needle) {
        if (needle.matches("[a-z0-9]+")) {
            return Pattern.compile("(?<![a-z0-9])" + Pattern.quote(needle)
                    + "(?![a-z0-9])").matcher(s).find();
        }
        return s.contains(needle);
    }

    private static String join(List<String> parts) {
        StringBuilder b = new StringBuilder();
        for (String p : parts) {
            if (b.length() > 0) b.append(", ");
            b.append(p);
        }
        return b.toString();
    }

    private AvatarConfig() {
    }
}
