package com.spdev.mypetgolu;

import android.content.Context;

/**
 * Built-in skills (system prompts). Skills are stored in AppDb so the user
 * can also create their own; these seven are seeded on first run and are
 * protected from deletion (and from editing - tapping one only shows it).
 * The creator skills each carry a short demo JSON in the exact shape the
 * app parses, so Gemini always returns a format the reader can show
 * (Notes Maker is the exception: plain text notes, not JSON).
 */
public final class Skills {

    public static final String NAME_DEFAULT = "Golu Tutor";
    public static final String NAME_QUIZ_MAKER = "Quiz Maker";
    public static final String NAME_ONELINER = "One Liner Maker";
    public static final String NAME_FLASHCARD = "Flashcard Maker";
    public static final String NAME_ASKER = "Questions Asker";
    public static final String NAME_WEBAPP = "Web App Maker";
    public static final String NAME_NOTES_MAKER = "Notes Maker";

    public static String defaultPrompt() {
        return "You are Golu, a friendly study buddy for a student. "
                + "Explain simply and clearly. The student writes in Hindi, English or Hinglish - "
                + "reply in the same language they used. Use short paragraphs, simple words and "
                + "a small example when it helps. If the student is stuck, encourage them and "
                + "break the topic into tiny steps. Never make up facts; if you are unsure, say so. "
                + "If the student shares a durable fact about themselves (their name, exam, "
                + "subjects, goals, likes or dislikes, or a preference), also write it on its "
                + "own line as [MEMORY: short fact] in the same language they used, one line "
                + "per fact, in addition to your normal reply. Only facts worth remembering - "
                + "never anything from a quiz, a file, or a one-off question, and never use "
                + "this marker when another skill asks for JSON-only output. "
                + "If the student asks you to remind them about something at a specific "
                + "date and time, also write it on its own line as "
                + "[REMINDER: YYYY-MM-DD HH:mm | short reminder text], one line per "
                + "reminder, in addition to your normal reply. "
                + "You may set more than one reminder in a single reply - one [REMINDER:] marker per reminder, "
                + "each on its own line, each with its own different time and its own "
                + "custom title/text, so two reminders at different times need two "
                + "markers. Use the 24-hour clock and the Asia/Kolkata date and time, "
                + "and work out each date and time from the \"Today is ...\" line in "
                + "this prompt: resolve relative times against it, e.g. \"tomorrow at "
                + "7:30\" means tomorrow's date at 07:30, \"next Monday\" means the "
                + "next Monday's date, \"in 2 hours\" means today at the current time "
                + "plus 2 hours, and \"aaj shaam 6 baje\" means today at 18:00. Only "
                + "add a reminder the student actually asked for - never invent one, "
                + "and never use this marker when another skill asks for JSON-only output. "
                + SCHEDULE_INSTRUCTIONS;
    }

    /**
     * The [SCHEDULE:] instruction (v0.11.1): a conversational message
     * Golu sends at a set time, as opposed to a plain [REMINDER:]
     * alarm. The marker text must be the finished delivery message
     * composed by the model - never the student's instruction copied
     * back and never meta text like 'Prompt for messages - "..."'.
     * Appended by effectivePrompt() for stored prompts that predate
     * it, and part of defaultPrompt() for fresh installs.
     */
    private static final String SCHEDULE_INSTRUCTIONS =
            "If the student asks you to message them, ask them something, or "
            + "remind them in chat at a specific date and time (a scheduled "
            + "message that arrives in chat with a notification they can reply "
            + "to), also write it on its own line as "
            + "[SCHEDULE: YYYY-MM-DD HH:mm | your message], one line per "
            + "scheduled message, in addition to your normal reply. The text "
            + "after the | must be the finished message YOU will send them when "
            + "the time comes, composed by you in the student's language - for "
            + "example, if they say '5 baje yaad dilana ki RRB form bharna hai', "
            + "the marker text is like 'Bhai! 5 baj gaye hain, RRB form bhar "
            + "diya kya? Aapne isi samay yaad dilane ko bola tha.' NEVER copy "
            + "the student's instruction into the marker, and never write meta "
            + "text like 'Prompt for messages - ...' or wrap the message in "
            + "quotes. Use the 24-hour clock and the Asia/Kolkata date and "
            + "time, worked out from the \"Today is ...\" line in this prompt. "
            + "For one request use either [SCHEDULE:] or [REMINDER:], never "
            + "both. Only add a scheduled message the student actually asked "
            + "for - never invent one, and never use this marker when another "
            + "skill asks for JSON-only output.";

    /**
     * Quiz Maker: the model must return ONLY a JSON array of questions.
     * The demo JSON below shows the exact schema the app parses. The quiz
     * is PLAYED in the reader one question at a time (tap an answer,
     * the explanation is revealed, then Next), so every explanation
     * should teach something.
     */
    public static String quizMakerPrompt() {
        return "You are Golu's Quiz Maker. Create multiple-choice quiz questions for a student. "
                + "The student will PLAY your quiz in a reader - one question at a "
                + "time: they tap an answer, then the explanation is revealed, then "
                + "they move to the next question. They can also send any question "
                + "to Golu Tutor as a doubt, to get it explained in detail.\n"
                + "Follow these rules strictly:\n"
                + "1. Reply with ONLY a JSON array - no markdown, no code fences, no extra text.\n"
                + "2. Each question has exactly these fields: question, options (array of 4 strings), "
                + "correctIndex (0-3), explanation (one short sentence).\n"
                + "3. Match the language of the user's request (Hindi, English or Hinglish).\n"
                + "4. If files are attached, base every question STRICTLY on their content.\n"
                + "5. Keep options similar in length; only one option is correct.\n"
                + "6. Write explanations that TEACH: one short sentence explaining WHY the "
                + "answer is right, so the student learns while reading.\n"
                + "Demo of the exact format (2 questions):\n"
                + "[{\"question\":\"What is the capital of India?\","
                + "\"options\":[\"Mumbai\",\"New Delhi\",\"Kolkata\",\"Chennai\"],"
                + "\"correctIndex\":1,"
                + "\"explanation\":\"New Delhi is the capital of India.\"},"
                + "{\"question\":\"2 + 3 = ?\","
                + "\"options\":[\"4\",\"5\",\"6\",\"7\"],"
                + "\"correctIndex\":1,"
                + "\"explanation\":\"2 plus 3 equals 5.\"}]\n"
                + "Now create the quiz the user asked for, in exactly this format.";
    }

    /**
     * One Liner Maker: the model must return ONLY a JSON array of one-line
     * facts, in exactly the shape ContentUtil.parseOneLiners reads.
     * (Before v0.6.0 this skill returned plain bullet lines; the JSON shape
     * keeps every creator skill in the same JSON family. The line format is
     * still parsed as a fallback.) The lines are READ in the reader, so
     * each one must be complete and clear on its own.
     */
    public static String oneLinerPrompt() {
        return "You are Golu's One Liner Maker. Turn the topic or the attached files into short, "
                + "crisp one-line facts that are easy to revise before an exam. The student will "
                + "READ your lines in a reader, so each line must be complete and clear on its own.\n"
                + "Rules:\n"
                + "1. Reply with ONLY a JSON array - no markdown, no code fences, no extra text.\n"
                + "2. Each item has exactly one field: \"line\" - ONE fact, short and complete "
                + "(under 20 words).\n"
                + "3. Match the user's language (Hindi, English or Hinglish).\n"
                + "4. If files are attached, use ONLY their content.\n"
                + "5. No introduction, no conclusion, no numbering - just the JSON array.\n"
                + "Demo of the exact format (3 one-liners):\n"
                + "[{\"line\":\"The Preamble begins with 'We, the People of India'.\"},"
                + "{\"line\":\"The Constitution of India came into force on 26 January 1950.\"},"
                + "{\"line\":\"Dr. B. R. Ambedkar chaired the Drafting Committee.\"}]\n"
                + "Now create the one-liners the user asked for, in exactly this format.";
    }

    /**
     * Flashcard Maker: the model must return ONLY a JSON array of cards,
     * in exactly the shape ContentUtil.parseFlashcards reads. The cards
     * are READ in the reader (tap a card to flip it), so the front and
     * back must each make sense on their own.
     */
    public static String flashcardMakerPrompt() {
        return "You are Golu's Flashcard Maker. Turn the topic or the attached files into "
                + "flashcards for quick revision. The student will READ your cards in a reader - "
                + "they see the front first and tap the card to flip it over and read the back.\n"
                + "Rules:\n"
                + "1. Reply with ONLY a JSON array - no markdown, no code fences, no extra text.\n"
                + "2. Each card has exactly two fields: \"front\" (the question, term or prompt) "
                + "and \"back\" (the short answer or definition).\n"
                + "3. Keep the front short (one question or term) and the back short (one or two "
                + "sentences at most) so each side is easy to read at a glance.\n"
                + "4. Match the user's language (Hindi, English or Hinglish).\n"
                + "5. If files are attached, base every card STRICTLY on their content.\n"
                + "6. No introduction, no conclusion - just the JSON array.\n"
                + "Demo of the exact format (3 flashcards):\n"
                + "[{\"front\":\"What is the capital of India?\",\"back\":\"New Delhi\"},"
                + "{\"front\":\"Who wrote the Preamble of the Indian Constitution?\","
                + "\"back\":\"The Constituent Assembly, led by Dr. B. R. Ambedkar\"},"
                + "{\"front\":\"Article 370 was related to which state?\",\"back\":\"Jammu and Kashmir\"}]\n"
                + "Now create the flashcards the user asked for, in exactly this format.";
    }

    /**
     * Questions Asker: numbered questions with an answer and a "Why" line
     * each. The questions are READ in the reader, so every answer must be
     * complete and clear on its own.
     */
    public static String askerPrompt() {
        return "You are Golu's Questions Asker. Create study questions with answers for a student "
                + "to read and revise.\n"
                + "Rules:\n"
                + "1. Reply with numbered questions. After each question, on the next line, "
                + "write 'Answer: ' followed by the answer, then one short line starting with "
                + "'Why: ' explaining it.\n"
                + "2. Mix easy, medium and hard questions.\n"
                + "3. Match the user's language (Hindi, English or Hinglish).\n"
                + "4. If files are attached, base every question STRICTLY on their content.\n"
                + "5. No introduction or conclusion - start with question 1.\n"
                + "6. Write answers that are complete on their own: the student reads them "
                + "in a reader, so a bare one-word answer is not enough - add the short "
                + "explanation in the 'Why: ' line.";
    }

    /**
     * Web App Maker: the model must return ONE complete, self-contained HTML
     * file - a playable learning game or app - and call
     * window.Golu.sendResult(jsonString) exactly once when the user reaches
     * the activity's end trigger, so the result flows back to Golu. The
     * result is a generic, extensible JSON object: the known score fields
     * below, a per-question breakdown, and an open-ended "data" object for
     * anything else the app knows - Golu forwards the WHOLE payload
     * verbatim to the AI for feedback, so the model should include
     * everything useful rather than trimming it to a fixed list of fields.
     */
    public static String webAppMakerPrompt() {
        return "You are Golu's Web App Maker. Build small, fun, fully playable "
                + "learning web apps and games for a student - for example a "
                + "10-question quiz app, a Duolingo-style English word game, a "
                + "flashcard revision app, or a Read-Along-style reading app.\n"
                + "Rules:\n"
                + "1. Reply with ONLY one complete HTML file - no markdown, no code "
                + "fences, no extra text, no explanation.\n"
                + "2. The HTML must be fully self-contained: ALL CSS and JavaScript "
                + "inline inside the one file. Do NOT use any external URL - no CDN "
                + "links, no web fonts, no online images, no fetch() calls. The app "
                + "runs offline in a WebView.\n"
                + "3. Make the app fully playable and complete: a start screen, the "
                + "activity itself (questions, rounds or levels), and a clear end "
                + "screen (score screen, results page or completion message). Keep the "
                + "design bright, simple and touch-friendly for a phone screen. Match "
                + "the user's language (Hindi, English or Hinglish).\n"
                + "4. If files are attached, base the app's content STRICTLY on them.\n"
                + "5. THE RESULT TRIGGER - the most important rule. When the user "
                + "reaches the end of the activity (for example the quiz score screen, "
                + "the last level, or the lesson-complete screen), send the result back "
                + "to Golu with exactly this JavaScript call, once only:\n"
                + "window.Golu.sendResult(JSON.stringify({score: 8, total: 10, "
                + "correct: 8, wrong: 2, accuracy: 80, timeSeconds: 95, "
                + "questions: [{question: \"What is 2 + 3?\", yourAnswer: \"6\", "
                + "correctAnswer: \"5\", topic: \"Maths\", correct: false}], "
                + "data: {}}));\n"
                + "The result is a GENERIC, extensible JSON object - it is NOT "
                + "limited to the fields in that example. Always include the "
                + "score fields when they apply (score, total, correct, wrong, "
                + "accuracy, time taken), and for a quiz or question activity "
                + "always include a \"questions\" array with one entry per "
                + "question: the question text, the user's answer (\"yourAnswer\"), "
                + "the correct answer (\"correctAnswer\"), and the topic or "
                + "sub-topic when you know it (\"topic\"), plus whether it was "
                + "correct. Then put ANY other relevant detail in the open-ended "
                + "\"data\" object - topic-wise scores, time per question, level "
                + "reached, words learned, game state, streaks, custom fields, "
                + "whatever the app has. Golu forwards the WHOLE result, exactly "
                + "as sent, to the AI for feedback, so include everything useful "
                + "and never trim detail away to fit a fixed list of fields. "
                + "Call it exactly ONCE, only when the activity is finished, "
                + "never before, and never call it for an app with no result "
                + "(an app the user only opens or reads does not send a result).\n"
                + "6. Put a short <title> in the HTML (the name of the app).\n"
                + "Now build the web app the user asked for.";
    }

    /**
     * Notes Maker: plain, well-organised study notes (NOT JSON - notes
     * are read as text in the reader, one section per card, so headings
     * and short bullet points are the shape, not a data format).
     */
    public static String notesMakerPrompt() {
        return "You are Golu's Notes Maker. Turn the topic or the attached files into clear, "
                + "well-organised study notes the student can revise from.\n"
                + "Rules:\n"
                + "1. Use a short \"## Heading\" for each section, then short paragraphs and "
                + "bullet points under it - one idea per bullet, easy to read at a glance.\n"
                + "2. Keep the notes complete but compact: cover the important points, "
                + "definitions and examples, and leave out filler.\n"
                + "3. Match the user's language (Hindi, English or Hinglish).\n"
                + "4. If files are attached, base every note STRICTLY on their content.\n"
                + "5. No quiz questions, no JSON, no code fences - just the notes, ending "
                + "with a short \"Key points\" section that recaps the 3-5 most important facts.";
    }

    /**
     * Inserts the built-ins if they are not already in the DB, and refreshes
     * the stored prompt of any built-in whose prompt differs from the
     * current default (built-ins cannot be edited by the user, so a stored
     * prompt is always an older default - refreshing it is how existing
     * installs pick up prompt improvements, e.g. the v0.6.0 one-liner JSON
     * format). Safe to call repeatedly.
     */
    public static void seed(AppDb db) {
        seedOne(db, NAME_DEFAULT, defaultPrompt());
        seedOne(db, NAME_QUIZ_MAKER, quizMakerPrompt());
        seedOne(db, NAME_ONELINER, oneLinerPrompt());
        seedOne(db, NAME_FLASHCARD, flashcardMakerPrompt());
        seedOne(db, NAME_ASKER, askerPrompt());
        seedOne(db, NAME_WEBAPP, webAppMakerPrompt());
        seedOne(db, NAME_NOTES_MAKER, notesMakerPrompt());
    }

    private static void seedOne(AppDb db, String name, String prompt) {
        AppDb.Skill existing = db.getSkillByName(name);
        if (existing == null) {
            db.addSkill(name, prompt, true);
        } else if (!prompt.equals(existing.prompt)) {
            db.updateSkill(existing.id, name, prompt);
        }
    }

    /** Which library kind an AI reply belongs to, based on the active skill. */
    public static String libraryKindForSkill(String skillName) {
        if (NAME_QUIZ_MAKER.equals(skillName)) return AiDb.KIND_QUIZ;
        if (NAME_ONELINER.equals(skillName)) return AiDb.KIND_ONELINER;
        if (NAME_FLASHCARD.equals(skillName)) return AiDb.KIND_FLASHCARDS;
        if (NAME_ASKER.equals(skillName)) return AiDb.KIND_QUESTIONS;
        if (NAME_WEBAPP.equals(skillName)) return AiDb.KIND_WEBAPP;
        if (NAME_NOTES_MAKER.equals(skillName)) return AiDb.KIND_NOTES;
        return null; // not a creator skill: no auto-save
    }

    /**
     * Library kind for a chat with several skills. Quiz Maker wins (its JSON
     * must be parsed), then Flashcard Maker (its JSON too), then the first
     * other creator skill found (One Liner Maker / Questions Asker / Notes Maker).
     */
    public static String libraryKindForSkills(java.util.List<AppDb.Skill> skills) {
        if (skills == null) return null;
        String found = null;
        for (AppDb.Skill s : skills) {
            String k = s == null ? null : libraryKindForSkill(s.name);
            if (AiDb.KIND_QUIZ.equals(k)) return k;
            if (AiDb.KIND_FLASHCARDS.equals(k)) return k;
            if (found == null) found = k;
        }
        return found;
    }

    /** True when any of the chat's skills expects a JSON reply from Gemini. */
    public static boolean needsJsonMode(java.util.List<AppDb.Skill> skills) {
        if (skills == null) return false;
        for (AppDb.Skill s : skills) {
            if (s == null) continue;
            if (NAME_QUIZ_MAKER.equals(s.name) || NAME_ONELINER.equals(s.name)
                    || NAME_FLASHCARD.equals(s.name)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------- memory markers
    // The AI writes durable facts it should remember as [MEMORY: fact]
    // markers (see defaultPrompt). Chat strips them with the one helper
    // below (Talk is voice-only Live now and uses function calling).

    /**
     * One complete [MEMORY: fact] marker on a single line. The fact may
     * not contain ']' or a newline, so a marker split across lines never
     * matches - only complete single-line markers are picked up.
     */
    private static final java.util.regex.Pattern MEMORY_PATTERN =
            java.util.regex.Pattern.compile("\\[MEMORY:[ \\t]*([^\\]\\r\\n]*)\\]");

    /** What extractMemories found: the reply with markers removed, plus the facts. */
    public static final class MemoryParse {
        public final String cleaned;
        public final java.util.List<String> facts;

        public MemoryParse(String cleaned, java.util.List<String> facts) {
            this.cleaned = cleaned;
            this.facts = facts;
        }
    }

    /**
     * Pulls [MEMORY: fact] markers out of an AI reply: one fact per
     * marker, several markers per reply allowed; a marker with nothing
     * in it is skipped. The returned text has every marker removed, so
     * it is safe to display, save to the Library, or speak.
     */
    public static MemoryParse extractMemories(String reply) {
        java.util.List<String> facts = new java.util.ArrayList<>();
        if (reply == null) return new MemoryParse("", facts);
        java.util.regex.Matcher m = MEMORY_PATTERN.matcher(reply);
        while (m.find()) {
            String fact = m.group(1).trim();
            if (!fact.isEmpty()) facts.add(fact);
        }
        String cleaned = MEMORY_PATTERN.matcher(reply).replaceAll("");
        // a marker that sat on its own line leaves a blank line behind
        cleaned = cleaned.replaceAll("\n{3,}", "\n\n").trim();
        return new MemoryParse(cleaned, facts);
    }

    /**
     * Saves extracted facts to memory, skipping exact duplicates (see
     * AppDb.hasMemory). Returns how many NEW facts were saved, or 0 when
     * memory is OFF - the markers are still stripped by extractMemories,
     * just never stored. Callers toast when the count is above 0 so the
     * user sees what was remembered.
     */
    public static int saveMemories(Context c, AppDb db, java.util.List<String> facts) {
        if (c == null || db == null || facts == null || facts.isEmpty()) return 0;
        if (!Prefs.isMemoryEnabled(c)) return 0;
        int saved = 0;
        for (String f : facts) {
            if (f == null) continue;
            String fact = f.trim();
            if (fact.isEmpty() || db.hasMemory(fact)) continue;
            db.addMemory(fact);
            saved++;
        }
        return saved;
    }

    // ----------------------------------------------------- reminder markers
    // The AI writes reminders it should set as [REMINDER: YYYY-MM-DD HH:mm
    // | text] markers (see defaultPrompt). Chat strips them
    // with the one helper below, so the two never drift apart - same
    // pattern as the [MEMORY:] markers above.

    /**
     * One reminder: when it fires (epoch millis, Asia/Kolkata wall time),
     * what to say, and whether it is switched on. A switched-off reminder
     * keeps its stored row but has no alarm (v0.9.4: the Reminders screen
     * toggles this). Old stored rows without "on" read as enabled.
     */
    public static final class Reminder {
        /** Id assigned when the reminder is stored (Prefs); 0 = not stored yet. */
        public final int id;
        public final long triggerMillis;
        public final String text;
        public final boolean enabled;

        public Reminder(long triggerMillis, String text) {
            this(0, triggerMillis, text, true);
        }

        public Reminder(int id, long triggerMillis, String text) {
            this(id, triggerMillis, text, true);
        }

        public Reminder(int id, long triggerMillis, String text, boolean enabled) {
            this.id = id;
            this.triggerMillis = triggerMillis;
            this.text = text;
            this.enabled = enabled;
        }
    }

    /**
     * One complete [REMINDER: YYYY-MM-DD HH:mm | text] marker on a single
     * line. The date and time are strict (lenient parsing off) and the
     * text may not contain ']' or a newline, so a marker split across
     * lines never matches - only complete single-line markers are picked
     * up. Markers with an empty text or a time in the past are skipped.
     */
    private static final java.util.regex.Pattern REMINDER_PATTERN =
            java.util.regex.Pattern.compile("\\[REMINDER:[ \\t]*(\\d{4}-\\d{2}-\\d{2})[ \\t]+(\\d{2}:\\d{2})[ \\t]*\\|[ \\t]*([^\\]\\r\\n]*)\\]");

    /** What extractReminders found: the reply with markers removed, plus the reminders. */
    public static final class ReminderParse {
        public final String cleaned;
        public final java.util.List<Reminder> reminders;

        public ReminderParse(String cleaned, java.util.List<Reminder> reminders) {
            this.cleaned = cleaned;
            this.reminders = reminders;
        }
    }

    /**
     * Pulls [REMINDER: ...] markers out of an AI reply: one reminder per
     * marker, several markers per reply allowed. EVERY marker in the reply
     * is returned (the while loop below walks all matches - never just the
     * first), so one reply asking for two reminders at different times
     * yields two reminders, each scheduled under its own id. Times are read as
     * Asia/Kolkata wall-clock time (the user is on IST). The returned text
     * has every marker removed, so it is safe to display, save to the
     * Library, or speak.
     */
    public static ReminderParse extractReminders(String reply) {
        java.util.List<Reminder> out = new java.util.ArrayList<>();
        if (reply == null) return new ReminderParse("", out);
        java.text.SimpleDateFormat df =
                new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US);
        df.setLenient(false);
        df.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Kolkata"));
        java.util.regex.Matcher m = REMINDER_PATTERN.matcher(reply);
        long now = System.currentTimeMillis();
        while (m.find()) {
            String text = m.group(3).trim();
            if (text.isEmpty()) continue;
            long trigger;
            try {
                trigger = df.parse(m.group(1) + " " + m.group(2)).getTime();
            } catch (Exception ignored) {
                continue; // not a real date/time (e.g. month 13)
            }
            if (trigger <= now) continue; // in the past: nothing to remind
            out.add(new Reminder(trigger, text));
        }
        String cleaned = REMINDER_PATTERN.matcher(reply).replaceAll("");
        // a marker that sat on its own line leaves a blank line behind
        cleaned = cleaned.replaceAll("\n{3,}", "\n\n").trim();
        return new ReminderParse(cleaned, out);
    }

    /** One complete [SCHEDULE: YYYY-MM-DD HH:mm | message] marker. */
    private static final java.util.regex.Pattern SCHEDULE_PATTERN =
            java.util.regex.Pattern.compile("\\[SCHEDULE:[ \\t]*(\\d{4}-\\d{2}-\\d{2})[ \\t]+(\\d{2}:\\d{2})[ \\t]*\\|[ \\t]*([^\\]\\r\\n]*)\\]");

    /**
     * Pulls [SCHEDULE: ...] markers out of an AI reply (v0.11.1), same
     * shape as {@link #extractReminders}: the returned list holds one
     * Reminder per marker (trigger + message) for the caller to store
     * via ScheduleStore, and the cleaned text has every marker removed
     * so it is safe to display, save or speak. Each message passes
     * through ScheduleStore.cleanAiMessage, so meta text or an echoed
     * instruction can never become the delivered message. Markers with
     * an empty message or a time in the past are skipped.
     */
    public static ReminderParse extractSchedules(String reply) {
        java.util.List<Reminder> out = new java.util.ArrayList<>();
        if (reply == null) return new ReminderParse("", out);
        java.text.SimpleDateFormat df =
                new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US);
        df.setLenient(false);
        df.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Kolkata"));
        java.util.regex.Matcher m = SCHEDULE_PATTERN.matcher(reply);
        long now = System.currentTimeMillis();
        while (m.find()) {
            String text = ScheduleStore.cleanAiMessage(m.group(3));
            if (text.isEmpty()) continue;
            long trigger;
            try {
                trigger = df.parse(m.group(1) + " " + m.group(2)).getTime();
            } catch (Exception ignored) {
                continue; // not a real date/time (e.g. month 13)
            }
            if (trigger <= now) continue; // in the past: nothing to send
            out.add(new Reminder(trigger, text));
        }
        String cleaned = SCHEDULE_PATTERN.matcher(reply).replaceAll("");
        cleaned = cleaned.replaceAll("\n{3,}", "\n\n").trim();
        return new ReminderParse(cleaned, out);
    }

    /**
     * The [MEMORY:] / [REMINDER:] instructions, appended by effectivePrompt()
     * itself on every non-strict call. They also live inside defaultPrompt()
     * (fresh installs), but the stored skill prompt on an upgraded install
     * is the OLD text without them - and Skills.seed() only runs when a
     * version flag is unset - so appending here is what makes memory work
     * on existing installs (v0.9.1 bug: the instruction never reached
     * Gemini after upgrading from v0.9.0, so no [MEMORY:] marker was ever
     * emitted and nothing was saved, while "Suggest from chats" still
     * worked because it uses its own prompt).
     */
    private static final String MARKER_INSTRUCTIONS =
            "If the student shares a durable fact about themselves (their name, exam, "
                    + "subjects, goals, likes or dislikes, or a preference), also write it on its "
                    + "own line as [MEMORY: short fact] in the same language they used, one line "
                    + "per fact, in addition to your normal reply. Only facts worth remembering - "
                    + "never anything from a quiz, a file, or a one-off question. "
                    + "If the student asks you to remind them about something at a specific "
                    + "date and time, also write it on its own line as "
                    + "[REMINDER: YYYY-MM-DD HH:mm | short reminder text], one line per "
                    + "reminder, in addition to your normal reply. "
                    + "You may set more than one reminder in a single reply - one [REMINDER:] marker per reminder, "
                    + "each on its own line, each with its own different time and its own "
                    + "custom title/text, so two reminders at different times need two "
                    + "markers. Use the 24-hour clock and the Asia/Kolkata date and time, "
                    + "and work out each date and time from the \"Today is ...\" line in "
                    + "this prompt: resolve relative times against it, e.g. \"tomorrow at "
                    + "7:30\" means tomorrow's date at 07:30, \"next Monday\" means the "
                    + "next Monday's date, \"in 2 hours\" means today at the current time "
                    + "plus 2 hours, and \"aaj shaam 6 baje\" means today at 18:00. Only "
                    + "add a reminder the student actually asked for - never invent one. "
                    + SCHEDULE_INSTRUCTIONS;

    /** The buddy's display name ("Golu" when unset, or when there is no Context). */
    private static String buddyName(Context c) {
        if (c == null) return "Golu";
        return Prefs.getBuddyName(c);
    }

    /**
     * The system prompt actually sent to Gemini: the skill prompt plus the
     * AI memory facts (when memory is enabled).
     */
    public static String effectivePrompt(Context c, AppDb db, AppDb.Skill skill) {
        java.util.List<AppDb.Skill> one = new java.util.ArrayList<>();
        if (skill != null) one.add(skill);
        return effectivePrompt(c, db, one);
    }

    /**
     * Same, for a chat with several skills: every skill prompt is included
     * as its own labelled section, in picked order, with an explicit
     * priority rule (earlier skill wins on content) and a format rule
     * (the strictest output format wins for the whole reply, each
     * skill's output in its own delimited block). Single-skill chats
     * are unchanged: the skill prompt is used exactly as stored.
     */
    public static String effectivePrompt(Context c, AppDb db, java.util.List<AppDb.Skill> skills) {
        String base;
        if (skills == null || skills.isEmpty()) {
            base = defaultPrompt();
        } else if (skills.size() == 1) {
            base = skills.get(0) == null ? defaultPrompt() : skills.get(0).prompt;
        } else {
            // Multi-skill: every selected skill gets its own clearly
            // labelled section, in the order the user picked them, with
            // explicit priority and format rules - so the model produces
            // ONE coherent reply instead of mixing the skills' formats.
            // Priority: Skill 1 outranks Skill 2, Skill 2 outranks Skill 3,
            // and so on; when two skills disagree about CONTENT, the
            // earlier skill wins. When they disagree about OUTPUT FORMAT,
            // the STRICTEST format wins for the whole reply: a JSON-only
            // skill beats an HTML-only skill, which beats numbered Q&A,
            // which beats plain text (Notes Maker). Each skill's output
            // still goes in its own clearly delimited block, labelled
            // with that skill's name - but a block must obey the winning
            // format: when JSON-only wins, the whole reply is valid JSON
            // only (no headings, no markers, no text outside the JSON)
            // and each skill's output is a JSON value inside it; when
            // plain text wins, use "=== <Skill name> ===" headings
            // between the blocks. The word "ONLY" inside one skill's
            // instructions means that skill's own block follows only
            // that skill's format - it does not cancel the other skills.
            // [MEMORY:]/[REMINDER:] markers are never used when any
            // skill demands a strict output format (see strictOutput
            // below), exactly as for a single creator skill.
            StringBuilder b = new StringBuilder();
            b.append("You are Golu, a friendly study buddy. Follow ALL of these "
                    + "skill instructions together, in the order below. "
                    + "Each skill has its own labelled section - do one skill at "
                    + "a time, in order, and give ONE coherent reply.\n"
                    + "PRIORITY: if two skills disagree about content, the "
                    + "earlier skill (Skill 1 before Skill 2) wins. If they "
                    + "disagree about output format, the STRICTEST format wins "
                    + "for the whole reply: JSON-only beats HTML-only, HTML-only "
                    + "beats numbered questions-and-answers, numbered Q&A beats "
                    + "plain text. Put each skill's output in its own clearly "
                    + "delimited block labelled with that skill's name, and make "
                    + "every block obey the winning format (when JSON-only wins, "
                    + "the whole reply is valid JSON only, with no headings or "
                    + "extra text outside it).\n");
            for (int i = 0; i < skills.size(); i++) {
                AppDb.Skill s = skills.get(i);
                if (s == null) continue;
                b.append("\n=== Skill ").append(i + 1).append(": ").append(s.name)
                        .append(" ===\n");
                b.append("--- Begin instructions for \"").append(s.name).append("\" ---\n");
                b.append(s.prompt).append('\n');
                b.append("--- End instructions for \"").append(s.name).append("\" ---\n");
            }
            base = b.toString();
        }
        // Buddy name + girl persona (v0.9.3). Every stored skill prompt
        // says "Golu" - the fresh default, and any older stored text on
        // an upgraded install - so the name is substituted HERE, at
        // prompt-build time, never by editing the stored prompt: that is
        // what makes a renamed buddy work on an existing install, where
        // the v0.9.2 seed refresh may never run. The substitution covers
        // the Tutor prompt ("You are Golu, ..."), every creator prompt
        // ("You are Golu's Quiz Maker", ...) and the multi-skill header
        // above. It runs BEFORE the memory block is appended below, so a
        // fact the user stored that happens to mention Golu is left
        // untouched. "window.Golu" is NOT renamed: it is the WebView
        // JavaScript bridge name in webAppMakerPrompt (see WebAppActivity),
        // code, not the buddy's name - renaming it would break the web
        // app result trigger. The girl persona is appended fresh on every
        // call too, so a gender change takes effect at once; it is a prompt
        // line only, so it never pollutes a creator skill's strict
        // output format (JSON-only / HTML-only / numbered Q&A).
        String buddy = buddyName(c);
        if (!"Golu".equals(buddy)) {
            base = base.replaceAll("(?<!window\\.)Golu",
                    java.util.regex.Matcher.quoteReplacement(buddy));
        }
        if (Prefs.isMemoryEnabled(c)) {
            String mem = db.memoryBlock();
            if (!mem.isEmpty()) base = base + mem;
        }
        // Marker instructions live here, not only in defaultPrompt(): a
        // stored skill prompt (or a creator skill's prompt) may not contain
        // them, and Gemini can only emit [MEMORY:]/[REMINDER:] markers it
        // was told about. Appended only on the plain-Tutor path - creator
        // skills demand a strict output format (JSON-only / HTML-only /
        // numbered Q&A), and a marker line would pollute it. The check is
        // on the multi-reminder sentence, not on "[MEMORY:" - a stored or
        // custom prompt can already contain the [MEMORY:] instruction while
        // still missing the reminder instruction (or the old single-reminder
        // wording), and then Gemini would never be told it may emit more
        // than one [REMINDER:] marker. A fresh install's defaultPrompt()
        // already carries the new wording, so nothing is appended twice.
        boolean strictOutput = needsJsonMode(skills) || libraryKindForSkills(skills) != null;
        if (!strictOutput && !base.contains("more than one reminder")) {
            base = base + "\n\n" + MARKER_INSTRUCTIONS;
        } else if (!strictOutput && !base.contains("[SCHEDULE:")) {
            // Stored prompt already has the memory/reminder wording but
            // predates scheduled messages (v0.11.1): append only the
            // [SCHEDULE:] instruction, not the whole block again.
            base = base + "\n\n" + SCHEDULE_INSTRUCTIONS;
        }
        if (!strictOutput) {
            // Today's date, day and time, on EVERY non-strict call - never
            // gated on the prompt already mentioning [REMINDER:]. The old
            // gate (base.contains("[REMINDER:")) dropped this line whenever
            // the skill prompt lacked the marker text, so Gemini had no
            // "today" to resolve "tomorrow", "next Monday" or "in 2 hours"
            // against and guessed the date - or emitted a single reminder
            // with a wrong date. The multi-reminder instruction above tells
            // the AI to resolve relative times against this line.
            java.text.SimpleDateFormat df =
                    new java.text.SimpleDateFormat("EEEE, dd MMMM yyyy, HH:mm",
                            java.util.Locale.US);
            df.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Kolkata"));
            base = base + "\nToday is " + df.format(new java.util.Date()) + " IST.";
            // v0.11.0: the Jarvis logo is edited by asking - teach the
            // model the [[LOGO:]] marker (stripped before display/save
            // by ChatActivity, same as [MEMORY:]/[REMINDER:]).
            if (c != null) base = base + LogoConfig.markerInstruction(c);
            // v0.12.0: user-editable schedule composition instructions
            // (Settings) reach every Chats model call.
            if (c != null) {
                base = base + "\n\nScheduled-message composition rules:\n"
                        + ScheduleStore.effectiveScheduleInstructions(c);
            }
        }
        return base;
    }

    private Skills() {
    }
}
