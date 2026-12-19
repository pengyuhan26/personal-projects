package local.moodagenda.app;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import org.json.JSONObject;

final class AlarmSchedule {
    static final String[] OPTIONS = {"once", "daily", "weekdays"};
    static final String[] LABELS = {"仅一次", "每天", "周一至周五"};
    static final String DATE = "alarmDate";

    static int repeatIndex(String repeat) {
        for (int i = 0; i < OPTIONS.length; i++) if (OPTIONS[i].equals(repeat)) return i;
        return 0;
    }

    static LocalDate specificDate(JSONObject alarm) {
        try {
            return LocalDate.parse(alarm.optString(DATE));
        } catch (DateTimeParseException missing) {
            return null;
        }
    }

    static LocalDate nextDate(String time, String repeat, LocalDate explicit, long now) {
        if (OPTIONS[0].equals(repeat) && explicit != null) return explicit;
        return Reminders.nextAlarmDate(time, repeat, now);
    }

    static boolean schedule(Reminders reminders, JSONObject alarm) {
        String time = alarm.optString("time");
        String repeat = OPTIONS[repeatIndex(alarm.optString("repeat"))];
        long now = System.currentTimeMillis();
        LocalDate day = nextDate(time, repeat, specificDate(alarm), now);
        if (Reminders.occurrence(day, time) <= now) return false;
        return reminders.set(Store.item("id", alarm.optString("id"), "mode", "ring",
                "time", time, "repeat", repeat, "date", day.toString(),
                AlarmSounds.TIMER_FIELD, alarm.optString(AlarmSounds.TIMER_FIELD)));
    }
}
