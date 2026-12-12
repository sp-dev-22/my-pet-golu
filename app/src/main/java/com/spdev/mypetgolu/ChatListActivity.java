package com.spdev.mypetgolu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * List of AI-agent chats. Tap a chat to open it, long-press to rename or
 * delete it, "+ New" to start a fresh chat (title, then model, then skill).
 */
public class ChatListActivity extends Activity {

    private AppDb db;
    private List<AppDb.Chat> chats;
    private ListView listView;
    private ChatAdapter adapter;
    private EditText searchBox;
    private JarvisLogoView avatar;
    private TextView greetingView;
    private boolean destroyed = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Night mode: must run before super.onCreate (see Ui.applyTheme).
        Ui.applyTheme(this);
        super.onCreate(savedInstanceState);
        db = new AppDb(this);
        // seed the built-in skills once, off the UI thread (the v0.6.0/v0.7.0/
        // v0.8.0 flags re-run seeding once on existing installs for the new
        // skills and prompt updates; the v0.9.4 flag removes the built-in
        // SP Ai Agent web app from the Library once; the v0.9.2 flag
        // refreshes the built-in prompts - see MainActivity)
        if (!Prefs.isSkillsSeeded(this) || !Prefs.isSkillsSeededV60(this)
                || !Prefs.isSkillsSeededV70(this) || !Prefs.isSkillsSeededV80(this)
                || !Prefs.isSpAiAgentRemovedV94(this) || !Prefs.isSkillsSeededV92(this)) {
            final AppDb seedDb = db;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    Skills.seed(seedDb);
                    Prefs.setSkillsSeeded(ChatListActivity.this);
                    Prefs.setSkillsSeededV60(ChatListActivity.this);
                    Prefs.setSkillsSeededV70(ChatListActivity.this);
                    Prefs.setSkillsSeededV80(ChatListActivity.this);
                    Prefs.setSkillsSeededV92(ChatListActivity.this);
                    BuiltinWebApps.removeSpAiAgent(ChatListActivity.this);
                }
            }).start();
        }

        LinearLayout root = Ui.column(this);

        // v0.11.1: Jarvis logo strip at the very top, full width,
        // logo centred in the top-10% strip, waves full width -
        // same placement contract as Talk/Play/Live/Chat.
        avatar = new JarvisLogoView(this);
        root.addView(avatar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                JarvisLogoView.stripHeightPx(this)));

        LinearLayout bar = Ui.topBar(this, "Chats");
        TextView newBtn = new TextView(this);
        newBtn.setText("+ New");
        newBtn.setTextSize(13f);
        newBtn.setTypeface(Typeface.DEFAULT_BOLD);
        newBtn.setTextColor(Ui.ON_ACCENT);
        newBtn.setPadding(Ui.dp(this, 12), Ui.dp(this, 7), Ui.dp(this, 12), Ui.dp(this, 7));
        newBtn.setBackground(Ui.pill(this, Ui.ACCENT, 0, 12));
        newBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onNewChat();
            }
        });
        bar.addView(newBtn, Ui.wrapWrap());
        root.addView(bar, Ui.matchWrap());

        // Greeting below the header (the logo strip above is its
        // own full-width row, so nothing overlaps it).
        greetingView = new TextView(this);
        greetingView.setTextSize(15f);
        greetingView.setTypeface(Typeface.DEFAULT_BOLD);
        greetingView.setTextColor(Ui.INK);
        greetingView.setGravity(Gravity.CENTER);
        greetingView.setPadding(Ui.dp(this, 16), Ui.dp(this, 8),
                Ui.dp(this, 16), Ui.dp(this, 2));
        root.addView(greetingView, Ui.matchWrap());

        // search field
        searchBox = Ui.searchBox(this);
        LinearLayout.LayoutParams sbLp = Ui.matchWrap();
        sbLp.leftMargin = Ui.dp(this, 10);
        sbLp.rightMargin = Ui.dp(this, 10);
        sbLp.topMargin = Ui.dp(this, 8);
        sbLp.bottomMargin = Ui.dp(this, 2);
        searchBox.setLayoutParams(sbLp);
        root.addView(searchBox);
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                refresh();
            }
        });

        listView = new ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        TextView emptyView = Ui.empty(this,
                "No chats yet.\nTap + New to start chatting with "
                        + Prefs.getBuddyName(this) + "!");
        emptyView.setGravity(Gravity.CENTER);
        listView.setEmptyView(emptyView);
        // v0.11.1: list + empty view share one weighted frame, so
        // the empty state centres in the remaining space instead of
        // collapsing it (see ChatActivity).
        FrameLayout listFrame = new FrameLayout(this);
        listFrame.addView(listView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        listFrame.addView(emptyView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(listFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);

        adapter = new ChatAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                AppDb.Chat chat = chats.get(position);
                Intent i = new Intent(ChatListActivity.this, ChatActivity.class);
                i.putExtra("chat_id", chat.id);
                startActivity(i);
            }
        });
        listView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                onChatLongPress(chats.get(position));
                return true;
            }
        });

        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (avatar != null) {
            avatar.onResume();
            avatar.refreshFromPrefs();
        }
        if (greetingView != null) {
            greetingView.setText("Namaste! Main " + Prefs.getBuddyName(this)
                    + " hoon.\nKis topic par baat karein?");
        }
        refresh();
    }

    @Override
    protected void onPause() {
        if (avatar != null) avatar.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    private void refresh() {
        final String query = searchBox == null ? null : searchBox.getText().toString().trim();
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<AppDb.Chat> loaded = db.listChats(AppDb.CHAT_AGENT);
                if (query != null && !query.isEmpty()) {
                    String q = query.toLowerCase();
                    List<AppDb.Chat> filtered = new ArrayList<>();
                    for (AppDb.Chat c : loaded) {
                        if (c.title != null && c.title.toLowerCase().contains(q)) {
                            filtered.add(c);
                        }
                    }
                    loaded = filtered;
                }
                final List<AppDb.Chat> result = loaded;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (destroyed) return;
                        chats = result;
                        adapter.notifyDataSetChanged();
                    }
                });
            }
        }).start();
    }

    private void onNewChat() {
        Ui.input(this, "New chat", "Chat title, e.g. Science revision", "", new Ui.InputCallback() {
            @Override
            public void onInput(final String title) {
                if (title == null || title.isEmpty()) {
                    Ui.toast(ChatListActivity.this, "Please give the chat a title");
                    return;
                }
                pickModelThenSkill(title);
            }
        });
    }

    private void pickModelThenSkill(final String title) {
        final List<String> models = Prefs.getSavedModels(this);
        String[] items = models.toArray(new String[models.size()]);
        int checked = models.indexOf(Prefs.getTaskModel(this, Prefs.TASK_CHATS));
        if (checked < 0) checked = 0;
        Ui.singleChoice(this, "Pick a model", items, checked, new Ui.ChoiceCallback() {
            @Override
            public void onChoice(int index) {
                pickSkillThenCreate(title, models.get(index));
            }
        });
    }

    private void pickSkillThenCreate(final String title, final String model) {
        final List<AppDb.Skill> skills = db.listSkills();
        if (skills.isEmpty()) {
            // seeding may still be running on the background thread
            Skills.seed(db);
            skills.addAll(db.listSkills());
        }
        String[] items = new String[skills.size()];
        boolean[] checked = new boolean[skills.size()];
        for (int i = 0; i < skills.size(); i++) {
            items[i] = skills.get(i).name;
            checked[i] = Skills.NAME_DEFAULT.equals(skills.get(i).name);
        }
        Ui.multiChoice(this, "Pick skills", items, checked, new Ui.MultiChoiceCallback() {
            @Override
            public void onPicked(boolean[] picked) {
                List<Long> ids = new ArrayList<>();
                for (int i = 0; i < skills.size(); i++) {
                    if (picked[i]) ids.add(skills.get(i).id);
                }
                if (ids.isEmpty()) {
                    AppDb.Skill def = db.getSkillByName(Skills.NAME_DEFAULT);
                    if (def != null) ids.add(def.id);
                }
                long id = db.createChat(title, AppDb.CHAT_AGENT, model, ids);
                Intent i = new Intent(ChatListActivity.this, ChatActivity.class);
                i.putExtra("chat_id", id);
                startActivity(i);
            }
        });
    }

    private void onChatLongPress(final AppDb.Chat chat) {
        new AlertDialog.Builder(this)
                .setTitle(chat.title)
                .setItems(new String[]{"Rename", "Delete"}, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            Ui.input(ChatListActivity.this, "Rename chat", "New title",
                                    chat.title, new Ui.InputCallback() {
                                        @Override
                                        public void onInput(String text) {
                                            if (text == null || text.isEmpty()) return;
                                            db.updateChatTitle(chat.id, text);
                                            refresh();
                                        }
                                    });
                        } else {
                            Ui.confirm(ChatListActivity.this, "Delete chat?",
                                    "This deletes the chat and its messages. "
                                            + "Library items saved from it will stay.",
                                    new Ui.ConfirmCallback() {
                                        @Override
                                        public void onYes() {
                                            db.deleteChat(chat.id);
                                            refresh();
                                        }
                                    });
                        }
                    }
                })
                .show();
    }

    private static String fmt(long t) {
        return new SimpleDateFormat("dd MMM yyyy", Locale.US).format(new Date(t));
    }

    private class ChatAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return chats == null ? 0 : chats.size();
        }

        @Override
        public Object getItem(int position) {
            return chats.get(position);
        }

        @Override
        public long getItemId(int position) {
            return chats.get(position).id;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            AppDb.Chat chat = chats.get(position);
            LinearLayout outer = new LinearLayout(ChatListActivity.this);
            outer.setOrientation(LinearLayout.VERTICAL);
            outer.setPadding(0, 0, 0, Ui.dp(ChatListActivity.this, 8));

            LinearLayout card = Ui.card(ChatListActivity.this);
            TextView title = new TextView(ChatListActivity.this);
            title.setText(chat.title);
            title.setTextSize(16f);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setTextColor(Ui.INK);
            card.addView(title, Ui.matchWrap());

            TextView sub = new TextView(ChatListActivity.this);
            String model = chat.model == null ? "" : chat.model;
            sub.setText(model + "  •  " + fmt(chat.updated));
            sub.setTextSize(12f);
            sub.setTextColor(Ui.MUTED);
            card.addView(sub, Ui.matchWrap());

            outer.addView(card, Ui.matchWrap());
            return outer;
        }
    }
}
