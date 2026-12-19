package local.moodagenda.app;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.os.PowerManager;
import java.io.IOException;

final class AlarmSounds {
    enum Tone {
        BUZZER("buzzer", "经典蜂鸣", "Alarm_Buzzer.ogg"),
        CLASSIC("classic", "经典闹铃（Cesium）", "Alarm_Classic.ogg"),
        ARGON("argon", "Argon", "Argon.ogg"),
        BARIUM("barium", "Barium", "Barium.ogg"),
        NEON("neon", "Neon", "Neon.ogg"),
        HELIUM("helium", "Helium", "Helium.ogg"),
        SYSTEM("system", "跟随手机系统", null);

        final String id;
        final String title;
        final String asset;

        Tone(String id, String title, String asset) {
            this.id = id;
            this.title = title;
            this.asset = asset;
        }
    }

    static final String TIMER_FIELD = "tone";
    static final Tone DEFAULT = Tone.BUZZER;
    private static final String PREFERENCE = "defaultAlarmTone";

    static Tone parse(String id) {
        for (Tone tone : Tone.values()) if (tone.id.equals(id)) return tone;
        return null;
    }

    static Tone defaultTone(Context context) {
        Tone tone = parse(new Store(context).timers.getString(PREFERENCE, DEFAULT.id));
        return tone == null ? DEFAULT : tone;
    }

    static boolean saveDefault(Context context, Tone tone) {
        return new Store(context).timers.edit().putString(PREFERENCE, tone.id).commit();
    }

    static Tone resolve(Context context, String id) {
        Tone tone = parse(id);
        return tone == null ? defaultTone(context) : tone;
    }

    static MediaPlayer prepare(Context context, Tone tone, boolean alarm) throws IOException {
        MediaPlayer player = new MediaPlayer();
        try {
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            if (alarm) player.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK);
            if (tone.asset == null) {
                player.setDataSource(context, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
            } else {
                try (AssetFileDescriptor asset = context.getAssets().openFd(tone.asset)) {
                    player.setDataSource(asset.getFileDescriptor(), asset.getStartOffset(), asset.getLength());
                }
            }
            player.setLooping(true);
            player.prepare();
            return player;
        } catch (IOException | RuntimeException failure) {
            player.release();
            android.util.Log.w("AlarmSounds", "Could not prepare " + tone.id, failure);
            throw failure;
        }
    }
}
