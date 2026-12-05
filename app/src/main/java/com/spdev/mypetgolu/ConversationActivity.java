package com.spdev.mypetgolu;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Single persistent voice conversation with Golu ("Talk").
 * Talk by typing or by mic, Golu replies with text and voice (TTS)
 * with lip-sync. Two toggles control mic and voice. The mic listens
 * continuously while it is on: it re-listens after each silence gap
 * and again after Golu finishes speaking, until the user turns the
 * mic off or leaves Talk. Up to 10 files can be attached from
 * folders or the Library.
 */
public class ConversationActivity extends Activity {

    private static final int REQ_AUDIO = 101;
    private static final int MAX_ATTACHMENTS = 10;

    private AppDb db;
    private AiDb aiDb;
    private UserDb userDb;
    private AppDb.Chat chat;
    private GoluVoice voice;

    private PetView pet;
    private TextView status;
    private ListView list;
    private MsgAdapter adapter;
    private List<AppDb.Msg> messages = new ArrayList<>();

    private TextView micChip;
    private TextView voiceChip;
    private TextView micButton;
    private EditText input;
    private TextView attachChip;
    private LinearLayout selectionBar;
    private TextView deleteSelectedBtn;

    // message selection (delete several pairs at once)
    private boolean selectionMode = false;
    private final java.util.Set<Long> selectedPairs = new java.util.HashSet<>();

    private final List<UserDb.UserFile> attachedFiles = new ArrayList<>();
    private final List<AiDb.Item> attachedItems = new ArrayList<>();

    private boolean busy = false;
    private boolean destroyed = false;

    // Continuous mic session: true from the moment the user taps Mic
    // until they tap it again, turn the Mic chip off, or leave Talk.
    // Every auto-restart path checks this, so a stale TTS / STT
    // callback can never revive listening after the mic was stopped.
    private boolean micWanted = false;
    // Generation of the current listen session: every start/stop bumps
    // it, so a late STT callback from a previous session is ignored.
    private int listenGeneration = 0;
    // One continuous-listen session lasts this long (effectively until
    // the user stops it); GoluVoice restarts the recognizer on silence
    // / NOMATCH / BUSY while the deadline has not passed.
    private static final long LISTEN_SESSION_MS = 8L * 60 * 60 * 1000;

    // ------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        db = new AppDb(this);
        aiDb = new AiDb(this);
        userDb = new UserDb(this);
        chat = db.getOrCreateSingleChat(AppDb.CHAT_CONVERSATION, "Talk",
                Prefs.getConversationModel(this));
        setContentView(buildUi());

        // v0.8.0: map a saved pre-v0.8.0 accessory into the new hat and
        // glasses slots, before the look is read (MainActivity already
        // does this, but Talk can also be reached first after a restore)
        Prefs.migrateLookIfNeeded(this);
        pet.setLook(Prefs.getPalette(this), Prefs.getGender(this),
                Prefs.getOutfit(this), Prefs.getAccessory(this), Prefs.getClothesColor(this),
                Prefs.getHat(this), Prefs.getGlasses(this));

        voice = new GoluVoice(this);
        voice.initTts(Prefs.getTtsLocale(this), null);
        voice.setTtsListener(new GoluVoice.TtsListener() {
            @Override
            public void onStart(String id) {
                pet.setSpeaking(true);
            }

            @Override
            public void onDone(String id) {
                pet.setSpeaking(false);
                // Golu finished speaking: if the mic session is still
                // armed, listen for the user's next turn
                maybeResumeListening();
            }

            @Override
            public void onError(String id) {
                pet.setSpeaking(false);
                maybeResumeListening();
            }
        });

        refreshTranscript();
        refreshToggles();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (voice != null) voice.setTtsLanguage(Prefs.getTtsLocale(this));
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Leaving Talk (Home, Back, another screen, a call) stops the
        // mic: a paused Talk must not keep listening or auto-restart
        // in the background. The user taps Mic again when they return.
        // (The permission dialog also pauses us; granting the mic
        // re-arms it via onRequestPermissionsResult.)
        stopMicSession();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        if (voice != null) voice.shutdownAll();
        super.onDestroy();
    }

    // -------------------------------------------------------------------- UI

    private View buildUi() {
        LinearLayout root = Ui.column(this);
        root.addView(Ui.topBar(this, "Talk"));

        // compact header: the pet fills the short header instead of leaving
        // a large empty sky area below him - the freed space goes to chatting
        pet = new PetView(this);
        pet.setCompact(true);
        root.addView(pet, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 140)));

        status = new TextView(this);
        status.setText("Talk to Golu - tap the mic or type below");
        status.setTextSize(13f);
        status.setTextColor(Ui.MUTED);
        status.setGravity(Gravity.CENTER);
        status.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        root.addView(status, Ui.matchWrap());

        adapter = new MsgAdapter();
        list = new ListView(this);
        list.setAdapter(adapter);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        TextView listEmpty = Ui.empty(this,
                "No messages yet\nSay hello to Golu to start talking");
        list.setEmptyView(listEmpty);
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= messages.size()) return true;
                showMessageMenu(messages.get(position));
                return true;
            }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (selectionMode && position >= 0 && position < messages.size()) {
                    togglePair(AppDb.pairKey(messages, position));
                }
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(listEmpty, Ui.matchWrap());

        // toggles row
        LinearLayout toggles = new LinearLayout(this);
        toggles.setOrientation(LinearLayout.HORIZONTAL);
        toggles.setGravity(Gravity.CENTER);
        toggles.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        micChip = Ui.chip(this, "Mic ON", true);
        micChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.setConvMicOn(ConversationActivity.this,
                        !Prefs.isConvMicOn(ConversationActivity.this));
                if (!Prefs.isConvMicOn(ConversationActivity.this)) {
                    // Mic OFF stops any in-flight listening and disarms
                    // auto-restart; turning it back on does not restart
                    // listening by itself - tap the Mic button for that
                    stopMicSession();
                }
                refreshToggles();
            }
        });
        voiceChip = Ui.chip(this, "Voice ON", true);
        voiceChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.setConvTtsOn(ConversationActivity.this,
                        !Prefs.isConvTtsOn(ConversationActivity.this));
                if (!Prefs.isConvTtsOn(ConversationActivity.this) && voice != null) {
                    voice.stopTts();
                    pet.setSpeaking(false);
                }
                refreshToggles();
            }
        });
        toggles.addView(micChip, chipLp());
        toggles.addView(voiceChip, chipLp());
        root.addView(toggles, Ui.matchWrap());

        // attachment chip (tap to clear)
        attachChip = new TextView(this);
        attachChip.setTextSize(12f);
        attachChip.setTypeface(Typeface.DEFAULT_BOLD);
        attachChip.setTextColor(Ui.ACCENT_DARK);
        attachChip.setGravity(Gravity.CENTER);
        attachChip.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
        attachChip.setBackground(Ui.pill(this, Ui.CHIP_BG, Ui.LINE, 12));
        attachChip.setVisibility(View.GONE);
        attachChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearAttachments();
            }
        });
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setGravity(Gravity.CENTER);
        chipRow.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        chipRow.addView(attachChip, Ui.wrapWrap());
        root.addView(chipRow, Ui.matchWrap());

        // input row
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.PANEL);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));

        TextView attachBtn = new TextView(this);
        attachBtn.setText("+");
        attachBtn.setTextSize(22f);
        attachBtn.setTypeface(Typeface.DEFAULT_BOLD);
        attachBtn.setTextColor(Ui.ACCENT_DARK);
        attachBtn.setGravity(Gravity.CENTER);
        attachBtn.setPadding(Ui.dp(this, 8), Ui.dp(this, 2), Ui.dp(this, 8), Ui.dp(this, 2));
        attachBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onAttach();
            }
        });
        bar.addView(attachBtn, Ui.wrapWrap());

        micButton = Ui.button(this, "Mic", Ui.ACCENT);
        micButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onMicClicked();
            }
        });
        bar.addView(micButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(14f);
        input.setHint("Type to Golu...");
        input.setHintTextColor(Ui.MUTED);
        input.setTextColor(Ui.INK);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 14));
        input.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                sendText(input.getText().toString());
                return true;
            }
        });
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        inputLp.leftMargin = Ui.dp(this, 8);
        inputLp.rightMargin = Ui.dp(this, 8);
        bar.addView(input, inputLp);

        TextView send = Ui.button(this, "Send", Ui.GREEN);
        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendText(input.getText().toString());
            }
        });
        bar.addView(send, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(bar, Ui.matchWrap());

        // selection bar (delete several message pairs at once)
        selectionBar = new LinearLayout(this);
        selectionBar.setOrientation(LinearLayout.HORIZONTAL);
        selectionBar.setBackgroundColor(Ui.PANEL);
        selectionBar.setGravity(Gravity.CENTER);
        selectionBar.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        selectionBar.setVisibility(View.GONE);
        deleteSelectedBtn = Ui.button(this, "Delete (0)", Ui.RED);
        deleteSelectedBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                deleteSelected();
            }
        });
        selectionBar.addView(deleteSelectedBtn, chipLp());
        TextView cancelSel = Ui.button(this, "Cancel", Ui.MUTED);
        cancelSel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exitSelectionMode();
            }
        });
        selectionBar.addView(cancelSel, chipLp());
        root.addView(selectionBar, Ui.matchWrap());
        return root;
    }

    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 4);
        lp.rightMargin = Ui.dp(this, 4);
        return lp;
    }

    private void refreshToggles() {
        setChip(micChip, "Mic", Prefs.isConvMicOn(this));
        setChip(voiceChip, "Voice", Prefs.isConvTtsOn(this));
    }

    private void setChip(TextView chip, String name, boolean on) {
        chip.setText(name + (on ? " ON" : " OFF"));
        chip.setTextColor(on ? Ui.ON_ACCENT : Ui.CHIP_INK);
        chip.setBackground(Ui.pill(this, on ? Ui.ACCENT : Ui.CHIP_BG,
                on ? 0 : Ui.LINE, 14));
    }

    // ------------------------------------------------------------- transcript

    private void refreshTranscript() {
        messages = db.listMessages(chat.id);
        adapter.notifyDataSetChanged();
        if (!messages.isEmpty()) list.setSelection(messages.size() - 1);
    }

    private void showMessageMenu(final AppDb.Msg m) {
        final String[] items = {"Copy", "Delete pair", "Select pairs", "Clear whole chat"};
        new AlertDialog.Builder(this)
                .setTitle("Message")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            ClipboardManager cm = (ClipboardManager)
                                    getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) {
                                cm.setPrimaryClip(ClipData.newPlainText("Golu message", m.text));
                                Ui.toast(ConversationActivity.this, "Copied");
                            }
                        } else if (which == 1) {
                            db.deleteMessagePair(chat.id, m.id);
                            refreshTranscript();
                        } else if (which == 2) {
                            enterSelectionMode(AppDb.pairKey(messages, messages.indexOf(m)));
                        } else {
                            clearWholeChat();
                        }
                    }
                })
                .show();
    }

    // ------------------------------------------------- message selection

    /** Starts multi-select delete with the long-pressed pair pre-selected. */
    private void enterSelectionMode(long pairKey) {
        selectionMode = true;
        selectedPairs.clear();
        if (pairKey >= 0) selectedPairs.add(pairKey);
        selectionBar.setVisibility(View.VISIBLE);
        updateSelectionBar();
    }

    private void exitSelectionMode() {
        selectionMode = false;
        selectedPairs.clear();
        selectionBar.setVisibility(View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void togglePair(long pairKey) {
        if (pairKey < 0) return;
        if (selectedPairs.contains(pairKey)) selectedPairs.remove(pairKey);
        else selectedPairs.add(pairKey);
        updateSelectionBar();
    }

    private void updateSelectionBar() {
        deleteSelectedBtn.setText("Delete (" + selectedPairs.size() + ")");
        adapter.notifyDataSetChanged();
    }

    /** Deletes the selected pairs (each pair = one user message + its AI reply). */
    private void deleteSelected() {
        if (selectedPairs.isEmpty()) {
            exitSelectionMode();
            return;
        }
        final java.util.Set<Long> keys = new java.util.HashSet<>(selectedPairs);
        Ui.confirm(this, "Delete selected?",
                "Delete " + keys.size() + " selected pair" + (keys.size() == 1 ? "" : "s") + "?",
                new Ui.ConfirmCallback() {
                    @Override
                    public void onYes() {
                        db.deletePairs(chat.id, keys);
                        exitSelectionMode();
                        refreshTranscript();
                    }
                });
    }

    /** Deletes every message in this chat (the Talk chat itself stays). */
    private void clearWholeChat() {
        Ui.confirm(this, "Clear whole chat?",
                "All Talk messages will be deleted.",
                new Ui.ConfirmCallback() {
                    @Override
                    public void onYes() {
                        db.deleteAllMessages(chat.id);
                        exitSelectionMode();
                        refreshTranscript();
                    }
                });
    }

    private class MsgAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return messages.size();
        }

        @Override
        public Object getItem(int position) {
            return messages.get(position);
        }

        @Override
        public long getItemId(int position) {
            return messages.get(position).id;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            AppDb.Msg m = messages.get(position);
            boolean mine = AppDb.ROLE_USER.equals(m.role);
            boolean selected = selectionMode
                    && selectedPairs.contains(AppDb.pairKey(messages, position));

            LinearLayout row = new LinearLayout(ConversationActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, Ui.dp(ConversationActivity.this, 3),
                    0, Ui.dp(ConversationActivity.this, 3));

            TextView bubble = new TextView(ConversationActivity.this);
            bubble.setText((selected ? "\u2611 " : selectionMode ? "\u2610 " : "") + m.text);
            bubble.setTextSize(14f);
            bubble.setTextColor(Ui.INK);
            bubble.setPadding(Ui.dp(ConversationActivity.this, 12),
                    Ui.dp(ConversationActivity.this, 9),
                    Ui.dp(ConversationActivity.this, 12),
                    Ui.dp(ConversationActivity.this, 9));
            bubble.setBackground(Ui.pill(ConversationActivity.this,
                    selected ? Ui.BUBBLE_SELECTED : (mine ? Ui.BUBBLE_USER : Ui.BUBBLE_AI),
                    Ui.LINE, 14));
            LinearLayout.LayoutParams bubbleLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bubbleLp.weight = 0;

            View spacer = new View(ConversationActivity.this);
            LinearLayout.LayoutParams spacerLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);

            if (mine) {
                row.addView(spacer, spacerLp);
                row.addView(bubble, bubbleLp);
            } else {
                row.addView(bubble, bubbleLp);
                row.addView(spacer, spacerLp);
            }
            return row;
        }
    }

    // ------------------------------------------------------------------- send

    private void onAttach() {
        AttachPicker.show(this, userDb, aiDb, MAX_ATTACHMENTS,
                attachedFiles, attachedItems, new AttachPicker.Listener() {
                    @Override
                    public void onPicked(List<UserDb.UserFile> files, List<AiDb.Item> items) {
                        attachedFiles.clear();
                        attachedFiles.addAll(files);
                        attachedItems.clear();
                        attachedItems.addAll(items);
                        updateAttachChip();
                    }
                });
    }

    private void updateAttachChip() {
        int n = attachedFiles.size() + attachedItems.size();
        if (n == 0) {
            attachChip.setVisibility(View.GONE);
        } else {
            attachChip.setText("Attached: " + n + " (tap to clear)");
            attachChip.setVisibility(View.VISIBLE);
        }
    }

    private void clearAttachments() {
        attachedFiles.clear();
        attachedItems.clear();
        updateAttachChip();
    }

    private void sendText(String raw) {
        if (raw == null) return;
        final String text = raw.trim();
        int attachCount = attachedFiles.size() + attachedItems.size();
        if (text.isEmpty() && attachCount == 0) return;
        if (busy) {
            Ui.toast(this, "Wait - Golu is still replying");
            return;
        }
        if (!Prefs.hasApiKey(this)) {
            Ui.toast(this, "Add your Gemini API key in Settings first");
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }

        // history first, then append the current message
        final List<AppDb.Msg> history = db.lastMessages(chat.id, 10);
        String userText = text;
        if (userText.isEmpty()) {
            userText = "Attached " + attachCount + " file(s).";
        }
        db.addMessage(chat.id, AppDb.ROLE_USER, userText, "text");
        input.setText("");
        refreshTranscript();

        busy = true;
        status.setText("Golu is thinking...");

        final List<UserDb.UserFile> files = new ArrayList<>(attachedFiles);
        final List<AiDb.Item> items = new ArrayList<>(attachedItems);
        final String sendText = text;

        // base64 encoding happens off the UI thread
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<GeminiClient.FilePart> fileParts = new ArrayList<>();
                final List<String> skipped = new ArrayList<>();
                for (UserDb.UserFile f : files) {
                    String b64 = FileStore.base64OfFile(f.path);
                    if (b64 == null) {
                        skipped.add(f.name);
                    } else {
                        String mime = f.mime == null ? "application/octet-stream" : f.mime;
                        fileParts.add(new GeminiClient.FilePart(mime, b64));
                    }
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        for (String name : skipped) {
                            Ui.toast(ConversationActivity.this,
                                    "Skipped (too big or missing): " + name);
                        }
                        JSONArray contents = GeminiClient.historyContents(history);
                        List<JSONObject> parts = new ArrayList<>();
                        String promptText = sendText.isEmpty()
                                ? "Please look at the attached files."
                                : sendText;
                        parts.add(GeminiClient.textPart(promptText));
                        for (GeminiClient.FilePart fp : fileParts) {
                            parts.add(GeminiClient.inlineDataPart(fp.mime, fp.base64));
                        }
                        for (AiDb.Item it : items) {
                            parts.add(GeminiClient.textPart(
                                    "[From library: " + it.title + "]\n" + it.content));
                        }
                        contents.put(GeminiClient.content("user", parts));

                        AppDb.Skill skill = db.getSkillByName(Skills.NAME_DEFAULT);
                        String system = Skills.effectivePrompt(ConversationActivity.this, db, skill);
                        GeminiClient.generate(Prefs.getApiKey(ConversationActivity.this),
                                Prefs.getConversationModel(ConversationActivity.this),
                                system, contents, false, new GeminiClient.Callback() {
                                    @Override
                                    public void onOk(String reply) {
                                        busy = false;
                                        if (destroyed) return;
                                        Skills.ReminderParse remParsed =
                                                Skills.extractReminders(reply);
                                        Skills.MemoryParse parsed =
                                                Skills.extractMemories(remParsed.cleaned);
                                        String clean = parsed.cleaned;
                                        db.addMessage(chat.id, AppDb.ROLE_AI, clean, "text");
                                        int remembered = Skills.saveMemories(
                                                ConversationActivity.this, db, parsed.facts);
                                        String reminderMsg = ReminderReceiver.scheduleCustomReminders(
                                                ConversationActivity.this, remParsed.reminders);
                                        clearAttachments();
                                        refreshTranscript();
                                        status.setText("Talk to Golu - tap the mic or type below");
                                        if (remembered > 0) {
                                            Ui.toast(ConversationActivity.this, remembered == 1
                                                    ? "Yaad rakh liya"
                                                    : "Yaad rakh liya (" + remembered + " facts)");
                                        }
                                        if (reminderMsg != null) {
                                            Ui.toast(ConversationActivity.this, reminderMsg);
                                        }
                                        if (Prefs.isConvTtsOn(ConversationActivity.this)
                                                && voice != null) {
                                            // TTS onDone resumes listening (see the
                                            // TtsListener set up in onCreate)
                                            voice.speak(clean, "conv");
                                        } else {
                                            // voice replies off: no TTS onDone is
                                            // coming, so resume listening at once
                                            maybeResumeListening();
                                        }
                                    }

                                    @Override
                                    public void onError(String message) {
                                        busy = false;
                                        if (destroyed) return;
                                        status.setText("Talk to Golu - tap the mic or type below");
                                        Ui.showErrorDialog(ConversationActivity.this,
                                                "Gemini error", message);
                                        // keep the mic session alive so the
                                        // user can speak their question again
                                        maybeResumeListening();
                                    }
                                });
                    }
                });
            }
        }).start();
    }

    // -------------------------------------------------------------------- mic

    private void onMicClicked() {
        if (!Prefs.isConvMicOn(this)) {
            Ui.toast(this, "Mic is OFF - tap the Mic chip to turn it on");
            return;
        }
        if (voice == null) return;
        if (micWanted) {
            // session armed (listening now, or waiting between passes /
            // while Golu replies): tapping Mic stops the whole session
            stopMicSession();
            return;
        }
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
            return;
        }
        startContinuousListening();
    }

    /**
     * Starts one continuous listen session: GoluVoice restarts the
     * recognizer on silence / NOMATCH / BUSY until a real result
     * arrives, and Talk re-listens after Golu's reply (TTS onDone, or
     * at once when voice replies are off) until the user stops the mic.
     */
    private void startContinuousListening() {
        if (voice == null || destroyed) return;
        if (voice.isListening()) return;
        if (!GoluVoice.isSttAvailable(this)) {
            Ui.toast(this, "Speech recognition is not available on this device");
            return;
        }
        micWanted = true;
        final int generation = ++listenGeneration;
        status.setText("Listening… speak now");
        micButton.setText("Listening…");
        voice.startListeningUntil(Prefs.getSttTag(this), LISTEN_SESSION_MS,
                new GoluVoice.SttListener() {
                    @Override
                    public void onResult(String text) {
                        // stale callback from an earlier session: ignore
                        if (generation != listenGeneration || destroyed) return;
                        // session stays armed: listening resumes after
                        // Golu answers (see onOk / TTS onDone)
                        sendText(text);
                    }

                    @Override
                    public void onError(String message) {
                        // stale callback from an earlier session: ignore
                        if (generation != listenGeneration || destroyed) return;
                        // continuous mode already restarts inside GoluVoice
                        // on silence / NOMATCH / BUSY, so reaching here
                        // means listening really ended (timeout, no
                        // permission, recognizer failure)
                        micWanted = false;
                        micButton.setText("Mic");
                        status.setText("Talk to Golu - tap the mic or type below");
                        if (!"TIMEOUT".equals(message)) {
                            Ui.toast(ConversationActivity.this, message);
                        }
                    }
                });
    }

    /**
     * Re-listens after Golu's reply, but only if the user still wants
     * the mic: the micWanted guard stops a stale TTS callback reviving
     * listening after Mic was turned off or the user left Talk.
     */
    private void maybeResumeListening() {
        if (!micWanted || destroyed || voice == null) return;
        if (!Prefs.isConvMicOn(this)) {
            micWanted = false;
            return;
        }
        if (voice.isListening()) return;
        startContinuousListening();
    }

    /** Stops any in-flight listening, disarms auto-restart and resets the mic UI. */
    private void stopMicSession() {
        micWanted = false;
        listenGeneration++;
        if (voice != null) voice.cancelListening();
        if (micButton != null) micButton.setText("Mic");
        if (status != null) status.setText("Talk to Golu - tap the mic or type below");
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startContinuousListening();
            } else {
                Ui.toast(this, "Mic denied - you can still type");
            }
        }
    }
}
