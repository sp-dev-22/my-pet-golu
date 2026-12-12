package com.spdev.mypetgolu;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The app database (golu_app.db): chats, messages, skills, memory facts
 * and key-value settings.
 * NOTE: deleting a chat deletes its messages only - library items live in
 * AiDb and are never touched here.
 */
public class AppDb extends SQLiteOpenHelper {

    private static final String DB = "golu_app.db";
    // NOTE (v0.9.5 workstream B): the review_items table below is new.
    // VERSION stays 4 here on purpose - the coordinator bumps it to 5
    // at the end, which is what makes the onUpgrade < 5 block run on
    // upgraded installs. Fresh installs get the table from onCreate.
    private static final int VERSION = 5;

    public static final String CHAT_AGENT = "agent";
    public static final String CHAT_CONVERSATION = "conversation";

    public static final String ROLE_USER = "user";
    public static final String ROLE_AI = "ai";

    public static class Chat {
        public long id;
        public String title;
        public String kind;
        public String model;
        /** id of this chat's API key in the Prefs key list (v0.9.5);
         *  null/empty = the default key */
        public String apiKeyId;
        public long skillId;
        /** comma-separated skill ids (v3.1: a chat can have several skills) */
        public String skillIds;
        public long created;
        public long updated;

        /** The chat's skill ids as a list (empty = default skill). */
        public List<Long> skillIdList() {
            List<Long> out = new ArrayList<>();
            if (skillIds != null && !skillIds.trim().isEmpty()) {
                for (String s : skillIds.split(",")) {
                    try {
                        long v = Long.parseLong(s.trim());
                        if (v > 0) out.add(v);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            if (out.isEmpty() && skillId > 0) out.add(skillId);
            return out;
        }
    }

    public static class Msg {
        public long id;
        public long chatId;
        public String role;
        public String text;
        public String kind;
        public long created;
    }

    public static class Skill {
        public long id;
        public String name;
        public String prompt;
        public boolean builtin;
    }

    public static class Fact {
        public long id;
        public String fact;
        public long created;
    }

    public static class Setting {
        public String key;
        public String value;
    }

    // ------------------------------------------- review items (v0.9.5, B)
    // ONE table shared by the SRS Revision Bank and the Doubts Bank:
    // kind = "srs" (a quiz question answered wrong) or "doubt" (a
    // question sent to the Tutor with "Ask Riya - Doubt"). SRS rows
    // carry the 4 options as a JSON array plus the correct answer, so
    // the Revision Quiz can re-ask them; doubt rows leave options
    // empty. due/streak are SRS-only (doubts use due = 0).
    public static final String REVIEW_SRS = "srs";
    public static final String REVIEW_DOUBT = "doubt";

    public static class ReviewItem {
        public long id;
        public String kind;
        public String topic;
        public String question;
        public String answer;
        public String userAnswer;
        public String explanation;
        public String options;
        public long due;
        public int streak;
        public long created;
    }

    public AppDb(Context c) {
        super(c, DB, null, VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE chats ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "title TEXT NOT NULL,"
                + "kind TEXT NOT NULL,"
                + "model TEXT,"
                + "api_key_id TEXT,"
                + "skill_id INTEGER NOT NULL DEFAULT 0,"
                + "skill_ids TEXT,"
                + "created INTEGER NOT NULL,"
                + "updated INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE messages ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "chat_id INTEGER NOT NULL,"
                + "role TEXT NOT NULL,"
                + "text TEXT NOT NULL,"
                + "kind TEXT NOT NULL DEFAULT 'text',"
                + "created INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE skills ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "name TEXT NOT NULL,"
                + "prompt TEXT NOT NULL,"
                + "builtin INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE memory ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "fact TEXT NOT NULL,"
                + "created INTEGER NOT NULL)");
        db.execSQL("CREATE TABLE settings ("
                + "key TEXT PRIMARY KEY,"
                + "value TEXT)");
        db.execSQL("CREATE TABLE review_items ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "kind TEXT NOT NULL,"
                + "topic TEXT,"
                + "question TEXT NOT NULL,"
                + "answer TEXT,"
                + "user_answer TEXT,"
                + "explanation TEXT,"
                + "options TEXT,"
                + "due INTEGER NOT NULL DEFAULT 0,"
                + "streak INTEGER NOT NULL DEFAULT 0,"
                + "created INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            // v3.1: chats can hold several skills (comma-separated ids)
            db.execSQL("ALTER TABLE chats ADD COLUMN skill_ids TEXT");
            db.execSQL("UPDATE chats SET skill_ids = CAST(skill_id AS TEXT) "
                    + "WHERE skill_id > 0");
        }
        if (oldVersion < 3) {
            // v0.8.0: Practice mode is gone - drop its sessions table and
            // the Practice chat (with its messages). Library items live in
            // AiDb and are not touched.
            db.execSQL("DROP TABLE IF EXISTS asking_sessions");
            db.execSQL("DELETE FROM messages WHERE chat_id IN "
                    + "(SELECT id FROM chats WHERE kind='asking')");
            db.execSQL("DELETE FROM chats WHERE kind='asking'");
        }
        if (oldVersion < 4) {
            // v0.9.5: each chat can pick its own API key (Prefs key-list
            // id; null/empty = the default key). Fresh installs get the
            // column from onCreate; upgraded installs get it here.
            db.execSQL("ALTER TABLE chats ADD COLUMN api_key_id TEXT");
        }
        if (oldVersion < 5) {
            // v0.9.5 workstream B: the shared SRS + Doubts table.
            // Runs once the coordinator bumps VERSION to 5.
            db.execSQL("CREATE TABLE IF NOT EXISTS review_items ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "kind TEXT NOT NULL,"
                    + "topic TEXT,"
                    + "question TEXT NOT NULL,"
                    + "answer TEXT,"
                    + "user_answer TEXT,"
                    + "explanation TEXT,"
                    + "options TEXT,"
                    + "due INTEGER NOT NULL DEFAULT 0,"
                    + "streak INTEGER NOT NULL DEFAULT 0,"
                    + "created INTEGER NOT NULL)");
        }
    }

    // ----------------------------------------------------------------- chats

    /** Joins skill ids into the comma-separated form stored in the chats table. */
    public static String joinSkillIds(List<Long> ids) {
        StringBuilder b = new StringBuilder();
        if (ids != null) {
            for (Long id : ids) {
                if (id == null || id <= 0) continue;
                if (b.length() > 0) b.append(',');
                b.append(id.longValue());
            }
        }
        return b.toString();
    }

    public long createChat(String title, String kind, String model, long skillId) {
        List<Long> ids = new ArrayList<>();
        if (skillId > 0) ids.add(skillId);
        return createChat(title, kind, model, ids);
    }

    public long createChat(String title, String kind, String model, List<Long> skillIds) {
        long now = System.currentTimeMillis();
        ContentValues v = new ContentValues();
        v.put("title", title);
        v.put("kind", kind);
        v.put("model", model);
        long first = (skillIds != null && !skillIds.isEmpty()) ? skillIds.get(0) : 0;
        v.put("skill_id", first);
        v.put("skill_ids", joinSkillIds(skillIds));
        v.put("created", now);
        v.put("updated", now);
        return getWritableDatabase().insert("chats", null, v);
    }

    /** The single persistent chat of a kind (conversation). */
    public Chat getOrCreateSingleChat(String kind, String title, String model) {
        Chat c = getChatByKind(kind);
        if (c != null) return c;
        long id = createChat(title, kind, model, 0);
        return getChat(id);
    }

    public Chat getChatByKind(String kind) {
        Cursor c = getReadableDatabase().query("chats", null, "kind=?",
                new String[]{kind}, null, null, "id ASC");
        try {
            if (!c.moveToFirst()) return null;
            return chatFromCursor(c);
        } finally {
            c.close();
        }
    }

    public Chat getChat(long id) {
        Cursor c = getReadableDatabase().query("chats", null, "id=?",
                new String[]{String.valueOf(id)}, null, null, null);
        try {
            if (!c.moveToFirst()) return null;
            return chatFromCursor(c);
        } finally {
            c.close();
        }
    }

    public List<Chat> listChats(String kind) {
        List<Chat> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("chats", null, "kind=?",
                new String[]{kind}, null, null, "updated DESC");
        try {
            while (c.moveToNext()) out.add(chatFromCursor(c));
        } finally {
            c.close();
        }
        return out;
    }

    public void updateChatTitle(long id, String title) {
        ContentValues v = new ContentValues();
        v.put("title", title);
        v.put("updated", System.currentTimeMillis());
        getWritableDatabase().update("chats", v, "id=?", new String[]{String.valueOf(id)});
    }

    public void updateChatModel(long id, String model) {
        ContentValues v = new ContentValues();
        v.put("model", model);
        getWritableDatabase().update("chats", v, "id=?", new String[]{String.valueOf(id)});
    }

    /** Sets this chat's API key (Prefs key-list id; "" = the default key). */
    public void updateChatApiKeyId(long id, String apiKeyId) {
        ContentValues v = new ContentValues();
        v.put("api_key_id", apiKeyId == null ? "" : apiKeyId);
        getWritableDatabase().update("chats", v, "id=?", new String[]{String.valueOf(id)});
    }

    public void updateChatSkills(long id, List<Long> skillIds) {
        ContentValues v = new ContentValues();
        long first = (skillIds != null && !skillIds.isEmpty()) ? skillIds.get(0) : 0;
        v.put("skill_id", first);
        v.put("skill_ids", joinSkillIds(skillIds));
        getWritableDatabase().update("chats", v, "id=?", new String[]{String.valueOf(id)});
    }

    public void touchChat(long id) {
        ContentValues v = new ContentValues();
        v.put("updated", System.currentTimeMillis());
        getWritableDatabase().update("chats", v, "id=?", new String[]{String.valueOf(id)});
    }

    /** Deletes the chat and its messages. Library items are NOT touched. */
    public void deleteChat(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("messages", "chat_id=?", new String[]{String.valueOf(id)});
        db.delete("chats", "id=?", new String[]{String.valueOf(id)});
    }

    private static Chat chatFromCursor(Cursor c) {
        Chat ch = new Chat();
        ch.id = c.getLong(c.getColumnIndexOrThrow("id"));
        ch.title = c.getString(c.getColumnIndexOrThrow("title"));
        ch.kind = c.getString(c.getColumnIndexOrThrow("kind"));
        ch.model = c.getString(c.getColumnIndexOrThrow("model"));
        int ak = c.getColumnIndex("api_key_id");
        ch.apiKeyId = ak >= 0 ? c.getString(ak) : null;
        ch.skillId = c.getLong(c.getColumnIndexOrThrow("skill_id"));
        int si = c.getColumnIndex("skill_ids");
        ch.skillIds = si >= 0 ? c.getString(si) : null;
        ch.created = c.getLong(c.getColumnIndexOrThrow("created"));
        ch.updated = c.getLong(c.getColumnIndexOrThrow("updated"));
        return ch;
    }

    // -------------------------------------------------------------- messages

    public long addMessage(long chatId, String role, String text, String kind) {
        ContentValues v = new ContentValues();
        v.put("chat_id", chatId);
        v.put("role", role);
        v.put("text", text);
        v.put("kind", kind == null ? "text" : kind);
        v.put("created", System.currentTimeMillis());
        long id = getWritableDatabase().insert("messages", null, v);
        touchChat(chatId);
        return id;
    }

    public List<Msg> listMessages(long chatId) {
        List<Msg> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("messages", null, "chat_id=?",
                new String[]{String.valueOf(chatId)}, null, null, "id ASC");
        try {
            while (c.moveToNext()) out.add(msgFromCursor(c));
        } finally {
            c.close();
        }
        return out;
    }

    /** Last N messages, oldest-first (for prompt history). Uses LIMIT - it
     *  no longer loads the whole chat into memory first. */
    public List<Msg> lastMessages(long chatId, int n) {
        List<Msg> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("messages", null, "chat_id=?",
                new String[]{String.valueOf(chatId)}, null, null, "id DESC",
                String.valueOf(Math.max(1, n)));
        try {
            while (c.moveToNext()) out.add(msgFromCursor(c));
        } finally {
            c.close();
        }
        // query returned newest-first; flip back to oldest-first
        List<Msg> rev = new ArrayList<>(out.size());
        for (int i = out.size() - 1; i >= 0; i--) rev.add(out.get(i));
        return rev;
    }

    public Msg getMessage(long id) {
        Cursor c = getReadableDatabase().query("messages", null, "id=?",
                new String[]{String.valueOf(id)}, null, null, null);
        try {
            if (!c.moveToFirst()) return null;
            return msgFromCursor(c);
        } finally {
            c.close();
        }
    }

    public void deleteMessage(long id) {
        getWritableDatabase().delete("messages", "id=?", new String[]{String.valueOf(id)});
    }

    /** Changes a message's text (edit your own message, v0.9.5). */
    public void updateMessageText(long id, String text) {
        ContentValues v = new ContentValues();
        v.put("text", text == null ? "" : text);
        getWritableDatabase().update("messages", v, "id=?", new String[]{String.valueOf(id)});
    }

    /** Changes a message's kind (used to tag a reply as a saved web app). */
    public void updateMessageKind(long id, String kind) {
        ContentValues v = new ContentValues();
        v.put("kind", kind == null ? "text" : kind);
        getWritableDatabase().update("messages", v, "id=?", new String[]{String.valueOf(id)});
    }

    /**
     * Deletes a user+AI message pair: the message plus its partner
     * (the AI reply after a user message, or the user message before
     * an AI message). If no partner exists, deletes just the message.
     */
    public void deleteMessagePair(long chatId, long messageId) {
        List<Msg> all = listMessages(chatId);
        int idx = -1;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id == messageId) {
                idx = i;
                break;
            }
        }
        if (idx < 0) return;
        Msg m = all.get(idx);
        SQLiteDatabase db = getWritableDatabase();
        db.delete("messages", "id=?", new String[]{String.valueOf(messageId)});
        if (ROLE_USER.equals(m.role) && idx + 1 < all.size()
                && ROLE_AI.equals(all.get(idx + 1).role)) {
            db.delete("messages", "id=?", new String[]{String.valueOf(all.get(idx + 1).id)});
        } else if (ROLE_AI.equals(m.role) && idx - 1 >= 0
                && ROLE_USER.equals(all.get(idx - 1).role)) {
            db.delete("messages", "id=?", new String[]{String.valueOf(all.get(idx - 1).id)});
        }
    }

    /**
     * The pair a message belongs to, for multi-select delete: a user
     * message is its own pair key; an AI message belongs to the user
     * message right before it (or to itself when it has no user message
     * before it, e.g. a lone AI message). Two messages share a pair key
     * exactly when deleteMessagePair would delete them together.
     */
    public static long pairKey(List<Msg> msgs, int position) {
        if (msgs == null || position < 0 || position >= msgs.size()) return -1;
        Msg m = msgs.get(position);
        if (ROLE_USER.equals(m.role)) return m.id;
        if (position - 1 >= 0 && ROLE_USER.equals(msgs.get(position - 1).role)) {
            return msgs.get(position - 1).id;
        }
        return m.id;
    }

    /** Deletes every message belonging to any of the given pair keys. */
    public void deletePairs(long chatId, java.util.Set<Long> pairKeys) {
        if (pairKeys == null || pairKeys.isEmpty()) return;
        List<Msg> all = listMessages(chatId);
        SQLiteDatabase db = getWritableDatabase();
        for (int i = 0; i < all.size(); i++) {
            if (pairKeys.contains(pairKey(all, i))) {
                db.delete("messages", "id=?", new String[]{String.valueOf(all.get(i).id)});
            }
        }
    }

    /** Deletes all messages in a chat (the chat itself stays). */
    public void deleteAllMessages(long chatId) {
        getWritableDatabase().delete("messages", "chat_id=?",
                new String[]{String.valueOf(chatId)});
    }

    private static Msg msgFromCursor(Cursor c) {
        Msg m = new Msg();
        m.id = c.getLong(c.getColumnIndexOrThrow("id"));
        m.chatId = c.getLong(c.getColumnIndexOrThrow("chat_id"));
        m.role = c.getString(c.getColumnIndexOrThrow("role"));
        m.text = c.getString(c.getColumnIndexOrThrow("text"));
        m.kind = c.getString(c.getColumnIndexOrThrow("kind"));
        m.created = c.getLong(c.getColumnIndexOrThrow("created"));
        return m;
    }

    // ---------------------------------------------------------------- skills

    public long addSkill(String name, String prompt, boolean builtin) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("prompt", prompt);
        v.put("builtin", builtin ? 1 : 0);
        return getWritableDatabase().insert("skills", null, v);
    }

    public Skill getSkill(long id) {
        Cursor c = getReadableDatabase().query("skills", null, "id=?",
                new String[]{String.valueOf(id)}, null, null, null);
        try {
            if (!c.moveToFirst()) return null;
            return skillFromCursor(c);
        } finally {
            c.close();
        }
    }

    public Skill getSkillByName(String name) {
        Cursor c = getReadableDatabase().query("skills", null, "name=?",
                new String[]{name}, null, null, null);
        try {
            if (!c.moveToFirst()) return null;
            return skillFromCursor(c);
        } finally {
            c.close();
        }
    }

    /** Skills for the given ids, in the order the ids were passed. */
    public List<Skill> getSkillsByIds(List<Long> ids) {
        List<Skill> out = new ArrayList<>();
        if (ids == null) return out;
        for (Long id : ids) {
            if (id == null) continue;
            Skill s = getSkill(id);
            if (s != null) out.add(s);
        }
        return out;
    }

    public List<Skill> listSkills() {
        List<Skill> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("skills", null, null, null, null, null,
                "builtin DESC, name ASC");
        try {
            while (c.moveToNext()) out.add(skillFromCursor(c));
        } finally {
            c.close();
        }
        return out;
    }

    public void updateSkill(long id, String name, String prompt) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("prompt", prompt);
        getWritableDatabase().update("skills", v, "id=?", new String[]{String.valueOf(id)});
    }

    /** Only custom skills can be deleted; built-ins are protected. */
    public void deleteSkill(long id) {
        getWritableDatabase().delete("skills", "id=? AND builtin=0",
                new String[]{String.valueOf(id)});
    }

    private static Skill skillFromCursor(Cursor c) {
        Skill s = new Skill();
        s.id = c.getLong(c.getColumnIndexOrThrow("id"));
        s.name = c.getString(c.getColumnIndexOrThrow("name"));
        s.prompt = c.getString(c.getColumnIndexOrThrow("prompt"));
        s.builtin = c.getInt(c.getColumnIndexOrThrow("builtin")) == 1;
        return s;
    }

    // ---------------------------------------------------------------- memory
    //
    // Dedupe (v0.12.0): facts arriving from chats (the [MEMORY:] marker,
    // Suggest-from-chats / Memory Builder, notification replies) used
    // to be compared as exact text only, so "Mera naam Rahul hai",
    // "My name is Rahul." and "mera naam rahul" all saved separately.
    // Every add path now normalizes (case, punctuation, whitespace,
    // Devanagari digits, common Hindi/Hinglish/English word variants)
    // and compares against existing facts; a duplicate merges into the
    // existing row (keeping the longer, more detailed wording) instead
    // of creating a new one. No schema change: VERSION and the memory
    // table are untouched, so old installs/backups are unaffected.

    /** Serializes memory dedupe across AppDb instances/threads. */
    private static final Object MEMORY_LOCK = new Object();

    /** Outcome of one deduped memory add. */
    public static class MemoryAddResult {
        /** Row id of the fact (existing row when merged/skipped), -1 if blank. */
        public long id = -1;
        /** A brand-new fact row was created. */
        public boolean added;
        /** An existing fact was updated with the new, fuller wording. */
        public boolean merged;
        /** Already known (or blank): nothing was written. */
        public boolean skipped;
    }

    /** Honest counts for a batch of memory adds. */
    public static class MemoryBatchResult {
        public int added;
        public int merged;
        public int skipped;

        public int total() {
            return added + merged + skipped;
        }
    }

    /**
     * Canonical form of a fact for duplicate comparison: lower-cased,
     * punctuation/symbols dropped, whitespace collapsed, Devanagari
     * digits folded to ASCII, and common Hindi (Devanagari + Hinglish)
     * / English variants mapped to one token (mera/meri/मेरा -> my,
     * naam/नाम -> name, pariksha/परीक्षा -> exam, kamzor/कमजोर -> weak,
     * maths/math/mathematics/गणित -> maths, ...). Filler words that
     * differ between languages (is/hai/है, ka/ki/ke, in/mein/में, the,
     * a...) are dropped, so "My name is Rahul" and "Mera naam Rahul
     * hai" normalize identically. The stored fact text itself is never
     * rewritten by this - it only decides sameness.
     */
    public static String normalizeMemoryFact(String fact) {
        List<String> tokens = memoryTokens(fact);
        StringBuilder b = new StringBuilder();
        for (String token : tokens) {
            if (b.length() > 0) b.append(' ');
            b.append(token);
        }
        return b.toString();
    }

    /** Normalized, variant-mapped, filler-free tokens of a fact. */
    private static List<String> memoryTokens(String fact) {
        List<String> out = new ArrayList<>();
        if (fact == null) return out;
        String lower = fact.toLowerCase(Locale.ROOT);
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i <= lower.length(); i++) {
            char ch = i < lower.length() ? lower.charAt(i) : ' ';
            if (ch >= '\u0966' && ch <= '\u096f') ch = (char) ('0' + ch - '\u0966');
            int type = Character.getType(ch);
            boolean keep = Character.isLetterOrDigit(ch)
                    || type == Character.NON_SPACING_MARK
                    || type == Character.COMBINING_SPACING_MARK;
            if (keep) {
                cur.append(ch);
            } else if (cur.length() > 0) {
                addMemoryToken(out, cur.toString());
                cur.setLength(0);
            }
        }
        return out;
    }

    private static void addMemoryToken(List<String> out, String token) {
        String mapped = MEMORY_VARIANTS.get(token);
        if (mapped != null) token = mapped;
        if (!token.isEmpty() && !MEMORY_FILLER.contains(token)) out.add(token);
    }

    /** Hindi/Hinglish/English variants -> one canonical token. */
    private static final Map<String, String> MEMORY_VARIANTS = buildMemoryVariants();
    /** Cross-language filler dropped before comparison. */
    private static final Set<String> MEMORY_FILLER = buildMemoryFiller();

    private static Map<String, String> buildMemoryVariants() {
        Map<String, String> m = new HashMap<>();
        String[][] groups = {
                {"my", "mera", "meri", "mere", "\u092e\u0947\u0930\u093e",
                        "\u092e\u0947\u0930\u0940", "\u092e\u0947\u0930\u0947"},
                {"i", "main", "mein-i", "\u092e\u0948\u0902"},
                {"name", "naam", "\u0928\u093e\u092e"},
                {"exam", "pariksha", "pareeksha", "\u092a\u0930\u0940\u0915\u094d\u0937\u093e"},
                {"preparation", "taiyari", "taiyaari", "preparing", "prepare",
                        "\u0924\u0948\u092f\u093e\u0930\u0940"},
                {"class", "kaksha", "\u0915\u0915\u094d\u0937\u093e"},
                {"student", "vidyarthi", "chhatra",
                        "\u0935\u093f\u0926\u094d\u092f\u093e\u0930\u094d\u0925\u0940",
                        "\u091b\u093e\u0924\u094d\u0930"},
                {"weak", "kamzor", "kamjor", "\u0915\u092e\u091c\u094b\u0930"},
                {"strong", "mazboot", "majboot", "\u092e\u091c\u092c\u0942\u0924"},
                {"like", "likes", "pasand", "\u092a\u0938\u0902\u0926"},
                {"dislike", "napasand", "\u0928\u093e\u092a\u0938\u0902\u0926"},
                {"subject", "vishay", "\u0935\u093f\u0937\u092f"},
                {"maths", "math", "mathematics", "ganit", "\u0917\u0923\u093f\u0924"},
                {"english", "angrezi", "angreji",
                        "\u0905\u0902\u0917\u094d\u0930\u0947\u091c\u0940"},
                {"hindi", "\u0939\u093f\u0902\u0926\u0940"},
                {"science", "vigyan", "\u0935\u093f\u091c\u094d\u091e\u093e\u0928"},
                {"goal", "lakshya", "target", "\u0932\u0915\u094d\u0937\u094d\u092f"},
                {"school", "vidyalaya", "\u0935\u093f\u0926\u094d\u092f\u093e\u0932\u092f"},
                {"village", "gaon", "ganv", "\u0917\u093e\u0901\u0935"},
                {"city", "shahar", "sheher", "\u0936\u0939\u0930"},
                {"age", "umar", "umra", "\u0909\u092e\u094d\u0930"},
                {"year", "years", "saal", "sal", "\u0938\u093e\u0932"},
                {"want", "wants", "chahata", "chahta", "chahati", "chahti",
                        "\u091a\u093e\u0939\u0924\u093e", "\u091a\u093e\u0939\u0924\u0940"},
                {"become", "banna", "banana", "\u092c\u0928\u0928\u093e"},
                {"study", "padhai", "padhna", "studying",
                        "\u092a\u0922\u093c\u093e\u0908", "\u092a\u0922\u093c\u0928\u093e"},
                {"not", "nahi", "nahin", "no", "never",
                        "\u0928\u0939\u0940\u0902", "\u0928\u0939\u0940"},
                {"and", "aur", "\u0914\u0930"},
                {"very", "bahut", "bohot", "\u092c\u0939\u0941\u0924"},
                {"also", "bhi", "\u092d\u0940"},
        };
        for (String[] group : groups) {
            for (int i = 1; i < group.length; i++) m.put(group[i], group[0]);
        }
        return m;
    }

    private static Set<String> buildMemoryFiller() {
        Set<String> s = new HashSet<>();
        String[] filler = {"is", "are", "am", "was", "were", "the", "a", "an",
                "of", "in", "on", "at", "to", "for", "hai", "hain", "tha",
                "thi", "ka", "ki", "ke", "ko", "mein", "me", "par", "pe",
                "se", "hu", "hoon", "ho", "hoga", "hogi",
                "\u0939\u0948", "\u0939\u0948\u0902", "\u0925\u093e",
                "\u0925\u0940", "\u0915\u093e", "\u0915\u0940",
                "\u0915\u0947", "\u0915\u094b", "\u092e\u0947\u0902",
                "\u092a\u0930", "\u0938\u0947", "\u0939\u0942\u0901"};
        for (String f : filler) s.add(f);
        return s;
    }

    /**
     * True when two facts say the same thing closely enough that
     * keeping both would be a duplicate: identical after
     * normalization, same token set in any order, one contained in
     * the other (the fuller wording wins), or >=85% token overlap on
     * a longer fact. Facts that disagree on a number ("Class 10" vs
     * "Class 12") or on negation ("weak in Maths" vs "not weak in
     * Maths") are never merged.
     */
    public static boolean isSameMemoryFact(String a, String b) {
        List<String> ta = memoryTokens(a);
        List<String> tb = memoryTokens(b);
        if (ta.isEmpty() || tb.isEmpty()) return false;
        Set<String> sa = new HashSet<>(ta);
        Set<String> sb = new HashSet<>(tb);
        if (!numericTokens(sa).equals(numericTokens(sb))
                && !numericTokens(sa).isEmpty() && !numericTokens(sb).isEmpty()) {
            return false;
        }
        if (sa.contains("not") != sb.contains("not")) return false;
        if (sa.equals(sb)) return true;
        Set<String> smaller = sa.size() <= sb.size() ? sa : sb;
        Set<String> larger = smaller == sa ? sb : sa;
        if (smaller.size() >= 2 && larger.containsAll(smaller)) return true;
        if (smaller.size() < 4) return false;
        int common = 0;
        for (String token : smaller) if (larger.contains(token)) common++;
        int union = sa.size() + sb.size() - common;
        return union > 0 && (double) common / union >= 0.85;
    }

    private static Set<String> numericTokens(Set<String> tokens) {
        Set<String> out = new HashSet<>();
        for (String token : tokens) {
            boolean numeric = !token.isEmpty();
            for (int i = 0; i < token.length(); i++) {
                if (!Character.isDigit(token.charAt(i))) numeric = false;
            }
            if (numeric) out.add(token);
        }
        return out;
    }

    /** The existing fact this one duplicates, or null. */
    private Fact findDuplicateMemory(String fact, List<Fact> existing) {
        for (Fact f : existing) {
            if (isSameMemoryFact(fact, f.fact)) return f;
        }
        return null;
    }

    /**
     * True when this fact is already remembered, under normalization /
     * variant comparison - not just exact text (see
     * {@link #isSameMemoryFact}).
     */
    public boolean hasMemory(String fact) {
        if (fact == null || fact.trim().isEmpty()) return false;
        return findDuplicateMemory(fact, listMemory()) != null;
    }

    /**
     * Adds a fact unless it duplicates an existing one. A duplicate
     * merges into the existing row: the longer/more detailed wording
     * is kept (and the row's date refreshed when the wording actually
     * improves); an equal/shorter duplicate writes nothing. Returns
     * the row id (existing id for merge/skip), or -1 for blank input.
     * Callers that report counts should use
     * {@link #addMemoryDeduped(String)} / {@link #addMemoriesDeduped}.
     */
    public long addMemory(String fact) {
        return addMemoryDeduped(fact).id;
    }

    /** As {@link #addMemory(String)}, reporting added vs merged vs skipped. */
    public MemoryAddResult addMemoryDeduped(String fact) {
        synchronized (MEMORY_LOCK) {
            return addMemoryDedupedLocked(fact);
        }
    }

    private MemoryAddResult addMemoryDedupedLocked(String fact) {
        MemoryAddResult r = new MemoryAddResult();
        String clean = fact == null ? "" : fact.trim();
        if (clean.isEmpty()) {
            r.skipped = true;
            return r;
        }
        Fact existing = findDuplicateMemory(clean, listMemory());
        if (existing == null) {
            ContentValues v = new ContentValues();
            v.put("fact", clean);
            v.put("created", System.currentTimeMillis());
            r.id = getWritableDatabase().insert("memory", null, v);
            r.added = r.id > 0;
            r.skipped = !r.added;
            return r;
        }
        r.id = existing.id;
        if (isFullerFact(clean, existing.fact)) {
            ContentValues v = new ContentValues();
            v.put("fact", clean);
            v.put("created", System.currentTimeMillis());
            getWritableDatabase().update("memory", v, "id=?",
                    new String[]{String.valueOf(existing.id)});
            r.merged = true;
        } else {
            r.skipped = true;
        }
        return r;
    }

    /** New wording wins only when it carries strictly more detail. */
    private static boolean isFullerFact(String candidate, String existing) {
        int candidateTokens = new HashSet<>(memoryTokens(candidate)).size();
        int existingTokens = new HashSet<>(memoryTokens(existing)).size();
        if (candidateTokens != existingTokens) {
            return candidateTokens > existingTokens;
        }
        return candidate.length() > existing.length() + 8;
    }

    /**
     * Adds a batch (e.g. Memory Builder suggestions) with dedupe both
     * against stored facts AND within the batch itself - each fact is
     * checked against everything added before it in the same batch.
     */
    public MemoryBatchResult addMemoriesDeduped(List<String> facts) {
        MemoryBatchResult batch = new MemoryBatchResult();
        if (facts == null) return batch;
        for (String fact : facts) {
            MemoryAddResult r = addMemoryDeduped(fact);
            if (r.added) batch.added++;
            else if (r.merged) batch.merged++;
            else batch.skipped++;
        }
        return batch;
    }

    /**
     * Merges duplicates already stored by older builds (exact,
     * normalized or variant duplicates), keeping the fullest wording
     * of each fact. Returns how many duplicate rows were removed.
     * Safe to call repeatedly; a clean memory removes 0.
     */
    public int dedupeExistingMemory() {
        synchronized (MEMORY_LOCK) {
            return dedupeExistingMemoryLocked();
        }
    }

    private int dedupeExistingMemoryLocked() {
        List<Fact> facts = listMemory();
        int removed = 0;
        for (int i = 0; i < facts.size(); i++) {
            Fact keep = facts.get(i);
            if (keep == null) continue;
            for (int j = i + 1; j < facts.size(); j++) {
                Fact other = facts.get(j);
                if (other == null || !isSameMemoryFact(keep.fact, other.fact)) {
                    continue;
                }
                if (isFullerFact(other.fact, keep.fact)) {
                    ContentValues v = new ContentValues();
                    v.put("fact", other.fact);
                    getWritableDatabase().update("memory", v, "id=?",
                            new String[]{String.valueOf(keep.id)});
                    keep.fact = other.fact;
                }
                deleteMemory(other.id);
                facts.set(j, null);
                removed++;
            }
        }
        return removed;
    }

    public void deleteMemory(long id) {
        getWritableDatabase().delete("memory", "id=?", new String[]{String.valueOf(id)});
    }

    public List<Fact> listMemory() {
        List<Fact> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("memory", null, null, null, null, null, "created DESC");
        try {
            while (c.moveToNext()) {
                Fact f = new Fact();
                f.id = c.getLong(c.getColumnIndexOrThrow("id"));
                f.fact = c.getString(c.getColumnIndexOrThrow("fact"));
                f.created = c.getLong(c.getColumnIndexOrThrow("created"));
                out.add(f);
            }
        } finally {
            c.close();
        }
        return out;
    }

    /** All facts as one block, for prepending to a system prompt. */
    public String memoryBlock() {
        List<Fact> facts = listMemory();
        if (facts.isEmpty()) return "";
        StringBuilder b = new StringBuilder();
        b.append("\n\n[Things to remember about the student]\n");
        for (Fact f : facts) b.append("- ").append(f.fact).append('\n');
        return b.toString();
    }

    // -------------------------------------------------------------- settings

    public String getSetting(String key, String def) {
        Cursor c = getReadableDatabase().query("settings", null, "key=?",
                new String[]{key}, null, null, null);
        try {
            if (!c.moveToFirst()) return def;
            return c.getString(c.getColumnIndexOrThrow("value"));
        } finally {
            c.close();
        }
    }

    public void setSetting(String key, String value) {
        ContentValues v = new ContentValues();
        v.put("key", key);
        v.put("value", value);
        SQLiteDatabase db = getWritableDatabase();
        int n = db.update("settings", v, "key=?", new String[]{key});
        if (n == 0) db.insert("settings", null, v);
    }

    /** All key/value rows of the settings table, for backup. */
    public List<Setting> listSettings() {
        List<Setting> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("settings", null, null, null, null, null, "key ASC");
        try {
            while (c.moveToNext()) {
                Setting s = new Setting();
                s.key = c.getString(c.getColumnIndexOrThrow("key"));
                s.value = c.getString(c.getColumnIndexOrThrow("value"));
                out.add(s);
            }
        } finally {
            c.close();
        }
        return out;
    }

    // --------------------------------------------- review items (v0.9.5 B)
    //
    // The SRS algorithm, in full (tiny on purpose):
    // - a wrong quiz answer is saved due NOW, streak 0.
    // - grading Know: streak + 1; due = now + 3 days, or + 7 days once
    //   the streak reaches 2 (two Knows in a row). Grading Don't Know:
    //   streak = 0; due = tomorrow. That is the whole algorithm.
    private static final long DAY_MS = 24L * 60L * 60L * 1000L;

    /** The 4 options of a quiz question as one JSON array string. */
    public static String optionsJson(String[] options) {
        JSONArray arr = new JSONArray();
        if (options != null) {
            for (int k = 0; k < 4; k++) {
                arr.put(k < options.length && options[k] != null ? options[k] : "");
            }
        }
        return arr.toString();
    }

    /**
     * Saves a wrong quiz answer into the Revision Bank. Upserts on the
     * question text (kind='srs'): answering the same question wrong
     * again (e.g. replaying the quiz) refreshes it to due-now instead
     * of making a duplicate card.
     */
    public long saveSrsItem(String topic, String question, String[] options,
                            String correctAnswer, String userAnswer, String explanation) {
        if (question == null || question.trim().isEmpty()) return -1;
        String q = question.trim();
        SQLiteDatabase db = getWritableDatabase();
        Cursor c = db.query("review_items", new String[]{"id"}, "kind=? AND question=?",
                new String[]{REVIEW_SRS, q}, null, null, null);
        long existing = -1;
        try {
            if (c.moveToFirst()) existing = c.getLong(0);
        } finally {
            c.close();
        }
        ContentValues v = new ContentValues();
        v.put("kind", REVIEW_SRS);
        v.put("topic", topic == null ? "" : topic);
        v.put("question", q);
        v.put("answer", correctAnswer == null ? "" : correctAnswer);
        v.put("user_answer", userAnswer == null ? "" : userAnswer);
        v.put("explanation", explanation == null ? "" : explanation);
        v.put("options", optionsJson(options));
        v.put("due", System.currentTimeMillis());
        v.put("streak", 0);
        if (existing > 0) {
            db.update("review_items", v, "id=?", new String[]{String.valueOf(existing)});
            return existing;
        }
        v.put("created", System.currentTimeMillis());
        return db.insert("review_items", null, v);
    }

    /** SRS cards whose due date has arrived, oldest-due first. */
    public List<ReviewItem> listDueSrs() {
        List<ReviewItem> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("review_items", null,
                "kind=? AND due<=?", new String[]{REVIEW_SRS,
                        String.valueOf(System.currentTimeMillis())},
                null, null, "due ASC");
        try {
            while (c.moveToNext()) out.add(reviewItemFromCursor(c));
        } finally {
            c.close();
        }
        return out;
    }

    /** All SRS cards (for counts / next-due display), due-soonest first. */
    public List<ReviewItem> listSrsAll() {
        List<ReviewItem> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("review_items", null,
                "kind=?", new String[]{REVIEW_SRS}, null, null, "due ASC");
        try {
            while (c.moveToNext()) out.add(reviewItemFromCursor(c));
        } finally {
            c.close();
        }
        return out;
    }

    public int countDueSrs() {
        Cursor c = getReadableDatabase().query("review_items", new String[]{"id"},
                "kind=? AND due<=?", new String[]{REVIEW_SRS,
                        String.valueOf(System.currentTimeMillis())},
                null, null, null);
        try {
            return c.getCount();
        } finally {
            c.close();
        }
    }

    /**
     * Grades one SRS card. Know: streak + 1, due in 3 days (7 days
     * once the streak hits 2). Don't Know: streak reset, due tomorrow.
     */
    public void gradeSrs(long id, boolean known) {
        ReviewItem it = getReviewItem(id);
        if (it == null || !REVIEW_SRS.equals(it.kind)) return;
        long now = System.currentTimeMillis();
        ContentValues v = new ContentValues();
        if (known) {
            int streak = it.streak + 1;
            v.put("streak", streak);
            v.put("due", now + (streak >= 2 ? 7L : 3L) * DAY_MS);
        } else {
            v.put("streak", 0);
            v.put("due", now + DAY_MS);
        }
        getWritableDatabase().update("review_items", v, "id=?",
                new String[]{String.valueOf(id)});
    }

    /** Saves a doubt sent to the Tutor (kind='doubt', never due). */
    public long addDoubt(String topic, String question, String answer, String userAnswer) {
        if (question == null || question.trim().isEmpty()) return -1;
        ContentValues v = new ContentValues();
        v.put("kind", REVIEW_DOUBT);
        v.put("topic", topic == null ? "" : topic);
        v.put("question", question.trim());
        v.put("answer", answer == null ? "" : answer);
        v.put("user_answer", userAnswer == null ? "" : userAnswer);
        v.put("explanation", "");
        v.put("options", "");
        v.put("due", 0);
        v.put("streak", 0);
        v.put("created", System.currentTimeMillis());
        return getWritableDatabase().insert("review_items", null, v);
    }

    /** All doubts, grouped by topic by the caller, newest first per topic. */
    public List<ReviewItem> listDoubts() {
        List<ReviewItem> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("review_items", null,
                "kind=?", new String[]{REVIEW_DOUBT}, null, null,
                "topic ASC, created DESC");
        try {
            while (c.moveToNext()) out.add(reviewItemFromCursor(c));
        } finally {
            c.close();
        }
        return out;
    }

    public ReviewItem getReviewItem(long id) {
        Cursor c = getReadableDatabase().query("review_items", null, "id=?",
                new String[]{String.valueOf(id)}, null, null, null);
        try {
            if (!c.moveToFirst()) return null;
            return reviewItemFromCursor(c);
        } finally {
            c.close();
        }
    }

    public void deleteReviewItem(long id) {
        getWritableDatabase().delete("review_items", "id=?",
                new String[]{String.valueOf(id)});
    }

    private static ReviewItem reviewItemFromCursor(Cursor c) {
        ReviewItem r = new ReviewItem();
        r.id = c.getLong(c.getColumnIndexOrThrow("id"));
        r.kind = c.getString(c.getColumnIndexOrThrow("kind"));
        r.topic = c.getString(c.getColumnIndexOrThrow("topic"));
        r.question = c.getString(c.getColumnIndexOrThrow("question"));
        r.answer = c.getString(c.getColumnIndexOrThrow("answer"));
        r.userAnswer = c.getString(c.getColumnIndexOrThrow("user_answer"));
        r.explanation = c.getString(c.getColumnIndexOrThrow("explanation"));
        r.options = c.getString(c.getColumnIndexOrThrow("options"));
        r.due = c.getLong(c.getColumnIndexOrThrow("due"));
        r.streak = c.getInt(c.getColumnIndexOrThrow("streak"));
        r.created = c.getLong(c.getColumnIndexOrThrow("created"));
        return r;
    }

    // ------------------------------------------------------- restore helpers
    // (used by Backup only: re-insert rows with their original timestamps)

    /** Re-inserts a chat with its original timestamps (backup restore). */
    public long restoreChat(String title, String kind, String model, String skillIds,
                            long created, long updated) {
        return restoreChat(title, kind, model, skillIds, created, updated, "");
    }

    /** Same, keeping the chat's picked API key id (v0.9.5). */
    public long restoreChat(String title, String kind, String model, String skillIds,
                            long created, long updated, String apiKeyId) {
        ContentValues v = new ContentValues();
        v.put("title", title);
        v.put("kind", kind);
        v.put("model", model);
        v.put("api_key_id", apiKeyId == null ? "" : apiKeyId);
        long first = 0;
        if (skillIds != null && !skillIds.trim().isEmpty()) {
            try {
                first = Long.parseLong(skillIds.split(",")[0].trim());
            } catch (NumberFormatException ignored) {
            }
        }
        v.put("skill_id", first);
        v.put("skill_ids", skillIds == null ? "" : skillIds);
        v.put("created", created);
        v.put("updated", updated);
        return getWritableDatabase().insert("chats", null, v);
    }

    /** Re-inserts a message with its original timestamp (backup restore). */
    public long restoreMessage(long chatId, String role, String text, String kind, long created) {
        ContentValues v = new ContentValues();
        v.put("chat_id", chatId);
        v.put("role", role);
        v.put("text", text);
        v.put("kind", kind == null ? "text" : kind);
        v.put("created", created);
        return getWritableDatabase().insert("messages", null, v);
    }

    /** All review items (SRS + doubts) for backup. */
    public List<ReviewItem> listAllReviewItems() {
        List<ReviewItem> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("review_items", null, null, null,
                null, null, "created ASC");
        try {
            while (c.moveToNext()) out.add(reviewItemFromCursor(c));
        } finally {
            c.close();
        }
        return out;
    }

    /** Re-inserts a review item with original timestamps (backup restore). */
    public long restoreReviewItem(String kind, String topic, String question,
                                  String answer, String userAnswer, String explanation,
                                  String options, long due, int streak, long created) {
        ContentValues v = new ContentValues();
        v.put("kind", kind == null ? REVIEW_SRS : kind);
        v.put("topic", topic == null ? "" : topic);
        v.put("question", question == null ? "" : question);
        v.put("answer", answer == null ? "" : answer);
        v.put("user_answer", userAnswer == null ? "" : userAnswer);
        v.put("explanation", explanation == null ? "" : explanation);
        v.put("options", options == null ? "" : options);
        v.put("due", due);
        v.put("streak", streak);
        v.put("created", created);
        return getWritableDatabase().insert("review_items", null, v);
    }

    /**
     * Re-inserts a memory fact with its original timestamp (backup
     * restore). A fact that duplicates one already restored/stored
     * merges into that row instead of duplicating it (fullest wording
     * kept, earliest timestamp kept); returns the existing row id
     * then, so restore counts based on row creation should compare
     * against a pre-restore snapshot if they need exact numbers.
     */
    public long restoreMemory(String fact, long created) {
        synchronized (MEMORY_LOCK) {
            return restoreMemoryLocked(fact, created);
        }
    }

    private long restoreMemoryLocked(String fact, long created) {
        String clean = fact == null ? "" : fact.trim();
        if (clean.isEmpty()) return -1;
        Fact existing = findDuplicateMemory(clean, listMemory());
        if (existing != null) {
            ContentValues v = new ContentValues();
            if (isFullerFact(clean, existing.fact)) v.put("fact", clean);
            if (created > 0 && created < existing.created) {
                v.put("created", created);
            }
            if (v.size() > 0) {
                getWritableDatabase().update("memory", v, "id=?",
                        new String[]{String.valueOf(existing.id)});
            }
            return existing.id;
        }
        ContentValues v = new ContentValues();
        v.put("fact", clean);
        v.put("created", created);
        return getWritableDatabase().insert("memory", null, v);
    }
}
