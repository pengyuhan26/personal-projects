package local.wechat.notices;

import android.content.Context;
import android.content.SharedPreferences;

final class ListenerStatus {
    static final String RECEIVED = "received";
    static final String SAVED = "saved";
    static final String CONNECTED = "connected";
    static final String RECONNECTED = "reconnected";
    static final String DISCONNECTED = "disconnected";

    static SharedPreferences times(Context context) {
        return context.getSharedPreferences("listener_status", Context.MODE_PRIVATE);
    }

    static void connection(Context context, boolean connected, long now) {
        SharedPreferences prefs = times(context);
        SharedPreferences.Editor edit = prefs.edit();
        if (connected && prefs.contains(CONNECTED)) edit.putLong(RECONNECTED, now);
        edit.putLong(connected ? CONNECTED : DISCONNECTED, now).apply();
    }
}
