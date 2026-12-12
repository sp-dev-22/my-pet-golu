package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.util.Base64;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * One AI-agent chat. Text + file attachments go to Gemini; replies from
 * creator skills (Quiz Maker, Flashcard Maker, One Liner Maker, Questions
 * Asker, Web App Maker) are auto-saved to the Library and shown as
 * compact cards - tap one to read it in the reader (or to play it, for
 * web apps). No voice here - AI voice is always OFF in agent chats.
 *
 * The 3D avatar sits above the messages (v0.10.0) and is edited by
 * asking in the chat itself - a local Hindi/Hinglish/English parser
 * catches common edits instantly, and the model's [AVATAR: {...}]
 * marker (see LogoConfig.markerInstruction) covers the rest. The
 * marker is stripped before the reply is displayed or saved.
 *
 * Voice notes (v0.11.1): the code-drawn note icon on a voice-note
 * widget toggles its hidden text; long-press opens the message
 * menu (copy, edit, delete, ...) - it no longer reveals text.
 */
public class ChatActivity extends Activity {

    private static final int MAX_ATTACHMENTS = 10;

    private long chatId;
    private AppDb db;
    private AiDb aiDb;
    private UserDb userDb;
    private AppDb.Chat chat;

    private List<AppDb.Msg> msgs;
    private ListView listView;
    private MsgAdapter adapter;
    private TextView chatTitleView;
    private TextView modelBtn;
    private TextView skillBtn;
    private TextView apiBtn;
    private TextView statusView;
    private JarvisLogoView avatar;
    private TextView avatarNameView;
    private EditText input;
    private TextView sendBtn;
    private TextView attachChip;
    private LinearLayout selectionBar;
    private TextView deleteSelectedBtn;

    // message selection (delete several pairs at once)
    private boolean selectionMode = false;
    /**
     * Intent extra: a message to send to Golu Tutor as soon as this chat
     * opens (used by the reader's quiz "Doubt" action - ReaderActivity
     * sends the question there). The text is put in the input and sent
     * through the normal onSend() path, so it gets the same history,
     * skill prompt, API-key check and reply handling as a typed
     * message. Only honoured on a fresh open (savedInstanceState ==
     * null), so rotating the phone never re-sends the doubt.
     */
    public static final String EXTRA_AUTO_SEND = "auto_send_text";

    private final java.util.Set<Long> selectedPairs = new java.util.HashSet<>();

    // v0.11.0 voice notes
    private static final int REQ_MIC_CHAT = 4201;
    private MediaRecorder recorder;
    private File recordingFile;
    private long recordingStart;
    private TextView micBtn;
    private TextView voiceReplyBtn;
    private boolean voiceReplyOn = false;
    private boolean replyAsVoice = false;
    private boolean resumedFlag = false;
    private VoiceEngine ttsEngine;
    private MediaPlayer notePlayer;
    private long playingMsgId = -1;
    /** Voice-note ids whose text the note icon has revealed (v0.11.1). */
    private final java.util.Set<Long> expandedVoiceText = new java.util.HashSet<>();

    private final List<UserDb.UserFile> attachedFiles = new ArrayList<>();
    private final List<AiDb.Item> attachedItems = new ArrayList<>();
    private boolean busy;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        db = new AppDb(this);
        aiDb = new AiDb(this);
        userDb = new UserDb(this);

        chatId = getIntent().getLongExtra("chat_id", -1);
        // v0.12.0: this chat's own wallpaper drives its colours
        // (before any view is built; platform theme already set).
        Ui.applyChatTheme(this, chatId);
        chat = db.getChat(chatId);
        if (chat == null) {
            finish();
            return;
        }

        LinearLayout root = Ui.column(this);

        // v0.11.1 Jarvis logo strip FIRST: very top of the screen, up
        // to 10% of screen height, logo exactly centered, waves use
        // the full width. The header below it can never overlap it.
        avatar = new JarvisLogoView(this);
        root.addView(avatar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                JarvisLogoView.stripHeightPx(this)));
        avatarNameView = new TextView(this);
        avatarNameView.setVisibility(View.GONE);

        // Header, two separate lines (v0.11.1):
        // line 1 = chat name/title only, one line, ellipsised when
        // long (Ui.topBar) - never squeezed by the chips into
        // word-wrap fragments like "Test/ing/Only";
        // line 2 = the AI config chips (model, skill, API).
        LinearLayout bar = Ui.topBar(this, chat.title);
        chatTitleView = (TextView) bar.findViewWithTag("topbar_title");
        // v0.12.0 palette button (code-drawn, no emoji): pick this
        // chat's preset colour wallpaper.
        PaletteIconView paletteBtn = new PaletteIconView(this, Ui.ACCENT_DARK);
        paletteBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickChatWallpaper();
            }
        });
        bar.addView(paletteBtn, Ui.wrapWrap());
        root.addView(bar, Ui.matchWrap());

        LinearLayout chipBar = new LinearLayout(this);
        chipBar.setOrientation(LinearLayout.HORIZONTAL);
        chipBar.setGravity(Gravity.CENTER_VERTICAL);
        chipBar.setBackgroundColor(Ui.PANEL);
        chipBar.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 8));
        modelBtn = smallChip();
        modelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickModel();
            }
        });
        chipBar.addView(modelBtn, chipLp());
        skillBtn = smallChip();
        skillBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickSkill();
            }
        });
        chipBar.addView(skillBtn, chipLp());
        apiBtn = smallChip();
        apiBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickApi();
            }
        });
        chipBar.addView(apiBtn, chipLp());
        root.addView(chipBar, Ui.matchWrap());

        // thinking status
        statusView = new TextView(this);
        statusView.setText(Prefs.getBuddyName(this) + " is thinking...");
        statusView.setTextSize(13f);
        statusView.setTypeface(Typeface.DEFAULT_BOLD);
        statusView.setTextColor(Ui.MUTED);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        statusView.setVisibility(View.GONE);
        root.addView(statusView, Ui.matchWrap());

        // messages
        listView = new ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        TextView listEmpty = Ui.empty(this,
                "No messages yet\nAsk " + Prefs.getBuddyName(this)
                        + " anything to start this chat");
        listEmpty.setGravity(Gravity.CENTER);
        listView.setEmptyView(listEmpty);
        // v0.11.1 empty-state fix: the list and its empty view share
        // ONE weighted frame. ListView hides itself when empty, so a
        // wrap-content empty view used to collapse the weighted space
        // and the composer floated up to the centre. Now the frame
        // always takes the remaining height, the empty text centres
        // inside it, and the composer stays pinned to the bottom.
        FrameLayout listFrame = new FrameLayout(this);
        listFrame.addView(listView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        listFrame.addView(listEmpty, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(listFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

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
        voiceReplyBtn = new TextView(this);
        voiceReplyBtn.setText("Voice reply: OFF");
        voiceReplyBtn.setTextSize(12f);
        voiceReplyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        voiceReplyBtn.setTextColor(Ui.ACCENT_DARK);
        voiceReplyBtn.setGravity(Gravity.CENTER);
        voiceReplyBtn.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
        voiceReplyBtn.setBackground(Ui.pill(this, Ui.CHIP_BG, Ui.LINE, 12));
        voiceReplyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                voiceReplyOn = !voiceReplyOn;
                voiceReplyBtn.setText(voiceReplyOn ? "Voice reply: ON" : "Voice reply: OFF");
                Ui.toast(ChatActivity.this, voiceReplyOn
                        ? "Golu ke jawab voice note me aayenge"
                        : "Golu ke jawab text me aayenge");
            }
        });
        chipRow.addView(voiceReplyBtn, Ui.wrapWrap());
        root.addView(chipRow, Ui.matchWrap());

        // bottom input row: + attach, text, send
        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setBackgroundColor(Ui.PANEL);
        inputRow.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));

        TextView attachBtn = new TextView(this);
        attachBtn.setText("+");
        attachBtn.setTextSize(22f);
        attachBtn.setTypeface(Typeface.DEFAULT_BOLD);
        attachBtn.setTextColor(Ui.ACCENT_DARK);
        attachBtn.setGravity(Gravity.CENTER);
        attachBtn.setPadding(Ui.dp(this, 10), Ui.dp(this, 2), Ui.dp(this, 10), Ui.dp(this, 2));
        attachBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onAttach();
            }
        });
        inputRow.addView(attachBtn, Ui.wrapWrap());

        input = new EditText(this);
        input.setHint("Ask " + Prefs.getBuddyName(this) + "...");
        input.setTextSize(15f);
        input.setTextColor(Ui.INK);
        input.setBackground(Ui.pill(this, Ui.CARD, Ui.LINE, 14));
        input.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        inputRow.addView(input, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        micBtn = new TextView(this);
        micBtn.setText("\uD83C\uDFA4");
        micBtn.setTextSize(18f);
        micBtn.setGravity(Gravity.CENTER);
        micBtn.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        micBtn.setBackground(Ui.pill(this, Ui.CHIP_BG, Ui.LINE, 14));
        micBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onMicTapped();
            }
        });
        LinearLayout.LayoutParams micLp = Ui.wrapWrap();
        micLp.leftMargin = Ui.dp(this, 6);
        inputRow.addView(micBtn, micLp);

        sendBtn = new TextView(this);
        sendBtn.setText("Send");
        sendBtn.setTextSize(14f);
        sendBtn.setTypeface(Typeface.DEFAULT_BOLD);
        sendBtn.setTextColor(Ui.ON_ACCENT);
        sendBtn.setGravity(Gravity.CENTER);
        sendBtn.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        sendBtn.setBackground(Ui.pill(this, Ui.ACCENT, 0, 14));
        sendBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onSend();
            }
        });
        LinearLayout.LayoutParams sendLp = Ui.wrapWrap();
        sendLp.leftMargin = Ui.dp(this, 8);
        inputRow.addView(sendBtn, sendLp);

        root.addView(inputRow, Ui.matchWrap());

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
        LinearLayout.LayoutParams selLp = Ui.wrapWrap();
        selLp.leftMargin = Ui.dp(this, 6);
        selLp.rightMargin = Ui.dp(this, 6);
        selectionBar.addView(deleteSelectedBtn, selLp);
        TextView cancelSel = Ui.button(this, "Cancel", Ui.MUTED);
        cancelSel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exitSelectionMode();
            }
        });
        selectionBar.addView(cancelSel, selLp);
        root.addView(selectionBar, Ui.matchWrap());

        setContentView(root);

        adapter = new MsgAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                onMessageLongPress(msgs.get(position));
                return true;
            }
        });
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (msgs == null || position < 0 || position >= msgs.size()) return;
                if (selectionMode) {
                    togglePair(AppDb.pairKey(msgs, position));
                } else if (isWebAppMessage(msgs.get(position))) {
                    openWebAppMessage(msgs.get(position));
                } else if (isReadMessage(msgs.get(position))) {
                    openReadMessage(msgs.get(position));
                }
            }
        });

        refreshHeader();
        refreshMessages();
        scrollToBottom();

        // a doubt sent here from the reader's quiz: send it at once
        // through the normal send path (fresh open only - a rotation
        // must not re-send it)
        if (savedInstanceState == null) {
            String autoSend = getIntent().getStringExtra(EXTRA_AUTO_SEND);
            if (autoSend != null && !autoSend.trim().isEmpty()) {
                getIntent().removeExtra(EXTRA_AUTO_SEND);
                input.setText(autoSend);
                onSend();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumedFlag = true;
        AppState.setForeground("chats");
        if (avatar != null) {
            avatar.onResume();
            avatar.refreshFromPrefs();
        }
        if (avatarNameView != null) {
            avatarNameView.setText(Prefs.getBuddyName(this));
        }
        AppDb.Chat fresh = db.getChat(chatId);
        if (fresh == null) {
            finish();
            return;
        }
        chat = fresh;
        refreshHeader();
        refreshMessages();
    }

    @Override
    protected void onPause() {
        resumedFlag = false;
        AppState.clearForeground("chats");
        stopRecording(true);
        stopNotePlayback();
        if (avatar != null) avatar.onPause();
        super.onPause();
    }

    // ------------------------------------------------------------------ header

    private TextView smallChip() {
        TextView tv = new TextView(this);
        tv.setTextSize(11f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(Ui.ACCENT_DARK);
        tv.setSingleLine(true);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        tv.setBackground(Ui.pill(this, Ui.CHIP_BG, Ui.LINE, 12));
        return tv;
    }

    /** Equal share of the header chip row, so chips ellipsise, not wrap. */
    private LinearLayout.LayoutParams chipLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = Ui.dp(this, 3);
        lp.rightMargin = Ui.dp(this, 3);
        return lp;
    }

    /** The chat's skills (empty = Golu Tutor). */
    private List<AppDb.Skill> currentSkills() {
        List<AppDb.Skill> out = db.getSkillsByIds(chat.skillIdList());
        if (out.isEmpty()) {
            AppDb.Skill def = db.getSkillByName(Skills.NAME_DEFAULT);
            if (def != null) out.add(def);
        }
        return out;
    }

    /** Short label for the skill chip: one name, or "N skills". */
    private String currentSkillLabel() {
        List<AppDb.Skill> skills = currentSkills();
        if (skills.size() <= 1) {
            return skills.isEmpty() ? Skills.NAME_DEFAULT : skills.get(0).name;
        }
        return skills.get(0).name + " +" + (skills.size() - 1);
    }

    private void refreshHeader() {
        if (chatTitleView != null) chatTitleView.setText(chat.title);
        modelBtn.setText(chat.model == null ? Prefs.getTaskModel(this, Prefs.TASK_CHATS) : chat.model);
        skillBtn.setText(currentSkillLabel());
        apiBtn.setText(currentApiLabel());
    }

    /** "API: <label>" for the chat's picked key, or "API: Default". */
    private String currentApiLabel() {
        if (chat.apiKeyId != null && !chat.apiKeyId.trim().isEmpty()) {
            for (Prefs.ApiKey k : Prefs.getApiKeys(this)) {
                if (k.id.equals(chat.apiKeyId)) return "API: " + k.label;
            }
        }
        return "API: Default";
    }

    /** The key this chat's Gemini calls use: its picked key, else the default key. */
    private String resolveChatApiKey() {
        if (chat.apiKeyId != null && !chat.apiKeyId.trim().isEmpty()) {
            String k = Prefs.getApiKeyById(this, chat.apiKeyId);
            if (k != null && !k.trim().isEmpty()) return k;
            // the picked key was deleted: fall back to the default key
        }
        return Prefs.getTaskApiKey(this, Prefs.TASK_CHATS);
    }

    /** Same radio-list pattern as "Pick a model": one key per row, label + masked key. */
    private void pickApi() {
        final List<Prefs.ApiKey> keys = Prefs.getApiKeys(this);
        if (keys.isEmpty()) {
            Ui.toast(this, "Add an API key in Settings first");
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        String defId = Prefs.getDefaultApiKeyId(this);
        String[] items = new String[keys.size()];
        int checked = 0;
        for (int i = 0; i < keys.size(); i++) {
            Prefs.ApiKey k = keys.get(i);
            items[i] = k.label + "  " + Prefs.maskKey(k.key)
                    + (k.id.equals(defId) ? " (default)" : "");
            if (chat.apiKeyId != null && k.id.equals(chat.apiKeyId)) checked = i;
            else if ((chat.apiKeyId == null || chat.apiKeyId.isEmpty())
                    && k.id.equals(defId)) checked = i;
        }
        Ui.singleChoice(this, "Pick an API key", items, checked, new Ui.ChoiceCallback() {
            @Override
            public void onChoice(int index) {
                chat.apiKeyId = keys.get(index).id;
                db.updateChatApiKeyId(chatId, chat.apiKeyId);
                refreshHeader();
            }
        });
    }

    /** Per-chat preset colour wallpaper picker (v0.12.0). */
    private void pickChatWallpaper() {
        final String[] names = new String[ThemeWallpaper.PRESETS.length + 1];
        names[0] = "Default (new-chat / theme)";
        for (int i = 0; i < ThemeWallpaper.PRESETS.length; i++) {
            names[i + 1] = ThemeWallpaper.PRESETS[i].name;
        }
        String cur = ThemeWallpaper.chatWallpaperId(this, chatId);
        int checked = 0;
        for (int i = 0; i < ThemeWallpaper.PRESETS.length; i++) {
            if (ThemeWallpaper.PRESETS[i].id.equals(cur)) checked = i + 1;
        }
        Ui.singleChoice(this, "Chat wallpaper", names, checked,
                new Ui.ChoiceCallback() {
                    @Override
                    public void onChoice(int index) {
                        String id = index == 0 ? ""
                                : ThemeWallpaper.PRESETS[index - 1].id;
                        ThemeWallpaper.setChatWallpaper(
                                ChatActivity.this, chatId, id);
                        recreate();
                    }
                });
    }

    private void pickModel() {
        final List<String> models = Prefs.getSavedModels(this);
        String[] items = models.toArray(new String[models.size()]);
        int checked = models.indexOf(chat.model);
        if (checked < 0) checked = 0;
        Ui.singleChoice(this, "Pick a model", items, checked, new Ui.ChoiceCallback() {
            @Override
            public void onChoice(int index) {
                chat.model = models.get(index);
                db.updateChatModel(chatId, chat.model);
                refreshHeader();
            }
        });
    }

    /** Multi-select: a chat can use several skills at once. */
    private void pickSkill() {
        final List<AppDb.Skill> skills = db.listSkills();
        String[] items = new String[skills.size()];
        boolean[] checked = new boolean[skills.size()];
        List<Long> mine = chat.skillIdList();
        for (int i = 0; i < skills.size(); i++) {
            items[i] = skills.get(i).name;
            checked[i] = mine.contains(skills.get(i).id);
        }
        Ui.multiChoice(this, "Pick skills", items, checked, new Ui.MultiChoiceCallback() {
            @Override
            public void onPicked(boolean[] picked) {
                List<Long> ids = new ArrayList<>();
                for (int i = 0; i < skills.size(); i++) {
                    if (picked[i]) ids.add(skills.get(i).id);
                }
                if (ids.isEmpty()) {
                    // no skill picked = plain Golu Tutor
                    AppDb.Skill def = db.getSkillByName(Skills.NAME_DEFAULT);
                    if (def != null) ids.add(def.id);
                }
                chat.skillIds = AppDb.joinSkillIds(ids);
                chat.skillId = ids.isEmpty() ? 0 : ids.get(0);
                db.updateChatSkills(chatId, ids);
                refreshHeader();
            }
        });
    }

    // ---------------------------------------------------------------- messages

    private void refreshMessages() {
        msgs = db.listMessages(chatId);
        adapter.notifyDataSetChanged();
    }

    private void scrollToBottom() {
        if (adapter.getCount() > 0) {
            listView.setSelection(adapter.getCount() - 1);
        }
    }

    private void onMessageLongPress(final AppDb.Msg msg) {
        final boolean mine = AppDb.ROLE_USER.equals(msg.role);
        // user messages: edit + regenerate their reply; every message:
        // copy, delete just this one, or delete the whole pair
        final String[] items = mine
                ? new String[]{"Copy", "Edit message", "Regenerate reply",
                        "Delete this message", "Delete pair", "Select pairs",
                        "Clear whole chat"}
                : new String[]{"Copy", "Save to Library", "Delete this message",
                        "Delete pair", "Select pairs", "Clear whole chat"};
        new AlertDialog.Builder(this)
                .setTitle("Message")
                .setItems(items,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                String action = items[which];
                                if ("Copy".equals(action)) {
                                    ClipboardManager cm = (ClipboardManager)
                                            getSystemService(Context.CLIPBOARD_SERVICE);
                                    cm.setPrimaryClip(ClipData.newPlainText(
                                            "Golu message", msg.text));
                                    Ui.toast(ChatActivity.this, "Copied");
                                } else if ("Edit message".equals(action)) {
                                    editUserMessage(msg);
                                } else if ("Regenerate reply".equals(action)) {
                                    regenerateReply(msg);
                                } else if ("Delete this message".equals(action)) {
                                    deleteSingleMessage(msg);
                                } else if ("Save to Library".equals(action)) {
                                    saveMessageToLibrary(msg);
                                } else if ("Delete pair".equals(action)) {
                                    Ui.confirm(ChatActivity.this, "Delete pair?",
                                            "This deletes this message and its reply.",
                                            new Ui.ConfirmCallback() {
                                                @Override
                                                public void onYes() {
                                                    db.deleteMessagePair(chatId, msg.id);
                                                    refreshMessages();
                                                }
                                            });
                                } else if ("Select pairs".equals(action)) {
                                    enterSelectionMode(AppDb.pairKey(msgs, msgs.indexOf(msg)));
                                } else {
                                    clearWholeChat();
                                }
                            }
                        })
                .show();
    }

    /** The AI reply right after a user message, or null when there is none. */
    private AppDb.Msg replyAfter(AppDb.Msg msg) {
        if (msgs == null) return null;
        for (int i = 0; i < msgs.size(); i++) {
            if (msgs.get(i).id == msg.id && i + 1 < msgs.size()
                    && AppDb.ROLE_AI.equals(msgs.get(i + 1).role)) {
                return msgs.get(i + 1);
            }
        }
        return null;
    }

    /** The messages before this one (last 12), for the prompt history. */
    private List<AppDb.Msg> historyBefore(AppDb.Msg msg) {
        List<AppDb.Msg> out = new ArrayList<>();
        if (msgs == null) return out;
        for (AppDb.Msg m : msgs) {
            if (m.id == msg.id) break;
            out.add(m);
        }
        int from = Math.max(0, out.size() - 12);
        return new ArrayList<>(out.subList(from, out.size()));
    }

    /** Edit your own message, then regenerate the AI reply for it. */
    private void editUserMessage(final AppDb.Msg msg) {
        Ui.longInput(this, "Edit message", "Your message", msg.text,
                new Ui.InputCallback() {
                    @Override
                    public void onInput(String text) {
                        if (text == null || text.isEmpty() || text.equals(msg.text)) return;
                        AppDb.Msg reply = replyAfter(msg);
                        db.updateMessageText(msg.id, text);
                        if (reply != null) db.deleteMessage(reply.id);
                        refreshMessages();
                        sendToGemini(text, text, historyBefore(msg), false);
                    }
                });
    }

    /** Ask for a fresh AI reply to this user message (the old reply is dropped). */
    private void regenerateReply(final AppDb.Msg msg) {
        AppDb.Msg reply = replyAfter(msg);
        final List<AppDb.Msg> history = historyBefore(msg);
        if (reply != null) db.deleteMessage(reply.id);
        refreshMessages();
        sendToGemini(msg.text, msg.text, history, false);
    }

    /** Deletes just this one message (its pair partner stays). */
    private void deleteSingleMessage(final AppDb.Msg msg) {
        Ui.confirm(this, "Delete this message?",
                "Only this message is deleted - its reply stays.",
                new Ui.ConfirmCallback() {
                    @Override
                    public void onYes() {
                        db.deleteMessage(msg.id);
                        refreshMessages();
                    }
                });
    }

    /** Long-press "Save to Library": web app replies save as clean HTML, and
     *  any other reply is saved and tagged so the chat shows a read card. */
    private void saveMessageToLibrary(final AppDb.Msg msg) {
        if (isWebAppMessage(msg)) {
            Ui.toast(this, "Already in the Library - tap the message to open it");
            return;
        }
        if (isReadMessage(msg)) {
            Ui.toast(this, "Already in the Library - tap the message to read it");
            return;
        }
        String kind = Skills.libraryKindForSkills(currentSkills());
        if (AiDb.KIND_WEBAPP.equals(kind)) {
            String html = WebAppUtil.extractHtml(msg.text);
            if (html == null) {
                Ui.toast(this, "No web app in this message");
                return;
            }
            long itemId = aiDb.addItem(WebAppUtil.extractTitle(html, "Web app"),
                    AiDb.KIND_WEBAPP, html, chat.title);
            db.updateMessageKind(msg.id, WebAppUtil.MSG_KIND_PREFIX + itemId);
            refreshMessages();
            Ui.toast(this, "Saved to Library");
            return;
        }
        if (kind == null) kind = AiDb.KIND_OTHER;
        String title = firstLine60(msg.text);
        long itemId = aiDb.addItem(title, kind, msg.text, chat.title);
        db.updateMessageKind(msg.id, ContentUtil.readMessageKind(kind, itemId, title));
        refreshMessages();
        Ui.toast(this, "Saved to Library");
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
                        db.deletePairs(chatId, keys);
                        exitSelectionMode();
                        refreshMessages();
                    }
                });
    }

    /** Deletes every message in this chat (the chat itself stays). */
    private void clearWholeChat() {
        Ui.confirm(this, "Clear whole chat?",
                "All messages in this chat will be deleted.",
                new Ui.ConfirmCallback() {
                    @Override
                    public void onYes() {
                        db.deleteAllMessages(chatId);
                        exitSelectionMode();
                        refreshMessages();
                    }
                });
    }

    // -------------------------------------------------------------- attachments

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

    // --------------------------------------------------------------------- send

    private void setBusy(boolean b) {
        busy = b;
        sendBtn.setEnabled(!b);
        sendBtn.setBackground(Ui.pill(this, b ? Ui.MUTED : Ui.ACCENT, 0, 14));
        statusView.setText(Prefs.getBuddyName(this) + " is thinking...");
        statusView.setVisibility(b ? View.VISIBLE : View.GONE);
        if (avatar != null) {
            avatar.setState(b ? JarvisLogoView.STATE_THINKING
                    : JarvisLogoView.STATE_IDLE);
        }
    }

    /** After an avatar edit: refresh the visible avatar + name + hint. */
    private void onAvatarEdited(String summary) {
        if (avatar != null) {
            avatar.refreshFromPrefs();
            avatar.setState(JarvisLogoView.STATE_SPEAKING);
        }
        if (avatarNameView != null) {
            avatarNameView.setText(Prefs.getBuddyName(this));
        }
        if (input != null) {
            input.setHint("Ask " + Prefs.getBuddyName(this) + "...");
        }
        if (summary != null && !summary.isEmpty()) {
            Ui.toast(this, "Logo updated: " + summary);
        }
    }

    private void onSend() {
        if (busy) return;
        final String text = input.getText().toString().trim();
        int attachCount = attachedFiles.size() + attachedItems.size();
        if (text.isEmpty() && attachCount == 0) {
            Ui.toast(this, "Type a message or attach a file first");
            return;
        }

        // history BEFORE adding the new user message (so it is not duplicated)
        final List<AppDb.Msg> history = db.lastMessages(chatId, 12);
        String userText = text;
        if (userText.isEmpty()) {
            userText = "Attached " + attachCount + " file(s) for study.";
        }
        String promptText = text.isEmpty()
                ? "Please look at the attached files and help me study them."
                : text;
        input.setText("");
        sendToGemini(userText, promptText, history, true);
    }

    /**
     * Sends one user message to Gemini and saves the reply. When
     * storeUserMessage is true the message is stored first (a fresh
     * send); edit and regenerate pass false because the message is
     * already in the DB. The call uses this chat's picked API key, or
     * the default key when none is picked.
     */
    private void sendToGemini(final String storedText, final String sendText,
                              final List<AppDb.Msg> history,
                              final boolean storeUserMessage) {
        if (busy) return;
        // Avatar edit asked in chat: apply common edits instantly with
        // the local parser (the model's [AVATAR:] marker is the backup
        // for anything it misses). Fresh sends only - edits/regenerates
        // of an old message must not restyle the buddy again.
        String localAvatarSummary = "";
        if (storeUserMessage) {
            JSONObject localEdit = LogoConfig.parseLocalEdit(sendText);
            if (localEdit != null) {
                localAvatarSummary = LogoConfig.applyEdit(this, localEdit);
                if (!localAvatarSummary.isEmpty()) {
                    onAvatarEdited(localAvatarSummary);
                }
            }
        }
        // v0.11.0 schedule message asked in chat ("5 baje yaad dilana...")
        if (storeUserMessage && localAvatarSummary.isEmpty()
                && ScheduleStore.scheduleFromText(this, sendText)) {
            db.addMessage(chatId, AppDb.ROLE_USER, storedText, "text");
            Stats.recordStudyDay(this);
            db.addMessage(chatId, AppDb.ROLE_AI,
                    "Theek hai bhai, schedule kar diya. Us samay main chat me "
                            + "message bhejunga aur notification bhi milega - "
                            + "notification se seedha jawab bhi de sakte ho.",
                    "text");
            clearAttachments();
            refreshMessages();
            scrollToBottom();
            return;
        }
        if (!Prefs.hasApiKey(this)) {
            if (!localAvatarSummary.isEmpty()) {
                // the edit already worked - answer locally, no key needed
                db.addMessage(chatId, AppDb.ROLE_USER, storedText, "text");
                Stats.recordStudyDay(this);
                db.addMessage(chatId, AppDb.ROLE_AI,
                        "Ho gaya! " + localAvatarSummary
                                + ". Kaisa laga mera naya look?", "text");
                clearAttachments();
                refreshMessages();
                scrollToBottom();
                return;
            }
            Ui.toast(this, "Add your Gemini API key in Settings");
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        if (storeUserMessage) {
            db.addMessage(chatId, AppDb.ROLE_USER, storedText, "text");
            // v0.9.5 workstream B: a fresh sent message counts today
            // towards the study streak (edits/regenerates don't)
            Stats.recordStudyDay(this);
        }
        refreshMessages();
        scrollToBottom();
        setBusy(true);

        final List<AppDb.Skill> skills = currentSkills();
        final String systemPrompt = Skills.effectivePrompt(this, db, skills);
        final boolean jsonMode = Skills.needsJsonMode(skills);
        final String model = chat.model == null ? Prefs.getTaskModel(this, Prefs.TASK_CHATS) : chat.model;
        final String apiKey = resolveChatApiKey();
        final List<UserDb.UserFile> files = new ArrayList<>(attachedFiles);
        final List<AiDb.Item> items = new ArrayList<>(attachedItems);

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
                            Ui.toast(ChatActivity.this,
                                    "Skipped (too big or missing): " + name);
                        }
                        JSONArray contents = GeminiClient.historyContents(history);
                        List<JSONObject> userParts = new ArrayList<>();
                        String promptText = sendText.isEmpty()
                                ? "Please look at the attached files and help me study them."
                                : sendText;
                        userParts.add(GeminiClient.textPart(promptText));
                        for (GeminiClient.FilePart fp : fileParts) {
                            userParts.add(GeminiClient.inlineDataPart(fp.mime, fp.base64));
                        }
                        for (AiDb.Item it : items) {
                            userParts.add(GeminiClient.textPart(
                                    "[From library: " + it.title + "]\n" + it.content));
                        }
                        contents.put(GeminiClient.content("user", userParts));
                        GeminiClient.generate(apiKey, model, systemPrompt, contents, jsonMode,
                                new GeminiClient.Callback() {
                                    @Override
                                    public void onOk(String reply) {
                                        // [AVATAR:] first: apply the edit,
                                        // never display/save the marker
                                        LogoConfig.MarkerParse avatarParsed =
                                                LogoConfig.extractMarker(reply);
                                        if (avatarParsed.edit != null) {
                                            String avatarSummary = LogoConfig.applyEdit(
                                                    ChatActivity.this, avatarParsed.edit);
                                            if (!avatarSummary.isEmpty()) {
                                                onAvatarEdited(avatarSummary);
                                            }
                                        }
                                        Skills.ReminderParse remParsed =
                                                Skills.extractReminders(avatarParsed.cleaned);
                                        // [SCHEDULE:] markers: messages Golu
                                        // composed for a set time (never the
                                        // user's instruction echoed back).
                                        Skills.ReminderParse schedParsed =
                                                Skills.extractSchedules(remParsed.cleaned);
                                        Skills.MemoryParse parsed =
                                                Skills.extractMemories(schedParsed.cleaned);
                                        String clean = parsed.cleaned;
                                        long msgId = db.addMessage(chatId, AppDb.ROLE_AI, clean,
                                                (replyAsVoice || voiceReplyOn)
                                                        ? "voice_ai" : "text");
                                        replyAsVoice = false;
                                        if (!resumedFlag) {
                                            ScheduleReceiver.showMessageNotification(
                                                    ChatActivity.this,
                                                    Prefs.getBuddyName(ChatActivity.this),
                                                    clean.length() > 120
                                                            ? clean.substring(0, 120) + "..."
                                                            : clean);
                                        }
                                        boolean saved = autoSave(clean, skills, msgId, sendText);
                                        int remembered = Skills.saveMemories(
                                                ChatActivity.this, db, parsed.facts);
                                        String reminderMsg = ReminderReceiver.scheduleCustomReminders(
                                                ChatActivity.this, remParsed.reminders);
                                        int scheduledCount = 0;
                                        for (Skills.Reminder sched
                                                : schedParsed.reminders) {
                                            if (ScheduleStore.schedule(
                                                    ChatActivity.this,
                                                    sched.triggerMillis,
                                                    sched.text) != null) {
                                                scheduledCount++;
                                            }
                                        }
                                        clearAttachments();
                                        refreshMessages();
                                        scrollToBottom();
                                        setBusy(false);
                                        if (avatar != null) {
                                            avatar.setState(JarvisLogoView.STATE_SPEAKING);
                                            avatar.postDelayed(new Runnable() {
                                                @Override
                                                public void run() {
                                                    if (!busy) {
                                                        avatar.setState(
                                                                JarvisLogoView.STATE_IDLE);
                                                    }
                                                }
                                            }, 1800);
                                        }
                                        if (saved) Ui.toast(ChatActivity.this, "Saved to Library");
                                        if (remembered > 0) {
                                            Ui.toast(ChatActivity.this, remembered == 1
                                                    ? "Yaad rakh liya"
                                                    : "Yaad rakh liya (" + remembered + " facts)");
                                        }
                                        if (reminderMsg != null) {
                                            Ui.toast(ChatActivity.this, reminderMsg);
                                        }
                                        if (scheduledCount > 0) {
                                            Ui.toast(ChatActivity.this,
                                                    scheduledCount == 1
                                                            ? "Scheduled message set"
                                                            : scheduledCount
                                                                    + " scheduled messages set");
                                        }
                                    }

                                    @Override
                                    public void onError(String message) {
                                        setBusy(false);
                                        Ui.showErrorDialog(ChatActivity.this, "Gemini error", message);
                                    }
                                });
                    }
                });
            }
        }).start();
    }

    /**
     * Auto-saves creator-skill replies to the Library. Returns true if saved
     * (the caller then toasts "Saved to Library"). Web App Maker replies are
     * saved as web apps (clean HTML only) and the message is tagged so the
     * chat shows a compact card instead of the raw HTML; when the reply holds
     * no HTML it is saved as notes instead, with its own toast. Every other
     * creator reply is saved and tagged with a "read:" kind, so the chat
     * shows a compact "[Quiz] Title - tap to read" card instead of the raw
     * JSON or text, and tapping it opens the reader.
     */
    private boolean autoSave(String reply, List<AppDb.Skill> skills, long msgId, String userText) {
        String kind = Skills.libraryKindForSkills(skills);
        if (kind == null) return false;
        if (AiDb.KIND_WEBAPP.equals(kind)) {
            String html = WebAppUtil.extractHtml(reply);
            if (html == null) {
                aiDb.addItem(firstLine60(reply), AiDb.KIND_NOTES, reply, chat.title);
                Ui.toast(this, Prefs.getBuddyName(this)
                        + " didn't return a web app this time - saved as notes. "
                        + "Ask again for a web app.");
                return false;
            }
            String fallback = userText == null || userText.trim().isEmpty()
                    ? "Web app" : firstLine60(userText);
            long itemId = aiDb.addItem(WebAppUtil.extractTitle(html, fallback),
                    AiDb.KIND_WEBAPP, html, chat.title);
            db.updateMessageKind(msgId, WebAppUtil.MSG_KIND_PREFIX + itemId);
            return true;
        }
        if (AiDb.KIND_QUIZ.equals(kind)) {
            List<QuizUtil.Question> qs = QuizUtil.parseQuiz(reply);
            String title;
            String content;
            if (!qs.isEmpty()) {
                title = QuizUtil.quizTitle(qs, chat.title);
                content = QuizUtil.toJson(qs);
            } else {
                title = firstLine60(reply);
                content = reply;
            }
            long itemId = aiDb.addItem(title, AiDb.KIND_QUIZ, content, chat.title);
            db.updateMessageKind(msgId, ContentUtil.readMessageKind(AiDb.KIND_QUIZ, itemId, title));
            return true;
        }
        String title = firstLine60(reply);
        long itemId = aiDb.addItem(title, kind, reply, chat.title);
        db.updateMessageKind(msgId, ContentUtil.readMessageKind(kind, itemId, title));
        return true;
    }

    private static String firstLine60(String s) {
        if (s == null) return "Untitled";
        String line = s.trim();
        int nl = line.indexOf('\n');
        if (nl >= 0) line = line.substring(0, nl).trim();
        if (line.isEmpty()) line = "Untitled";
        if (line.length() > 60) line = line.substring(0, 57) + "...";
        return line;
    }

    /** True when a message is a reply that was saved as a web app. */
    private static boolean isWebAppMessage(AppDb.Msg msg) {
        return msg != null && WebAppUtil.isWebAppMessageKind(msg.kind);
    }

    /** True when a message is a reply that was saved as a readable Library item. */
    private static boolean isReadMessage(AppDb.Msg msg) {
        return msg != null && ContentUtil.isReadMessageKind(msg.kind);
    }

    /** Opens the reader for the Library item behind a chat message (tap on its card). */
    private void openReadMessage(final AppDb.Msg msg) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                AiDb.Item found = null;
                long itemId = ContentUtil.readItemId(msg.kind);
                if (itemId > 0) {
                    AiDb.Item it = aiDb.getItem(itemId);
                    if (it != null && ContentUtil.opensInReader(it.kind)) found = it;
                }
                if (found == null) {
                    // id is stale (e.g. after a backup restore): match by kind + title
                    String kind = ContentUtil.readKind(msg.kind);
                    String title = ContentUtil.readTitle(msg.kind);
                    if (!title.isEmpty()) {
                        for (AiDb.Item it : aiDb.listItemSummaries(kind, null, null)) {
                            if (title.equals(it.title)) {
                                found = aiDb.getItem(it.id);
                                break;
                            }
                        }
                    }
                }
                final AiDb.Item target = found;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (target != null) {
                            Intent i = new Intent(ChatActivity.this, ReaderActivity.class);
                            i.putExtra("library_item_id", target.id);
                            startActivity(i);
                        } else {
                            Ui.toast(ChatActivity.this,
                                    "That item is no longer in the Library");
                            startActivity(new Intent(ChatActivity.this, LibraryActivity.class));
                        }
                    }
                });
            }
        }).start();
    }

    /** Opens the web app behind a chat message (tap on its card). */
    private void openWebAppMessage(final AppDb.Msg msg) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                AiDb.Item found = null;
                long itemId = WebAppUtil.webAppItemId(msg.kind);
                if (itemId > 0) {
                    AiDb.Item it = aiDb.getItem(itemId);
                    if (it != null && AiDb.KIND_WEBAPP.equals(it.kind)) found = it;
                }
                if (found == null) {
                    // id is stale (e.g. after a backup restore): match by content
                    String html = WebAppUtil.extractHtml(msg.text);
                    if (html != null) {
                        for (AiDb.Item it : aiDb.listItems()) {
                            if (AiDb.KIND_WEBAPP.equals(it.kind) && html.equals(it.content)) {
                                found = it;
                                break;
                            }
                        }
                    }
                }
                final AiDb.Item target = found;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (target != null) {
                            Intent i = new Intent(ChatActivity.this, WebAppActivity.class);
                            i.putExtra("library_item_id", target.id);
                            i.putExtra("chat_id", chatId);
                            startActivity(i);
                        } else {
                            Ui.toast(ChatActivity.this,
                                    "That web app is no longer in the Library");
                            startActivity(new Intent(ChatActivity.this, LibraryActivity.class));
                        }
                    }
                });
            }
        }).start();
    }

    // ------------------------------------------------------- voice notes

    private String voiceDurationLabel(AppDb.Msg msg) {
        if (msg.kind != null && msg.kind.startsWith("voice_user:")) {
            String[] parts = msg.kind.split(":");
            if (parts.length >= 3) {
                try {
                    int sec = Integer.parseInt(parts[2]);
                    return String.format(java.util.Locale.US, "%d:%02d",
                            sec / 60, sec % 60);
                } catch (Exception ignored) {
                }
            }
        }
        int sec = Math.max(2, (msg.text == null ? 0 : msg.text.length()) / 14);
        return String.format(java.util.Locale.US, "%d:%02d", sec / 60, sec % 60);
    }

    private void onMicTapped() {
        if (recorder != null) {
            stopRecording(false);
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                    REQ_MIC_CHAT);
            return;
        }
        startRecording();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_MIC_CHAT && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startRecording();
        } else if (requestCode == REQ_MIC_CHAT) {
            Ui.toast(this, "Mic permission denied - voice note nahi bhej sakte");
        }
    }

    private void startRecording() {
        try {
            File dir = new File(getFilesDir(), "voicenotes");
            if (!dir.exists()) dir.mkdirs();
            recordingFile = new File(dir, "vn_" + System.currentTimeMillis() + ".m4a");
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(64000);
            recorder.setAudioSamplingRate(44100);
            recorder.setOutputFile(recordingFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            recordingStart = System.currentTimeMillis();
            micBtn.setText("\u23F9");
            micBtn.setBackground(Ui.pill(this, Ui.RED, 0, 14));
            if (avatar != null) avatar.setState(JarvisLogoView.STATE_LISTENING);
            Ui.toast(this, "Recording... rokne ke liye phir tap karo");
        } catch (Exception e) {
            recorder = null;
            Ui.toast(this, "Recording shuru nahi hui: " + e.getMessage());
        }
    }

    /** Stops recording; unless discard, sends the note to Gemini as audio. */
    private void stopRecording(boolean discard) {
        if (recorder == null) return;
        MediaRecorder r = recorder;
        recorder = null;
        if (micBtn != null) {
            micBtn.setText("\uD83C\uDFA4");
            micBtn.setBackground(Ui.pill(this, Ui.CHIP_BG, Ui.LINE, 14));
        }
        if (avatar != null) avatar.setState(JarvisLogoView.STATE_IDLE);
        try {
            r.stop();
        } catch (Exception ignored) {
        }
        try {
            r.release();
        } catch (Exception ignored) {
        }
        if (discard || recordingFile == null || !recordingFile.exists()
                || recordingFile.length() < 1024) {
            if (!discard) Ui.toast(this, "Bahut chhoti recording thi, bhej nahi paya");
            return;
        }
        int durSec = (int) Math.max(1,
                (System.currentTimeMillis() - recordingStart) / 1000);
        sendVoiceNote(recordingFile, durSec);
    }

    private void sendVoiceNote(final File file, final int durSec) {
        if (busy) return;
        if (!Prefs.hasApiKey(this)) {
            Ui.toast(this, "Add your Gemini API key in Settings");
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        final List<AppDb.Msg> history = db.lastMessages(chatId, 12);
        db.addMessage(chatId, AppDb.ROLE_USER,
                "\uD83C\uDFA4 Voice note (" + durSec + "s)",
                "voice_user:" + file.getName() + ":" + durSec);
        Stats.recordStudyDay(this);
        refreshMessages();
        scrollToBottom();
        setBusy(true);
        replyAsVoice = true;
        final String model = chat.model == null ? Prefs.getTaskModel(this, Prefs.TASK_CHATS) : chat.model;
        final String apiKey = resolveChatApiKey();
        final String systemPrompt = Skills.effectivePrompt(this, db, currentSkills());
        new Thread(new Runnable() {
            @Override
            public void run() {
                String b64 = null;
                try {
                    byte[] bytes = new byte[(int) file.length()];
                    FileInputStream fin = new FileInputStream(file);
                    int off = 0;
                    int n;
                    while ((n = fin.read(bytes, off, bytes.length - off)) > 0) {
                        off += n;
                    }
                    fin.close();
                    b64 = Base64.encodeToString(bytes, Base64.NO_WRAP);
                } catch (Exception ignored) {
                }
                final String audioB64 = b64;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (audioB64 == null) {
                            setBusy(false);
                            replyAsVoice = false;
                            Ui.toast(ChatActivity.this, "Voice note padh nahi paya");
                            return;
                        }
                        JSONArray contents = GeminiClient.historyContents(history);
                        List<JSONObject> parts = new ArrayList<>();
                        parts.add(GeminiClient.textPart(
                                "User ne ek voice note bheja hai. Use suno aur "
                                        + "usi ki bhasha me jawab do. Jawab chhota aur "
                                        + "bolne layak rakho, kyunki ye voice note "
                                        + "ke roop me sunaya jayega."));
                        parts.add(GeminiClient.inlineDataPart("audio/mp4", audioB64));
                        contents.put(GeminiClient.content("user", parts));
                        GeminiClient.generate(apiKey, model, systemPrompt, contents,
                                false, new GeminiClient.Callback() {
                                    @Override
                                    public void onOk(String reply) {
                                        LogoConfig.MarkerParse parsed =
                                                LogoConfig.extractMarker(reply);
                                        if (parsed.edit != null) {
                                            String s = LogoConfig.applyEdit(
                                                    ChatActivity.this, parsed.edit);
                                            if (!s.isEmpty()) onAvatarEdited(s);
                                        }
                                        // Markers are never saved/spoken:
                                        // [REMINDER:] and [SCHEDULE:] (the
                                        // composed delivery message) are
                                        // acted on here, like the text path.
                                        Skills.ReminderParse remParsed =
                                                Skills.extractReminders(parsed.cleaned);
                                        Skills.ReminderParse schedParsed =
                                                Skills.extractSchedules(remParsed.cleaned);
                                        Skills.MemoryParse mem =
                                                Skills.extractMemories(schedParsed.cleaned);
                                        String clean = mem.cleaned;
                                        db.addMessage(chatId, AppDb.ROLE_AI, clean,
                                                "voice_ai");
                                        Skills.saveMemories(ChatActivity.this, db,
                                                mem.facts);
                                        ReminderReceiver.scheduleCustomReminders(
                                                ChatActivity.this, remParsed.reminders);
                                        for (Skills.Reminder sched
                                                : schedParsed.reminders) {
                                            ScheduleStore.schedule(
                                                    ChatActivity.this,
                                                    sched.triggerMillis,
                                                    sched.text);
                                        }
                                        refreshMessages();
                                        scrollToBottom();
                                        setBusy(false);
                                        replyAsVoice = false;
                                        if (!resumedFlag) {
                                            ScheduleReceiver.showMessageNotification(
                                                    ChatActivity.this,
                                                    Prefs.getBuddyName(ChatActivity.this),
                                                    "Voice note jawab aaya hai");
                                        }
                                    }

                                    @Override
                                    public void onError(String message) {
                                        setBusy(false);
                                        replyAsVoice = false;
                                        Ui.showErrorDialog(ChatActivity.this,
                                                "Gemini error", message);
                                    }
                                });
                    }
                });
            }
        }).start();
    }

    /** Plays a voice-note widget: user notes from file, AI notes via TTS. */
    private void playVoiceNote(final AppDb.Msg msg) {
        if (playingMsgId == msg.id) {
            stopNotePlayback();
            refreshMessages();
            return;
        }
        stopNotePlayback();
        playingMsgId = msg.id;
        refreshMessages();
        if (msg.kind != null && msg.kind.startsWith("voice_user:")) {
            String[] parts = msg.kind.split(":");
            File f = parts.length >= 2
                    ? new File(new File(getFilesDir(), "voicenotes"), parts[1])
                    : null;
            if (f == null || !f.exists()) {
                playingMsgId = -1;
                Ui.toast(this, "Ye voice note file ab nahi hai");
                refreshMessages();
                return;
            }
            try {
                notePlayer = new MediaPlayer();
                notePlayer.setDataSource(f.getAbsolutePath());
                notePlayer.setOnCompletionListener(
                        new MediaPlayer.OnCompletionListener() {
                            @Override
                            public void onCompletion(MediaPlayer mp) {
                                stopNotePlayback();
                                refreshMessages();
                            }
                        });
                notePlayer.prepare();
                notePlayer.start();
                if (avatar != null) avatar.setState(JarvisLogoView.STATE_SPEAKING);
            } catch (Exception e) {
                playingMsgId = -1;
                Ui.toast(this, "Voice note play nahi hua");
                refreshMessages();
            }
        } else {
            // AI voice note: no audio file - TTS reads the hidden text
            if (ttsEngine == null) {
                ttsEngine = new VoiceEngine(this, new VoiceEngine.Listener() {
                    @Override public void onState(int state) { }
                    @Override public void onPartial(String text) { }
                    @Override public void onResult(String text) { }
                    @Override public void onError(String message) {
                        playingMsgId = -1;
                        refreshMessages();
                    }
                    @Override public void onLevel(float level) {
                        if (avatar != null) avatar.setLevel(level);
                    }
                    @Override public void onSpeakingDone() {
                        playingMsgId = -1;
                        if (avatar != null) {
                            avatar.setState(JarvisLogoView.STATE_IDLE);
                            avatar.setLevel(0f);
                        }
                        refreshMessages();
                    }
                });
            }
            if (avatar != null) avatar.setState(JarvisLogoView.STATE_SPEAKING);
            ttsEngine.speak(msg.text);
        }
    }

    private void stopNotePlayback() {
        playingMsgId = -1;
        if (notePlayer != null) {
            try { notePlayer.stop(); } catch (Exception ignored) { }
            try { notePlayer.release(); } catch (Exception ignored) { }
            notePlayer = null;
        }
        if (ttsEngine != null) ttsEngine.stopSpeaking();
        if (avatar != null) {
            avatar.setState(JarvisLogoView.STATE_IDLE);
            avatar.setLevel(0f);
        }
    }

    // ------------------------------------------------------------------ adapter

    private class MsgAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return msgs == null ? 0 : msgs.size();
        }

        @Override
        public Object getItem(int position) {
            return msgs.get(position);
        }

        @Override
        public long getItemId(int position) {
            return msgs.get(position).id;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int position) {
            return AppDb.ROLE_USER.equals(msgs.get(position).role) ? 0 : 1;
        }

        @Override
        public View getView(final int position, View convertView, ViewGroup parent) {
            final AppDb.Msg msg = msgs.get(position);
            boolean mine = AppDb.ROLE_USER.equals(msg.role);
            boolean selected = selectionMode
                    && selectedPairs.contains(AppDb.pairKey(msgs, position));
            final boolean isVoice = msg.kind != null
                    && msg.kind.startsWith("voice_");

            LinearLayout row = new LinearLayout(ChatActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(mine ? Gravity.RIGHT : Gravity.LEFT);
            row.setPadding(0, Ui.dp(ChatActivity.this, 3), 0, Ui.dp(ChatActivity.this, 3));

            int bubbleBg = selected ? Ui.BUBBLE_SELECTED
                    : (mine ? Ui.BUBBLE_USER : Ui.BUBBLE_AI);

            if (isVoice && !isWebAppMessage(msg) && !isReadMessage(msg)) {
                // Voice-note widget (v0.11.1): play area + waveform +
                // duration, then the code-drawn note icon which
                // toggles the hidden text. Long-press opens the
                // message menu - it no longer reveals text.
                LinearLayout bubble = new LinearLayout(ChatActivity.this);
                bubble.setOrientation(LinearLayout.VERTICAL);
                bubble.setPadding(Ui.dp(ChatActivity.this, 12), Ui.dp(ChatActivity.this, 9),
                        Ui.dp(ChatActivity.this, 8), Ui.dp(ChatActivity.this, 9));
                bubble.setBackground(Ui.pill(ChatActivity.this, bubbleBg, Ui.LINE, 14));

                LinearLayout line = new LinearLayout(ChatActivity.this);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.setGravity(Gravity.CENTER_VERTICAL);

                boolean playing = playingMsgId == msg.id;
                TextView playArea = new TextView(ChatActivity.this);
                playArea.setText((selected ? "\u2611 " : selectionMode ? "\u2610 " : "")
                        + (playing ? "\u23F8 " : "\u25B6 ")
                        + "\u2582\u2585\u2583\u2587\u2585\u2582\u2584\u2586\u2583\u2585 "
                        + voiceDurationLabel(msg));
                playArea.setTextSize(15f);
                playArea.setTextColor(Ui.INK);
                playArea.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (selectionMode) {
                            togglePair(AppDb.pairKey(msgs, position));
                        } else {
                            playVoiceNote(msg);
                        }
                    }
                });
                line.addView(playArea, Ui.wrapWrap());

                final TextView revealed = new TextView(ChatActivity.this);
                revealed.setText(msg.text == null ? "" : msg.text);
                revealed.setTextSize(14f);
                revealed.setTextColor(Ui.INK);
                revealed.setPadding(Ui.dp(ChatActivity.this, 2), Ui.dp(ChatActivity.this, 8),
                        Ui.dp(ChatActivity.this, 6), Ui.dp(ChatActivity.this, 2));
                revealed.setMaxWidth((int) (getResources()
                        .getDisplayMetrics().widthPixels * 0.78));
                boolean shown = expandedVoiceText.contains(msg.id);
                revealed.setVisibility(shown ? View.VISIBLE : View.GONE);

                final NoteIconView noteIcon = new NoteIconView(
                        ChatActivity.this, Ui.ACCENT_DARK);
                noteIcon.setTextShown(shown);
                noteIcon.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (expandedVoiceText.contains(msg.id)) {
                            expandedVoiceText.remove(msg.id);
                            revealed.setVisibility(View.GONE);
                            noteIcon.setTextShown(false);
                        } else {
                            expandedVoiceText.add(msg.id);
                            revealed.setVisibility(View.VISIBLE);
                            noteIcon.setTextShown(true);
                        }
                    }
                });
                LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                        Ui.dp(ChatActivity.this, 36), Ui.dp(ChatActivity.this, 36));
                iconLp.leftMargin = Ui.dp(ChatActivity.this, 6);
                line.addView(noteIcon, iconLp);

                bubble.addView(line, Ui.wrapWrap());
                bubble.addView(revealed, Ui.wrapWrap());
                // Long-press anywhere on the widget (including its
                // clickable play area / note icon, which would
                // otherwise swallow the gesture) opens the menu.
                View.OnLongClickListener menuLongPress =
                        new View.OnLongClickListener() {
                            @Override
                            public boolean onLongClick(View v) {
                                onMessageLongPress(msg);
                                return true;
                            }
                        };
                bubble.setOnLongClickListener(menuLongPress);
                playArea.setOnLongClickListener(menuLongPress);
                noteIcon.setOnLongClickListener(menuLongPress);

                row.addView(bubble, Ui.wrapWrap());
                return row;
            }

            TextView bubble = new TextView(ChatActivity.this);
            String shown = msg.text;
            if (isWebAppMessage(msg)) {
                // never dump the raw HTML in the chat: a compact card instead
                shown = "[Web app] " + WebAppUtil.extractTitle(msg.text, "Web app")
                        + " - tap to open";
            } else if (isReadMessage(msg)) {
                // never dump raw JSON in the chat: a compact read card instead
                shown = ContentUtil.readCardText(msg.kind);
            }
            bubble.setText((selected ? "\u2611 " : selectionMode ? "\u2610 " : "") + shown);
            bubble.setTextSize(15f);
            bubble.setTextColor(Ui.INK);
            bubble.setPadding(Ui.dp(ChatActivity.this, 12), Ui.dp(ChatActivity.this, 9),
                    Ui.dp(ChatActivity.this, 12), Ui.dp(ChatActivity.this, 9));
            bubble.setBackground(Ui.pill(ChatActivity.this, bubbleBg, Ui.LINE, 14));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            row.addView(bubble, lp);
            // keep bubbles from stretching full width
            bubble.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.85));
            return row;
        }
    }
}
