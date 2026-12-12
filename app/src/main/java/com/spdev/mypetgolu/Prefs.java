package com.spdev.mypetgolu;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;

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
    private static final String K_MEMORY_ON = "memory_enabled";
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
    private static final String K_ACCENT = "accent";
    private static final String K_AVATAR_CONFIG = "avatar_config";
    private static final String K_LIVE_VOICE = "live_voice";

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

    // ------------------------------------------- accent colour (v0.9.5 C)
    /** Accent colour names, in the same order as Ui's accent tables. */
    public static final String[] ACCENT_NAMES = {"Orange", "Green", "Blue", "Purple"};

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

    /**
     * The model Talk Live delegates bigger study tasks to (the old
     * "Talk model" slot - same stored key, so existing installs keep
     * their pick; Talk itself is Gemini Live now).
     */
    public static String getDelegateModel(Context c) {
        migrateModelsIfNeeded(c);
        return mapOldModel(sp(c).getString(K_MODEL_CONVO, "gemini-3.5-flash-lite"));
    }

    public static void setDelegateModel(Context c, String m) {
        sp(c).edit().putString(K_MODEL_CONVO, m).apply();
    }

    public static String getBackgroundModel(Context c) {
        migrateModelsIfNeeded(c);
        return mapOldModel(sp(c).getString(K_MODEL_BG, "gemini-3.5-flash-lite"));
    }

    public static void setBackgroundModel(Context c, String m) {
        sp(c).edit().putString(K_MODEL_BG, m).apply();
    }

    // ------------------------------------------- per-task AI models (v0.12.0)
    // The user picks an AI model (and API key) separately for each job.
    // Defaults migrate from the old slots: Chats=Agent, Talk=Delegate
    // (Talk's normal-API model), Memory/Library/Files=Helper, Live=
    // the Live model. A task with no explicit pick uses its default
    // slot / the default API key, so existing installs keep working.
    public static final String TASK_CHATS = "chats";
    public static final String TASK_TALK = "talk";
    public static final String TASK_LIVE = "live";
    public static final String TASK_MEMORY = "memory";
    public static final String TASK_LIBRARY = "library";
    public static final String TASK_FILES = "files";
    public static final String[] TASK_IDS = {
            TASK_CHATS, TASK_TALK, TASK_LIVE, TASK_MEMORY, TASK_LIBRARY, TASK_FILES};
    public static final String[] TASK_LABELS = {
            "Chats", "Talk", "Live", "Memory Builder", "Library Manager", "Files Manager"};

    public static String getTaskModel(Context c, String task) {
        String v = sp(c).getString("model_task_" + task, "");
        if (v != null && !v.trim().isEmpty()) return mapOldModel(v.trim());
        if (TASK_CHATS.equals(task)) return getAgentModel(c);
        if (TASK_TALK.equals(task)) return getDelegateModel(c);
        if (TASK_LIVE.equals(task)) return GeminiLiveClient.LIVE_MODEL;
        return getBackgroundModel(c);
    }

    public static void setTaskModel(Context c, String task, String model) {
        sp(c).edit().putString("model_task_" + task,
                model == null ? "" : model.trim()).apply();
        // Keep the legacy slots in step for any older code path.
        if (TASK_CHATS.equals(task)) setAgentModel(c, model);
        else if (TASK_TALK.equals(task)) setDelegateModel(c, model);
    }

    /** API key value assigned to a task (default key when unassigned). */
    public static String getTaskApiKey(Context c, String task) {
        String id = sp(c).getString("api_task_" + task, "");
        if (id != null && !id.isEmpty()) {
            String key = getApiKeyById(c, id);
            if (key != null && !key.trim().isEmpty()) return key;
        }
        return getApiKey(c);
    }

    public static String getTaskApiKeyId(Context c, String task) {
        String id = sp(c).getString("api_task_" + task, "");
        return id == null ? "" : id;
    }

    public static void setTaskApiKeyId(Context c, String task, String id) {
        sp(c).edit().putString("api_task_" + task, id == null ? "" : id).apply();
    }

    // --------------------------------- schedule system instructions (v0.12.0)
    public static String getScheduleInstructions(Context c) {
        String v = sp(c).getString("schedule_system_instructions", "");
        return v == null ? "" : v;
    }

    public static void setScheduleInstructions(Context c, String text) {
        sp(c).edit().putString("schedule_system_instructions",
                text == null ? "" : text.trim()).apply();
    }

    // ---------------------------------------------------------------- memory

    public static boolean isMemoryEnabled(Context c) {
        return sp(c).getBoolean(K_MEMORY_ON, true);
    }

    public static void setMemoryEnabled(Context c, boolean on) {
        sp(c).edit().putBoolean(K_MEMORY_ON, on).apply();
    }

    // ------------------------------------------------------- seeding flags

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

    // ------------------------------------------------- 3D avatar (v0.10.0)

    /**
     * The avatar appearance as one JSON string (see AvatarConfig).
     * Empty on installs that have not run v0.10.0 yet - AvatarConfig
     * then migrates the old 2D look prefs once. There is no buddy
     * settings screen: the avatar is edited by asking in Chats/Talk.
     */
    public static String getAvatarConfigJson(Context c) {
        String v = sp(c).getString(K_AVATAR_CONFIG, "");
        return v == null ? "" : v;
    }

    public static void setAvatarConfigJson(Context c, String json) {
        sp(c).edit().putString(K_AVATAR_CONFIG, json == null ? "" : json).apply();
    }

    /** Gemini Live voice preset name; "" = auto (by presentation). */
    public static String getLiveVoice(Context c) {
        String v = sp(c).getString(K_LIVE_VOICE, "");
        return v == null ? "" : v;
    }

    public static void setLiveVoice(Context c, String voice) {
        sp(c).edit().putString(K_LIVE_VOICE, voice == null ? "" : voice).apply();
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
            o.put("memory_enabled", p.getBoolean(K_MEMORY_ON, true));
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
            o.put("accent", p.getInt(K_ACCENT, 0));
            o.put("avatar_config", p.getString(K_AVATAR_CONFIG, ""));
            o.put("live_voice", p.getString(K_LIVE_VOICE, ""));
            o.put("models_migrated_v31", p.getBoolean(K_MODELS_MIGRATED, false));
            o.put("skills_seeded", p.getBoolean(K_SKILLS_SEEDED, false));
            o.put("skills_seeded_v60", p.getBoolean(K_SKILLS_SEEDED_V60, false));
            o.put("skills_seeded_v70", p.getBoolean(K_SKILLS_SEEDED_V70, false));
            o.put("skills_seeded_v80", p.getBoolean(K_SKILLS_SEEDED_V80, false));
            o.put("webapp_seeded_v90", p.getBoolean(K_WEBAPP_SEEDED_V90, false));
            o.put("skills_seeded_v92", p.getBoolean(K_SKILLS_SEEDED_V92, false));
            o.put("skills_seeded_v93", p.getBoolean(K_SKILLS_SEEDED_V93, false));
            o.put("sp_ai_agent_removed_v94", p.getBoolean(K_SP_AI_AGENT_REMOVED_V94, false));
            // v0.11.0: Jarvis logo, scheduled messages, auto backup,
            // system alerts - plain pref values, backed up as-is.
            String[] v11Strings = {"logo_style", "logo_theme", "scheduled_messages",
                    "autobackup_folder_uri", "autobackup_last_error",
                    "sysalert_alerted_key"};
            for (String k : v11Strings) o.put(k, p.getString(k, ""));
            String[] v11Bools = {"logo_animation", "logo_on", "autobackup_on",
                    "sysalert_on"};
            for (String k : v11Bools) o.put(k, p.getBoolean(k, true));
            o.put("logo_color", p.getInt("logo_color", 0));
            o.put("autobackup_last", p.getLong("autobackup_last", 0));
            o.put("sysalert_last_check", p.getLong("sysalert_last_check", 0));
            // v0.12.0: themes/wallpapers, per-task models/APIs,
            // schedule system instructions, live volume.
            String[] v12Strings = {"theme_preset", "wallpaper_talk", "wallpaper_live",
                    "wallpaper_play", "wallpaper_chat_default", "wallpaper_chats",
                    "schedule_system_instructions"};
            for (String k : v12Strings) o.put(k, p.getString(k, ""));
            for (String t : TASK_IDS) {
                o.put("model_task_" + t, p.getString("model_task_" + t, ""));
                o.put("api_task_" + t, p.getString("api_task_" + t, ""));
            }
            o.put("live_volume", p.getInt("live_volume", -1));
            o.put("play_listen_on", p.getBoolean("play_listen_on", true));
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
        if (o.has("memory_enabled")) e.putBoolean(K_MEMORY_ON, o.optBoolean("memory_enabled", true));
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
        if (o.has("accent")) e.putInt(K_ACCENT, o.optInt("accent", 0));
        if (o.has("avatar_config")) {
            e.putString(K_AVATAR_CONFIG, o.optString("avatar_config", ""));
        } else if (o.has("palette") || o.has("gender") || o.has("outfit")) {
            // a pre-v0.10.0 backup: drop any current avatar config so
            // AvatarConfig re-migrates from the restored 2D look above
            e.remove(K_AVATAR_CONFIG);
        }
        if (o.has("live_voice")) e.putString(K_LIVE_VOICE, o.optString("live_voice", ""));
        if (o.has("models_migrated_v31")) e.putBoolean(K_MODELS_MIGRATED, o.optBoolean("models_migrated_v31", false));
        if (o.has("skills_seeded")) e.putBoolean(K_SKILLS_SEEDED, o.optBoolean("skills_seeded", false));
        if (o.has("skills_seeded_v60")) e.putBoolean(K_SKILLS_SEEDED_V60, o.optBoolean("skills_seeded_v60", false));
        if (o.has("skills_seeded_v70")) e.putBoolean(K_SKILLS_SEEDED_V70, o.optBoolean("skills_seeded_v70", false));
        if (o.has("skills_seeded_v80")) e.putBoolean(K_SKILLS_SEEDED_V80, o.optBoolean("skills_seeded_v80", false));
        if (o.has("webapp_seeded_v90")) e.putBoolean(K_WEBAPP_SEEDED_V90, o.optBoolean("webapp_seeded_v90", false));
        if (o.has("skills_seeded_v92")) e.putBoolean(K_SKILLS_SEEDED_V92, o.optBoolean("skills_seeded_v92", false));
        if (o.has("skills_seeded_v93")) e.putBoolean(K_SKILLS_SEEDED_V93, o.optBoolean("skills_seeded_v93", false));
        if (o.has("sp_ai_agent_removed_v94")) e.putBoolean(K_SP_AI_AGENT_REMOVED_V94, o.optBoolean("sp_ai_agent_removed_v94", false));
        String[] v11Strings = {"logo_style", "logo_theme", "scheduled_messages",
                "autobackup_folder_uri", "autobackup_last_error",
                "sysalert_alerted_key"};
        for (String k : v11Strings) {
            if (o.has(k)) e.putString(k, o.optString(k, ""));
        }
        String[] v11Bools = {"logo_animation", "logo_on", "autobackup_on",
                "sysalert_on"};
        for (String k : v11Bools) {
            if (o.has(k)) e.putBoolean(k, o.optBoolean(k, true));
        }
        if (o.has("logo_color")) e.putInt("logo_color", o.optInt("logo_color", 0));
        if (o.has("autobackup_last")) e.putLong("autobackup_last", o.optLong("autobackup_last", 0));
        if (o.has("sysalert_last_check")) e.putLong("sysalert_last_check", o.optLong("sysalert_last_check", 0));
        String[] v12Strings = {"theme_preset", "wallpaper_talk", "wallpaper_live",
                "wallpaper_play", "wallpaper_chat_default", "wallpaper_chats",
                "schedule_system_instructions"};
        for (String k : v12Strings) {
            if (o.has(k)) e.putString(k, o.optString(k, ""));
        }
        for (String t : TASK_IDS) {
            if (o.has("model_task_" + t)) {
                e.putString("model_task_" + t, o.optString("model_task_" + t, ""));
            }
            if (o.has("api_task_" + t)) {
                e.putString("api_task_" + t, o.optString("api_task_" + t, ""));
            }
        }
        if (o.has("live_volume")) e.putInt("live_volume", o.optInt("live_volume", -1));
        if (o.has("play_listen_on")) {
            e.putBoolean("play_listen_on", o.optBoolean("play_listen_on", true));
        }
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
