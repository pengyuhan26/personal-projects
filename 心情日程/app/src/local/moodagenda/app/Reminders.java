package local.moodagenda.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.os.UserManager;
import org.json.JSONObject;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

final class Reminders {
    static final String EVENT_CHANNEL = "event";
    static final String RING_CHANNEL = "ring";
    static final String FIRE = "local.moodagenda.app.FIRE";
    static final String TIMER = "timer:";
    static final String EVENT = "event:";
    static final String ALARM = "alarm:";
    static final String NOTE = "note:";
    static final String SNOOZE = "snooze-";
    private static final String REGISTERED = "registered";
    private static final int IMMUTABLE_UPDATE = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
    private final Context context;
    private final Store store;
    private final AlarmManager manager;

    Reminders(Context context) {
        this.context = context;
        store = new Store(context);
        manager = context.getSystemService(AlarmManager.class);
    }

    boolean canSchedule() {
        return Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms();
    }

    JSONObject timer(String id) {
        return Store.get(store.timers, TIMER + id);
    }

    List<JSONObject> timers() {
        return Store.list(store.timers, TIMER);
    }

    boolean registered(JSONObject timer) {
        return canSchedule() && timer.optBoolean(REGISTERED);
    }

    static long occurrence(LocalDate date, String time) {
        return date.atTime(LocalTime.parse(time)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    static LocalDate nextAlarmDate(String time, String repeat, long now) {
        LocalDate day = LocalDate.now();
        while (occurrence(day, time) <= now || ("weekdays".equals(repeat) &&
                (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY))) {
            day = day.plusDays(1);
        }
        return day;
    }

    private static long nextTime(JSONObject timer, long now) {
        if (timer.has("absolute")) return timer.optLong("absolute");
        String time = timer.optString("time");
        String repeat = timer.optString("repeat", "once");
        LocalDate day = "once".equals(repeat) ? LocalDate.parse(timer.optString("date"))
                : nextAlarmDate(time, repeat, now);
        return occurrence(day, time) - timer.optInt("lead") * 60_000L;
    }

    boolean set(JSONObject timer) {
        long now = System.currentTimeMillis();
        long when = nextTime(timer, now);
        String id = timer.optString("id");
        long old = timer(id).optLong("when");
        Store.put(timer, "when", when);
        Store.put(timer, REGISTERED, false);
        if (!Store.save(store.timers, TIMER, timer)) return false;
        if (old != 0 && old != when) manager.cancel(delivery(id, old));
        schedule(timer, now);
        return true;
    }

    boolean cancel(String id) {
        long old = timer(id).optLong("when");
        if (!Store.remove(store.timers, TIMER, id)) return false;
        if (old != 0) manager.cancel(delivery(id, old));
        return true;
    }

    private PendingIntent delivery(String id, long when) {
        Intent intent = new Intent(context, ReminderReceiver.class).setAction(FIRE)
                .setData(Uri.fromParts("moodagenda", id + ":" + when, null))
                .putExtra("id", id).putExtra("when", when);
        return PendingIntent.getBroadcast(context, 0, intent, IMMUTABLE_UPDATE);
    }

    private void schedule(JSONObject timer, long now) {
        long when = timer.optLong("when");
        boolean registered = when > now && canSchedule() && register(timer, when);
        if (timer.optBoolean(REGISTERED) != registered) {
            Store.put(timer, REGISTERED, registered);
            Store.save(store.timers, TIMER, timer);
        }
    }

    private boolean register(JSONObject timer, long when) {
        String id = timer.optString("id");
        try {
            if ("ring".equals(timer.optString("mode"))) {
                manager.setAlarmClock(new AlarmManager.AlarmClockInfo(when, openApp(context, id, null)), delivery(id, when));
            } else {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, delivery(id, when));
            }
            return true;
        } catch (SecurityException revoked) {
            android.util.Log.w("MoodAgenda", "Exact alarm permission changed during scheduling", revoked);
            return false;
        }
    }

    void restore() {
        long now = System.currentTimeMillis();
        for (JSONObject timer : timers()) {
            if (nextTime(timer, now) <= now) {
                cancel(timer.optString("id"));
            } else {
                set(timer);
            }
        }
    }

    void rearmFuture() {
        long now = System.currentTimeMillis();
        for (JSONObject timer : timers()) {
            boolean overdueRepeat = timer.optLong("when") <= now && !"once".equals(timer.optString("repeat", "once"));
            if (overdueRepeat && !timer.optBoolean(REGISTERED)) {
                set(timer);
            } else if (timer.optLong("when") > now || !canSchedule()) {
                schedule(timer, now);
            }
        }
    }

    JSONObject take(String id, long when) {
        JSONObject timer = timer(id);
        if (!timer.has("id") || timer.optLong("when") != when) return null;
        String repeat = timer.optString("repeat", "once");
        if ("once".equals(repeat)) {
            if (!Store.remove(store.timers, TIMER, id)) return null;
        } else {
            if (!set(timer)) return null;
        }
        return timer;
    }

    boolean quickRing() {
        return set(Store.item("id", "test-" + Store.id(), "mode", "ring",
                "absolute", System.currentTimeMillis() + 120_000L));
    }

    boolean snooze(String id, String tone) {
        String source = source(id);
        return set(Store.item("id", SNOOZE + source, "mode", "ring",
                AlarmSounds.TIMER_FIELD, tone, "absolute", System.currentTimeMillis() + 300_000L));
    }

    private static String source(String id) {
        return id.startsWith(SNOOZE) ? id.substring(SNOOZE.length()) : id;
    }

    String title(String key) {
        String id = source(key);
        if (id.startsWith("test-")) return "测试闹钟";
        if (context.getSystemService(UserManager.class).isUserUnlocked()) {
            JSONObject event = Store.get(store.content, EVENT + id);
            JSONObject alarm = Store.get(store.content, ALARM + id);
            return event.optString("title", alarm.optString("title", "闹钟"));
        }
        return "闹钟";
    }

    void logDelivery(String mode) {
        store.timers.edit().putLong("lastTime", System.currentTimeMillis()).putString("lastMode", mode).apply();
    }

    static PendingIntent openApp(Context context, String id, String date) {
        Intent intent = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .setData(Uri.fromParts("moodagenda", "open-" + id, null));
        if (date != null) intent.putExtra("date", date);
        else intent.putExtra("today", true);
        return PendingIntent.getActivity(context, 0, intent, IMMUTABLE_UPDATE);
    }

    static void channels(Context context) {
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        NotificationChannel event = new NotificationChannel(EVENT_CHANNEL, "日程通知", NotificationManager.IMPORTANCE_HIGH);
        NotificationChannel ring = new NotificationChannel(RING_CHANNEL, "闹钟响铃界面", NotificationManager.IMPORTANCE_HIGH);
        ring.setSound(null, new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
        notifications.createNotificationChannel(event);
        notifications.createNotificationChannel(ring);
    }

    void notifyEvent(JSONObject timer) {
        channels(context);
        String id = timer.optString("id");
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        Notification notification = new Notification.Builder(context, EVENT_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_my_calendar)
                .setContentTitle(title(id)).setContentText("日程时间 " + timer.optString("time"))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(openApp(context, id, timer.optString("date")))
                .setAutoCancel(true).build();
        notifications.notify(id, 1, notification);
    }
}
