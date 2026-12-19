package local.wechat.notices;

import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;

/** Requests a system bind on the main thread. One retry sequence can run at a time. */
final class ListenerReconnect implements Runnable {
    private static ListenerReconnect pending;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Context context;
    private int attempts;
    private static final long[] RETRY_DELAYS = {1000L, 3000L, 8000L, 30000L, 60000L, 120000L, 300000L};

    private ListenerReconnect(Context context) {
        this.context = context.getApplicationContext();
    }

    static void start(Context context) {
        if (pending != null || HistoryListener.connected || !HistoryListener.authorized(context)) return;
        pending = new ListenerReconnect(context);
        pending.run();
    }

    static void retry(Context context) {
        cancel(); start(context);
    }
    static void cancel() {
        if (pending == null) return;
        pending.handler.removeCallbacks(pending);
        pending = null;
    }

    @Override public void run() {
        if (HistoryListener.connected || !HistoryListener.authorized(context)) {
            cancel();
            return;
        }
        try {
            NotificationListenerService.requestRebind(new ComponentName(context, HistoryListener.class));
        } catch (SecurityException denied) {
            cancel();
            return;
        }
        attempts++;
        if (attempts <= 3 || BackgroundMode.running())
            handler.postDelayed(this, RETRY_DELAYS[Math.min(attempts,RETRY_DELAYS.length)-1]);
        else cancel();
    }
}
