package local.moodagenda.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import java.util.LinkedHashMap;
import java.util.Map;

public final class RingService extends Service {
    static final String STOP = "stop";
    static final String LATER = "later";
    static final String CHANGED = "local.moodagenda.app.RING_CHANGED";
    private static final int NOTIFICATION = 20;
    private static final long MAX_RING_MS = 180_000L;
    private static String active;
    private final Map<String, String> waiting = new LinkedHashMap<>();
    private String alarmTone;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> finishAlarm(false);
    private MediaPlayer player;
    private ToneGenerator fallback;
    private PowerManager.WakeLock fallbackWakeLock;
    private final Runnable playTone = new Runnable() {
        @Override
        public void run() {
            if (fallback == null) return;
            fallback.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 800);
            handler.postDelayed(this, 1_400);
        }
    };

    static String active() {
        return active;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String id = intent.getStringExtra("id");
        if (id == null) {
            if (active == null) stopSelf();
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (STOP.equals(action) || LATER.equals(action)) {
            if (id.equals(active)) finishAlarm(LATER.equals(action));
            else if (active == null) stopSelf();
        } else if (active == null) {
            begin(id, intent.getStringExtra(AlarmSounds.TIMER_FIELD));
        } else if (!id.equals(active)) {
            waiting.putIfAbsent(id, intent.getStringExtra(AlarmSounds.TIMER_FIELD));
        }
        return START_NOT_STICKY;
    }

    private void begin(String id, String tone) {
        active = id;
        alarmTone = tone;
        Reminders reminders = new Reminders(this);
        Reminders.channels(this);
        PendingIntent ringUi = PendingIntent.getActivity(this, 0, new Intent(this, RingActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder notification = new Notification.Builder(this, Reminders.RING_CHANNEL)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(reminders.title(id)).setContentText("闹钟正在响铃")
                .setCategory(Notification.CATEGORY_ALARM).setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(ringUi)
                .addAction(new Notification.Action.Builder(null, "关闭", command(STOP, id)).build())
                .addAction(new Notification.Action.Builder(null, "5 分钟后再响", command(LATER, id)).build());
        if (Build.VERSION.SDK_INT >= 31) {
            notification.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        if (Build.VERSION.SDK_INT < 34 || getSystemService(NotificationManager.class).canUseFullScreenIntent()) {
            notification.setFullScreenIntent(ringUi, true);
        }
        startForeground(NOTIFICATION, notification.build());
        play(AlarmSounds.resolve(this, tone));
        handler.postDelayed(timeout, MAX_RING_MS);
        publish();
    }

    private PendingIntent command(String action, String id) {
        Intent intent = new Intent(this, RingService.class).setAction(action)
                .setData(Uri.fromParts("moodagenda", id, null)).putExtra("id", id);
        return PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private void play(AlarmSounds.Tone requested) {
        if (playTone(requested)) return;
        playBackup(requested);
    }

    private boolean playTone(AlarmSounds.Tone tone) {
        try {
            player = AlarmSounds.prepare(this, tone, true);
            player.setOnErrorListener((media, what, detail) -> {
                if (media == player) {
                    releasePlayer();
                    playBackup(tone);
                }
                return true;
            });
            player.start();
            new Reminders(this).logDelivery("闹钟已开始播放 · " + tone.title);
            return true;
        } catch (Exception unavailable) {
            releasePlayer();
            return false;
        }
    }

    private void playBackup(AlarmSounds.Tone failed) {
        if (failed != AlarmSounds.DEFAULT && playTone(AlarmSounds.DEFAULT)) return;
        playFallback();
        new Reminders(this).logDelivery(fallback == null ? "闹钟已触发，铃声播放失败" : "闹钟已开始播放 · 备用提示音");
    }

    private void playFallback() {
        try {
            fallback = new ToneGenerator(AudioManager.STREAM_ALARM, 90);
            fallbackWakeLock = getSystemService(PowerManager.class)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MoodAgenda:Ring");
            fallbackWakeLock.acquire(MAX_RING_MS);
            handler.post(playTone);
        } catch (RuntimeException unavailable) {
            if (fallback != null) fallback.release();
            fallback = null;
        }
    }

    private void releasePlayer() {
        if (player != null) {
            player.release();
            player = null;
        }
    }

    private void stopAudio() {
        handler.removeCallbacks(timeout);
        handler.removeCallbacks(playTone);
        releasePlayer();
        if (fallback != null) {
            fallback.release();
            fallback = null;
        }
        if (fallbackWakeLock != null && fallbackWakeLock.isHeld()) fallbackWakeLock.release();
        fallbackWakeLock = null;
    }

    private void finishAlarm(boolean snooze) {
        if (snooze && active != null) {
            Reminders reminders = new Reminders(this);
            if (!reminders.canSchedule() || !reminders.snooze(active, alarmTone)) {
                android.widget.Toast.makeText(this, "未能设置稍后再响，请检查精确闹钟权限", android.widget.Toast.LENGTH_LONG).show();
                return;
            }
        }
        active = null;
        alarmTone = null;
        stopAudio();
        if (waiting.isEmpty()) {
            publish();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        } else {
            String next = waiting.keySet().iterator().next();
            begin(next, waiting.remove(next));
        }
    }

    private void publish() {
        sendBroadcast(new Intent(CHANGED).setPackage(getPackageName()));
    }

    @Override
    public void onDestroy() {
        active = null;
        stopAudio();
        publish();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
