package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Settings: API keys, models, appearance, web app result sharing,
 * reminders (opens the Reminders screen), backup & restore and data
 * wipe. All rows rebuild on resume.
 *
 * There is deliberately NO buddy/avatar section here (v0.10.0): the
 * avatar's look, name and live voice are edited by asking in Chats or
 * Talk Live, like Muse.
 */
public class SettingsActivity extends Activity {

    private static final int REQ_BACKUP = 3001;
    private static final int REQ_RESTORE = 3002;

    private LinearLayout body;
    private boolean destroyed = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);

        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, "Settings"), Ui.matchWrap());

        ScrollView sv = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 16));
        sv.addView(body, Ui.matchWrap());
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (requestCode == REQ_BACKUP) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    String msg;
                    OutputStream out = null;
                    try {
                        out = getContentResolver().openOutputStream(uri);
                        if (out == null) {
                            throw new Exception("Could not write to the selected location.");
                        }
                        Backup.Summary s = Backup.writeBackup(SettingsActivity.this, out);
                        msg = "Backup saved: " + s.message;
                    } catch (Exception e) {
                        String m = e.getMessage();
                        msg = "Backup failed: " + (m == null || m.isEmpty() ? "unknown error" : m);
                    } finally {
                        if (out != null) {
                            try {
                                out.close();
                            } catch (Exception ignored) {
                            }
                        }
                    }
                    final String toast = msg;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!destroyed) Ui.toast(SettingsActivity.this, toast);
                        }
                    });
                }
            }).start();
        } else if (requestCode == REQ_RESTORE) {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final Backup.Summary v =
                            Backup.validateBackup(SettingsActivity.this, uri);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (destroyed) return;
                            if (!v.ok) {
                                Ui.showErrorDialog(SettingsActivity.this,
                                        "Cannot restore", v.error);
                                return;
                            }
                            onRestoreConfirmed(uri, v);
                        }
                    });
                }
            }).start();
        }
    }

    /** Shows what the backup holds and asks before replacing all data. */
    private void onRestoreConfirmed(final Uri uri, final Backup.Summary v) {
        String when = v.exportedAt > 0
                ? new SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US)
                        .format(new Date(v.exportedAt))
                : "unknown date";
        Ui.confirm(this, "Replace all data with this backup?",
                "Backup from " + when + " (" + v.message + ").\n\n"
                        + "Your current chats, library, files, skills, memory "
                        + "and settings will be REPLACED. This cannot be undone.",
                new Ui.ConfirmCallback() {
                    @Override
                    public void onYes() {
                        doRestore(uri);
                    }
                });
    }

    private void doRestore(final Uri uri) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Backup.Summary s = Backup.restoreBackup(SettingsActivity.this, uri);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        if (!s.ok) {
                            Ui.showErrorDialog(SettingsActivity.this,
                                    "Restore failed", s.error);
                            return;
                        }
                        String msg = "Restore complete: " + s.message + ".\n\n"
                                + "The app will now restart."
                                + (Prefs.hasApiKey(SettingsActivity.this)
                                        ? " Your Gemini API key was restored from the "
                                        + "backup, so chats work straight away."
                                        : " No API key was in this backup - enter your "
                                        + "Gemini API key in Settings after the restart.");
                        new AlertDialog.Builder(SettingsActivity.this)
                                .setTitle("Restore complete")
                                .setMessage(msg)
                                .setCancelable(false)
                                .setPositiveButton("Restart now",
                                        new DialogInterface.OnClickListener() {
                                            @Override
                                            public void onClick(DialogInterface d, int w) {
                                                Backup.restartApp(SettingsActivity.this);
                                            }
                                        })
                                .show();
                    }
                });
            }
        }).start();
    }

    // ------------------------------------------------------------------ build

    private void refresh() {
        body.removeAllViews();

        // ------------------------------------------------------- Gemini API key
        body.addView(Ui.section(this, "Gemini API key"));
        body.addView(row("API key", Prefs.hasApiKey(this) ? "Set" : "Not set",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        onEnterKey();
                    }
                }));
        TextView enterKeyBtn = Ui.button(this, "Enter key", Ui.ACCENT);
        enterKeyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onEnterKey();
            }
        });
        body.addView(withBottomMargin(enterKeyBtn));
        body.addView(note("Your key stays on this device only. Get one at Google AI Studio."));

        // ---------------------------------------------------------------- API keys
        body.addView(Ui.section(this, "API Keys"));
        final List<Prefs.ApiKey> keys = Prefs.getApiKeys(this);
        final String defId = Prefs.getDefaultApiKeyId(this);
        if (keys.isEmpty()) {
            body.addView(note("No API key yet - add one below."));
        } else {
            for (final Prefs.ApiKey k : keys) {
                body.addView(apiKeyRow(k, k.id.equals(defId), keys.size()));
            }
        }
        TextView addKeyBtn = Ui.button(this, "+ Add API key", Ui.GREEN);
        addKeyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onAddApiKey();
            }
        });
        body.addView(withBottomMargin(addKeyBtn));
        body.addView(note("Tap a key to make it the default. Each chat can pick its "
                + "own key - tap the API chip at the top of a chat. Talk and the "
                + "helpers always use the default key. Keys are included in "
                + "backups - keep backup files private."));

        // ---------------------------------------------------------------- models
        body.addView(Ui.section(this, "Models"));
        body.addView(row("Agent model", Prefs.getAgentModel(this), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickModel(0);
            }
        }));
        body.addView(row("Delegate model", Prefs.getDelegateModel(this), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickModel(1);
            }
        }));
        body.addView(row("Helper model", Prefs.getBackgroundModel(this), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickModel(2);
            }
        }));
        body.addView(note("Talk itself is Gemini Live ("
                + GeminiLiveClient.LIVE_MODEL + "). The delegate model does the "
                + "bigger study tasks " + Prefs.getBuddyName(this)
                + " hands over during a live talk - quizzes, notes, long answers."));

        body.addView(Ui.section(this, "Saved models"));
        final List<String> saved = Prefs.getSavedModels(this);
        for (final String model : saved) {
            body.addView(modelRow(model, saved.size()));
        }
        TextView addModelBtn = Ui.button(this, "+ Add model", Ui.GREEN);
        addModelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.input(SettingsActivity.this, "Add model", "Model name, e.g. gemini-3.6-flash",
                        "", new Ui.InputCallback() {
                            @Override
                            public void onInput(String text) {
                                if (text == null || text.isEmpty()) return;
                                Prefs.addSavedModel(SettingsActivity.this, text);
                                refresh();
                            }
                        });
            }
        });
        body.addView(withBottomMargin(addModelBtn));

        // ------------------------------------------------------------ appearance
        body.addView(Ui.section(this, "Appearance"));
        body.addView(row("Night mode", nightModeLabel(Prefs.getNightMode(this)),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pickNightMode();
                    }
                }));
        body.addView(row("Accent colour", Prefs.ACCENT_NAMES[Prefs.getAccentIndex(this)],
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pickAccent();
                    }
                }));
        body.addView(note("Dark uses warm dark colours. System follows your phone's "
                + "dark mode. This screen changes at once; other screens change "
                + "the next time you open them. The accent colour tints buttons "
                + "and chips in both light and dark mode."));

        // -------------------------------------------------------------- web apps
        body.addView(Ui.section(this, "Web apps"));
        body.addView(row("Share results with " + Prefs.getBuddyName(this),
                shareModeLabel(Prefs.getWebAppShareMode(this)),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pickShareMode();
                    }
                }));
        body.addView(note("When you finish a web app or game, "
                + Prefs.getBuddyName(this) + " can give you "
                + "feedback on your result. \"Ask each time\" shows a choice after "
                + "every result; \"Always share\" and \"Never share\" remember it. "
                + "Your result is always saved to the Library either way."));

        // -------------------------------------------------------------- reminders
        // The daily study reminder and all custom reminders live on the
        // Reminders screen now (v0.9.4) - this row just opens it.
        body.addView(Ui.section(this, "Reminders"));
        body.addView(row("Reminders", Prefs.isReminderOn(this)
                ? "Daily " + String.format(Locale.US, "%02d:%02d",
                        Prefs.getReminderHour(this), Prefs.getReminderMinute(this))
                        + "  •  " + Prefs.getCustomReminders(this).size() + " set"
                : Prefs.getCustomReminders(this).size() + " set",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                RemindersActivity.class));
                    }
                }));
        body.addView(note("Daily study reminder and the reminders "
                + Prefs.getBuddyName(this)
                + " sets for you, with exact-alarm status, edit, delete and "
                + "on/off for each."));

        // -------------------------------------------------------- backup & restore
        body.addView(Ui.section(this, "Backup & Restore"));
        TextView backupBtn = Ui.button(this, "Backup", Ui.BLUE);
        backupBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                DataPort.launchCreate(SettingsActivity.this, REQ_BACKUP,
                        Backup.backupFileName(), "application/zip");
            }
        });
        body.addView(withBottomMargin(backupBtn));
        TextView restoreBtn = Ui.button(this, "Restore", Ui.ACCENT);
        restoreBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                DataPort.launchOpen(SettingsActivity.this, REQ_RESTORE);
            }
        });
        body.addView(withBottomMargin(restoreBtn));
        body.addView(note("Backup saves everything - chats, library, files, skills, "
                + "memory and settings - into one ZIP file. Your Gemini API key IS "
                + "included in the backup now, so a restore brings it back and "
                + "chats work without re-entering it. Keep the backup file private."));

        // ------------------------------------------------------------------ data
        body.addView(Ui.section(this, "Data"));
        TextView clearBtn = Ui.button(this, "Clear all data", Ui.RED);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.confirm(SettingsActivity.this, "Clear all data?",
                        "Deletes all chats, library, files and settings. This cannot be undone.",
                        new Ui.ConfirmCallback() {
                            @Override
                            public void onYes() {
                                ReminderReceiver.cancelAll(SettingsActivity.this);
                                deleteDatabase("golu_user.db");
                                deleteDatabase("golu_ai.db");
                                deleteDatabase("golu_app.db");
                                deleteRecursive(new File(getFilesDir(), "user_files"));
                                Prefs.clearAll(SettingsActivity.this);
                                Ui.toast(SettingsActivity.this, "All data cleared");
                                refresh();
                            }
                        });
            }
        });
        body.addView(withBottomMargin(clearBtn));

        // ----------------------------------------------------------------- about
        body.addView(Ui.section(this, "About"));
        body.addView(note("Golu Study Buddy 0.10.0 - your study buddy.\n\n"
                + "What's new: a real 3D avatar in Chats and Talk; Talk is now "
                + "live voice conversation (Gemini Live) - just talk, interrupt, "
                + "and ask for quizzes/notes which another model prepares; the "
                + "avatar's look, name and voice are edited by ASKING in Chats "
                + "or Talk, and safe app settings can be changed by voice. "
                + "Timer, home banner and the old Talk system are removed.\n\n"
                + "Chats, library, files and memory stay on your device; only "
                + "your messages, attached files and live voice go to Gemini."));
    }

    // ----------------------------------------------------------------- helpers

    private void onEnterKey() {
        Ui.passwordInput(this, "Gemini API key", "Paste your Gemini API key",
                Prefs.getApiKey(this), new Ui.InputCallback() {
                    @Override
                    public void onInput(String text) {
                        Prefs.setApiKey(SettingsActivity.this, text);
                        Ui.toast(SettingsActivity.this,
                                text == null || text.isEmpty() ? "Key removed" : "Key saved");
                        refresh();
                    }
                });
    }

    /** Add a key: label first, then the key itself (password-style input). */
    private void onAddApiKey() {
        Ui.input(this, "Add API key", "Label, e.g. Main key", "", new Ui.InputCallback() {
            @Override
            public void onInput(final String label) {
                Ui.passwordInput(SettingsActivity.this, "Add API key",
                        "Paste your Gemini API key", "", new Ui.InputCallback() {
                            @Override
                            public void onInput(String keyText) {
                                if (keyText == null || keyText.isEmpty()) {
                                    Ui.toast(SettingsActivity.this, "No key entered");
                                    return;
                                }
                                Prefs.ApiKey added = Prefs.addApiKey(
                                        SettingsActivity.this, label, keyText);
                                if (added == null) {
                                    Ui.toast(SettingsActivity.this, "No key entered");
                                    return;
                                }
                                Ui.toast(SettingsActivity.this,
                                        "Key saved: " + added.label);
                                refresh();
                            }
                        });
            }
        });
    }

    /**
     * One key row: label + masked key. Tap the row to make it the
     * default; the red x removes it (the first remaining key becomes
     * the default when the default is removed).
     */
    private LinearLayout apiKeyRow(final Prefs.ApiKey key, final boolean isDefault,
                                   final int totalCount) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 12));
        r.setPadding(Ui.dp(this, 12), Ui.dp(this, 11), Ui.dp(this, 12), Ui.dp(this, 11));
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.bottomMargin = Ui.dp(this, 8);
        r.setLayoutParams(lp);

        TextView l = new TextView(this);
        l.setText(key.label + (isDefault ? " (default)" : "")
                + "  " + Prefs.maskKey(key.key));
        l.setTextSize(14f);
        l.setTextColor(Ui.INK);
        r.addView(l, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isDefault) {
                    Ui.toast(SettingsActivity.this, "Already the default key");
                    return;
                }
                Prefs.setDefaultApiKeyId(SettingsActivity.this, key.id);
                Ui.toast(SettingsActivity.this, "Default key: " + key.label);
                refresh();
            }
        });

        TextView x = new TextView(this);
        x.setText("✕");
        x.setTextSize(16f);
        x.setTypeface(Typeface.DEFAULT_BOLD);
        x.setTextColor(Ui.RED);
        x.setPadding(Ui.dp(this, 10), Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2));
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String msg = "Remove the \"" + key.label + "\" key?"
                        + (isDefault && totalCount > 1
                                ? " The first remaining key becomes the default."
                                : "")
                        + (totalCount <= 1
                                ? " This is your only key - chats will stop working until you add one."
                                : "");
                Ui.confirm(SettingsActivity.this, "Remove key?", msg,
                        new Ui.ConfirmCallback() {
                            @Override
                            public void onYes() {
                                Prefs.removeApiKey(SettingsActivity.this, key.id);
                                Ui.toast(SettingsActivity.this, "Key removed");
                                refresh();
                            }
                        });
            }
        });
        r.addView(x, Ui.wrapWrap());
        return r;
    }

    /** which: 0 agent, 1 delegate (Talk Live tasks), 2 background */
    private void pickModel(final int which) {
        final List<String> models = Prefs.getSavedModels(this);
        String[] items = models.toArray(new String[models.size()]);
        String current;
        if (which == 1) current = Prefs.getDelegateModel(this);
        else if (which == 2) current = Prefs.getBackgroundModel(this);
        else current = Prefs.getAgentModel(this);
        int checked = models.indexOf(current);
        if (checked < 0) checked = 0;
        Ui.singleChoice(this, "Pick a model", items, checked, new Ui.ChoiceCallback() {
            @Override
            public void onChoice(int index) {
                String model = models.get(index);
                if (which == 1) Prefs.setDelegateModel(SettingsActivity.this, model);
                else if (which == 2) Prefs.setBackgroundModel(SettingsActivity.this, model);
                else Prefs.setAgentModel(SettingsActivity.this, model);
                refresh();
            }
        });
    }

    /** Night mode: Light, Dark, or follow the phone (System). */
    private void pickNightMode() {
        Ui.singleChoice(this, "Night mode",
                new String[]{"Light", "Dark", "System"},
                Prefs.getNightMode(this), new Ui.ChoiceCallback() {
                    @Override
                    public void onChoice(int index) {
                        if (index == Prefs.getNightMode(SettingsActivity.this)) return;
                        Prefs.setNightMode(SettingsActivity.this, index);
                        Ui.toast(SettingsActivity.this,
                                "Night mode: " + nightModeLabel(index));
                        // Recreate so this screen rebuilds in the new
                        // palette at once; other screens pick it up when
                        // they are next started (see Ui.applyTheme).
                        recreate();
                    }
                });
    }

    private static String nightModeLabel(int mode) {
        if (mode == Prefs.NIGHT_DARK) return "Dark";
        if (mode == Prefs.NIGHT_SYSTEM) return "System";
        return "Light";
    }

    /** Accent colour: Orange (the old look), Green, Blue or Purple. */
    private void pickAccent() {
        Ui.singleChoice(this, "Accent colour", Prefs.ACCENT_NAMES,
                Prefs.getAccentIndex(this), new Ui.ChoiceCallback() {
                    @Override
                    public void onChoice(int index) {
                        if (index == Prefs.getAccentIndex(SettingsActivity.this)) return;
                        Prefs.setAccentIndex(SettingsActivity.this, index);
                        Ui.toast(SettingsActivity.this,
                                "Accent colour: " + Prefs.ACCENT_NAMES[index]);
                        // Recreate so this screen rebuilds in the new
                        // accent at once (same as night mode above).
                        recreate();
                    }
                });
    }

    /** Web app results: ask each time, always share, or never share. */
    private void pickShareMode() {
        Ui.singleChoice(this, "Share web app results with " + Prefs.getBuddyName(this),
                new String[]{"Ask each time", "Always share", "Never share"},
                Prefs.getWebAppShareMode(this), new Ui.ChoiceCallback() {
                    @Override
                    public void onChoice(int index) {
                        Prefs.setWebAppShareMode(SettingsActivity.this, index);
                        refresh();
                    }
                });
    }

    private static String shareModeLabel(int mode) {
        if (mode == Prefs.SHARE_ALWAYS) return "Always share";
        if (mode == Prefs.SHARE_NEVER) return "Never share";
        return "Ask each time";
    }

    /** Tappable card row: label on the left, value on the right. */
    private LinearLayout row(String label, String value, View.OnClickListener click) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 12));
        r.setPadding(Ui.dp(this, 12), Ui.dp(this, 13), Ui.dp(this, 12), Ui.dp(this, 13));
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.bottomMargin = Ui.dp(this, 8);
        r.setLayoutParams(lp);

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(15f);
        l.setTextColor(Ui.INK);
        r.addView(l, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(14f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setTextColor(Ui.MUTED);
        v.setGravity(Gravity.RIGHT);
        r.addView(v, Ui.wrapWrap());

        if (click != null) r.setOnClickListener(click);
        return r;
    }

    /** Saved-model row with a red remove "x" on the right. */
    private LinearLayout modelRow(final String model, final int totalCount) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 12));
        r.setPadding(Ui.dp(this, 12), Ui.dp(this, 11), Ui.dp(this, 12), Ui.dp(this, 11));
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.bottomMargin = Ui.dp(this, 8);
        r.setLayoutParams(lp);

        TextView l = new TextView(this);
        l.setText(model);
        l.setTextSize(14f);
        l.setTextColor(Ui.INK);
        r.addView(l, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView x = new TextView(this);
        x.setText("✕");
        x.setTextSize(16f);
        x.setTypeface(Typeface.DEFAULT_BOLD);
        x.setTextColor(Ui.RED);
        x.setPadding(Ui.dp(this, 10), Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2));
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (totalCount <= 1) {
                    Ui.toast(SettingsActivity.this, "Keep at least one saved model");
                    return;
                }
                Ui.confirm(SettingsActivity.this, "Remove model?",
                        "Remove \"" + model + "\" from the saved models?",
                        new Ui.ConfirmCallback() {
                            @Override
                            public void onYes() {
                                Prefs.removeSavedModel(SettingsActivity.this, model);
                                refresh();
                            }
                        });
            }
        });
        r.addView(x, Ui.wrapWrap());
        return r;
    }

    private TextView note(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12f);
        tv.setTextColor(Ui.MUTED);
        tv.setPadding(Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 4));
        return tv;
    }

    private static View withBottomMargin(View v) {
        LinearLayout.LayoutParams lp = Ui.matchWrap();
        lp.bottomMargin = Ui.dp(v.getContext(), 8);
        v.setLayoutParams(lp);
        return v;
    }

    private static void deleteRecursive(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) deleteRecursive(k);
            }
        }
        f.delete();
    }
}
