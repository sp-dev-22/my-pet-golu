package com.spdev.mypetgolu;

import android.content.Context;

import java.util.List;

/**
 * Built-in web apps shipped inside the APK - REMOVED in v0.9.4.
 *
 * v0.9.0 seeded "SP Ai Agent 2.0" (app/src/main/assets/webapps/
 * SP_Ai_Agent_2.0.html) into the Library as a KIND_WEBAPP item. In
 * v0.9.4 the user asked for it to go: its quiz/doubts/explanation
 * behaviour now lives natively in Golu instead (see ReaderActivity:
 * the native quiz plays one question at a time, reveals the
 * explanation after answering, and offers a Doubt action that sends
 * the question to Golu Tutor in Chat - the same three beats the web
 * app had: one-by-one quiz play with an Explanation box after each
 * answer, "Save Doubt" on a question, and "Ask AI" on a saved doubt,
 * which sent the question + options + correct answer to the AI for a
 * detailed explanation; wrong answers were also collected into a
 * Revision Quiz pool).
 *
 * What this class does now:
 * - seed() is kept only so old callers cannot re-seed the app: it
 *   does the removal instead of seeding anything.
 * - removeSpAiAgent() deletes the seeded "SP Ai Agent" Library entry
 *   once on upgrade (guarded by the v94 flag in Prefs, same one-time
 *   pattern as skills_seeded_v92/v93) and then sets the flag. Only
 *   the seeded entry is deleted: a web app is a match when its title
 *   is "SP Ai Agent" and it came from the seeder (source "Built-in")
 *   or its content is the SP Ai Agent page. A user-made web app that
 *   merely shares the title is left alone.
 * - The asset file is deliberately KEPT in the repo (unused): deleting
 *   it is not needed for the removal, and WebAppActivity's handling
 *   of every other web app is untouched by this change - nothing in
 *   the player reads BuiltinWebApps or the asset, so removing the
 *   seeded Library entry cannot break other web apps.
 *
 * Seeding/removal runs off the UI thread (called from the MainActivity /
 * ChatListActivity seeding thread, next to Skills.seed). It never
 * throws: a database error just leaves the v94 flag unset, so it
 * retries on the next launch.
 */
public final class BuiltinWebApps {

    /** Title of the seeded Library item (shown in the Library and the player bar). */
    public static final String TITLE_SP_AI_AGENT = "SP Ai Agent";

    /**
     * v0.9.0 seeding is gone: calling this now removes the app instead
     * of seeding it, so any caller that still calls seed() can never
     * bring the entry back.
     */
    public static void seed(Context c) {
        removeSpAiAgent(c);
    }

    /** Deletes the seeded "SP Ai Agent" Library entry once (v0.9.4). */
    public static void removeSpAiAgent(Context c) {
        if (Prefs.isSpAiAgentRemovedV94(c)) return;
        AiDb aiDb = new AiDb(c);
        try {
            List<AiDb.Item> webapps = aiDb.listItemsByKind(AiDb.KIND_WEBAPP);
            for (AiDb.Item it : webapps) {
                if (!TITLE_SP_AI_AGENT.equals(it.title)) continue;
                boolean seeded = "Built-in".equals(it.source);
                boolean isAgentPage = it.content != null
                        && it.content.contains("SP Ai Agent");
                if (seeded || isAgentPage) aiDb.deleteItem(it.id);
            }
            Prefs.setSpAiAgentRemovedV94(c);
        } catch (Exception ignored) {
            // removal must never crash launch; the flag stays unset
            // so it retries on the next launch
        }
    }

    private BuiltinWebApps() {
    }
}
