package local.moodagenda.app;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class RingActivity extends Activity {
    private final BroadcastReceiver changed = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            render();
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        IntentFilter filter = new IntentFilter(RingService.CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(changed, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(changed, filter);
        render();
    }

    private void render() {
        String id = RingService.active();
        if (id == null) {
            finish();
            return;
        }
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setBackgroundColor(JournalStyle.PAPER);
        int margin = JournalStyle.dp(this, 24);
        layout.setPadding(margin, margin, margin, margin);
        TextView title = new TextView(this);
        title.setText(new Reminders(this).title(id));
        title.setTextSize(30);
        title.setTextColor(JournalStyle.INK);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, margin);
        layout.addView(title);
        addButton(layout, "关闭闹钟", RingService.STOP, id);
        addButton(layout, "5 分钟后再响", RingService.LATER, id);
        setContentView(layout);
    }

    private void addButton(LinearLayout layout, String label, String action, String id) {
        Button button = new Button(this);
        button.setText(label);
        JournalStyle.button(button, RingService.STOP.equals(action));
        button.setOnClickListener(view -> startService(new Intent(this, RingService.class)
                .setAction(action).putExtra("id", id)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = JournalStyle.dp(this, 8);
        layout.addView(button, params);
    }

    @Override
    protected void onStop() {
        unregisterReceiver(changed);
        super.onStop();
    }
}
