package com.spdev.mypetgolu;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Helpers for AI-made web apps (v0.7.0): pulling a clean HTML document out
 * of a Gemini reply, reading its title, pretty-printing result JSON, and
 * the message-kind tag that links a chat message to its saved web app.
 */
public final class WebAppUtil {

    /** Message kind prefix: "webapp:<library item id>". */
    public static final String MSG_KIND_PREFIX = "webapp:";

    /**
     * Extracts the HTML document from an AI reply. The model is asked to
     * reply with ONLY the HTML, but it often wraps it in ```html fences or
     * adds a line of prose - so find the document itself: from <!DOCTYPE
     * html> (or <html> when there is no doctype) to the last </html>.
     * Returns null when the reply holds no HTML document at all.
     */
    public static String extractHtml(String reply) {
        if (reply == null) return null;
        String lower = reply.toLowerCase(Locale.US);
        int start = lower.indexOf("<!doctype html");
        if (start < 0) start = lower.indexOf("<html");
        if (start < 0) return null;
        int end = lower.lastIndexOf("</html>");
        String html;
        if (end >= start) {
            html = reply.substring(start, end + "</html>".length());
        } else {
            html = reply.substring(start);
        }
        html = html.trim();
        if (html.length() < 50) return null;
        return html;
    }

    /**
     * The <title> of an HTML document (a raw reply or clean HTML), or the
     * fallback when there is no usable title.
     */
    public static String extractTitle(String html, String fallback) {
        if (html != null) {
            String lower = html.toLowerCase(Locale.US);
            int s = lower.indexOf("<title>");
            int e = s >= 0 ? lower.indexOf("</title>", s) : -1;
            if (s >= 0 && e > s) {
                String t = html.substring(s + "<title>".length(), e).trim();
                t = t.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim();
                if (!t.isEmpty()) {
                    if (t.length() > 60) t = t.substring(0, 57) + "...";
                    return t;
                }
            }
        }
        return fallback == null || fallback.isEmpty() ? "Web app" : fallback;
    }

    // ------------------------------------------- result payload (v0.9.4)
    // Web apps send their result as a generic, extensible JSON object
    // (see Skills.webAppMakerPrompt): the known score fields, a
    // "questions" array with one entry per question, and an open-ended
    // "data" object for anything else. The whole payload is forwarded
    // verbatim to Gemini (WebAppActivity.sendFeedback) - these helpers
    // only PULL OUT the per-question breakdown for the feedback summary,
    // and decide whether a payload counts as a finished result at all.
    // Nothing here trims or drops fields: unknown fields travel in the
    // verbatim payload, never through these helpers.

    /** One answered question from a web app result payload. */
    public static class ResultQuestion {
        public String question = "";
        public String userAnswer = "";
        public String correctAnswer = "";
        public String topic = "";
        public boolean correct = false;
    }

    /**
     * The per-question breakdown of a result payload: the top-level
     * "questions" array, or the one inside the "data"/"details" object
     * when the app nested it there. Each entry reads question,
     * yourAnswer/userAnswer, correctAnswer and topic/sub-topic when
     * present; "correct" is read when given, otherwise worked out by
     * comparing the user's answer with the correct answer. Returns an
     * empty list when the payload carries no breakdown - a result
     * without one is still a result, just a less detailed one.
     */
    public static java.util.List<ResultQuestion> parseBreakdown(String json) {
        java.util.List<ResultQuestion> out = new java.util.ArrayList<>();
        if (json == null) return out;
        try {
            JSONObject root = new JSONObject(json);
            JSONArray arr = root.optJSONArray("questions");
            if (arr == null) {
                JSONObject data = root.optJSONObject("data");
                if (data != null) arr = data.optJSONArray("questions");
            }
            if (arr == null) arr = root.optJSONArray("details");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                ResultQuestion q = new ResultQuestion();
                q.question = o.optString("question", "").trim();
                q.userAnswer = firstNonEmpty(o, "yourAnswer", "userAnswer",
                        "answer", "selectedAnswer");
                q.correctAnswer = o.optString("correctAnswer", "").trim();
                q.topic = firstNonEmpty(o, "topic", "subtopic", "subTopic",
                        "sub_topic");
                if (o.has("correct")) {
                    q.correct = o.optBoolean("correct", false);
                } else if (!q.userAnswer.isEmpty() && !q.correctAnswer.isEmpty()) {
                    q.correct = q.userAnswer.trim().equalsIgnoreCase(
                            q.correctAnswer.trim());
                }
                if (!q.question.isEmpty()) out.add(q);
            }
        } catch (Exception ignored) {
            // malformed JSON: no breakdown (the caller still forwards
            // the raw payload verbatim, so nothing is lost)
        }
        return out;
    }

    private static String firstNonEmpty(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = o.optString(k, "").trim();
            if (!v.isEmpty()) return v;
        }
        return "";
    }

    /**
     * A short readable summary of a breakdown, for the feedback message
     * sent to Gemini: how many were wrong, and for each wrong question
     * the question, the user's answer and the correct answer (with its
     * topic when known). Returns "" when there is no breakdown. The
     * full payload is sent alongside this, so this summary highlights
     * rather than replaces the detail.
     */
    public static String formatBreakdown(java.util.List<ResultQuestion> questions) {
        if (questions == null || questions.isEmpty()) return "";
        int wrong = 0;
        for (ResultQuestion q : questions) {
            if (!q.correct) wrong++;
        }
        StringBuilder b = new StringBuilder();
        b.append("Per-question breakdown: ").append(questions.size() - wrong)
                .append(" correct out of ").append(questions.size()).append(".\n");
        if (wrong == 0) {
            b.append("All answers correct.");
            return b.toString();
        }
        b.append("Wrong questions (").append(wrong).append("):\n");
        int n = 0;
        for (ResultQuestion q : questions) {
            if (q.correct) continue;
            n++;
            b.append(n).append(". ").append(q.question).append("\n");
            if (!q.topic.isEmpty()) b.append("   Topic: ").append(q.topic).append("\n");
            b.append("   Your answer: ").append(q.userAnswer.isEmpty()
                    ? "(no answer)" : q.userAnswer).append("\n");
            b.append("   Correct answer: ").append(q.correctAnswer.isEmpty()
                    ? "(not given)" : q.correctAnswer).append("\n");
        }
        return b.toString();
    }

    /**
     * True only when a result payload is a FINISHED result worth
     * triggering AI feedback for: it carries a score (score / total /
     * correct / wrong / accuracy), says it finished (completed /
     * finished / done true), or carries a per-question breakdown or a
     * non-empty "data"/"details" object. An empty object, a bare note,
     * or a payload with no score, no finish flag and no detail is NOT
     * a finished result - the app never really completed anything, so
     * no feedback is triggered for it (the result is still saved to
     * the Library as notes). This is the "trigger only when needed"
     * gate: sendResult arriving at all is not enough on its own.
     */
    public static boolean hasCompletedResult(String json) {
        if (json == null) return false;
        try {
            JSONObject o = new JSONObject(json);
            if (o.has("score") || o.has("total") || o.has("correct")
                    || o.has("wrong") || o.has("accuracy")) return true;
            if (o.optBoolean("completed", false) || o.optBoolean("finished", false)
                    || o.optBoolean("done", false)) return true;
            JSONArray qs = o.optJSONArray("questions");
            if (qs != null && qs.length() > 0) return true;
            JSONObject data = o.optJSONObject("data");
            if (data != null && data.length() > 0) return true;
            JSONArray details = o.optJSONArray("details");
            if (details != null && details.length() > 0) return true;
            if (data != null) {
                JSONArray nested = data.optJSONArray("questions");
                if (nested != null && nested.length() > 0) return true;
            }
            return false;
        } catch (Exception ignored) {
            return false;
        }
    }

    /** Pretty-prints a JSON string (2-space indent), truncated to maxLen chars. */
    public static String prettyJson(String json, int maxLen) {
        String out = json == null ? "" : json;
        try {
            out = new JSONObject(json).toString(2);
        } catch (Exception e1) {
            try {
                out = new JSONArray(json).toString(2);
            } catch (Exception ignored) {
                // not JSON at all: keep the raw text
            }
        }
        if (maxLen > 0 && out.length() > maxLen) {
            out = out.substring(0, maxLen) + "\n... (truncated)";
        }
        return out;
    }

    /** True when a message kind tags the message as a saved web app. */
    public static boolean isWebAppMessageKind(String kind) {
        return kind != null && kind.startsWith(MSG_KIND_PREFIX);
    }

    /** The library item id from a "webapp:<id>" message kind, or -1. */
    public static long webAppItemId(String kind) {
        if (!isWebAppMessageKind(kind)) return -1;
        try {
            return Long.parseLong(kind.substring(MSG_KIND_PREFIX.length()).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private WebAppUtil() {
    }
}
