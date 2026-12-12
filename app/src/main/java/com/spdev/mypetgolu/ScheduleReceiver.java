package com.spdev.mypetgolu;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.util.Calendar;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Fires scheduled messages set through ScheduleStore. When an item's
 * alarm goes off, the message is written into the "Scheduled" agent chat
 * as an AI message (kind "scheduled") and shown as a notification with a
 * RemoteInput Reply action, so the user can answer without opening the
 * app. A reply is saved to the chat and to memory, and Golu answers with
 * a short acknowledgement (Gemini when an API key is set, a canned line
 * otherwise) as a follow-up notification.
 *
 * Everything here is best-effort background work: every path catches its
 * own exceptions and must never crash the app.
 *
 * Manifest (registered by the parent): this receiver, exported=false,
 * no intent-filter needed - alarms and the reply action address it by
 * explicit component.
 */
public class ScheduleReceiver extends BroadcastReceiver {

    /** Alarm fired for a scheduled item (extra: {@link #EXTRA_ID}). */
    public static final String ACTION_FIRE =
            "com.spdev.mypetgolu.ACTION_SCHEDULE_FIRE";
    /** User typed a reply in the notification (RemoteInput). */
    public static final String ACTION_REPLY =
            "com.spdev.mypetgolu.ACTION_SCHEDULE_REPLY";

    public static final String EXTRA_ID = "schedule_id";
    public static final String EXTRA_TEXT = "schedule_text";
    public static final String EXTRA_CHAT_ID = "schedule_chat_id";

    private static final String KEY_REPLY = "schedule_reply_text";
    private static final String CHANNEL_SCHEDULE = "golu_schedule";
    private static final String CHANNEL_MESSAGES = "golu_messages";

    private static final String FALLBACK_ACK =
            "ठीक है, memory में save कर लेता हूँ।";

    /** How long to wait for Gemini before using the canned ack. */
    private static final long ACK_TIMEOUT_MILLIS = 25000L;

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (context == null || intent == null) return;
            Context app = context.getApplicationContext();
            if (ACTION_REPLY.equals(intent.getAction())) {
                handleReply(app, intent);
            } else {
                handleFire(app, intent);
            }
        } catch (Exception ignored) {
            // never crash from a background alarm/reply
        }
    }

    // ------------------------------------------------------------------ fire

    private void handleFire(Context c, Intent intent) {
        long id = intent.getLongExtra(EXTRA_ID, 0L);
        ScheduleStore.Item item = id != 0 ? ScheduleStore.consume(c, id) : null;

        String text;
        String chatTitle = "Scheduled";
        long trigger = System.currentTimeMillis();
        if (item != null) {
            text = item.text;
            trigger = item.trigger;
            if (item.chatTitle != null && !item.chatTitle.trim().isEmpty()) {
                chatTitle = item.chatTitle.trim();
            }
        } else {
            // item already consumed/cancelled: only fire if the intent
            // itself carries the text (defensive; alarms normally don't)
            text = intent.getStringExtra(EXTRA_TEXT);
            if (text == null || text.trim().isEmpty()) return;
        }

        String message = composeMessage(text.trim(), trigger);
        long chatId = saveToChat(c, chatTitle, AppDb.ROLE_AI, message, "scheduled");

        String title = Prefs.getBuddyName(c);
        showScheduleNotification(c, notificationId(id), title, message,
                id, text.trim(), chatId);
    }

    /**
     * "भाई! 5 बज गए हैं, RRB form — आपने इसी समय याद दिलाने को बोला था।"
     * A reminder text that is already a question is kept as the question.
     */
    private static String composeMessage(String text, long triggerMillis) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(triggerMillis);
        int hour = cal.get(Calendar.HOUR);
        if (hour == 0) hour = 12;
        int minute = cal.get(Calendar.MINUTE);
        String timePhrase = minute == 0
                ? hour + " बज गए हैं"
                : hour + ":" + (minute < 10 ? "0" : "") + minute + " हो गए हैं";
        if (text.endsWith("?") || text.endsWith("？")) {
            return "भाई! " + timePhrase + "। " + text
                    + " आपने इसी समय याद दिलाने को बोला था।";
        }
        return "भाई! " + timePhrase + ", " + text
                + " — आपने इसी समय याद दिलाने को बोला था।";
    }

    // ----------------------------------------------------------------- reply

    private void handleReply(final Context c, Intent intent) {
        String reply = null;
        try {
            Bundle results = RemoteInput.getResultsFromIntent(intent);
            if (results != null) {
                CharSequence cs = results.getCharSequence(KEY_REPLY);
                if (cs != null) reply = cs.toString().trim();
            }
        } catch (Exception ignored) {
        }
        final long id = intent.getLongExtra(EXTRA_ID, 0L);
        final String reminderText = intent.getStringExtra(EXTRA_TEXT);
        final long chatId = intent.getLongExtra(EXTRA_CHAT_ID, 0L);
        final int notifId = notificationId(id);

        if (reply == null || reply.isEmpty()) {
            // empty reply: quietly re-post so the notification does not
            // sit there with a stuck spinner
            cancelNotification(c, notifId);
            return;
        }
        final String replyText = reply;
        final PendingResult pending = goAsync();
        final AtomicBoolean finished = new AtomicBoolean(false);

        // Save the reply to the chat + memory straight away, off the
        // main thread; the ack below is what the user waits to see.
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (chatId > 0) {
                        AppDb db = new AppDb(c);
                        db.addMessage(chatId, AppDb.ROLE_USER, replyText,
                                "scheduled_reply");
                    }
                    AppDb db = new AppDb(c);
                    String fact = "User ne scheduled reminder"
                            + (reminderText == null || reminderText.trim().isEmpty()
                                    ? "" : " (" + reminderText.trim() + ")")
                            + " par jawab diya: " + replyText;
                    if (!db.hasMemory(fact)) db.addMemory(fact);
                } catch (Exception ignored) {
                }
            }
        }).start();

        final Runnable finishWithFallback = new Runnable() {
            @Override
            public void run() {
                finishReply(c, pending, finished, notifId, id, reminderText,
                        chatId, FALLBACK_ACK);
            }
        };

        if (!Prefs.hasApiKey(c)) {
            finishWithFallback.run();
            return;
        }

        final Handler main = new Handler(Looper.getMainLooper());
        final Runnable timeout = new Runnable() {
            @Override
            public void run() {
                finishWithFallback.run();
            }
        };
        main.postDelayed(timeout, ACK_TIMEOUT_MILLIS);

        try {
            String buddy = Prefs.getBuddyName(c);
            String system = "You are " + buddy + ", the user's friendly study buddy. "
                    + "The user just replied to a scheduled reminder notification. "
                    + "Answer with ONE short, warm acknowledgement (1-2 lines) in the "
                    + "same language/script the user used (Hindi/Hinglish/English). "
                    + "If they confirmed something is done, congratulate briefly. "
                    + "No lists, no questions unless truly needed.";
            String prompt = "Reminder tha: "
                    + (reminderText == null ? "" : reminderText)
                    + "\nUser ka jawab: " + replyText;
            GeminiClient.generateSimple(Prefs.getTaskApiKey(c, Prefs.TASK_CHATS), Prefs.getTaskModel(c, Prefs.TASK_CHATS),
                    system, prompt, false, new GeminiClient.Callback() {
                        @Override
                        public void onOk(String text) {
                            main.removeCallbacks(timeout);
                            String ack = text == null ? "" : text.trim();
                            if (ack.isEmpty()) ack = FALLBACK_ACK;
                            if (ack.length() > 500) ack = ack.substring(0, 500).trim();
                            finishReply(c, pending, finished, notifId, id,
                                    reminderText, chatId, ack);
                        }

                        @Override
                        public void onError(String message) {
                            main.removeCallbacks(timeout);
                            finishWithFallback.run();
                        }
                    });
        } catch (Exception e) {
            main.removeCallbacks(timeout);
            finishWithFallback.run();
        }
    }

    /** Posts the acknowledgement once, saves it to the chat, ends goAsync. */
    private void finishReply(final Context c, PendingResult pending,
                             AtomicBoolean finished, int notifId, long id,
                             final String reminderText, final long chatId,
                             final String ack) {
        if (!finished.compareAndSet(false, true)) return;
        try {
            if (chatId > 0) {
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            new AppDb(c).addMessage(chatId, AppDb.ROLE_AI, ack,
                                    "scheduled");
                        } catch (Exception ignored) {
                        }
                    }
                }).start();
            }
            // follow-up notification replaces the reminder one, reply
            // action included again so the conversation can continue
            showScheduleNotification(c, notifId, Prefs.getBuddyName(c), ack,
                    id, reminderText, chatId);
        } catch (Exception ignored) {
        } finally {
            try {
                if (pending != null) pending.finish();
            } catch (Exception ignored) {
            }
        }
    }

    // ------------------------------------------------------------------ chat

    /**
     * Writes a message into the agent chat titled {@code chatTitle}
     * ("Scheduled" by default), creating that chat when needed. Returns
     * the chat id, or 0 when the write failed. Note
     * getOrCreateSingleChat(CHAT_AGENT, ...) is NOT used: it returns the
     * first agent chat whatever its title, which would drop scheduled
     * messages into an unrelated conversation.
     */
    private static long saveToChat(Context c, String chatTitle, String role,
                                   String text, String kind) {
        try {
            AppDb db = new AppDb(c);
            AppDb.Chat chat = null;
            for (AppDb.Chat candidate : db.listChats(AppDb.CHAT_AGENT)) {
                if (candidate.title != null
                        && candidate.title.equalsIgnoreCase(chatTitle)) {
                    chat = candidate;
                    break;
                }
            }
            long chatId;
            if (chat != null) {
                chatId = chat.id;
            } else {
                chatId = db.createChat(chatTitle, AppDb.CHAT_AGENT,
                        Prefs.getTaskModel(c, Prefs.TASK_CHATS), 0);
            }
            if (chatId > 0) db.addMessage(chatId, role, text, kind);
            return chatId;
        } catch (Exception e) {
            return 0L;
        }
    }

    // ---------------------------------------------------------- notifications

    private static int notificationId(long itemId) {
        if (itemId == 0) return 7200;
        return 7200 + (int) ((itemId & 0x7fffffffL) % 100000L);
    }

    /** Scheduled-message notification with a RemoteInput Reply action. */
    private static void showScheduleNotification(Context c, int notifId,
                                                 String title, String text,
                                                 long itemId, String reminderText,
                                                 long chatId) {
        try {
            if (!canPostNotifications(c)) return;
            NotificationManager nm = (NotificationManager)
                    c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            ensureChannel(c, nm, CHANNEL_SCHEDULE, "Scheduled messages",
                    "Messages Golu sends at a time you asked for");

            Notification.Builder builder = builder(c, CHANNEL_SCHEDULE);
            builder.setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentIntent(openChatsIntent(c, notifId))
                    .setAutoCancel(true);

            // Reply action (RemoteInput needs a mutable PendingIntent
            // from API 31 so the system can fill in the typed text)
            Intent replyIntent = new Intent(c, ScheduleReceiver.class);
            replyIntent.setAction(ACTION_REPLY);
            replyIntent.setData(Uri.parse("golu-schedule://reply/" + itemId));
            replyIntent.putExtra(EXTRA_ID, itemId);
            replyIntent.putExtra(EXTRA_TEXT, reminderText);
            replyIntent.putExtra(EXTRA_CHAT_ID, chatId);
            int replyFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) {
                replyFlags |= PendingIntent.FLAG_MUTABLE;
            }
            PendingIntent replyPi = PendingIntent.getBroadcast(
                    c, notifId, replyIntent, replyFlags);
            RemoteInput remoteInput = new RemoteInput.Builder(KEY_REPLY)
                    .setLabel("Reply")
                    .build();
            Notification.Action replyAction = new Notification.Action.Builder(
                    android.R.drawable.ic_menu_send, "Reply", replyPi)
                    .addRemoteInput(remoteInput)
                    .build();
            builder.addAction(replyAction);

            nm.notify(notifId, builder.build());
        } catch (Exception ignored) {
        }
    }

    /**
     * Plain AI-reply notification for other code (channel
     * "golu_messages", tap opens the chat list). Suppressed while the
     * user is already on a Chats/Chat/Talk screen, since they can see
     * the reply there.
     */
    public static void showMessageNotification(Context c, String title, String text) {
        try {
            if (c == null || text == null || text.trim().isEmpty()) return;
            if (AppState.isForeground("chats", "chat", "talk", "conversation")) {
                return;
            }
            Context app = c.getApplicationContext();
            if (!canPostNotifications(app)) return;
            NotificationManager nm = (NotificationManager)
                    app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            ensureChannel(app, nm, CHANNEL_MESSAGES, "Golu messages",
                    "Replies from Golu");
            int notifId = 7250;
            Notification.Builder builder = builder(app, CHANNEL_MESSAGES);
            builder.setContentTitle(title == null || title.trim().isEmpty()
                            ? Prefs.getBuddyName(app) : title.trim())
                    .setContentText(text.trim())
                    .setStyle(new Notification.BigTextStyle().bigText(text.trim()))
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentIntent(openChatsIntent(app, notifId))
                    .setAutoCancel(true);
            nm.notify(notifId, builder.build());
        } catch (Exception ignored) {
        }
    }

    private static void cancelNotification(Context c, int notifId) {
        try {
            NotificationManager nm = (NotificationManager)
                    c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(notifId);
        } catch (Exception ignored) {
        }
    }

    private static PendingIntent openChatsIntent(Context c, int requestCode) {
        Intent open = new Intent(c, ChatListActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(c, requestCode, open, flags);
    }

    private static Notification.Builder builder(Context c, String channelId) {
        if (Build.VERSION.SDK_INT >= 26) {
            return new Notification.Builder(c, channelId);
        }
        return new Notification.Builder(c);
    }

    private static void ensureChannel(Context c, NotificationManager nm,
                                      String id, String name, String description) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    id, name, NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription(description);
            nm.createNotificationChannel(channel);
        }
    }

    /** POST_NOTIFICATIONS is a runtime permission from API 33. */
    private static boolean canPostNotifications(Context c) {
        if (Build.VERSION.SDK_INT < 33) return true;
        try {
            return c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }
}
