package com.spdev.mypetgolu;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Scheduled messages ("5 baje yaad dilana RRB form"): one-shot messages
 * the user asks for in Chats/Talk/Live, or creates manually on the
 * Schedules screen, persisted in the shared "golu_study"
 * preferences under key {@code scheduled_messages} as a JSON array of
 * {id, triggerMillis, text, chatTitle, done, source}. {@code source}
 * ("manual" / "ai") was added in v0.11.1; older stored items and older
 * backups simply have no source and read back as "" - the format is
 * otherwise unchanged, so old backups still restore and new backups
 * still load in older builds (unknown keys are ignored there).
 *
 * Manual entries deliver exactly what the user typed. AI entries must
 * carry a message Golu composed for delivery time, never the user's
 * raw instruction or meta text like 'Prompt for messages - "..."' -
 * {@link #cleanAiMessage} guards that on every AI path.
 *
 * Each pending item arms its own AlarmManager alarm (exact when the
 * system allows exact alarms, inexact while-idle fallback otherwise,
 * same pattern as ReminderReceiver) that fires ScheduleReceiver with the
 * item id. BootReceiver / restore should call {@link #rescheduleAll}.
 */
public final class ScheduleStore {

    private static final String PREFS = "golu_study";
    private static final String KEY = "scheduled_messages";

    /** Items missed by more than this while the phone was off are dropped. */
    private static final long MAX_LATE_MILLIS = 24L * 60L * 60L * 1000L;

    private static final Object LOCK = new Object();

    private ScheduleStore() {
    }

    /** One scheduled message. */
    public static class Item {
        public long id;
        public long trigger;
        public String text = "";
        public String chatTitle = "";
        public boolean done;
        /** "manual" (typed on the Schedules screen), "ai", or "" (old data). */
        public String source = "";
    }

    // ------------------------------------------------------------- public API

    /**
     * Stores an AI-scheduled message for {@code triggerMillis} and arms
     * its alarm. The text passes through {@link #cleanAiMessage} first,
     * so a model that hands over its prompt/instruction instead of a
     * composed delivery message cannot leak that meta text to the user.
     * Returns the stored item, or null for blank text / a time that is
     * not in the future.
     */
    public static Item schedule(Context c, long triggerMillis, String text) {
        return schedule(c, triggerMillis, text, "");
    }

    /** As {@link #schedule(Context, long, String)} with a target chat title. */
    public static Item schedule(Context c, long triggerMillis, String text,
                                String chatTitle) {
        return scheduleInternal(c, triggerMillis, cleanAiMessage(text),
                chatTitle, "ai");
    }

    /**
     * Stores a manually created scheduled message (Schedules screen).
     * The text is delivered EXACTLY as typed - no cleaning, no AI
     * rewriting; only surrounding whitespace is trimmed.
     */
    public static Item scheduleManual(Context c, long triggerMillis, String text) {
        return scheduleInternal(c, triggerMillis,
                text == null ? null : text.trim(), "", "manual");
    }

    private static Item scheduleInternal(Context c, long triggerMillis,
                                         String text, String chatTitle,
                                         String source) {
        if (c == null || text == null || text.trim().isEmpty()) return null;
        if (triggerMillis <= System.currentTimeMillis()) return null;
        Item item = new Item();
        item.trigger = triggerMillis;
        item.text = text.trim();
        item.chatTitle = chatTitle == null ? "" : chatTitle.trim();
        item.done = false;
        item.source = source == null ? "" : source;
        synchronized (LOCK) {
            List<Item> items = loadLocked(c);
            long id = System.currentTimeMillis();
            for (Item other : items) {
                if (other.id >= id) id = other.id + 1;
            }
            item.id = id;
            items.add(item);
            saveLocked(c, items);
        }
        armAlarm(c, item);
        return item;
    }

    /**
     * Edits one pending item in place (same id, chat title kept): the
     * old alarm is cancelled, the new text/time are stored exactly as
     * given (an edit is the user's own wording, so no AI cleaning) and
     * the alarm is re-armed. Returns the updated item, or null when the
     * id is gone, the text is blank or the time is not in the future -
     * nothing is changed then.
     */
    public static Item update(Context c, long id, long triggerMillis, String text) {
        if (c == null || text == null || text.trim().isEmpty()) return null;
        if (triggerMillis <= System.currentTimeMillis()) return null;
        Item updated = null;
        synchronized (LOCK) {
            List<Item> items = loadLocked(c);
            for (Item item : items) {
                if (item.id == id && !item.done) {
                    item.trigger = triggerMillis;
                    item.text = text.trim();
                    // The wording is now the user's own, whoever made it.
                    item.source = "manual";
                    updated = item;
                    break;
                }
            }
            if (updated != null) saveLocked(c, items);
        }
        if (updated == null) return null;
        cancelAlarm(c, id);
        armAlarm(c, updated);
        return updated;
    }

    // ---------------------------------------------------- AI message wording

    /**
     * Meta prefixes a model sometimes puts in front of the real message
     * ("Prompt for messages - ...", "Scheduled message: ..."). Only a
     * label at the very start, followed by a separator, is stripped -
     * the same words inside a genuine message are left alone.
     */
    private static final Pattern META_PREFIX = Pattern.compile(
            "^\\s*(?:prompt for (?:the )?messages?|message prompt|"
                    + "scheduled message(?: text)?|message to (?:send|deliver)|"
                    + "reminder text|delivery message|prompt|reminder|text|message)"
                    + "\\s*[-:\\u2013\\u2014]\\s*",
            Pattern.CASE_INSENSITIVE);

    /** Instruction openers: the model echoing the user's request back. */
    private static final Pattern INSTRUCTION_PREFIX = Pattern.compile(
            "^\\s*(?:please\\s+)?(?:"
                    + "remind (?:me|the student|the user|him|her)(?:\\s+(?:that|to|about))?\\s+"
                    + "|yaad (?:dila(?:na| do| dena)?|dilao|kara(?:na| dena)?)\\s+(?:ki\\s+)?"
                    + "|\\u092f\\u093e\\u0926 (?:\\u0926\\u093f\\u0932\\u093e\\u0928\\u093e"
                    + "|\\u0926\\u093f\\u0932\\u093e \\u0926\\u094b"
                    + "|\\u0926\\u093f\\u0932\\u093e\\u0913)\\s+(?:\\u0915\\u093f\\s+)?"
                    + "|schedule (?:a )?(?:message|reminder)(?:\\s+(?:to|that|saying))?\\s+"
                    + ")",
            Pattern.CASE_INSENSITIVE);

    /**
     * Guard for AI-scheduled text: strips known meta prefixes and a
     * whole-message quote wrapper, and reframes a bare echoed
     * instruction ("Remind me to fill the RRB form", "yaad dilana ki
     * RRB form bharna hai") into a composed delivery message. A message
     * Golu actually composed passes through untouched. Returns "" for
     * null/blank input.
     */
    public static String cleanAiMessage(String text) {
        if (text == null) return "";
        String t = text.trim();
        // Meta label(s) first, then the quote wrapper they often carry:
        //   Prompt for messages - "Bhai, form bhar diya?"
        for (int i = 0; i < 3; i++) {
            String stripped = META_PREFIX.matcher(t).replaceFirst("");
            if (stripped.equals(t)) break;
            t = stripped.trim();
        }
        t = unwrapQuotes(t);
        // A label can also hide inside the quotes; one more pass.
        String stripped = META_PREFIX.matcher(t).replaceFirst("");
        if (!stripped.equals(t)) t = unwrapQuotes(stripped.trim());
        if (t.isEmpty()) return "";
        Matcher instruction = INSTRUCTION_PREFIX.matcher(t);
        if (instruction.find()) {
            String topic = unwrapQuotes(t.substring(instruction.end()).trim());
            // "remind me at 5 to ..." leaves the time words in the topic;
            // extractReminderText knows how to strip those.
            topic = extractReminderText(topic);
            if (!topic.isEmpty()) return composeDeliveryMessage(topic, 0L);
            return "";
        }
        // Verbatim echo with the time first ("5 baje yaad dilana ki RRB
        // form bharna hai"): the instruction phrase is not at the start,
        // so strip the scheduling words off the whole text instead.
        String lower = t.toLowerCase(Locale.US);
        if (lower.contains("yaad dilana") || lower.contains("yaad dila do")
                || lower.contains("remind me")
                || t.contains("\u092f\u093e\u0926 \u0926\u093f\u0932\u093e\u0928\u093e")) {
            String topic = extractReminderText(t);
            if (!topic.isEmpty()) return composeDeliveryMessage(topic, 0L);
            return "";
        }
        return t;
    }

    /** Removes one matching pair of quotes wrapping the WHOLE message. */
    private static String unwrapQuotes(String t) {
        if (t.length() >= 2) {
            char first = t.charAt(0);
            char last = t.charAt(t.length() - 1);
            boolean pair = (first == '"' && last == '"')
                    || (first == '\'' && last == '\'')
                    || (first == '\u201c' && last == '\u201d')
                    || (first == '\u2018' && last == '\u2019');
            // Only when the opening quote really closes at the end, so a
            // message that merely starts and ends with quoted fragments
            // ('Form' bharna hai, 'kal' tak) is not mangled.
            if (pair && t.indexOf(first, 1) == t.length() - 1) {
                return t.substring(1, t.length() - 1).trim();
            }
        }
        return t;
    }

    /**
     * Composes the message Golu delivers at the set time out of what the
     * user wants to be reminded about - in the topic's own language, as
     * a message FROM Golu, never the user's instruction echoed back.
     * Used by the local chat/Talk parser (no model call there) and by
     * {@link #cleanAiMessage} when a model echoes the instruction.
     */
    static String composeDeliveryMessage(String topic, long triggerMillis) {
        String clean = topic == null ? "" : topic.trim();
        while (clean.endsWith(".") || clean.endsWith("\u0964")) {
            clean = clean.substring(0, clean.length() - 1).trim();
        }
        if (clean.isEmpty()) clean = "jo kaam aapne bola tha";
        if (containsDevanagari(clean)) {
            return "\u092d\u093e\u0908! \u0938\u092e\u092f \u0939\u094b "
                    + "\u0917\u092f\u093e \u0939\u0948 \u2014 " + clean
                    + "\u0964 \u0906\u092a\u0928\u0947 \u0907\u0938\u0940 "
                    + "\u0938\u092e\u092f \u092f\u093e\u0926 \u0926\u093f\u0932\u093e\u0928\u0947 "
                    + "\u0915\u094b \u092c\u094b\u0932\u093e \u0925\u093e\u0964 "
                    + "\u0915\u0930 \u0932\u093f\u092f\u093e \u0915\u094d\u092f\u093e?";
        }
        String lower = clean.toLowerCase(Locale.US);
        boolean hinglish = lower.contains(" hai") || lower.endsWith("hai")
                || lower.contains(" karna") || lower.contains(" bharna")
                || lower.contains(" padhna") || lower.contains(" kar ")
                || lower.contains(" nahi") || lower.contains(" kal ")
                || lower.contains(" aaj") || lower.contains("bhai");
        if (hinglish) {
            String when = triggerMillis > 0
                    ? new java.text.SimpleDateFormat("h:mm a", Locale.US)
                            .format(new java.util.Date(triggerMillis)) + " ho gaya hai, "
                    : "Samay ho gaya hai, ";
            return "Bhai! " + when + clean
                    + " \u2014 aapne isi samay yaad dilane ko bola tha. "
                    + "Kar liya kya?";
        }
        return "Hey! It's time \u2014 " + clean
                + ". You asked me to remind you now. Done?";
    }

    private static boolean containsDevanagari(String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '\u0900' && ch <= '\u097f') return true;
        }
        return false;
    }

    /** All stored items (pending and done), soonest first. */
    public static List<Item> list(Context c) {
        if (c == null) return new ArrayList<Item>();
        synchronized (LOCK) {
            List<Item> items = loadLocked(c);
            Collections.sort(items, new Comparator<Item>() {
                @Override
                public int compare(Item a, Item b) {
                    return a.trigger < b.trigger ? -1 : (a.trigger > b.trigger ? 1 : 0);
                }
            });
            return items;
        }
    }

    /** Cancels one item's alarm and removes it from storage. */
    public static void cancel(Context c, long id) {
        if (c == null) return;
        synchronized (LOCK) {
            List<Item> items = loadLocked(c);
            for (int i = items.size() - 1; i >= 0; i--) {
                if (items.get(i).id == id) items.remove(i);
            }
            saveLocked(c, items);
        }
        cancelAlarm(c, id);
    }

    /**
     * Re-arms every pending item (boot, backup restore, exact-alarm
     * permission granted). An item whose time passed while the phone was
     * off still fires almost immediately if it is less than a day late,
     * so the reminder is not silently lost; older ones are dropped.
     */
    public static void rescheduleAll(Context c) {
        if (c == null) return;
        long now = System.currentTimeMillis();
        List<Item> toArm = new ArrayList<Item>();
        synchronized (LOCK) {
            List<Item> items = loadLocked(c);
            boolean changed = false;
            for (int i = items.size() - 1; i >= 0; i--) {
                Item item = items.get(i);
                if (item.done || item.trigger < now - MAX_LATE_MILLIS) {
                    items.remove(i);
                    changed = true;
                } else {
                    toArm.add(item);
                }
            }
            if (changed) saveLocked(c, items);
        }
        for (Item item : toArm) {
            if (item.trigger <= now) {
                // missed while off: fire in a few seconds instead of never
                Item soon = new Item();
                soon.id = item.id;
                soon.trigger = now + 5000L;
                soon.text = item.text;
                soon.chatTitle = item.chatTitle;
                soon.source = item.source;
                armAlarm(c, soon);
            } else {
                armAlarm(c, item);
            }
        }
    }

    /** The stored JSON, for inclusion in a backup. Never null. */
    public static String exportJson(Context c) {
        if (c == null) return "[]";
        String raw = prefs(c).getString(KEY, "[]");
        return raw == null || raw.trim().isEmpty() ? "[]" : raw;
    }

    /**
     * Replaces all scheduled messages from backup JSON and re-arms them.
     * Old alarms are cancelled first. Returns false when the JSON cannot
     * be read at all (existing items are left untouched then).
     */
    public static boolean importJson(Context c, String json) {
        if (c == null || json == null) return false;
        List<Item> parsed;
        try {
            parsed = parseJson(json);
        } catch (Exception e) {
            return false;
        }
        List<Item> old;
        synchronized (LOCK) {
            old = loadLocked(c);
            saveLocked(c, parsed);
        }
        for (Item item : old) cancelAlarm(c, item.id);
        rescheduleAll(c);
        return true;
    }

    // ------------------------------------------------- package-private helpers

    /** Finds one item by id, or null. */
    static Item find(Context c, long id) {
        if (c == null) return null;
        synchronized (LOCK) {
            for (Item item : loadLocked(c)) {
                if (item.id == id) return item;
            }
        }
        return null;
    }

    /**
     * Removes and returns one item (it has fired). Returns null when the
     * item is already gone, e.g. cancelled or fired twice.
     */
    static Item consume(Context c, long id) {
        if (c == null) return null;
        synchronized (LOCK) {
            List<Item> items = loadLocked(c);
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).id == id) {
                    Item item = items.remove(i);
                    saveLocked(c, items);
                    return item;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------- natural language

    private static final String WORD_NUMBERS =
            "ek|do|teen|tin|char|chaar|paanch|panch|chhe|chhah|saat|aath|nau|das|"
                    + "gyarah|gyara|barah|bara|pandrah|bees|tees|paintalis|pachaas|sath";

    private static final Pattern RELATIVE = Pattern.compile(
            "(\\d{1,4}|" + WORD_NUMBERS + ")\\s*"
                    + "(minutes?|mins?|minute|मिनट|hours?|hrs?|ghante|ghanta|घंटे|घंटा)"
                    + "\\s*(baad|bad|later|बाद)?",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern CLOCK = Pattern.compile(
            "(\\d{1,2}|" + WORD_NUMBERS + ")(?:\\s*[:.]\\s*(\\d{2}))?\\s*"
                    + "(baje|बजे|am|pm|a\\.m\\.|p\\.m\\.)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern COLON_TIME = Pattern.compile(
            "\\b(\\d{1,2})\\s*:\\s*(\\d{2})\\b");

    /**
     * Tries to read a scheduling request out of a user message and, when
     * one is found, schedules it and returns true. Conservative on
     * purpose: the message must contain a reminder word (yaad / याद /
     * remind / schedule) or a time word (baje / बजे / "minute baad" /
     * "in N minutes") AND a readable time, otherwise nothing happens
     * and false is returned so normal chat continues.
     *
     * Understood examples:
     *   "5 baje yaad dilana RRB form"
     *   "shaam 5 baje RRB form bharna hai, yaad dilana"
     *   "kal subah 9 baje revision yaad dilana"
     *   "10 minute baad yaad dilana paani peena hai"
     *   "remind me in 10 minutes to drink water"
     *   "tomorrow 9 am remind me about the form"
     */
    public static boolean scheduleFromText(Context c, String userText) {
        if (c == null || userText == null) return false;
        String original = userText.trim();
        if (original.isEmpty() || original.length() > 500) return false;
        String lower = original.toLowerCase(Locale.US);

        boolean hasReminderWord = lower.contains("yaad") || lower.contains("याद")
                || lower.contains("remind") || lower.contains("schedule");
        boolean hasTimeWord = lower.contains("baje") || lower.contains("बजे")
                || lower.contains("minute baad") || lower.contains("minutes baad")
                || lower.contains("ghante baad") || lower.contains("ghanta baad");
        if (!hasReminderWord && !hasTimeWord) return false;

        long now = System.currentTimeMillis();
        long trigger = -1L;

        // 1) relative: "10 minute baad", "in 2 hours", "remind me in 10 minutes"
        Matcher rel = RELATIVE.matcher(lower);
        if (rel.find()) {
            boolean baad = rel.group(3) != null;
            boolean inBefore = lower.substring(0, rel.start()).trim().endsWith("in")
                    || lower.substring(0, rel.start()).contains(" in ");
            if (baad || inBefore || hasReminderWord) {
                int amount = parseNumber(rel.group(1));
                String unit = rel.group(2).toLowerCase(Locale.US);
                boolean hours = unit.startsWith("hour") || unit.startsWith("hr")
                        || unit.startsWith("ghant") || unit.startsWith("घंट");
                if (amount > 0 && amount <= (hours ? 24 * 30 : 60 * 24 * 30)) {
                    trigger = now + amount * (hours ? 3600000L : 60000L);
                }
            }
        }

        // 2) clock time: "5 baje", "9:30 am", "shaam paanch baje"
        if (trigger < 0) {
            Matcher clock = CLOCK.matcher(lower);
            int hour = -1;
            int minute = 0;
            String suffix = null;
            if (clock.find()) {
                hour = parseNumber(clock.group(1));
                minute = clock.group(2) == null ? 0 : parseNumber(clock.group(2));
                suffix = clock.group(3).toLowerCase(Locale.US);
            } else if (hasReminderWord) {
                Matcher colon = COLON_TIME.matcher(lower);
                if (colon.find()) {
                    hour = parseNumber(colon.group(1));
                    minute = parseNumber(colon.group(2));
                }
            }
            if (hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59) {
                trigger = clockTrigger(lower, hour, minute, suffix, now);
            }
        }

        if (trigger <= now + 5000L) return false;
        if (trigger > now + 366L * 24L * 3600000L) return false;

        // Deliver a message composed by Golu, never the user's raw
        // instruction: strip the scheduling words to get the topic,
        // then wrap it as Golu speaking at that time ("Bhai! 5:00 PM
        // ho gaya hai, RRB form bharna hai - aapne isi samay yaad
        // dilane ko bola tha. Kar liya kya?").
        String topic = extractReminderText(original);
        if (topic.length() > 240) topic = topic.substring(0, 240).trim();
        String text = composeDeliveryMessage(topic, trigger);
        return schedule(c, trigger, text) != null;
    }

    /**
     * Turns a clock reading into a trigger time. Day words decide the
     * date (kal/tomorrow = +1, parso = +2, aaj/today = today) and the
     * part of day (subah/shaam/raat/dopahar, am/pm) decides AM vs PM.
     * With no part-of-day hint, the next occurrence of that hour is used,
     * so "5 baje" said at 4 PM means 5 PM today and said at 11 PM means
     * 5 AM tomorrow.
     */
    private static long clockTrigger(String lower, int hour, int minute,
                                     String suffix, long now) {
        int dayOffset = -1; // -1 = not stated, roll forward if past
        if (containsWord(lower, "parso") || lower.contains("परसों")) {
            dayOffset = 2;
        } else if (containsWord(lower, "kal") || lower.contains("कल")
                || lower.contains("tomorrow")) {
            dayOffset = 1;
        } else if (containsWord(lower, "aaj") || lower.contains("आज")
                || lower.contains("today")) {
            dayOffset = 0;
        }

        boolean am = "am".equals(suffix) || "a.m.".equals(suffix);
        boolean pm = "pm".equals(suffix) || "p.m.".equals(suffix);
        boolean subah = lower.contains("subah") || lower.contains("सुबह")
                || lower.contains("morning");
        boolean dopahar = lower.contains("dopahar") || lower.contains("दोपहर")
                || lower.contains("noon") || lower.contains("afternoon");
        boolean shaam = lower.contains("shaam") || lower.contains("sham")
                || lower.contains("शाम") || lower.contains("evening");
        boolean raat = lower.contains("raat") || lower.contains("रात")
                || lower.contains("night");

        int h24;
        boolean partKnown = true;
        if (hour > 12) {
            h24 = hour; // already 24-hour, e.g. "17 baje"
        } else if (pm || shaam || dopahar) {
            h24 = hour == 12 ? 12 : hour + 12;
        } else if (raat) {
            // raat 9 = 21:00, raat 12 = midnight at the end of the day
            h24 = hour == 12 ? 0 : (hour >= 7 ? hour + 12 : hour);
        } else if (am || subah) {
            h24 = hour == 12 ? 0 : hour;
        } else {
            partKnown = false;
            h24 = hour == 12 ? 12 : hour;
        }

        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(now);
        cal.set(Calendar.HOUR_OF_DAY, h24);
        cal.set(Calendar.MINUTE, minute);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (dayOffset > 0) cal.add(Calendar.DAY_OF_YEAR, dayOffset);

        if (cal.getTimeInMillis() <= now) {
            if (!partKnown && hour <= 12 && dayOffset < 0) {
                // try the other half of today first ("5 baje" at 6 AM = 5 PM)
                cal.add(Calendar.HOUR_OF_DAY, 12);
                if (cal.getTimeInMillis() <= now) {
                    cal.add(Calendar.HOUR_OF_DAY, 12); // tomorrow, same hour
                }
            } else if (dayOffset != 0) {
                cal.add(Calendar.DAY_OF_YEAR, 1);
            }
            // dayOffset == 0 (aaj/today) and already past: leave it past,
            // scheduleFromText rejects it instead of guessing tomorrow.
        }
        return cal.getTimeInMillis();
    }

    /**
     * Strips the scheduling words off the message, leaving what the user
     * wants to be reminded about. Best effort: when stripping would leave
     * nothing, the caller falls back to the original message.
     */
    private static String extractReminderText(String original) {
        String t = " " + original + " ";
        String[] removals = {
                "(?i)\\b(remind me|remind|please|kindly)\\b",
                "(?i)\\b(yaad dila dena|yaad dila do|yaad dilana|yaad dilao|"
                        + "yaad dila|yaad karana|yaad kara dena|yaad rakhna|yaad)\\b",
                "याद दिलाना|याद दिला देना|याद दिला दो|याद दिलाओ|याद करना|याद रखना|याद",
                "(?i)\\b(schedule kar do|schedule kar dena|schedule karo|schedule)\\b",
                "(?i)\\b(kal|parso|aaj|tomorrow|today)\\b",
                "कल|परसों|आज",
                "(?i)\\b(subah|dopahar|shaam|sham|raat|morning|afternoon|evening|night|noon)\\b",
                "सुबह|दोपहर|शाम|रात",
                "(?i)\\b\\d{1,4}\\s*(minutes?|mins?|hours?|hrs?|ghante|ghanta)\\s*(baad|bad|later)?\\b",
                "(?i)\\b(" + WORD_NUMBERS + ")\\s*(minutes?|mins?|hours?|hrs?|ghante|ghanta)\\s*(baad|bad|later)?\\b",
                "\\d{1,4}\\s*(मिनट|घंटे|घंटा)\\s*(बाद)?",
                "(?i)\\b(\\d{1,2}|" + WORD_NUMBERS + ")(\\s*[:.]\\s*\\d{2})?\\s*(baje|am|pm|a\\.m\\.|p\\.m\\.)\\b",
                "(\\d{1,2}|" + WORD_NUMBERS + ")\\s*बजे",
                "(?i)\\b\\d{1,2}\\s*:\\s*\\d{2}\\b",
                "(?i)\\b(in|at|to|ko|par|pe|bhai|golu)\\b",
                "[,;:]+",
        };
        for (String pattern : removals) {
            t = t.replaceAll(pattern, " ");
        }
        t = t.replaceAll("\\s+", " ").trim();
        // a leftover leading/trailing "hai" reads oddly on its own; keep the
        // sentence otherwise untouched
        if (t.equalsIgnoreCase("hai") || t.equalsIgnoreCase("h")) return "";
        return t;
    }

    private static boolean containsWord(String lower, String word) {
        return Pattern.compile("\\b" + Pattern.quote(word) + "\\b")
                .matcher(lower).find();
    }

    /** Digits or a Hindi number word (ek, do, paanch, ...); -1 if unknown. */
    private static int parseNumber(String s) {
        if (s == null) return -1;
        s = s.trim().toLowerCase(Locale.US);
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ignored) {
            // fall through to word numbers
        }
        String[] words = {"ek", "do", "teen", "tin", "char", "chaar", "paanch",
                "panch", "chhe", "chhah", "saat", "aath", "nau", "das",
                "gyarah", "gyara", "barah", "bara"};
        int[] values = {1, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 8, 9, 10, 11, 11, 12, 12};
        for (int i = 0; i < words.length; i++) {
            if (words[i].equals(s)) return values[i];
        }
        if (s.equals("pandrah")) return 15;
        if (s.equals("bees")) return 20;
        if (s.equals("tees")) return 30;
        if (s.equals("paintalis")) return 45;
        if (s.equals("pachaas")) return 50;
        if (s.equals("sath")) return 60;
        return -1;
    }

    // ---------------------------------------------------------------- storage

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static List<Item> loadLocked(Context c) {
        try {
            return parseJson(prefs(c).getString(KEY, "[]"));
        } catch (Exception e) {
            return new ArrayList<Item>();
        }
    }

    private static List<Item> parseJson(String json) throws Exception {
        List<Item> out = new ArrayList<Item>();
        if (json == null || json.trim().isEmpty()) return out;
        JSONArray arr = new JSONArray(json);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Item item = new Item();
            item.id = o.optLong("id", 0L);
            item.trigger = o.optLong("triggerMillis", o.optLong("trigger", 0L));
            item.text = o.optString("text", "");
            item.chatTitle = o.optString("chatTitle", "");
            item.done = o.optBoolean("done", false);
            // Added in v0.11.1; absent in old data/backups -> "".
            item.source = o.optString("source", "");
            if (item.id != 0 && item.trigger > 0 && !item.text.trim().isEmpty()) {
                out.add(item);
            }
        }
        return out;
    }

    private static void saveLocked(Context c, List<Item> items) {
        try {
            JSONArray arr = new JSONArray();
            for (Item item : items) {
                JSONObject o = new JSONObject();
                o.put("id", item.id);
                o.put("triggerMillis", item.trigger);
                o.put("text", item.text);
                o.put("chatTitle", item.chatTitle);
                o.put("done", item.done);
                if (item.source != null && !item.source.isEmpty()) {
                    o.put("source", item.source);
                }
                arr.put(o);
            }
            prefs(c).edit().putString(KEY, arr.toString()).apply();
        } catch (Exception ignored) {
            // storage failure: the alarm is still armed for this session
        }
    }

    // ----------------------------------------------------------------- alarms

    private static PendingIntent alarmIntent(Context c, long id) {
        Intent intent = new Intent(c, ScheduleReceiver.class);
        intent.setAction(ScheduleReceiver.ACTION_FIRE);
        // unique data URI so items never share a PendingIntent, even if
        // two ids happen to fold to the same request code
        intent.setData(Uri.parse("golu-schedule://item/" + id));
        intent.putExtra(ScheduleReceiver.EXTRA_ID, id);
        int requestCode = (int) (id & 0x7fffffffL);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, requestCode, intent, flags);
    }

    private static void armAlarm(Context c, Item item) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            PendingIntent pi = alarmIntent(c, item.id);
            if (Build.VERSION.SDK_INT >= 23) {
                if (canScheduleExact(c, am)) {
                    am.setExactAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP, item.trigger, pi);
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.trigger, pi);
                }
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, item.trigger, pi);
            }
        } catch (Exception ignored) {
            // e.g. exact-alarm permission revoked between check and set;
            // the item stays stored and rescheduleAll can retry
        }
    }

    private static void cancelAlarm(Context c, long id) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            PendingIntent pi = alarmIntent(c, id);
            if (am != null) am.cancel(pi);
            pi.cancel();
        } catch (Exception ignored) {
        }
    }

    private static boolean canScheduleExact(Context c, AlarmManager am) {
        if (Build.VERSION.SDK_INT < 31) return true;
        return am != null && am.canScheduleExactAlarms();
    }
}
