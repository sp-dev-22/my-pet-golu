package com.spdev.mypetgolu;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * All user settings, stored in SharedPreferences ("golu_study").
 * The Gemini API key lives here only - it is never written into code,
 * resources or the repository.
 */
public final class Prefs {

    private static final String NAME = "golu_study";

    /** Current preset models (v0.6.0). Old presets were removed (see OLD_PRESETS). */
    public static final String[] DEFAULT_MODELS = {
            "gemini-3.5-flash-lite",
            "gemini-3.6-flash",
            "gemini-3.8-flash"
    };

    /** Presets from v3.0, dropped in v3.1 - migrated away on existing installs. */
    private static final String[] OLD_PRESETS = {
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite",
            "gemini-3.5-flash"
    };

    private static final String K_MODELS_MIGRATED = "models_migrated_v31";
    private static final String K_SKILLS_SEEDED = "skills_seeded";
    private static final String K_SKILLS_SEEDED_V60 = "skills_seeded_v60";
    private static final String K_SKILLS_SEEDED_V70 = "skills_seeded_v70";
    private static final String K_SKILLS_SEEDED_V80 = "skills_seeded_v80";
    private static final String K_WEBAPP_SEEDED_V90 = "webapp_seeded_v90";
    private static final String K_SKILLS_SEEDED_V92 = "skills_seeded_v92";
    private static final String K_SKILLS_SEEDED_V93 = "skills_seeded_v93";
    private static final String K_SP_AI_AGENT_REMOVED_V94 = "sp_ai_agent_removed_v94";

    private static final String K_API_KEY = "api_key";
    private static final String K_API_KEYS = "api_keys";
    private static final String K_API_KEY_DEFAULT = "api_key_default_id";
    private static final String K_MODEL_AGENT = "model_agent";
    private static final String K_MODEL_CONVO = "model_convo";
    private static final String K_MODEL_BG = "model_bg";
    private static final String K_MODELS_SAVED = "models_saved";
    private static final String K_TTS_LANG = "tts_lang";
    private static final String K_STT_LANG = "stt_lang";
    private static final String K_TTS_VOICE = "tts_voice";
    private static final String K_TTS_RATE = "tts_rate";
    private static final String K_TTS_PITCH = "tts_pitch";
    private static final String K_MEMORY_ON = "memory_enabled";
    private static final String K_CONV_MIC = "conv_mic";
    private static final String K_CONV_TTS = "conv_tts";
    private static final String K_CONV_STT = "conv_stt";
    private static final String K_REMINDER_ON = "reminder_on";
    private static final String K_REMINDER_HOUR = "reminder_hour";
    private static final String K_REMINDER_MIN = "reminder_min";
    private static final String K_CUSTOM_REMINDERS = "custom_reminders";
    private static final String K_LOOK_PALETTE = "palette";
    private static final String K_LOOK_GENDER = "gender";
    private static final String K_LOOK_OUTFIT = "outfit";
    private static final String K_LOOK_ACCESSORY = "accessory";
    private static final String K_LOOK_CLOTHES_COLOR = "clothes_color";
    private static final String K_LOOK_HAT = "hat";
    private static final String K_LOOK_GLASSES = "glasses";
    private static final String K_LOOK_MIGRATED_V80 = "look_migrated_v80";
    private static final String K_WEBAPP_SHARE = "webapp_share";
    private static final String K_BUDDY_NAME = "buddy_name";
    private static final String K_NIGHT_MODE = "night_mode";
    private static final String K_TALK_TYPE = "talk_type";
    private static final String K_BANNER_TEXT = "banner_text";
    private static final String K_BANNER_EMOJI = "banner_emoji";
    private static final String K_BANNER_COLOR = "banner_color";
    private static final String K_ACCENT = "accent";

    /** Night mode: light theme (the default, preserves the current look). */
    public static final int NIGHT_LIGHT = 0;
    /** Night mode: warm dark theme. */
    public static final int NIGHT_DARK = 1;
    /** Night mode: follow the phone's own dark mode setting. */
    public static final int NIGHT_SYSTEM = 2;

    /** Web app results: ask the user each time (the default, for everyone). */
    public static final int SHARE_ASK = 0;
    /** Web app results: always share with Golu without asking. */
    public static final int SHARE_ALWAYS = 1;
    /** Web app results: never share; keep the result on the device only. */
    public static final int SHARE_NEVER = 2;

    // ------------------------------------------------- talk mode (v0.9.5 C)
    /** Talk mode: normal free chat (the pre-v0.9.5 behaviour). */
    public static final int TALK_NORMAL = 0;
    /** Talk mode: Riya quizzes the user, one MCQ at a time, score at the end. */
    public static final int TALK_QUIZ = 1;
    /** Talk mode: Riya asks questions one by one and gives feedback per answer. */
    public static final int TALK_QA = 2;

    // ------------------------------------------- accent colour (v0.9.5 C)
    /** Accent colour names, in the same order as Ui's accent tables. */
    public static final String[] ACCENT_NAMES = {"Orange", "Green", "Blue", "Purple"};

    // -------------------------------------------- home banner (v0.9.5 C)
    /** Banner background colours (shown on Home). */
    public static final int[] BANNER_COLORS = {
            0xFFEF6C00, 0xFF2E7D32, 0xFF1565C0, 0xFF7B1FA2, 0xFFC2185B
    };
    /** Banner colour names, in the same order as BANNER_COLORS. */
    public static final String[] BANNER_COLOR_NAMES = {
            "Orange", "Green", "Blue", "Purple", "Pink"
    };

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    // -------------------------------------------------------------- API key

    /**
     * One Gemini API key in the multi-key list (v0.9.5). id is a stable
     * opaque id ("key_default" for the migrated single key, "k<millis>"
     * for keys added later); chats store the id, never the key itself.
     */
    public static class ApiKey {
        public String id;
        public String label;
        public String key;

        public ApiKey(String id, String label, String key) {
            this.id = id;
            this.label = label;
            this.key = key;
        }
    }

    /**
     * The default key's value (what Talk, the helpers and chats without
     * their own pick use). Kept in step with the key list: it is always
     * the default entry's key, so the old single-key callers keep
     * working unchanged.
     */
    public static String getApiKey(Context c) {
        return sp(c).getString(K_API_KEY, "");
    }

    /**
     * Sets the DEFAULT key's value (Settings "Enter key"). The default
     * list entry is updated to match; clearing it removes the default
     * entry, and the next key (if any) becomes the default.
     */
    public static void setApiKey(Context c, String key) {
        key = key == null ? "" : key.trim();
        sp(c).edit().putString(K_API_KEY, key).apply();
        if (key.isEmpty()) {
            String defId = getDefaultApiKeyId(c);
            if (defId != null && !defId.isEmpty()) removeApiKey(c, defId);
            return;
        }
        List<ApiKey> keys = getApiKeys(c); // migrates the stored key into the list once
        String defId = getDefaultApiKeyId(c);
        boolean found = false;
        for (ApiKey k : keys) {
            if (k.id.equals(defId)) {
                k.key = key;
                found = true;
            }
        }
        if (!found && keys.size() > 1) {
            // stale default id: point it at the first key
            setDefaultApiKeyId(c, keys.get(0).id);
        }
        saveApiKeys(c, keys);
    }

    public static boolean hasApiKey(Context c) {
        String k = getApiKey(c);
        return k != null && !k.trim().isEmpty();
    }

    /**
     * All API keys, in the order added. The first time this runs on an
     * install that only has the old single key, that key is migrated
     * into the list once as the "Default" entry (and stays the default),
     * so nothing is lost and no key is ever duplicated.
     */
    public static List<ApiKey> getApiKeys(Context c) {
        List<ApiKey> out = new ArrayList<>();
        String raw = sp(c).getString(K_API_KEYS, "");
        if (raw != null && !raw.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String id = o.optString("id", "").trim();
                    String label = o.optString("label", "").trim();
                    String key = o.optString("key", "");
                    if (id.isEmpty() || key == null || key.trim().isEmpty()) continue;
                    if (label.isEmpty()) label = "Key " + (out.size() + 1);
                    out.add(new ApiKey(id, label, key.trim()));
                }
            } catch (Exception ignored) {
                // a hand-edited or damaged value: fall through to migration
            }
        }
        if (out.isEmpty()) {
            String single = sp(c).getString(K_API_KEY, "");
            if (single != null && !single.trim().isEmpty()) {
                ApiKey first = new ApiKey("key_default", "Default", single.trim());
                out.add(first);
                saveApiKeys(c, out);
                sp(c).edit().putString(K_API_KEY_DEFAULT, first.id).apply();
            }
        }
        return out;
    }

    /** The id of the default key ("" when no key exists). */
    public static String getDefaultApiKeyId(Context c) {
        String id = sp(c).getString(K_API_KEY_DEFAULT, "");
        if (id == null || id.isEmpty()) {
            List<ApiKey> keys = getApiKeys(c);
            return keys.isEmpty() ? "" : keys.get(0).id;
        }
        return id;
    }

    /**
     * Makes this key the default (and syncs the single-key pref to its
     * value, so Talk and the helpers use it). No-op for an unknown id.
     */
    public static void setDefaultApiKeyId(Context c, String id) {
        String key = getApiKeyById(c, id);
        if (key == null) return;
        sp(c).edit().putString(K_API_KEY_DEFAULT, id).putString(K_API_KEY, key).apply();
    }

    /** The key value for an id, or null when the id is unknown. */
    public static String getApiKeyById(Context c, String id) {
        if (id == null) return null;
        for (ApiKey k : getApiKeys(c)) {
            if (k.id.equals(id)) return k.key;
        }
        return null;
    }

    /** Adds a key (first key added becomes the default). Returns the new entry. */
    public static ApiKey addApiKey(Context c, String label, String key) {
        if (key == null) key = "";
        key = key.trim();
        if (key.isEmpty()) return null;
        List<ApiKey> keys = getApiKeys(c);
        if (label == null) label = "";
        label = label.trim();
        if (label.isEmpty()) label = "Key " + (keys.size() + 1);
        ApiKey added = new ApiKey("k" + System.currentTimeMillis(), label, key);
        keys.add(added);
        saveApiKeys(c, keys);
        if (keys.size() == 1) setDefaultApiKeyId(c, added.id);
        return added;
    }

    /**
     * Removes a key. Removing the default promotes the first remaining
     * key to default (and syncs the single-key pref); removing the last
     * key clears the single-key pref too.
     */
    public static void removeApiKey(Context c, String id) {
        if (id == null) return;
        List<ApiKey> keys = getApiKeys(c);
        boolean wasDefault = id.equals(getDefaultApiKeyId(c));
        boolean changed = false;
        for (int i = keys.size() - 1; i >= 0; i--) {
            if (keys.get(i).id.equals(id)) {
                keys.remove(i);
                changed = true;
            }
        }
        if (!changed) return;
        saveApiKeys(c, keys);
        if (wasDefault) {
            if (keys.isEmpty()) {
                sp(c).edit().putString(K_API_KEY, "")
                        .putString(K_API_KEY_DEFAULT, "").apply();
            } else {
                setDefaultApiKeyId(c, keys.get(0).id);
            }
        }
    }

    /** "****abcd" - the last 4 chars of a key, for display (never the full key). */
    public static String maskKey(String key) {
        if (key == null) return "****";
        String k = key.trim();
        if (k.length() <= 4) return "****";
        return "****" + k.substring(k.length() - 4);
    }

    private static void saveApiKeys(Context c, List<ApiKey> keys) {
        JSONArray arr = new JSONArray();
        for (ApiKey k : keys) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", k.id);
                o.put("label", k.label);
                o.put("key", k.key);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        sp(c).edit().putString(K_API_KEYS, arr.toString()).apply();
    }

    // ----------------------------------------------------------------- models

    /**
     * One-time migration (v3.1): drops the old v3.0 presets from the saved
     * list, makes sure the three new presets are present, keeps any other
     * user-added models, and remaps the four model slots off old presets.
     * Fresh installs are seeded with DEFAULT_MODELS once.
     */
    private static void migrateModelsIfNeeded(Context c) {
        SharedPreferences p = sp(c);
        if (p.getBoolean(K_MODELS_MIGRATED, false)) return;
        LinkedHashSet<String> saved = new LinkedHashSet<>();
        String raw = p.getString(K_MODELS_SAVED, null);
        if (raw != null) {
            for (String s : raw.split("\n")) {
                s = s.trim();
                if (!s.isEmpty()) saved.add(s);
            }
        }
        for (String old : OLD_PRESETS) saved.remove(old);
        for (String def : DEFAULT_MODELS) saved.add(def);
        if (saved.isEmpty()) saved.addAll(Arrays.asList(DEFAULT_MODELS));
        saveModels(c, saved);
        remapSlot(c, K_MODEL_AGENT);
        remapSlot(c, K_MODEL_CONVO);
        remapSlot(c, K_MODEL_BG);
        p.edit().putBoolean(K_MODELS_MIGRATED, true).apply();
    }

    /** Maps an old v3.0 preset to its v3.1 replacement (or returns it unchanged). */
    public static String mapOldModel(String model) {
        if ("gemini-2.5-flash".equals(model) || "gemini-3.5-flash".equals(model)) {
            return "gemini-3.6-flash";
        }
        if ("gemini-2.5-flash-lite".equals(model)) return "gemini-3.5-flash-lite";
        return model;
    }

    private static void remapSlot(Context c, String key) {
        String v = sp(c).getString(key, null);
        if (v != null && !mapOldModel(v).equals(v)) {
            sp(c).edit().putString(key, mapOldModel(v)).apply();
        }
    }

    /**
     * Saved model names. The defaults are seeded ONCE (first run / migration);
     * after that the stored list is the truth, so deleting a model in
     * Settings really deletes it.
     */
    public static List<String> getSavedModels(Context c) {
        migrateModelsIfNeeded(c);
        String raw = sp(c).getString(K_MODELS_SAVED, null);
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (raw != null) {
            for (String s : raw.split("\n")) {
                s = s.trim();
                if (!s.isEmpty()) out.add(s);
            }
        }
        if (out.isEmpty()) out.addAll(Arrays.asList(DEFAULT_MODELS));
        return new ArrayList<>(out);
    }

    public static void addSavedModel(Context c, String model) {
        if (model == null) return;
        model = model.trim();
        if (model.isEmpty()) return;
        LinkedHashSet<String> all = new LinkedHashSet<>(getSavedModels(c));
        all.add(model);
        saveModels(c, all);
    }

    public static void removeSavedModel(Context c, String model) {
        LinkedHashSet<String> all = new LinkedHashSet<>(getSavedModels(c));
        all.remove(model);
        if (all.isEmpty()) all.add(DEFAULT_MODELS[0]);
        saveModels(c, all);
    }

    private static void saveModels(Context c, java.util.Collection<String> models) {
        StringBuilder b = new StringBuilder();
        for (String m : models) {
            if (b.length() > 0) b.append('\n');
            b.append(m);
        }
        sp(c).edit().putString(K_MODELS_SAVED, b.toString()).apply();
    }

    public static String getAgentModel(Context c) {
        migrateModelsIfNeeded(c);
        return mapOldModel(sp(c).getString(K_MODEL_AGENT, "gemini-3.6-flash"));
    }

    public static void setAgentModel(Context c, String m) {
        sp(c).edit().putString(K_MODEL_AGENT, m).apply();
    }

    public static String getConversationModel(Context c) {
        migrateModelsIfNeeded(c);
        return mapOldModel(sp(c).getString(K_MODEL_CONVO, "gemini-3.5-flash-lite"));
    }

    public static void setConversationModel(Context c, String m) {
        sp(c).edit().putString(K_MODEL_CONVO, m).apply();
    }

    public static String getBackgroundModel(Context c) {
        migrateModelsIfNeeded(c);
        return mapOldModel(sp(c).getString(K_MODEL_BG, "gemini-3.5-flash-lite"));
    }

    public static void setBackgroundModel(Context c, String m) {
        sp(c).edit().putString(K_MODEL_BG, m).apply();
    }

    // ------------------------------------------------------------- languages

    /** "hi" or "en" */
    public static String getTtsLang(Context c) {
        return sp(c).getString(K_TTS_LANG, "hi");
    }

    public static void setTtsLang(Context c, String lang) {
        sp(c).edit().putString(K_TTS_LANG, lang).apply();
    }

    /** "hi" or "en" */
    public static String getSttLang(Context c) {
        return sp(c).getString(K_STT_LANG, "hi");
    }

    public static void setSttLang(Context c, String lang) {
        sp(c).edit().putString(K_STT_LANG, lang).apply();
    }

    public static Locale getTtsLocale(Context c) {
        return "en".equals(getTtsLang(c)) ? Locale.US : new Locale("hi", "IN");
    }

    public static String getSttTag(Context c) {
        return "en".equals(getSttLang(c)) ? "en-IN" : "hi-IN";
    }

    // ------------------------------------------------------- voice choice (v0.9.4)

    /**
     * Manually picked TTS voice name (the Voice.getName() string, e.g.
     * "hi-in-x-hia-local"). "" = no manual pick: the voice is picked
     * automatically by gender (see GoluVoice.applyGenderVoice). A manual
     * pick wins over the auto-pick until the user resets it in Settings.
     */
    public static String getTtsVoiceName(Context c) {
        String v = sp(c).getString(K_TTS_VOICE, "");
        return v == null ? "" : v;
    }

    public static void setTtsVoiceName(Context c, String name) {
        sp(c).edit().putString(K_TTS_VOICE, name == null ? "" : name).apply();
    }

    /** Speech rate, 0.5-2.0. Default 0.95 - the rate used before v0.9.4. */
    public static float getTtsRate(Context c) {
        float r = sp(c).getFloat(K_TTS_RATE, 0.95f);
        if (r < 0.5f) r = 0.5f;
        if (r > 2.0f) r = 2.0f;
        return r;
    }

    public static void setTtsRate(Context c, float rate) {
        if (rate < 0.5f) rate = 0.5f;
        if (rate > 2.0f) rate = 2.0f;
        sp(c).edit().putFloat(K_TTS_RATE, rate).apply();
    }

    /**
     * Speech pitch, 0.5-2.0 - or -1 when the user never picked one.
     * -1 means "auto": the gender pitch applies (1.15, or 1.3 for a
     * girl whose phone has no female voice - the pre-v0.9.4 behaviour).
     * Out-of-range stored values (e.g. from a hand-edited backup) also
     * fall back to auto.
     */
    public static float getTtsPitch(Context c) {
        float p = sp(c).getFloat(K_TTS_PITCH, -1f);
        if (p > 0 && (p < 0.5f || p > 2.0f)) return -1f;
        return p;
    }

    public static void setTtsPitch(Context c, float pitch) {
        if (pitch < 0.5f) pitch = 0.5f;
        if (pitch > 2.0f) pitch = 2.0f;
        sp(c).edit().putFloat(K_TTS_PITCH, pitch).apply();
    }

    // ---------------------------------------------------------------- memory

    public static boolean isMemoryEnabled(Context c) {
        return sp(c).getBoolean(K_MEMORY_ON, true);
    }

    public static void setMemoryEnabled(Context c, boolean on) {
        sp(c).edit().putBoolean(K_MEMORY_ON, on).apply();
    }

    // ------------------------------------------------- conversation toggles

    /** Built-in skills were seeded once (avoids re-checking the DB every launch). */
    public static boolean isSkillsSeeded(Context c) {
        return sp(c).getBoolean(K_SKILLS_SEEDED, false);
    }

    public static void setSkillsSeeded(Context c) {
        sp(c).edit().putBoolean(K_SKILLS_SEEDED, true).apply();
    }

    /**
     * v0.6.0 re-seed (adds the Flashcard Maker skill and refreshes the
     * built-in prompts, e.g. the one-liner JSON format). Existing installs
     * already have skills_seeded set, so this separate flag makes the
     * one-time v0.6.0 seed run exactly once.
     */
    public static boolean isSkillsSeededV60(Context c) {
        return sp(c).getBoolean(K_SKILLS_SEEDED_V60, false);
    }

    public static void setSkillsSeededV60(Context c) {
        sp(c).edit().putBoolean(K_SKILLS_SEEDED_V60, true).apply();
    }

    /**
     * v0.7.0 re-seed (adds the Web App Maker skill and refreshes the
     * built-in prompts). Same pattern as the v0.6.0 flag: existing installs
     * already have the older flags set, so this separate flag makes the
     * one-time v0.7.0 seed run exactly once.
     */
    public static boolean isSkillsSeededV70(Context c) {
        return sp(c).getBoolean(K_SKILLS_SEEDED_V70, false);
    }

    public static void setSkillsSeededV70(Context c) {
        sp(c).edit().putBoolean(K_SKILLS_SEEDED_V70, true).apply();
    }

    /**
     * v0.8.0 re-seed (refreshes the built-in creator prompts for the
     * reader: quiz, flashcards, one-liners and questions are now read,
     * not voice-practised). Same pattern as the v0.6.0/v0.7.0 flags.
     */
    public static boolean isSkillsSeededV80(Context c) {
        return sp(c).getBoolean(K_SKILLS_SEEDED_V80, false);
    }

    public static void setSkillsSeededV80(Context c) {
        sp(c).edit().putBoolean(K_SKILLS_SEEDED_V80, true).apply();
    }

    /**
     * v0.9.0 seed (adds the built-in SP Ai Agent 2.0 web app to the
     * Library). Same pattern as the v0.6.0/v0.7.0/v0.8.0 flags: existing
     * installs already have the older flags set, so this separate flag
     * makes the one-time v0.9.0 seed run exactly once.
     */
    public static boolean isWebAppSeededV90(Context c) {
        return sp(c).getBoolean(K_WEBAPP_SEEDED_V90, false);
    }

    public static void setWebAppSeededV90(Context c) {
        sp(c).edit().putBoolean(K_WEBAPP_SEEDED_V90, true).apply();
    }

    /**
     * v0.9.2 re-seed (refreshes the built-in prompts on existing installs).
     * Same pattern as the v0.6.0-v0.9.0 flags: the v0.9.1 prompt refresh
     * never ran on upgraded installs because every older flag was already
     * set, so the stored Tutor prompt stayed the v0.9.0 text without the
     * [MEMORY:]/[REMINDER:] instructions.
     */
    public static boolean isSkillsSeededV92(Context c) {
        return sp(c).getBoolean(K_SKILLS_SEEDED_V92, false);
    }

    public static void setSkillsSeededV92(Context c) {
        sp(c).edit().putBoolean(K_SKILLS_SEEDED_V92, true).apply();
    }

    /**
     * v0.9.3 re-seed (adds the Notes Maker skill and refreshes the
     * built-in prompts on existing installs). Same pattern as the
     * v0.6.0-v0.9.2 flags: without a new flag, seed() never runs on an
     * upgraded install because every older flag is already set, and the
     * new skill would only appear on fresh installs.
     */
    public static boolean isSkillsSeededV93(Context c) {
        return sp(c).getBoolean(K_SKILLS_SEEDED_V93, false);
    }

    public static void setSkillsSeededV93(Context c) {
        sp(c).edit().putBoolean(K_SKILLS_SEEDED_V93, true).apply();
    }

    /**
     * v0.9.4 one-time removal of the built-in SP Ai Agent web app
     * (v0.9.0): the seeded "SP Ai Agent" Library entry is deleted once
     * and never re-seeded. Same pattern as the v0.6.0-v0.9.3 flags: the
     * flag makes the one-time removal run exactly once on upgraded
     * installs. It also gates the v0.9.4 Skills.seed() refresh (Web App
     * Maker / Quiz Maker prompt updates), since the seed thread runs
     * whenever any flag in its gate is unset.
     */
    public static boolean isSpAiAgentRemovedV94(Context c) {
        return sp(c).getBoolean(K_SP_AI_AGENT_REMOVED_V94, false);
    }

    public static void setSpAiAgentRemovedV94(Context c) {
        sp(c).edit().putBoolean(K_SP_AI_AGENT_REMOVED_V94, true).apply();
    }

    public static boolean isConvMicOn(Context c) {
        return sp(c).getBoolean(K_CONV_MIC, true);
    }

    public static void setConvMicOn(Context c, boolean on) {
        sp(c).edit().putBoolean(K_CONV_MIC, on).apply();
    }

    public static boolean isConvTtsOn(Context c) {
        return sp(c).getBoolean(K_CONV_TTS, true);
    }

    public static void setConvTtsOn(Context c, boolean on) {
        sp(c).edit().putBoolean(K_CONV_TTS, on).apply();
    }

    public static boolean isConvSttOn(Context c) {
        return sp(c).getBoolean(K_CONV_STT, true);
    }

    public static void setConvSttOn(Context c, boolean on) {
        sp(c).edit().putBoolean(K_CONV_STT, on).apply();
    }

    // --------------------------------------------------------------- reminder

    public static boolean isReminderOn(Context c) {
        return sp(c).getBoolean(K_REMINDER_ON, false);
    }

    public static void setReminderOn(Context c, boolean on) {
        sp(c).edit().putBoolean(K_REMINDER_ON, on).apply();
    }

    public static int getReminderHour(Context c) {
        return sp(c).getInt(K_REMINDER_HOUR, 19);
    }

    public static int getReminderMinute(Context c) {
        return sp(c).getInt(K_REMINDER_MIN, 0);
    }

    public static void setReminderTime(Context c, int hour, int minute) {
        sp(c).edit().putInt(K_REMINDER_HOUR, hour).putInt(K_REMINDER_MIN, minute).apply();
    }

    // ------------------------------------------------------- custom reminders

    /**
     * Custom reminders set by the AI ([REMINDER:] markers), stored as one
     * JSON array string: [{"id":7100,"t":<epoch millis>,"text":"...",
     * "on":true}]. "on" is the per-reminder switch (v0.9.4, default true
     * for rows stored before it existed). Kept in Prefs (not a DB table)
     * so Backup exports it with the rest of the settings. Ids start at
     * 7100 so they never clash with the global reminder's request code
     * 7001, and each stored reminder gets its own AlarmManager alarm
     * under its id.
     */
    public static java.util.List<Skills.Reminder> getCustomReminders(Context c) {
        java.util.List<Skills.Reminder> out = new java.util.ArrayList<>();
        String raw = sp(c).getString(K_CUSTOM_REMINDERS, "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                int id = o.optInt("id", 0);
                long t = o.optLong("t", 0);
                String text = o.optString("text", "").trim();
                if (id <= 0 || t <= 0 || text.isEmpty()) continue;
                out.add(new Skills.Reminder(id, t, text, o.optBoolean("on", true)));
            }
        } catch (Exception ignored) {
            // a hand-edited or damaged value: treat as no reminders
        }
        return out;
    }

    /** Stores one reminder, giving it the next free id (7100 and up). */
    public static Skills.Reminder addCustomReminder(Context c, long triggerMillis, String text) {
        java.util.List<Skills.Reminder> all = getCustomReminders(c);
        int id = 7100;
        for (Skills.Reminder r : all) {
            if (r.id >= id) id = r.id + 1;
        }
        Skills.Reminder r = new Skills.Reminder(id, triggerMillis, text);
        all.add(r);
        saveCustomReminders(c, all);
        return r;
    }

    /** Removes the stored reminder with this id (after it fired). No-op when missing. */
    public static void removeCustomReminder(Context c, int id) {
        java.util.List<Skills.Reminder> all = getCustomReminders(c);
        boolean changed = false;
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).id == id) {
                all.remove(i);
                changed = true;
            }
        }
        if (changed) saveCustomReminders(c, all);
    }

    /**
     * Replaces the stored reminder with this id (edit from the Reminders
     * screen: new time and/or title and/or on-off). No-op when missing.
     * The caller re-arms or cancels the alarm itself.
     */
    public static void updateCustomReminder(Context c, int id, long triggerMillis,
                                            String text, boolean enabled) {
        java.util.List<Skills.Reminder> all = getCustomReminders(c);
        boolean changed = false;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id == id) {
                all.set(i, new Skills.Reminder(id, triggerMillis, text, enabled));
                changed = true;
            }
        }
        if (changed) saveCustomReminders(c, all);
    }

    private static void saveCustomReminders(Context c, java.util.List<Skills.Reminder> all) {
        JSONArray arr = new JSONArray();
        for (Skills.Reminder r : all) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", r.id);
                o.put("t", r.triggerMillis);
                o.put("text", r.text);
                o.put("on", r.enabled);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        sp(c).edit().putString(K_CUSTOM_REMINDERS, arr.toString()).apply();
    }

    // ------------------------------------------------------------- Golu look

    public static int getPalette(Context c) {
        return sp(c).getInt(K_LOOK_PALETTE, 0);
    }

    public static int getGender(Context c) {
        return sp(c).getInt(K_LOOK_GENDER, 0);
    }

    public static int getOutfit(Context c) {
        return sp(c).getInt(K_LOOK_OUTFIT, 0);
    }

    public static int getAccessory(Context c) {
        return sp(c).getInt(K_LOOK_ACCESSORY, 0);
    }

    /** Clothes colour index into PetView.CLOTHES_COLORS; -1 = the outfit's own colour. */
    public static int getClothesColor(Context c) {
        return sp(c).getInt(K_LOOK_CLOTHES_COLOR, -1);
    }

    /** Hat index into PetView.HAT_NAME; 0 = none. */
    public static int getHat(Context c) {
        return sp(c).getInt(K_LOOK_HAT, 0);
    }

    /** Glasses index into PetView.GLASSES_NAME; 0 = none. */
    public static int getGlasses(Context c) {
        return sp(c).getInt(K_LOOK_GLASSES, 0);
    }

    /**
     * One-time v0.8.0 look migration. Before v0.8.0 the single "accessory"
     * slot held Bow(1), Cap(2), Glasses(3) and Flower(4); now hats and
     * glasses have their own slots and the accessory slot is None(0),
     * Bow(1), Flower(2), Star Clip(3), Earmuffs(4). Maps an old saved
     * accessory into the new slots so nobody loses their look:
     * Cap -> hat, Glasses -> glasses, Flower -> accessory 2, Bow stays.
     * Call this before reading the look (MainActivity and
     * ConversationActivity do it in onCreate).
     */
    public static void migrateLookIfNeeded(Context c) {
        SharedPreferences p = sp(c);
        if (p.getBoolean(K_LOOK_MIGRATED_V80, false)) return;
        int accessory = p.getInt(K_LOOK_ACCESSORY, 0);
        int hat = p.getInt(K_LOOK_HAT, 0);
        int glasses = p.getInt(K_LOOK_GLASSES, 0);
        SharedPreferences.Editor e = p.edit();
        if (accessory == 2) { // old Cap
            e.putInt(K_LOOK_HAT, 1);
            e.putInt(K_LOOK_ACCESSORY, 0);
        } else if (accessory == 3) { // old Glasses
            e.putInt(K_LOOK_GLASSES, 1);
            e.putInt(K_LOOK_ACCESSORY, 0);
        } else if (accessory == 4) { // old Flower -> new index 2
            e.putInt(K_LOOK_ACCESSORY, 2);
        }
        if (hat < 0 || hat >= PetView.HAT_NAME.length) e.putInt(K_LOOK_HAT, 0);
        if (glasses < 0 || glasses >= PetView.GLASSES_NAME.length) {
            e.putInt(K_LOOK_GLASSES, 0);
        }
        e.putBoolean(K_LOOK_MIGRATED_V80, true);
        e.apply();
    }

    public static void saveLook(Context c, int palette, int gender, int outfit, int accessory) {
        saveLook(c, palette, gender, outfit, accessory, getClothesColor(c));
    }

    public static void saveLook(Context c, int palette, int gender, int outfit, int accessory,
                                int clothesColor) {
        saveLook(c, palette, gender, outfit, accessory, clothesColor,
                getHat(c), getGlasses(c));
    }

    public static void saveLook(Context c, int palette, int gender, int outfit, int accessory,
                                int clothesColor, int hat, int glasses) {
        sp(c).edit()
                .putInt(K_LOOK_PALETTE, palette)
                .putInt(K_LOOK_GENDER, gender)
                .putInt(K_LOOK_OUTFIT, outfit)
                .putInt(K_LOOK_ACCESSORY, accessory)
                .putInt(K_LOOK_CLOTHES_COLOR, clothesColor)
                .putInt(K_LOOK_HAT, hat)
                .putInt(K_LOOK_GLASSES, glasses)
                .apply();
    }

    // ------------------------------------------------------------- buddy name

    /**
     * The buddy's display name, shown on Home and in chats and used in
     * the AI prompt (Skills.effectivePrompt substitutes it at
     * prompt-build time). Default "Golu". A blank or over-long saved
     * value falls back to "Golu" so a bad edit never blanks the UI.
     */
    public static String getBuddyName(Context c) {
        String name = sp(c).getString(K_BUDDY_NAME, "Golu");
        if (name == null) return "Golu";
        name = name.trim();
        return name.isEmpty() ? "Golu" : name;
    }

    public static void setBuddyName(Context c, String name) {
        if (name == null) name = "";
        name = name.trim();
        if (name.length() > 20) name = name.substring(0, 20).trim();
        sp(c).edit().putString(K_BUDDY_NAME, name.isEmpty() ? "Golu" : name).apply();
    }

    // ------------------------------------------------------------ night mode

    /**
     * Night mode: NIGHT_LIGHT (the default - the app looks exactly as
     * before), NIGHT_DARK, or NIGHT_SYSTEM (follow the phone's dark
     * mode). Read by Ui.isNight() / Ui.applyTheme(). Out-of-range
     * values (e.g. from a hand-edited backup) fall back to Light.
     */
    public static int getNightMode(Context c) {
        int mode = sp(c).getInt(K_NIGHT_MODE, NIGHT_LIGHT);
        if (mode < NIGHT_LIGHT || mode > NIGHT_SYSTEM) mode = NIGHT_LIGHT;
        return mode;
    }

    public static void setNightMode(Context c, int mode) {
        if (mode < NIGHT_LIGHT || mode > NIGHT_SYSTEM) mode = NIGHT_LIGHT;
        sp(c).edit().putInt(K_NIGHT_MODE, mode).apply();
    }

    // ------------------------------------------------- talk mode (v0.9.5 C)

    /**
     * The Talk mode (Normal / Quiz / Q&A), remembered across Talk
     * sessions. Out-of-range values (e.g. from a hand-edited backup)
     * fall back to Normal.
     */
    public static int getTalkType(Context c) {
        int t = sp(c).getInt(K_TALK_TYPE, TALK_NORMAL);
        if (t < TALK_NORMAL || t > TALK_QA) t = TALK_NORMAL;
        return t;
    }

    public static void setTalkType(Context c, int type) {
        if (type < TALK_NORMAL || type > TALK_QA) type = TALK_NORMAL;
        sp(c).edit().putInt(K_TALK_TYPE, type).apply();
    }

    // ------------------------------------------- accent colour (v0.9.5 C)

    /**
     * The accent colour index into ACCENT_NAMES (0 = Orange, the
     * pre-v0.9.5 look). Applied by Ui.applyTheme in both the light and
     * the dark palette. Out-of-range values fall back to Orange.
     */
    public static int getAccentIndex(Context c) {
        int i = sp(c).getInt(K_ACCENT, 0);
        if (i < 0 || i >= ACCENT_NAMES.length) i = 0;
        return i;
    }

    public static void setAccentIndex(Context c, int index) {
        if (index < 0 || index >= ACCENT_NAMES.length) index = 0;
        sp(c).edit().putInt(K_ACCENT, index).apply();
    }

    // -------------------------------------------- home banner (v0.9.5 C)

    /** Home banner text (default "Time to study!"). */
    public static String getBannerText(Context c) {
        String t = sp(c).getString(K_BANNER_TEXT, "Time to study!");
        if (t == null) return "Time to study!";
        t = t.trim();
        return t.isEmpty() ? "Time to study!" : t;
    }

    public static void setBannerText(Context c, String text) {
        if (text == null) text = "";
        text = text.trim();
        if (text.length() > 40) text = text.substring(0, 40).trim();
        sp(c).edit().putString(K_BANNER_TEXT, text).apply();
    }

    /** Home banner emoji (default "📚"). */
    public static String getBannerEmoji(Context c) {
        String e = sp(c).getString(K_BANNER_EMOJI, "📚");
        if (e == null) return "📚";
        e = e.trim();
        return e.isEmpty() ? "📚" : e;
    }

    public static void setBannerEmoji(Context c, String emoji) {
        if (emoji == null) emoji = "";
        emoji = emoji.trim();
        sp(c).edit().putString(K_BANNER_EMOJI, emoji.isEmpty() ? "📚" : emoji).apply();
    }

    /** Home banner colour index into BANNER_COLORS / BANNER_COLOR_NAMES. */
    public static int getBannerColorIndex(Context c) {
        int i = sp(c).getInt(K_BANNER_COLOR, 0);
        if (i < 0 || i >= BANNER_COLORS.length) i = 0;
        return i;
    }

    public static void setBannerColorIndex(Context c, int index) {
        if (index < 0 || index >= BANNER_COLORS.length) index = 0;
        sp(c).edit().putInt(K_BANNER_COLOR, index).apply();
    }

    /** The banner's background colour. */
    public static int getBannerColor(Context c) {
        return BANNER_COLORS[getBannerColorIndex(c)];
    }

    // ------------------------------------------------------- web app sharing

    /**
     * What happens to a web app / game result: SHARE_ASK (ask each time,
     * the default for everyone - including users upgrading from v0.7.0,
     * where results were shared automatically), SHARE_ALWAYS or
     * SHARE_NEVER. Changed in Settings ("Web apps") or from the
     * "Remember my choice" checkbox in the share dialog.
     */
    public static int getWebAppShareMode(Context c) {
        int mode = sp(c).getInt(K_WEBAPP_SHARE, SHARE_ASK);
        if (mode < SHARE_ASK || mode > SHARE_NEVER) mode = SHARE_ASK;
        return mode;
    }

    public static void setWebAppShareMode(Context c, int mode) {
        if (mode < SHARE_ASK || mode > SHARE_NEVER) mode = SHARE_ASK;
        sp(c).edit().putInt(K_WEBAPP_SHARE, mode).apply();
    }

    /** Clears everything except the API key choice is left to the caller. */
    public static void clearAll(Context c) {
        sp(c).edit().clear().apply();
    }

    // ------------------------------------------------------- backup / restore

    /**
     * All settings for a backup, as JSON. Since v0.9.4 the Gemini API key
     * IS included, at the user's request, so a restore brings it back
     * and chats work without re-entering it. Keep backup files private.
     * If a new setting is added to this file, add it here too.
     */
    public static JSONObject exportSettings(Context c) {
        JSONObject o = new JSONObject();
        try {
            SharedPreferences p = sp(c);
            o.put("api_key", p.getString(K_API_KEY, ""));
            // force the one-time migration so the list is in the backup
            // even on an install that never opened the key list
            getApiKeys(c);
            o.put("api_keys", p.getString(K_API_KEYS, ""));
            o.put("api_key_default_id", getDefaultApiKeyId(c));
            o.put("models_saved", p.getString(K_MODELS_SAVED, ""));
            o.put("model_agent", p.getString(K_MODEL_AGENT, "gemini-3.6-flash"));
            o.put("model_convo", p.getString(K_MODEL_CONVO, "gemini-3.5-flash-lite"));
            o.put("model_bg", p.getString(K_MODEL_BG, "gemini-3.5-flash-lite"));
            o.put("tts_lang", p.getString(K_TTS_LANG, "hi"));
            o.put("stt_lang", p.getString(K_STT_LANG, "hi"));
            o.put("tts_voice", p.getString(K_TTS_VOICE, ""));
            o.put("tts_rate", p.getFloat(K_TTS_RATE, 0.95f));
            o.put("tts_pitch", p.getFloat(K_TTS_PITCH, -1f));
            o.put("memory_enabled", p.getBoolean(K_MEMORY_ON, true));
            o.put("conv_mic", p.getBoolean(K_CONV_MIC, true));
            o.put("conv_tts", p.getBoolean(K_CONV_TTS, true));
            o.put("conv_stt", p.getBoolean(K_CONV_STT, true));
            o.put("reminder_on", p.getBoolean(K_REMINDER_ON, false));
            o.put("reminder_hour", p.getInt(K_REMINDER_HOUR, 19));
            o.put("reminder_min", p.getInt(K_REMINDER_MIN, 0));
            o.put("custom_reminders", p.getString(K_CUSTOM_REMINDERS, ""));
            o.put("palette", p.getInt(K_LOOK_PALETTE, 0));
            o.put("gender", p.getInt(K_LOOK_GENDER, 0));
            o.put("outfit", p.getInt(K_LOOK_OUTFIT, 0));
            o.put("accessory", p.getInt(K_LOOK_ACCESSORY, 0));
            o.put("clothes_color", p.getInt(K_LOOK_CLOTHES_COLOR, -1));
            o.put("hat", p.getInt(K_LOOK_HAT, 0));
            o.put("glasses", p.getInt(K_LOOK_GLASSES, 0));
            o.put("look_migrated_v80", p.getBoolean(K_LOOK_MIGRATED_V80, false));
            o.put("webapp_share", p.getInt(K_WEBAPP_SHARE, SHARE_ASK));
            o.put("buddy_name", p.getString(K_BUDDY_NAME, "Golu"));
            o.put("night_mode", p.getInt(K_NIGHT_MODE, NIGHT_LIGHT));
            o.put("talk_type", p.getInt(K_TALK_TYPE, TALK_NORMAL));
            o.put("banner_text", p.getString(K_BANNER_TEXT, "Time to study!"));
            o.put("banner_emoji", p.getString(K_BANNER_EMOJI, "📚"));
            o.put("banner_color", p.getInt(K_BANNER_COLOR, 0));
            o.put("accent", p.getInt(K_ACCENT, 0));
            o.put("models_migrated_v31", p.getBoolean(K_MODELS_MIGRATED, false));
            o.put("skills_seeded", p.getBoolean(K_SKILLS_SEEDED, false));
            o.put("skills_seeded_v60", p.getBoolean(K_SKILLS_SEEDED_V60, false));
            o.put("skills_seeded_v70", p.getBoolean(K_SKILLS_SEEDED_V70, false));
            o.put("skills_seeded_v80", p.getBoolean(K_SKILLS_SEEDED_V80, false));
            o.put("webapp_seeded_v90", p.getBoolean(K_WEBAPP_SEEDED_V90, false));
            o.put("skills_seeded_v92", p.getBoolean(K_SKILLS_SEEDED_V92, false));
            o.put("skills_seeded_v93", p.getBoolean(K_SKILLS_SEEDED_V93, false));
            o.put("sp_ai_agent_removed_v94", p.getBoolean(K_SP_AI_AGENT_REMOVED_V94, false));
        } catch (Exception ignored) {
            // org.json only throws for invalid values; these are all plain types
        }
        return o;
    }

    /**
     * Applies settings from a backup. Only keys present in the JSON are
     * touched. Since v0.9.4 the API key IS read from a backup (the user
     * asked for it) and applied, so chats work straight after a restore.
     */
    public static void restoreSettings(Context c, JSONObject o) {
        if (o == null) return;
        SharedPreferences.Editor e = sp(c).edit();
        if (o.has("api_key")) e.putString(K_API_KEY, o.optString("api_key", ""));
        if (o.has("api_keys")) e.putString(K_API_KEYS, o.optString("api_keys", ""));
        if (o.has("api_key_default_id")) {
            e.putString(K_API_KEY_DEFAULT, o.optString("api_key_default_id", ""));
        }
        if (o.has("models_saved")) e.putString(K_MODELS_SAVED, o.optString("models_saved", ""));
        if (o.has("model_agent")) e.putString(K_MODEL_AGENT, o.optString("model_agent", "gemini-3.6-flash"));
        if (o.has("model_convo")) e.putString(K_MODEL_CONVO, o.optString("model_convo", "gemini-3.5-flash-lite"));
        if (o.has("model_bg")) e.putString(K_MODEL_BG, o.optString("model_bg", "gemini-3.5-flash-lite"));
        if (o.has("tts_lang")) e.putString(K_TTS_LANG, o.optString("tts_lang", "hi"));
        if (o.has("stt_lang")) e.putString(K_STT_LANG, o.optString("stt_lang", "hi"));
        if (o.has("tts_voice")) e.putString(K_TTS_VOICE, o.optString("tts_voice", ""));
        if (o.has("tts_rate")) e.putFloat(K_TTS_RATE, (float) o.optDouble("tts_rate", 0.95));
        if (o.has("tts_pitch")) e.putFloat(K_TTS_PITCH, (float) o.optDouble("tts_pitch", -1));
        if (o.has("memory_enabled")) e.putBoolean(K_MEMORY_ON, o.optBoolean("memory_enabled", true));
        if (o.has("conv_mic")) e.putBoolean(K_CONV_MIC, o.optBoolean("conv_mic", true));
        if (o.has("conv_tts")) e.putBoolean(K_CONV_TTS, o.optBoolean("conv_tts", true));
        if (o.has("conv_stt")) e.putBoolean(K_CONV_STT, o.optBoolean("conv_stt", true));
        if (o.has("reminder_on")) e.putBoolean(K_REMINDER_ON, o.optBoolean("reminder_on", false));
        if (o.has("reminder_hour")) e.putInt(K_REMINDER_HOUR, o.optInt("reminder_hour", 19));
        if (o.has("reminder_min")) e.putInt(K_REMINDER_MIN, o.optInt("reminder_min", 0));
        if (o.has("custom_reminders")) {
            e.putString(K_CUSTOM_REMINDERS, o.optString("custom_reminders", ""));
        }
        if (o.has("palette")) e.putInt(K_LOOK_PALETTE, o.optInt("palette", 0));
        if (o.has("gender")) e.putInt(K_LOOK_GENDER, o.optInt("gender", 0));
        if (o.has("outfit")) e.putInt(K_LOOK_OUTFIT, o.optInt("outfit", 0));
        if (o.has("accessory")) e.putInt(K_LOOK_ACCESSORY, o.optInt("accessory", 0));
        if (o.has("clothes_color")) e.putInt(K_LOOK_CLOTHES_COLOR, o.optInt("clothes_color", -1));
        if (o.has("hat")) e.putInt(K_LOOK_HAT, o.optInt("hat", 0));
        if (o.has("glasses")) e.putInt(K_LOOK_GLASSES, o.optInt("glasses", 0));
        if (o.has("look_migrated_v80")) {
            e.putBoolean(K_LOOK_MIGRATED_V80, o.optBoolean("look_migrated_v80", false));
        } else {
            // a pre-v0.8.0 backup: its "accessory" is in the old scheme,
            // so re-run the look migration on the next launch
            e.putBoolean(K_LOOK_MIGRATED_V80, false);
        }
        if (o.has("webapp_share")) e.putInt(K_WEBAPP_SHARE, o.optInt("webapp_share", SHARE_ASK));
        if (o.has("buddy_name")) e.putString(K_BUDDY_NAME, o.optString("buddy_name", "Golu"));
        if (o.has("night_mode")) e.putInt(K_NIGHT_MODE, o.optInt("night_mode", NIGHT_LIGHT));
        if (o.has("talk_type")) e.putInt(K_TALK_TYPE, o.optInt("talk_type", TALK_NORMAL));
        if (o.has("banner_text")) e.putString(K_BANNER_TEXT, o.optString("banner_text", "Time to study!"));
        if (o.has("banner_emoji")) e.putString(K_BANNER_EMOJI, o.optString("banner_emoji", "📚"));
        if (o.has("banner_color")) e.putInt(K_BANNER_COLOR, o.optInt("banner_color", 0));
        if (o.has("accent")) e.putInt(K_ACCENT, o.optInt("accent", 0));
        if (o.has("models_migrated_v31")) e.putBoolean(K_MODELS_MIGRATED, o.optBoolean("models_migrated_v31", false));
        if (o.has("skills_seeded")) e.putBoolean(K_SKILLS_SEEDED, o.optBoolean("skills_seeded", false));
        if (o.has("skills_seeded_v60")) e.putBoolean(K_SKILLS_SEEDED_V60, o.optBoolean("skills_seeded_v60", false));
        if (o.has("skills_seeded_v70")) e.putBoolean(K_SKILLS_SEEDED_V70, o.optBoolean("skills_seeded_v70", false));
        if (o.has("skills_seeded_v80")) e.putBoolean(K_SKILLS_SEEDED_V80, o.optBoolean("skills_seeded_v80", false));
        if (o.has("webapp_seeded_v90")) e.putBoolean(K_WEBAPP_SEEDED_V90, o.optBoolean("webapp_seeded_v90", false));
        if (o.has("skills_seeded_v92")) e.putBoolean(K_SKILLS_SEEDED_V92, o.optBoolean("skills_seeded_v92", false));
        if (o.has("skills_seeded_v93")) e.putBoolean(K_SKILLS_SEEDED_V93, o.optBoolean("skills_seeded_v93", false));
        if (o.has("sp_ai_agent_removed_v94")) e.putBoolean(K_SP_AI_AGENT_REMOVED_V94, o.optBoolean("sp_ai_agent_removed_v94", false));
        e.apply();
        // safety net: a backup that carried a key list but no single key
        // (or a default id pointing nowhere) still leaves the single-key
        // pref pointing at the default entry, so Talk and the helpers work
        if (!hasApiKey(c)) {
            List<ApiKey> keys = getApiKeys(c);
            if (!keys.isEmpty()) {
                String k = getApiKeyById(c, getDefaultApiKeyId(c));
                if (k == null) k = keys.get(0).key;
                if (k != null && !k.trim().isEmpty()) {
                    sp(c).edit().putString(K_API_KEY, k.trim()).apply();
                }
            }
        }
    }

    private Prefs() {
    }
}
