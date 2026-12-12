package com.spdev.mypetgolu;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * What the buddy can DO when asked, shared by Talk Live's function
 * calling (and described to the chat model for avatar edits):
 *
 *  - edit_avatar: change the 3D avatar's look / name / live voice.
 *    There is no buddy-settings screen - asking is the only way.
 *  - change_app_setting: safe Golu settings only (accent, night mode,
 *    memory, web-app sharing, models, daily reminder, name, voice).
 *    No phone/system settings, nothing destructive.
 *  - set_reminder: one-off study reminder at a date/time.
 *  - delegate_task: hand a study task to another Gemini model (the
 *    delegate model from Settings by default) and return its result,
 *    so the Live voice can explain it in its own words.
 *
 * Every method returns a small JSON object that becomes the tool
 * response, so the buddy only confirms after the action really ran.
 */
public final class BuddyActions {

    // ------------------------------------------------------- declarations

    /**
     * Gemini Live function declarations for the setup message, with
     * the DEFAULT scheduled-message instructions. Prefer
     * {@link #toolDeclarations(Context)} so the user's custom
     * instructions from Settings reach the Live model.
     */
    public static JSONArray toolDeclarations() {
        return toolDeclarations(null);
    }

    /**
     * As {@link #toolDeclarations()}, but the schedule_message
     * declaration carries the effective scheduled-message system
     * instructions (custom text from Settings when set, else the
     * default), so Live composes the delivered message the way the
     * user configured - never a copy of their instruction.
     */
    public static JSONArray toolDeclarations(Context ctx) {
        JSONArray decls = new JSONArray();
        try {
            decls.put(editLogoDecl());
            decls.put(changeSettingDecl());
            decls.put(delegateDecl());
            decls.put(reminderDecl());
            decls.put(scheduleMessageDecl(
                    ScheduleStore.effectiveScheduleInstructions(ctx)));
        } catch (Exception ignored) {
            // plain strings/arrays only
        }
        return decls;
    }

    private static JSONObject stringProp(String description, String... enumValues)
            throws Exception {
        JSONObject p = new JSONObject();
        p.put("type", "STRING");
        p.put("description", description);
        if (enumValues.length > 0) {
            JSONArray e = new JSONArray();
            for (String v : enumValues) e.put(v);
            p.put("enum", e);
        }
        return p;
    }

    private static JSONObject decl(String name, String description,
                                   JSONObject properties, String... required)
            throws Exception {
        JSONObject params = new JSONObject();
        params.put("type", "OBJECT");
        params.put("properties", properties);
        if (required.length > 0) {
            JSONArray r = new JSONArray();
            for (String v : required) r.put(v);
            params.put("required", r);
        }
        JSONObject d = new JSONObject();
        d.put("name", name);
        d.put("description", description);
        d.put("parameters", params);
        return d;
    }

    private static JSONObject editLogoDecl() throws Exception {
        JSONObject props = new JSONObject();
        props.put("name", stringProp("New name for the buddy"));
        props.put("color", stringProp("Logo colour name or #RRGGBB"));
        props.put("style", stringProp("Logo style",
                "arc", "orbit", "wave", "particle", "dot"));
        props.put("animation", stringProp("Logo animation", "on", "off"));
        props.put("logo", stringProp("Show or hide the logo", "on", "off"));
        props.put("theme", stringProp("Logo day/night theme",
                "auto", "day", "night"));
        props.put("live_voice", stringProp(
                "Gemini Live voice preset (applies from the next Live session)"));
        return decl("edit_logo",
                "Change your Jarvis-style animated logo (colour, style, "
                        + "animation on/off, show/hide, day/night theme), your "
                        + "name, or your live voice. Call this whenever the "
                        + "student asks to change the logo/avatar look, name or "
                        + "voice, in any language. Send ONLY the fields that "
                        + "change. Applied immediately to the visible logo.",
                props);
    }

    private static JSONObject scheduleMessageDecl(String instructions)
            throws Exception {
        JSONObject props = new JSONObject();
        props.put("datetime", stringProp(
                "When to send the scheduled message, Asia/Kolkata wall time, "
                        + "exactly YYYY-MM-DD HH:mm (24-hour)."));
        props.put("text", stringProp(
                "The finished message YOU will send the student at that "
                        + "time, composed by you in the student's language, "
                        + "exactly as it should arrive - e.g. for '5 baje "
                        + "yaad dilana ki RRB form bharna hai' pass text like "
                        + "'Bhai! 5 baj gaye hain, RRB form bhar diya kya? "
                        + "Aapne isi samay yaad dilane ko bola tha.' NEVER "
                        + "copy the student's instruction, and never pass "
                        + "meta text like 'Prompt for messages - ...', a "
                        + "label, or the message wrapped in quotes."));
        return decl("schedule_message",
                "Schedule a message from you to the student at a date/time. "
                        + "It appears in chat then, with a notification the "
                        + "student can reply to directly. Use when they ask to "
                        + "be reminded/asked about something at a specific time "
                        + "and a conversational follow-up makes sense. Compose "
                        + "the delivery message yourself in the text argument: "
                        + "write what you will say to them when the time comes, "
                        + "in their language - never echo their instruction "
                        + "('yaad dilana ki...') or any prompt/meta wording. "
                        + "Follow these scheduled-message instructions exactly:\n"
                        + instructions,
                props, "datetime", "text");
    }

    private static JSONObject changeSettingDecl() throws Exception {
        JSONObject props = new JSONObject();
        props.put("setting", stringProp("Which Golu app setting to change",
                "accent_color", "night_mode", "memory", "webapp_share",
                "buddy_name", "live_voice", "agent_model", "delegate_model",
                "helper_model", "daily_reminder", "reminder_time"));
        props.put("value", stringProp(
                "New value. accent_color: orange|green|blue|purple. "
                        + "night_mode: light|dark|system. memory: on|off. "
                        + "webapp_share: ask|always|never. daily_reminder: on|off. "
                        + "reminder_time: HH:mm (24-hour). Models must be one of the "
                        + "saved model names. live_voice: a voice preset name."));
        return decl("change_app_setting",
                "Change one safe setting inside the Golu app when the student asks "
                        + "(theme/accent, night mode, memory on/off, web-app result "
                        + "sharing, models, daily study reminder, your name or voice). "
                        + "This cannot change phone/system settings.",
                props, "setting", "value");
    }

    private static JSONObject delegateDecl() throws Exception {
        JSONObject props = new JSONObject();
        props.put("task", stringProp(
                "The complete task for the other model, with all context it needs "
                        + "(topic, class level, language, format, length)"));
        props.put("model_role", stringProp(
                "Which model slot to use; delegate is the default",
                "delegate", "agent", "helper"));
        return decl("delegate_task",
                "Hand a bigger study task to another Gemini model and get its "
                        + "result back: making a quiz, notes, one-liners, flashcards, "
                        + "a detailed explanation or a long answer. Use it when the "
                        + "student asks for something long or structured instead of "
                        + "trying to produce it all by voice. Then explain the result "
                        + "to the student in your own spoken words - never read out "
                        + "markdown, JSON or markers.",
                props, "task");
    }

    private static JSONObject reminderDecl() throws Exception {
        JSONObject props = new JSONObject();
        props.put("datetime", stringProp(
                "When to remind, Asia/Kolkata wall time, exactly YYYY-MM-DD HH:mm "
                        + "(24-hour). Resolve relative times like tomorrow / "
                        + "aaj shaam 6 baje against today's date in your instructions."));
        props.put("text", stringProp(
                "Short reminder text in the student's language, written as "
                        + "the reminder itself (e.g. 'RRB form bharna hai') - "
                        + "not the student's instruction copied back"));
        return decl("set_reminder",
                "Set a one-off study reminder for the student when they ask "
                        + "to be reminded about something at a specific date/time.",
                props, "datetime", "text");
    }

    // ------------------------------------------------------------ execution

    /**
     * Runs one tool call. Blocking (delegate_task waits for the other
     * model) - call off the UI thread. Returns the tool response JSON.
     * onAvatarEdited (may be null) runs on the calling thread after an
     * avatar edit so the UI can refresh the visible avatar.
     */
    public static JSONObject execute(Context ctx, String name, JSONObject args,
                                     Runnable onAvatarEdited) {
        if (args == null) args = new JSONObject();
        try {
            if ("edit_logo".equals(name) || "edit_avatar".equals(name)) {
                String summary = LogoConfig.applyEdit(ctx, args);
                if (summary.isEmpty()) {
                    return result(false, "Nothing changed - the requested logo "
                            + "change was already set or not understood.");
                }
                if (onAvatarEdited != null) onAvatarEdited.run();
                JSONObject r = result(true, "Logo updated: " + summary);
                r.put("logo", LogoConfig.load(ctx).describe());
                return r;
            }
            if ("schedule_message".equals(name)) {
                return scheduleMessage(ctx, args);
            }
            if ("change_app_setting".equals(name)) {
                String setting = args.optString("setting", "").trim();
                String value = args.optString("value", "").trim();
                String summary = changeSetting(ctx, setting, value);
                if (summary == null) {
                    return result(false, "Could not change " + setting
                            + " to \"" + value + "\" - that value is not allowed.");
                }
                if (onAvatarEdited != null
                        && ("buddy_name".equals(setting) || "live_voice".equals(setting))) {
                    onAvatarEdited.run();
                }
                return result(true, summary);
            }
            if ("delegate_task".equals(name)) {
                return delegate(ctx, args);
            }
            if ("set_reminder".equals(name)) {
                return setReminder(ctx, args);
            }
            return result(false, "Unknown tool: " + name);
        } catch (Exception e) {
            return result(false, "Tool failed: " + e.getMessage());
        }
    }

    private static JSONObject result(boolean ok, String summary) {
        JSONObject r = new JSONObject();
        try {
            r.put("ok", ok);
            r.put("result", summary);
        } catch (Exception ignored) {
            // JSONObject.put with these types cannot fail in practice.
        }
        return r;
    }

    // -------------------------------------------------------- app settings

    /**
     * Changes one safe Golu setting. Returns a human summary, or null
     * when the setting/value is not allowed (nothing is changed then).
     */
    public static String changeSetting(Context ctx, String setting, String value) {
        if (setting == null || value == null) return null;
        String s = setting.trim().toLowerCase(Locale.ROOT);
        String v = value.trim();
        String vl = v.toLowerCase(Locale.ROOT);

        if ("accent_color".equals(s) || "accent".equals(s)) {
            int idx = accentIndex(vl);
            if (idx < 0) return null;
            // v0.12.0: accent picker removed; map to the matching theme.
            String[] themes = {ThemeWallpaper.NONE, "forest", "ocean", "lavender"};
            ThemeWallpaper.setGlobalTheme(ctx, themes[idx]);
            return "Theme is now " + ThemeWallpaper.byId(themes[idx]).name
                    + " (screens pick it up when reopened).";
        }
        if ("night_mode".equals(s) || "theme".equals(s)) {
            int mode;
            if (contains(vl, "dark", "night", "raat", "रात")) mode = Prefs.NIGHT_DARK;
            else if (contains(vl, "system", "phone", "auto")) mode = Prefs.NIGHT_SYSTEM;
            else if (contains(vl, "light", "din", "दिन")) mode = Prefs.NIGHT_LIGHT;
            else return null;
            Prefs.setNightMode(ctx, mode);
            String label = mode == Prefs.NIGHT_DARK ? "Dark"
                    : mode == Prefs.NIGHT_SYSTEM ? "System" : "Light";
            return "Night mode is now " + label
                    + " (screens pick it up when reopened).";
        }
        if ("memory".equals(s)) {
            Boolean on = parseOnOff(vl);
            if (on == null) return null;
            Prefs.setMemoryEnabled(ctx, on);
            return "Memory is now " + (on ? "ON - I will remember facts you share."
                    : "OFF - I will not save new facts.");
        }
        if ("webapp_share".equals(s)) {
            int mode;
            if (contains(vl, "always", "hamesha")) mode = Prefs.SHARE_ALWAYS;
            else if (contains(vl, "never", "kabhi nahi", "nahi")) mode = Prefs.SHARE_NEVER;
            else if (contains(vl, "ask", "pooch", "puch")) mode = Prefs.SHARE_ASK;
            else return null;
            Prefs.setWebAppShareMode(ctx, mode);
            return "Web app result sharing is now "
                    + (mode == Prefs.SHARE_ALWAYS ? "always share"
                    : mode == Prefs.SHARE_NEVER ? "never share" : "ask each time") + ".";
        }
        if ("buddy_name".equals(s) || "name".equals(s)) {
            if (v.isEmpty()) return null;
            JSONObject edit = new JSONObject();
            try {
                edit.put("name", v);
            } catch (Exception ignored) {
            }
            String summary = LogoConfig.applyEdit(ctx, edit);
            return summary.isEmpty() ? null : "Done - " + summary + ".";
        }
        if ("live_voice".equals(s) || "voice".equals(s)) {
            JSONObject edit = new JSONObject();
            try {
                edit.put("live_voice", v);
            } catch (Exception ignored) {
            }
            String summary = LogoConfig.applyEdit(ctx, edit);
            return summary.isEmpty() ? null
                    : "Done - " + summary + ". It applies from the next Talk session.";
        }
        if ("agent_model".equals(s) || "delegate_model".equals(s)
                || "helper_model".equals(s)) {
            String model = matchSavedModel(ctx, v);
            if (model == null) return null;
            if ("agent_model".equals(s)) Prefs.setAgentModel(ctx, model);
            else if ("delegate_model".equals(s)) Prefs.setDelegateModel(ctx, model);
            else Prefs.setBackgroundModel(ctx, model);
            return "The " + s.replace('_', ' ') + " is now " + model + ".";
        }
        if ("daily_reminder".equals(s)) {
            Boolean on = parseOnOff(vl);
            if (on == null) return null;
            Prefs.setReminderOn(ctx, on);
            if (on) ReminderReceiver.schedule(ctx);
            else ReminderReceiver.cancel(ctx);
            return "Daily study reminder is now " + (on ? "ON at " + reminderTime(ctx)
                    : "OFF") + ".";
        }
        if ("reminder_time".equals(s)) {
            int[] hm = parseTime(v);
            if (hm == null) return null;
            Prefs.setReminderTime(ctx, hm[0], hm[1]);
            if (Prefs.isReminderOn(ctx)) ReminderReceiver.schedule(ctx);
            return "Daily reminder time is now " + reminderTime(ctx)
                    + (Prefs.isReminderOn(ctx) ? "." : " (reminder is OFF right now).");
        }
        return null;
    }

    private static int accentIndex(String v) {
        if (contains(v, "orange", "narangi", "kesariya", "नारंगी")) return 0;
        if (contains(v, "green", "hara", "hari", "हरा")) return 1;
        if (contains(v, "blue", "neela", "neeli", "नीला")) return 2;
        if (contains(v, "purple", "baingani", "बैंगनी")) return 3;
        return -1;
    }

    private static Boolean parseOnOff(String v) {
        if (contains(v, "on", "haan", "yes", "chalu", "चालू", "हाँ", "enable")) {
            if (contains(v, "off", "band", "nahi", "बंद", "नहीं")) return Boolean.FALSE;
            return Boolean.TRUE;
        }
        if (contains(v, "off", "band", "nahi", "no", "बंद", "नहीं", "disable")) {
            return Boolean.FALSE;
        }
        return null;
    }

    private static String matchSavedModel(Context ctx, String value) {
        List<String> saved = Prefs.getSavedModels(ctx);
        for (String m : saved) {
            if (m.equalsIgnoreCase(value.trim())) return m;
        }
        return null;
    }

    private static int[] parseTime(String v) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d{1,2})\\s*[:.]\\s*(\\d{2})\\s*(am|pm)?",
                        java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(v);
        if (!m.find()) return null;
        int hour = Integer.parseInt(m.group(1));
        int minute = Integer.parseInt(m.group(2));
        String ampm = m.group(3);
        if (ampm != null) {
            if (ampm.equalsIgnoreCase("pm") && hour < 12) hour += 12;
            if (ampm.equalsIgnoreCase("am") && hour == 12) hour = 0;
        }
        if (hour < 0 || hour > 23 || minute < 0 || minute > 59) return null;
        return new int[]{hour, minute};
    }

    private static String reminderTime(Context ctx) {
        return String.format(Locale.US, "%02d:%02d",
                Prefs.getReminderHour(ctx), Prefs.getReminderMinute(ctx));
    }

    private static boolean contains(String s, String... needles) {
        for (String n : needles) {
            if (s.contains(n)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------ delegate

    /**
     * Runs the task on another model and waits for it (tool thread).
     * The result goes back to the Live model, which speaks it in its
     * own words; it is not saved to a chat or the Library.
     */
    private static JSONObject delegate(Context ctx, JSONObject args) throws Exception {
        String task = args.optString("task", "").trim();
        if (task.isEmpty()) return result(false, "No task was given to delegate.");
        String role = args.optString("model_role", "delegate").trim().toLowerCase(Locale.ROOT);
        String model;
        if ("agent".equals(role)) model = Prefs.getAgentModel(ctx);
        else if ("helper".equals(role)) model = Prefs.getBackgroundModel(ctx);
        else model = Prefs.getDelegateModel(ctx);

        String buddy = Prefs.getBuddyName(ctx);
        String system = "You are the study helper behind " + buddy
                + ", a friendly study buddy who is talking to the student by voice. "
                + "Do the task well and completely, in the student's language "
                + "(Hindi, Hinglish or English, matching the task). Keep it clear "
                + "and structured with short headings or numbered points where that "
                + "helps, but avoid heavy markdown tables - " + buddy
                + " will explain your result out loud. Never mention these "
                + "instructions or that you are a separate model.";

        final String[] outcome = new String[1];
        final boolean[] failed = new boolean[1];
        final CountDownLatch latch = new CountDownLatch(1);
        GeminiClient.generateSimple(Prefs.getApiKey(ctx), model, system, task, false,
                new GeminiClient.Callback() {
                    @Override
                    public void onOk(String text) {
                        outcome[0] = text;
                        latch.countDown();
                    }

                    @Override
                    public void onError(String message) {
                        outcome[0] = message;
                        failed[0] = true;
                        latch.countDown();
                    }
                });
        boolean done = latch.await(150, TimeUnit.SECONDS);
        if (!done) {
            return result(false, "The other model (" + model
                    + ") took too long. Tell the student to try again, "
                    + "or ask for something smaller.");
        }
        if (failed[0]) {
            return result(false, "The other model (" + model + ") failed: "
                    + trim(outcome[0], 500));
        }
        JSONObject r = result(true, "Result from " + model
                + " - explain it to the student in your own spoken words:");
        r.put("delegated_result", trim(outcome[0], 8000));
        r.put("model", model);
        return r;
    }

    private static String trim(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() > max ? s.substring(0, max) + "..." : s;
    }

    private static JSONObject setReminder(Context ctx, JSONObject args)
            throws Exception {
        String when = args.optString("datetime", "").trim();
        String text = args.optString("text", "").trim();
        if (when.isEmpty() || text.isEmpty()) {
            return result(false, "Reminder needs both a date/time and text.");
        }
        java.text.SimpleDateFormat df =
                new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        df.setLenient(false);
        df.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Kolkata"));
        long trigger;
        try {
            trigger = df.parse(when).getTime();
        } catch (Exception e) {
            return result(false, "Could not read the reminder time \"" + when
                    + "\" - use YYYY-MM-DD HH:mm.");
        }
        if (trigger <= System.currentTimeMillis()) {
            return result(false, "That reminder time is in the past.");
        }
        java.util.List<Skills.Reminder> one = new java.util.ArrayList<>();
        one.add(new Skills.Reminder(trigger, text));
        String msg = ReminderReceiver.scheduleCustomReminders(ctx, one);
        return result(true, msg == null ? "Reminder set for " + when + "."
                : msg);
    }

    private static JSONObject scheduleMessage(Context ctx, JSONObject args)
            throws Exception {
        String when = args.optString("datetime", "").trim();
        String text = args.optString("text", "").trim();
        if (when.isEmpty() || text.isEmpty()) {
            return result(false, "Scheduled message needs date/time and text.");
        }
        java.text.SimpleDateFormat df =
                new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        df.setLenient(false);
        df.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Kolkata"));
        long trigger;
        try {
            trigger = df.parse(when).getTime();
        } catch (Exception e) {
            return result(false, "Could not read the time \"" + when
                    + "\" - use YYYY-MM-DD HH:mm.");
        }
        if (trigger <= System.currentTimeMillis()) {
            return result(false, "That time is in the past.");
        }
        // Guard: strip meta prefixes / quote wrappers and reframe an
        // echoed instruction, so what is stored is a composed delivery
        // message even if the model passed its prompt instead.
        String composed = ScheduleStore.cleanAiMessage(text);
        if (composed.isEmpty()) {
            return result(false, "The text was only an instruction/prompt, "
                    + "not a message. Call again with text set to the "
                    + "finished message you will send the student then, "
                    + "following these instructions:\n"
                    + ScheduleStore.effectiveScheduleInstructions(ctx));
        }
        ScheduleStore.Item item = ScheduleStore.schedule(ctx, trigger, composed);
        if (item == null) {
            return result(false, "Could not store the scheduled message.");
        }
        return result(true, "Scheduled message set for " + when
                + ". Message that will be delivered: \"" + item.text
                + "\" It will appear in chat with a notification then.");
    }

    private BuddyActions() {
    }
}
