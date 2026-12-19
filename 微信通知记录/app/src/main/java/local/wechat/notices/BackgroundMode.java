package local.wechat.notices;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.widget.Toast;

public class BackgroundMode extends Service {
    private static final int STATUS = 1;
    private static final String CHANNEL = "background_recording";
    private static BackgroundMode current;

    static boolean running() { return current != null; }

    static void connectionChanged() {
        if (current != null) current.updateConnection();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "后台记录状态", NotificationManager.IMPORTANCE_LOW));
        }
        try {
            startForeground(STATUS, notification());
        } catch (IllegalStateException | SecurityException e) {
            Toast.makeText(this, "系统未允许开启常驻模式，请从应用首页重试", Toast.LENGTH_LONG).show();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!HistoryListener.authorized(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        current = this;
        updateConnection();
        HistoryListener.changed();
        return START_STICKY;
    }

    private Notification notification() {
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        Intent home = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return builder.setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("微信通知记录")
                .setContentText(HistoryListener.connected ? "正在接收微信通知" : "监听未连接 · 正在重试，点此检查")
                .setPriority(Notification.PRIORITY_LOW)
                .setOnlyAlertOnce(true).setShowWhen(false).setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, home, PendingIntent.FLAG_IMMUTABLE))
                .build();
    }

    private void updateConnection() {
        if (!HistoryListener.authorized(this)) {
            stopSelf();
            return;
        }
        getSystemService(NotificationManager.class).notify(STATUS, notification());
        ListenerReconnect.start(this);
    }

    @Override public void onDestroy() {
        current = null;
        if(!HistoryListener.connected) ListenerReconnect.cancel();
        stopForeground(STOP_FOREGROUND_REMOVE);
        HistoryListener.changed();
        super.onDestroy();
    }
}
