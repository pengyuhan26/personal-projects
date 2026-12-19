package local.moodagenda.app;

import android.app.AlertDialog;
import android.content.Context;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.Toast;
import java.util.function.Consumer;

final class AlarmTonePicker {
    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private MediaPlayer sample;
    private Button previewButton;
    private final Runnable endPreview = this::stopPreview;

    AlarmTonePicker(Context context) { this.context = context; }

    void show(boolean forOneAlarm, String current, Consumer<String> save) {
        AlarmSounds.Tone[] tones = AlarmSounds.Tone.values();
        int offset = forOneAlarm ? 1 : 0;
        String[] labels = new String[tones.length + offset];
        String[] ids = new String[labels.length];
        int selected = 0;
        if (forOneAlarm) {
            labels[0] = "使用默认铃声（" + AlarmSounds.defaultTone(context).title + "）";
            ids[0] = "";
        }
        for (int i = 0; i < tones.length; i++) {
            labels[i + offset] = tones[i].title;
            ids[i + offset] = tones[i].id;
            if (tones[i].id.equals(current)) selected = i + offset;
        }
        int[] selection = {selected};
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(forOneAlarm ? "闹钟铃声" : "默认闹钟铃声")
                .setSingleChoiceItems(labels, selected, (sheet, index) -> {
                    stopPreview();
                    selection[0] = index;
                })
                .setNegativeButton("取消", null)
                .setNeutralButton("试听", null)
                .setPositiveButton("使用", (sheet, which) -> save.accept(ids[selection[0]]))
                .create();
        dialog.setOnDismissListener(sheet -> {
            stopPreview();
            previewButton = null;
        });
        dialog.show();
        dialog.getWindow().setVolumeControlStream(android.media.AudioManager.STREAM_ALARM);
        previewButton = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        previewButton.setOnClickListener(view -> {
            if (sample == null) preview(AlarmSounds.resolve(context, ids[selection[0]]));
            else stopPreview();
        });
    }

    void stopPreview() {
        handler.removeCallbacks(endPreview);
        if (sample != null) {
            sample.release();
            sample = null;
        }
        if (previewButton != null) previewButton.setText("试听");
    }

    private void preview(AlarmSounds.Tone tone) {
        if (RingService.active() != null) {
            message("请先关闭正在响铃的闹钟");
            return;
        }
        try {
            sample = AlarmSounds.prepare(context, tone, false);
            sample.setOnErrorListener((player, what, extra) -> {
                stopPreview();
                message("铃声无法播放，请选择其他铃声");
                return true;
            });
            sample.start();
            previewButton.setText("停止试听");
            handler.postDelayed(endPreview, 8_000);
        } catch (Exception unavailable) {
            stopPreview();
            message("铃声无法播放，请选择其他铃声");
        }
    }

    private void message(String text) { Toast.makeText(context, text, Toast.LENGTH_SHORT).show(); }
}
