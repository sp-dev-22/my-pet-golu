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
 * Scheduled messages ("5 baje yaad dilana RRB form"): one-shot reminders
 * the user asks for in chat, persisted in the shared "golu_study"
 * preferences under key {@code scheduled_messages} as a JSON array of
 * {id, triggerMillis, text, chatTitle, done}.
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
    }

    // ------------------------------------------------------------- public API

    /**
     * Stores a scheduled message for {@code triggerMillis} and arms its
     * alarm. Returns the stored item, or null for blank text / a time
     * that is not in the future.
     */
    public static Item schedule(Context c, long triggerMillis, String text) {
        return schedule(c, triggerMillis, text, "");
    }

    /** As {@link #schedule(Context, long, String)} with a target chat title. */
    public static Item schedule(Context c, long triggerMillis, String text,
                                String chatTitle) {
        if (c == null || text == null || text.trim().isEmpty()) return null;
        if (triggerMillis <= System.currentTimeMillis()) return null;
        Item item = new Item();
        item.trigger = triggerMillis;
        item.text = text.trim();
        item.chatTitle = chatTitle == null ? "" : chatTitle.trim();
        item.done = false;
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

        String text = extractReminderText(original);
        if (text.isEmpty()) text = original;
        if (text.length() > 300) text = text.substring(0, 300).trim();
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
