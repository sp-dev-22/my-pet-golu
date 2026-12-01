package com.spdev.mypetgolu;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.List;

/**
 * Built-in web apps shipped inside the APK (v0.9.0): SP Ai Agent 2.0, a
 * self-contained single-file AI agent (chat, quiz, notes, flashcards,
 * reminders, TTS) that runs entirely in the WebView. It is seeded once
 * into the Library as a KIND_WEBAPP item, so the user opens it from the
 * Library with Open, exactly like any AI-made web app - and can delete
 * it from the Library like any other item.
 *
 * Seeding runs off the UI thread (called from the MainActivity /
 * ChatListActivity seeding thread, next to Skills.seed). It never throws:
 * a missing asset or a database error just skips seeding and leaves the
 * v0.9.0 flag unset, so it retries on the next launch. An existing item
 * with the same title is never duplicated.
 */
public final class BuiltinWebApps {

    /** Title of the seeded Library item (shown in the Library and the player bar). */
    public static final String TITLE_SP_AI_AGENT = "SP Ai Agent";

    /** Bundled asset: app/src/main/assets/webapps/SP_Ai_Agent_2.0.html */
    private static final String ASSET_SP_AI_AGENT = "webapps/SP_Ai_Agent_2.0.html";

    public static void seed(Context c) {
        if (Prefs.isWebAppSeededV90(c)) return;
        AiDb aiDb = new AiDb(c);
        try {
            boolean exists = false;
            List<AiDb.Item> webapps = aiDb.listItemsByKind(AiDb.KIND_WEBAPP);
            for (AiDb.Item it : webapps) {
                if (TITLE_SP_AI_AGENT.equals(it.title)) {
                    exists = true;
                    break;
                }
            }
            if (!exists) {
                String html = readAsset(c, ASSET_SP_AI_AGENT);
                // too short to be the real file: do not seed a broken copy,
                // leave the flag unset so it retries on the next launch
                if (html == null || html.trim().length() < 50) return;
                aiDb.addItem(TITLE_SP_AI_AGENT, AiDb.KIND_WEBAPP, html, "Built-in");
            }
            Prefs.setWebAppSeededV90(c);
        } catch (Exception ignored) {
            // seeding must never crash launch; the flag stays unset
        }
    }

    private static String readAsset(Context c, String assetPath) {
        try {
            InputStream in = c.getAssets().open(assetPath);
            BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) != -1) sb.append(buf, 0, n);
            r.close();
            return sb.toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    private BuiltinWebApps() {
    }
}
