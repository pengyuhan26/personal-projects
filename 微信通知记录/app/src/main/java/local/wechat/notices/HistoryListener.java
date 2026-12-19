package local.wechat.notices;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.LruCache;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

public class HistoryListener extends NotificationListenerService {
    static volatile boolean connected;
    private static Runnable changeListener;
    private final LruCache<String, List<UUID>> lineSnapshots = new LruCache<>(64);

    @Override public void onNotificationRemoved(StatusBarNotification posted) {
        if (posted != null && "com.tencent.mm".equals(posted.getPackageName()))
            HistoryStore.run(() -> lineSnapshots.remove(posted.getKey()));
    }

    static void observe(Runnable callback) {
        changeListener = callback;
    }

    static void changed() {
        HistoryStore.ui.removeCallbacks(refresh);
        HistoryStore.ui.postDelayed(refresh,80);
    }
    private static final Runnable refresh = () -> {
        if (changeListener != null) changeListener.run();
    };
    private void clean() {
        HistoryStore.run(() -> { if (HistoryStore.get(this).cleanAndSchedule()) changed(); });
    }

    static boolean authorized(Context context) {
        ComponentName name = new ComponentName(context, HistoryListener.class);
        if (Build.VERSION.SDK_INT >= 27)
            return context.getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(name);
        String list = Settings.Secure.getString(context.getContentResolver(), "enabled_notification_listeners");
        if (list != null)
            for (String item : list.split(":"))
                if (name.equals(ComponentName.unflattenFromString(item))) return true;
        return false;
    }

    private void setConnection(boolean state) {
        if (connected != state) ListenerStatus.connection(this, state, System.currentTimeMillis());
        connected = state;
        if (state) ListenerReconnect.cancel();
        BackgroundMode.connectionChanged();
        changed();
    }

    @Override public void onListenerConnected() {
        setConnection(true);
        clean();
    }

    @Override public void onListenerDisconnected() {
        setConnection(false);
        ListenerReconnect.start(this);
    }

    @Override public void onDestroy() {
        if (connected) setConnection(false);
        super.onDestroy();
    }

    private static String value(CharSequence text) {
        return text == null ? "" : text.toString().trim();
    }

    private static String scope(StatusBarNotification posted, String chat) {
        Notification notice = posted.getNotification();
        if ((notice.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return "";
        String id = Build.VERSION.SDK_INT >= 26 ? value(notice.getShortcutId()) : "";
        String profile = posted.getUser().toString();
        if (!id.isEmpty()) return profile + "/id/" + id;
        if (chat.isEmpty() || RecallPolicy.isNotice(chat, "", "")) return "";
        return profile + "/name/" + chat;
    }

    @Override public void onNotificationPosted(StatusBarNotification posted) {
        if (posted == null || !"com.tencent.mm".equals(posted.getPackageName())) return;
        long now = System.currentTimeMillis();
        HistoryStore.run(() -> record(posted,now));
    }
    private void record(StatusBarNotification posted,long now) {
        ListenerStatus.times(this).edit().putLong(ListenerStatus.RECEIVED, now).apply();
        Notification notice = posted.getNotification();
        Bundle extras = notice.extras;
        if (extras == null) {
            changed();
            return;
        }
        String title = value(extras.getCharSequence(Notification.EXTRA_TITLE));
        String conversation = value(extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
        boolean group = extras.getBoolean("android.isGroupConversation");
        HistoryStore store = HistoryStore.get(this);
        String directTitle = group || !conversation.isEmpty() ? "" : ConversationName.normalize(title);
        String lastSender = "";
        List<Parcelable> messages = new ArrayList<>();
        Parcelable[] older = extras.getParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES);
        Parcelable[] current = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (older != null) messages.addAll(Arrays.asList(older));
        if (current != null) messages.addAll(Arrays.asList(current));
        boolean hasMessages = false;
        boolean hasStructuredRecall = false;
        boolean inserted = false;
        android.database.sqlite.SQLiteDatabase db = store.getWritableDatabase();
        List<UUID> nextLines = null;
        db.beginTransaction();
        try {
            Map<List<String>, Integer> occurrences = new HashMap<>();
            for (int i = 0; i < messages.size(); i++) {
                if (older != null && i == older.length) occurrences.clear();
                Parcelable item = messages.get(i);
                if (!(item instanceof Bundle)) continue;
                Bundle message = (Bundle) item;
                String body = value(message.getCharSequence("text"));
                if (body.isEmpty()) continue;
                boolean historic = older != null && i < older.length;
                if (!historic) hasMessages = true;
                String sender = value(message.getCharSequence("sender"));
                if (sender.isEmpty() && android.os.Build.VERSION.SDK_INT >= 28) {
                    Parcelable person = message.getParcelable("sender_person");
                    if (person instanceof android.app.Person)
                        sender = value(((android.app.Person) person).getName());
                }
                long stamp = message.getLong("time");
                if (historic && store.temporaryMode() && (stamp <= 0 || stamp < now - RecallPolicy.WINDOW)) continue;
                // Expanded notifications can repeat older, already expired message bodies.
                boolean recalled = RecallPolicy.isNotice(body, sender, directTitle);
                if (i == messages.size() - 1 && hasMessages) {
                    hasStructuredRecall = recalled;
                    lastSender = sender;
                }
                if (store.temporaryMode() && stamp > 0 && stamp < now - RecallPolicy.WINDOW
                        && (i < messages.size() - 1 || posted.getPostTime() > stamp + RecallPolicy.WINDOW))
                    continue;
                String heading = conversation.isEmpty() ? title : conversation;
                if (!sender.isEmpty() && !sender.equals(heading))
                    heading = heading.isEmpty() ? sender : heading + " · " + sender;
                String chat = ConversationName.forMessage(conversation, title, sender, group);
                long messageTime = stamp > 0 ? stamp : posted.getPostTime();
                List<String> identity = Arrays.asList(chat,sender,body,Long.toString(messageTime));
                Integer previous = occurrences.get(identity);
                int count = previous == null ? 1 : previous + 1;
                occurrences.put(identity, count);
                String source = count == 1 ? posted.getKey() : posted.getKey() + "/copy/" + count;
                inserted |= store.add(source, messageTime,
                        heading, body, chat, sender, scope(posted, chat), recalled, historic && stamp > 0 ? Math.min(now, stamp) : now);
            }
            String preview = value(extras.getCharSequence(Notification.EXTRA_TEXT));
            // A separate preview may describe an event after the last structured message.
            boolean previewRecall = RecallPolicy.isNotice(preview, "", directTitle)
                    || RecallPolicy.isNotice(preview, lastSender, directTitle);
            if (!hasMessages || (!hasStructuredRecall && previewRecall)) {
                String body = value(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
                List<String> lines = NoticeLines.read(extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES));
                String chat = ConversationName.forMessage(conversation, title, "", group);
                if (!lines.isEmpty()) {
                    List<UUID> ids = new ArrayList<>();
                    for (String line : lines)
                        ids.add(UUID.nameUUIDFromBytes((chat + "\n" + line).getBytes(StandardCharsets.UTF_8)));
                    List<UUID> before = lineSnapshots.get(posted.getKey());
                    int skip = NoticeLines.overlap(before == null ? Collections.emptyList() : before, ids);
                    for (int i = skip; i < lines.size(); i++) {
                        String line = lines.get(i);
                        // The line index distinguishes identical messages in the same snapshot.
                        inserted |= store.add(posted.getKey() + "/line/" + i, posted.getPostTime(),
                                title, line, chat, "", scope(posted, chat),
                                RecallPolicy.isNotice(line, "", directTitle), now);
                    }
                    nextLines = ids;
                }
                if (body.isEmpty() || previewRecall) body = preview;
                if (body.isEmpty()) body = value(notice.tickerText);
                if ((!body.isEmpty() || !title.isEmpty()) && (lines.isEmpty()
                        || (!body.isEmpty() && !lines.contains(body) && !body.equals(android.text.TextUtils.join("\n", lines))))) {
                    boolean recall = previewRecall || RecallPolicy.isNotice(body, lastSender, directTitle)
                            || (body.isEmpty() && RecallPolicy.isNotice(title, "", ""));
                    inserted |= store.add(posted.getKey(), posted.getPostTime(), title, body,
                            chat, "", scope(posted, chat), recall, now);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        if (nextLines != null) lineSnapshots.put(posted.getKey(), nextLines);
        else lineSnapshots.remove(posted.getKey());
        HistoryStore.failed=false;
        if (inserted) ListenerStatus.times(this).edit().putLong(ListenerStatus.SAVED, now).apply();
        boolean expired = store.cleanAndSchedule();
        if (inserted || expired) changed();
    }
}
