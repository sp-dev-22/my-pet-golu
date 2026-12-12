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
 * backup & restore and data wipe. All rows rebuild on resume.
 * Reminders and scheduled messages are NOT here (v0.11.1): they
 * have their own Home buttons (Reminders / Schedules).
 *
 * v0.11.0: Jarvis logo controls, auto backup and system alerts live
 * here; the logo can ALSO be edited by asking in Chats/Talk/Live.
 */
public class SettingsActivity extends Activity {

    private static final int REQ_BACKUP = 3001;
    private static final int REQ_RESTORE = 3002;
    private static final int REQ_AUTOBACKUP_FOLDER = 3003;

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
        if (requestCode == REQ_AUTOBACKUP_FOLDER) {
            AutoBackup.setFolderUri(this, uri);
            AutoBackup.setOn(this, true);
            AutoBackup.schedule(this);
            Ui.toast(this, "Auto backup folder set - daily backup ON");
            refresh();
        } else if (requestCode == REQ_BACKUP) {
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

        // ------------------------------------------------- per-task AI models
        // v0.12.0: every job gets its own model + API key pick.
        body.addView(Ui.section(this, "AI models (per task)"));
        for (int i = 0; i < Prefs.TASK_IDS.length; i++) {
            final String task = Prefs.TASK_IDS[i];
            final String label = Prefs.TASK_LABELS[i];
            body.addView(row(label + " model", Prefs.getTaskModel(this, task),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            pickTaskModel(task, label);
                        }
                    }));
            body.addView(row(label + " API key", taskApiLabel(task),
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            pickTaskApi(task, label);
                        }
                    }));
        }
        body.addView(note("Each task uses its own model and API key. "
                + "Live needs a Live-capable model (default "
                + GeminiLiveClient.LIVE_MODEL + "). Library Manager and "
                + "Files Manager AI read TITLES only, never file contents. "
                + "A chat can still override its own model/API from its header."));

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
        body.addView(row("Themes & wallpapers",
                ThemeWallpaper.byId(ThemeWallpaper.globalThemeId(this)).name,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                ThemesActivity.class));
                    }
                }));
        body.addView(note("Dark uses warm dark colours. System follows your phone's "
                + "dark mode. Colours now come from themes/wallpapers "
                + "(Home > Themes, with mini previews) - the old accent "
                + "colour picker is removed."));


        // --------------------------------------------------------- jarvis logo
        body.addView(Ui.section(this, "Jarvis Logo"));
        final LogoConfig logoCfg = LogoConfig.load(this);
        JarvisLogoView logoPreview = new JarvisLogoView(this);
        body.addView(logoPreview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                JarvisLogoView.stripHeightPx(this)));
        body.addView(row("Logo", logoCfg.logoOn ? "ON" : "OFF",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        LogoConfig c = LogoConfig.load(SettingsActivity.this);
                        c.logoOn = !c.logoOn;
                        c.save(SettingsActivity.this);
                        refresh();
                    }
                }));
        body.addView(row("Animation", logoCfg.animationOn ? "ON" : "OFF",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        LogoConfig c = LogoConfig.load(SettingsActivity.this);
                        c.animationOn = !c.animationOn;
                        c.save(SettingsActivity.this);
                        refresh();
                    }
                }));
        body.addView(row("Logo style", logoStyleLabel(logoCfg.style),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickLogoStyle(); }
                }));
        body.addView(row("Logo colour", LogoConfig.hex(logoCfg.color),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickLogoColour(); }
                }));
        body.addView(row("Day / Night", logoThemeLabel(logoCfg.theme),
                new View.OnClickListener() {
                    @Override public void onClick(View v) { pickLogoTheme(); }
                }));
        body.addView(note("The logo sits at the very top of Chats, Talk, Live "
                + "and Play. You can also just ask: \"logo ka colour neela kar "
                + "do\", \"animation band karo\", \"orbit style lagao\"."));

        // --------------------------------------- schedule system instructions
        body.addView(Ui.section(this, "Scheduled messages - AI instructions"));
        final boolean customInstr = !Prefs.getScheduleInstructions(this).isEmpty();
        body.addView(note((customInstr ? "Custom instructions are active:\n\n"
                : "Default instructions:\n\n")
                + ScheduleStore.effectiveScheduleInstructions(this)));
        TextView editInstrBtn = Ui.button(this, "Edit instructions", Ui.ACCENT);
        editInstrBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.longInput(SettingsActivity.this,
                        "Schedule system instructions",
                        "Instructions for composing scheduled messages",
                        ScheduleStore.effectiveScheduleInstructions(
                                SettingsActivity.this),
                        new Ui.InputCallback() {
                            @Override public void onInput(String text) {
                                Prefs.setScheduleInstructions(
                                        SettingsActivity.this, text);
                                Ui.toast(SettingsActivity.this,
                                        "Instructions saved");
                                refresh();
                            }
                        });
            }
        });
        body.addView(withBottomMargin(editInstrBtn));
        if (customInstr) {
            TextView resetInstrBtn = Ui.button(this,
                    "Reset to default instructions", Ui.BLUE);
            resetInstrBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Prefs.setScheduleInstructions(SettingsActivity.this, "");
                    Ui.toast(SettingsActivity.this, "Default instructions restored");
                    refresh();
                }
            });
            body.addView(withBottomMargin(resetInstrBtn));
        }
        body.addView(note("When you ask Golu to schedule a message, it "
                + "composes the final message itself using these "
                + "instructions - it must not copy your instruction. "
                + "Manual schedules (Home > Schedules) are delivered "
                + "exactly as you type them."));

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


        // ------------------------------------------------------------ auto backup
        body.addView(Ui.section(this, "Auto Backup"));
        body.addView(row("Daily auto backup", AutoBackup.isOn(this) ? "ON" : "OFF",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        boolean on = !AutoBackup.isOn(SettingsActivity.this);
                        AutoBackup.setOn(SettingsActivity.this, on);
                        if (on) AutoBackup.schedule(SettingsActivity.this);
                        refresh();
                    }
                }));
        body.addView(row("Backup folder", "Pick folder",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                        try {
                            startActivityForResult(i, REQ_AUTOBACKUP_FOLDER);
                        } catch (Exception e) {
                            Ui.toast(SettingsActivity.this,
                                    "Folder picker khul nahi paya");
                        }
                    }
                }));
        TextView autoNowBtn = Ui.button(this, "Back up now (auto folder)", Ui.BLUE);
        autoNowBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.toast(SettingsActivity.this, "Auto backup chal raha hai...");
                AutoBackup.runNow(SettingsActivity.this,
                        new AutoBackup.Callback() {
                            @Override public void onDone(boolean ok, String msg) {
                                Ui.toast(SettingsActivity.this, msg);
                                refresh();
                            }
                        });
            }
        });
        body.addView(withBottomMargin(autoNowBtn));
        body.addView(note(AutoBackup.statusText(this)));

        // ---------------------------------------------------------- system alerts
        body.addView(Ui.section(this, "System Alerts"));
        body.addView(row("Update check (daily)", SystemAlerts.isOn(this) ? "ON" : "OFF",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        boolean on = !SystemAlerts.isOn(SettingsActivity.this);
                        SystemAlerts.setOn(SettingsActivity.this, on);
                        if (on) SystemAlerts.schedule(SettingsActivity.this);
                        refresh();
                    }
                }));
        TextView checkBtn = Ui.button(this, "Check for update now", Ui.ACCENT);
        checkBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.toast(SettingsActivity.this, "Update check ho raha hai...");
                SystemAlerts.checkNow(SettingsActivity.this,
                        new SystemAlerts.Callback() {
                            @Override public void onResult(String msg) {
                                Ui.toast(SettingsActivity.this, msg);
                                refresh();
                            }
                        });
            }
        });
        body.addView(withBottomMargin(checkBtn));
        body.addView(note("Checks GitHub once a day for a new Golu build and "
                + "notifies once per version. Offline = silent, no error. "
                + "Installed version: " + SystemAlerts.currentVersion(this)));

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
                                try {
                                    for (ScheduleStore.Item it
                                            : ScheduleStore.list(SettingsActivity.this)) {
                                        ScheduleStore.cancel(SettingsActivity.this, it.id);
                                    }
                                } catch (Exception ignored) { }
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
        body.addView(note("Golu Study Buddy 0.12.0 - your study buddy.\n\n"
                + "What's new: Themes screen (Home > Themes) with mini "
                + "live previews replaces the accent picker; preset "
                + "colour wallpapers per chat (palette button in the "
                + "chat header), new-chat default, Talk, Live and Play, "
                + "with colours derived from the wallpaper. Status bar "
                + "matches the theme. Stats, Doubts and Revision moved "
                + "to Home. Per-task AI model + API key for Chats, Talk, "
                + "Live, Memory Builder, Library Manager and the new "
                + "Files Manager AI (titles only, never contents). "
                + "Schedule system instructions are shown here and can "
                + "be edited or reset. Live is louder with a volume "
                + "slider and barge-in; Play mic is tap-to-speak with a "
                + "listen on/off toggle.\n\n"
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

    private String taskApiLabel(String task) {
        String id = Prefs.getTaskApiKeyId(this, task);
        if (!id.isEmpty()) {
            for (Prefs.ApiKey k : Prefs.getApiKeys(this)) {
                if (k.id.equals(id)) return k.label;
            }
        }
        return "Default key";
    }

    private void pickTaskModel(final String task, String label) {
        final java.util.List<String> models =
                new java.util.ArrayList<>(Prefs.getSavedModels(this));
        if (Prefs.TASK_LIVE.equals(task)
                && !models.contains(GeminiLiveClient.LIVE_MODEL)) {
            models.add(0, GeminiLiveClient.LIVE_MODEL);
        }
        String[] items = models.toArray(new String[models.size()]);
        int checked = models.indexOf(Prefs.getTaskModel(this, task));
        if (checked < 0) checked = 0;
        Ui.singleChoice(this, label + " model", items, checked,
                new Ui.ChoiceCallback() {
                    @Override
                    public void onChoice(int index) {
                        Prefs.setTaskModel(SettingsActivity.this, task,
                                models.get(index));
                        refresh();
                    }
                });
    }

    private void pickTaskApi(final String task, String label) {
        final List<Prefs.ApiKey> keys = Prefs.getApiKeys(this);
        if (keys.isEmpty()) {
            Ui.toast(this, "Add an API key first");
            return;
        }
        String[] items = new String[keys.size() + 1];
        items[0] = "Default key";
        int checked = 0;
        String cur = Prefs.getTaskApiKeyId(this, task);
        for (int i = 0; i < keys.size(); i++) {
            items[i + 1] = keys.get(i).label + "  " + Prefs.maskKey(keys.get(i).key);
            if (keys.get(i).id.equals(cur)) checked = i + 1;
        }
        Ui.singleChoice(this, label + " API key", items, checked,
                new Ui.ChoiceCallback() {
                    @Override
                    public void onChoice(int index) {
                        Prefs.setTaskApiKeyId(SettingsActivity.this, task,
                                index == 0 ? "" : keys.get(index - 1).id);
                        refresh();
                    }
                });
    }

    private static String logoStyleLabel(String style) {
        for (int i = 0; i < LogoConfig.STYLE_KEYS.length; i++) {
            if (LogoConfig.STYLE_KEYS[i].equals(style)) {
                return LogoConfig.STYLE_NAMES[i];
            }
        }
        return style == null ? "Arc Reactor" : style;
    }

    private static String logoThemeLabel(String theme) {
        if ("day".equals(theme)) return "Day";
        if ("night".equals(theme)) return "Night";
        return "Auto (day/night)";
    }

    private void pickLogoStyle() {
        LogoConfig cfg = LogoConfig.load(this);
        int checked = 0;
        for (int i = 0; i < LogoConfig.STYLE_KEYS.length; i++) {
            if (LogoConfig.STYLE_KEYS[i].equals(cfg.style)) checked = i;
        }
        Ui.singleChoice(this, "Logo style", LogoConfig.STYLE_NAMES, checked,
                new Ui.ChoiceCallback() {
                    @Override public void onChoice(int index) {
                        LogoConfig c = LogoConfig.load(SettingsActivity.this);
                        c.style = LogoConfig.STYLE_KEYS[index];
                        c.save(SettingsActivity.this);
                        refresh();
                    }
                });
    }

    private void pickLogoColour() {
        String[] items = new String[LogoConfig.COLOR_NAMES.length + 1];
        System.arraycopy(LogoConfig.COLOR_NAMES, 0, items, 0,
                LogoConfig.COLOR_NAMES.length);
        items[items.length - 1] = "Custom (#RRGGBB)...";
        Ui.singleChoice(this, "Logo colour", items, 0, new Ui.ChoiceCallback() {
            @Override public void onChoice(int index) {
                if (index < LogoConfig.COLOR_PRESETS.length) {
                    LogoConfig c = LogoConfig.load(SettingsActivity.this);
                    c.color = LogoConfig.COLOR_PRESETS[index];
                    c.save(SettingsActivity.this);
                    refresh();
                } else {
                    Ui.input(SettingsActivity.this, "Custom colour",
                            "#RRGGBB, e.g. #FF8800", "",
                            new Ui.InputCallback() {
                                @Override public void onInput(String text) {
                                    Integer parsed = LogoConfig.parseColor(text);
                                    if (parsed == null) {
                                        Ui.toast(SettingsActivity.this,
                                                "Colour samajh nahi aaya");
                                        return;
                                    }
                                    LogoConfig c = LogoConfig.load(
                                            SettingsActivity.this);
                                    c.color = parsed;
                                    c.save(SettingsActivity.this);
                                    refresh();
                                }
                            });
                }
            }
        });
    }

    private void pickLogoTheme() {
        LogoConfig cfg = LogoConfig.load(this);
        int checked = "day".equals(cfg.theme) ? 1
                : "night".equals(cfg.theme) ? 2 : 0;
        Ui.singleChoice(this, "Day / Night",
                new String[]{"Auto (time ke hisaab se)", "Day", "Night"},
                checked, new Ui.ChoiceCallback() {
                    @Override public void onChoice(int index) {
                        LogoConfig c = LogoConfig.load(SettingsActivity.this);
                        c.theme = index == 1 ? "day" : index == 2 ? "night" : "auto";
                        c.save(SettingsActivity.this);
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
