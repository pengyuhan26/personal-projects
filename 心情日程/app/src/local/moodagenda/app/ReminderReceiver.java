package local.moodagenda.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import org.json.JSONObject;

public final class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Reminders reminders = new Reminders(context);
        if (!Reminders.FIRE.equals(intent.getAction())) {
            reminders.restore();
            return;
        }
        String id = intent.getStringExtra("id");
        if (id == null) return;
        JSONObject timer = reminders.take(id, intent.getLongExtra("when", 0));
        if (timer == null) return;
        if ("ring".equals(timer.optString("mode"))) {
            context.startForegroundService(new Intent(context, RingService.class).putExtra("id", id)
                    .putExtra(AlarmSounds.TIMER_FIELD, timer.optString(AlarmSounds.TIMER_FIELD)));
        } else {
            reminders.logDelivery("日程提醒已触发");
            reminders.notifyEvent(timer);
        }
    }
}
