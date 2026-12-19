package local.moodagenda.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.json.JSONObject;
import static local.moodagenda.app.JournalStyle.*;

public final class AlarmEditorActivity extends Activity {
    static final String EDIT_ID = "editAlarmId";
    static final String SAVED_ID = "savedAlarmId";
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.SIMPLIFIED_CHINESE);
    private Store store;
    private Reminders reminders;
    private AlarmTonePicker tonePicker;
    private JSONObject existing;
    private String alarmId;
    private String tone;
    private LocalDate explicitDate;
    private int repeat;
    private boolean typing;
    private NumberPicker hour;
    private NumberPicker minute;
    private EditText typedHour;
    private EditText typedMinute;
    private EditText name;
    private LinearLayout wheels;
    private LinearLayout keyboard;
    private LinearLayout dateRow;
    private TextView dateValue;
    private TextView preview;
    private TextView toneValue;
    private Button inputMode;
    private final Button[] repeatButtons = new Button[AlarmSchedule.OPTIONS.length];

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        reminders = new Reminders(this);
        tonePicker = new AlarmTonePicker(this);
        String editing = getIntent().getStringExtra(EDIT_ID);
        existing = editing == null ? new JSONObject() : Store.get(store.content, Reminders.ALARM + editing);
        if (editing != null && !existing.has("id")) { finish(); return; }
        alarmId = state != null ? state.getString("id") : existing.optString("id", Store.id());
        repeat = state != null ? state.getInt("repeat") : AlarmSchedule.repeatIndex(existing.optString("repeat"));
        tone = state != null ? state.getString("tone", "") : existing.optString(AlarmSounds.TIMER_FIELD);
        String date = state == null ? null : state.getString("date");
        explicitDate = state == null ? AlarmSchedule.specificDate(existing) : date == null ? null : LocalDate.parse(date);
        String initial = LocalTime.now().plusMinutes(3).format(CLOCK);
        LocalTime time = LocalTime.parse(state == null ? existing.optString("time", initial) : state.getString("time", initial));
        build(time, state == null ? existing.optString("title") : state.getString("name", ""));
        if (state != null && state.getBoolean("typing")) {
            typedHour.setText(state.getString("typedHour", ""));
            typedMinute.setText(state.getString("typedMinute", ""));
            setTyping(true);
        }
        refresh();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("id", alarmId);
        state.putString("time", LocalTime.of(hour.getValue(), minute.getValue()).format(CLOCK));
        state.putString("name", name.getText().toString());
        state.putInt("repeat", repeat);
        state.putString("tone", tone);
        if (explicitDate != null) state.putString("date", explicitDate.toString());
        state.putBoolean("typing", typing);
        state.putString("typedHour", typedHour.getText().toString());
        state.putString("typedMinute", typedMinute.getText().toString());
        super.onSaveInstanceState(state);
    }

    @Override protected void onPause() {
        if (tonePicker != null) tonePicker.stopPreview();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        refreshPreview();
    }

    private void build(LocalTime initial, String title) {
        getWindow().setStatusBarColor(PAPER);
        getWindow().setNavigationBarColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout page = column();
        page.setBackgroundColor(PAPER);
        if (Build.VERSION.SDK_INT >= 35) {
            page.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        LinearLayout header = row();
        header.setPadding(dp(12), dp(5), dp(12), dp(5));
        page.addView(header, -1, -2);
        header.addView(action("取消", this::finish, false), dp(70), dp(48));
        TextView heading = text(existing.has("id") ? "编辑闹钟" : "新增闹钟", 20, INK);
        heading.setGravity(Gravity.CENTER);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(action("完成", this::save, true), dp(70), dp(48));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout body = column();
        body.setPadding(dp(16), dp(9), dp(16), dp(24));
        body.setFocusableInTouchMode(true);
        scroll.addView(body);
        buildTime(body, initial);
        buildSettings(body, title);
        setContentView(page);
        body.requestFocus();
    }

    private void buildTime(LinearLayout parent, LocalTime initial) {
        LinearLayout time = column();
        time.setBackground(surface(this, MINT, 22, 0));
        time.setPadding(dp(12), dp(11), dp(12), dp(11));
        parent.addView(time, -1, -2);
        LinearLayout controls = row();
        time.addView(controls, -1, -2);
        TextView label = text("响铃时间", 15, GREEN);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        controls.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        inputMode = action("键盘输入", this::switchInput, false);
        controls.addView(inputMode, dp(102), dp(48));
        wheels = row();
        wheels.setGravity(Gravity.CENTER);
        time.addView(wheels, -1, -2);
        hour = picker(23, initial.getHour(), "小时滚轮");
        minute = picker(59, initial.getMinute(), "分钟滚轮");
        addTimeControls(wheels, hour, minute);
        keyboard = row();
        keyboard.setGravity(Gravity.CENTER);
        time.addView(keyboard, -1, dp(100));
        typedHour = timeField("小时", initial.getHour());
        typedMinute = timeField("分钟", initial.getMinute());
        addTimeControls(keyboard, typedHour, typedMinute);
        keyboard.setVisibility(View.GONE);
        TextView next = text("", 16, GREEN);
        next.setGravity(Gravity.CENTER);
        next.setPadding(dp(5), dp(8), dp(5), dp(7));
        next.setBackground(surface(this, WHITE, 12, 0));
        time.addView(next, -1, -2);
        preview = next;
    }

    private void buildSettings(LinearLayout body, String title) {
        LinearLayout settings = column();
        settings.setPadding(dp(12), dp(11), dp(12), dp(10));
        settings.setBackground(surface(this, WHITE, 20, LINE));
        LinearLayout.LayoutParams card = new LinearLayout.LayoutParams(-1, -2);
        card.topMargin = dp(13);
        body.addView(settings, card);
        settings.addView(text("重复", 15, GREEN));
        LinearLayout chips = row();
        settings.addView(chips, -1, -2);
        for (int i = 0; i < repeatButtons.length; i++) {
            final int index = i;
            Button chip = action(AlarmSchedule.LABELS[i], () -> { repeat = index; refresh(); }, false);
            repeatButtons[i] = chip;
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -2, 1);
            size.setMargins(dp(2), dp(6), dp(2), dp(4));
            chips.addView(chip, size);
        }
        dateValue = text("", 15, GREEN);
        dateRow = setting(settings, "日期", dateValue, this::pickDate);
        toneValue = text("", 15, GREEN);
        setting(settings, "铃声", toneValue, () -> tonePicker.show(true, tone, selected -> {
            tone = selected;
            refresh();
        }));
        settings.addView(text("名称", 15, GREEN));
        name = new EditText(this);
        name.setSingleLine(true);
        name.setHint("闹钟名称（选填）");
        name.setContentDescription("闹钟名称");
        name.setTextColor(INK);
        name.setTextSize(16);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        name.setText(title);
        settings.addView(name, -1, dp(49));
        if (existing.has("id")) {
            Button remove = action("删除闹钟", this::confirmDelete, false);
            remove.setTextColor(0xff9d413c);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
            size.topMargin = dp(12);
            body.addView(remove, size);
        }
    }

    private LinearLayout setting(LinearLayout parent, String title, TextView value, Runnable press) {
        View rule = new View(this);
        rule.setBackgroundColor(LINE);
        parent.addView(rule, -1, dp(1));
        LinearLayout line = row();
        line.setMinimumHeight(dp(54));
        line.addView(text(title, 16, INK), new LinearLayout.LayoutParams(0, -2, 1));
        value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        line.addView(value);
        TextView chevron = text(" ›", 21, MUTED);
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        line.addView(chevron);
        line.setOnClickListener(view -> press.run());
        line.setFocusable(true);
        parent.addView(line, -1, -2);
        return line;
    }

    private NumberPicker picker(int max, int value, String description) {
        NumberPicker wheel = new NumberPicker(this);
        wheel.setMinValue(0);
        wheel.setMaxValue(max);
        wheel.setFormatter(AlarmEditorActivity::twoDigits);
        wheel.setValue(value);
        wheel.setWrapSelectorWheel(true);
        wheel.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        wheel.setContentDescription(description);
        wheel.setOnValueChangedListener((view, before, next) -> refreshPreview());
        if (Build.VERSION.SDK_INT >= 29) {
            wheel.setTextSize(31 * getResources().getDisplayMetrics().scaledDensity);
            wheel.setTextColor(INK);
            wheel.setSelectionDividerHeight(dp(1));
        }
        return wheel;
    }

    private EditText timeField(String label, int value) {
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setSingleLine(true);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2)});
        field.setText(twoDigits(value));
        field.setGravity(Gravity.CENTER);
        field.setTextColor(INK);
        field.setTextSize(31);
        field.setContentDescription(label);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { refreshPreview(); }
            @Override public void afterTextChanged(Editable value) {}
        });
        return field;
    }

    private void addTimeControls(LinearLayout row, View first, View second) {
        row.addView(first, dp(76), -2);
        row.addView(text("时", 15, MUTED));
        row.addView(new View(this), dp(12), 1);
        row.addView(second, dp(76), -2);
        row.addView(text("分", 15, MUTED));
    }

    private void switchInput() {
        LocalTime value = chosenTime();
        if (value == null) { invalidTime(); return; }
        if (typing) {
            hour.setValue(value.getHour());
            minute.setValue(value.getMinute());
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(typedHour.getWindowToken(), 0);
            setTyping(false);
            inputMode.requestFocus();
        } else {
            typedHour.setText(twoDigits(value.getHour()));
            typedMinute.setText(twoDigits(value.getMinute()));
            setTyping(true);
            typedHour.requestFocus();
            typedHour.selectAll();
            typedHour.post(() -> getSystemService(InputMethodManager.class).showSoftInput(typedHour, InputMethodManager.SHOW_IMPLICIT));
        }
        refreshPreview();
    }

    private void setTyping(boolean keyboardMode) {
        typing = keyboardMode;
        wheels.setVisibility(typing ? View.GONE : View.VISIBLE);
        keyboard.setVisibility(typing ? View.VISIBLE : View.GONE);
        inputMode.setText(typing ? "使用滚轮" : "键盘输入");
    }

    private LocalTime chosenTime() {
        if (!typing) return LocalTime.of(hour.getValue(), minute.getValue());
        try {
            return LocalTime.of(Integer.parseInt(typedHour.getText().toString()), Integer.parseInt(typedMinute.getText().toString()));
        } catch (java.time.DateTimeException | NumberFormatException invalid) {
            return null;
        }
    }

    private void pickDate() {
        LocalDate today = LocalDate.now();
        LocalDate start = explicitDate == null || explicitDate.isBefore(today) ? today : explicitDate;
        DatePickerDialog picker = new DatePickerDialog(this, (view, year, month, day) -> {
            explicitDate = LocalDate.of(year, month + 1, day);
            refresh();
        }, start.getYear(), start.getMonthValue() - 1, start.getDayOfMonth());
        picker.getDatePicker().setMinDate(today.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli());
        picker.setButton(AlertDialog.BUTTON_NEUTRAL, "自动选择", (dialog, which) -> {
            explicitDate = null;
            refresh();
        });
        picker.show();
    }

    private void refresh() {
        if (preview == null || dateRow == null || toneValue == null) return;
        for (int i = 0; i < repeatButtons.length; i++) {
            boolean selected = i == repeat;
            repeatButtons[i].setSelected(selected);
            repeatButtons[i].setBackground(surface(this, selected ? MINT : WHITE, 13, selected ? GREEN : LINE));
        }
        dateRow.setVisibility(repeat == 0 ? View.VISIBLE : View.GONE);
        String dateLabel = explicitDate == null ? "自动选择下次" : DAY.format(explicitDate);
        dateValue.setText(dateLabel);
        dateRow.setContentDescription("日期 · " + dateLabel);
        AlarmSounds.Tone selected = AlarmSounds.parse(tone);
        toneValue.setText(selected == null ? "默认 · " + AlarmSounds.defaultTone(this).title : selected.title);
        toneValue.setContentDescription("铃声 · " + toneValue.getText());
        refreshPreview();
    }

    private void refreshPreview() {
        if (preview == null) return;
        LocalTime time = chosenTime();
        if (time == null) { preview.setText("请输入有效的小时和分钟"); return; }
        long now = System.currentTimeMillis();
        String clock = time.format(CLOCK);
        LocalDate day = AlarmSchedule.nextDate(clock, AlarmSchedule.OPTIONS[repeat], explicitDate, now);
        preview.setText(Reminders.occurrence(day, clock) <= now ? "日期和时间已过，请重新选择"
                : "下次响铃 · " + relativeDay(day) + " " + clock);
    }

    private void save() {
        LocalTime selected = chosenTime();
        if (selected == null) { invalidTime(); return; }
        String clock = selected.format(CLOCK);
        String mode = AlarmSchedule.OPTIONS[repeat];
        long now = System.currentTimeMillis();
        LocalDate next = AlarmSchedule.nextDate(clock, mode, explicitDate, now);
        if (Reminders.occurrence(next, clock) <= now) { refresh(); return; }
        String label = name.getText().toString().trim();
        JSONObject alarm = Store.item("id", alarmId, "title", label.isEmpty() ? "闹钟" : label,
                "time", clock, "repeat", mode, AlarmSounds.TIMER_FIELD, tone);
        if (repeat == 0 && explicitDate != null) Store.put(alarm, AlarmSchedule.DATE, explicitDate.toString());
        if (!Store.save(store.content, Reminders.ALARM, alarm)) { toast("保存未完成，请重试"); return; }
        if (!AlarmSchedule.schedule(reminders, alarm)) {
            if (existing.has("id")) Store.save(store.content, Reminders.ALARM, existing);
            else Store.remove(store.content, Reminders.ALARM, alarmId);
            toast("未能设置闹钟，请检查时间后重试");
            refresh();
            return;
        }
        if (!reminders.cancel(Reminders.SNOOZE + alarmId)) toast("稍后再响记录暂时无法取消");
        setResult(RESULT_OK, new Intent().putExtra(SAVED_ID, alarmId));
        finish();
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this).setMessage("删除这个闹钟？").setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    if (!reminders.cancel(alarmId) || !reminders.cancel(Reminders.SNOOZE + alarmId)
                            || !Store.remove(store.content, Reminders.ALARM, alarmId)) {
                        toast("删除未完成，请重试");
                        return;
                    }
                    setResult(RESULT_OK);
                    finish();
                }).show();
    }

    private void invalidTime() { toast("小时填 0–23，分钟填 0–59"); }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
    private int dp(int n) { return JournalStyle.dp(this, n); }
    private static String twoDigits(int value) { return value < 10 ? "0" + value : Integer.toString(value); }

    private static String relativeDay(LocalDate date) {
        LocalDate today = LocalDate.now();
        if (date.equals(today)) return "今天";
        if (date.equals(today.plusDays(1))) return "明天";
        return DAY.format(date);
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private Button action(String label, Runnable action, boolean main) {
        Button button = new Button(this);
        JournalStyle.button(button, main);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(14);
        button.setMinimumHeight(dp(46));
        button.setMinHeight(dp(46));
        button.setOnClickListener(view -> action.run());
        return button;
    }
}
