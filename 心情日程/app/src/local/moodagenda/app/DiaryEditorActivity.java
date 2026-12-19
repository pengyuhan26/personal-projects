package local.moodagenda.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.json.JSONObject;
import static local.moodagenda.app.JournalStyle.*;

/** Text-first diary editor. Unpublished drafts and published records are stored separately. */
public final class DiaryEditorActivity extends Activity {
    static final int REQUEST = 32;
    static final String DATE = "date", NOTE_ID = "noteId", EVENT_ID = "eventId", EVENT_TITLE = "eventTitle";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable autosave = () -> writeDraft(false);
    private Store store;
    private LocalDate day;
    private String draftKey, editId, eventId, eventTitle;
    private JSONObject original;
    private MoodArt originalMood, mood;
    private EditText body;
    private Button more, expand, save;
    private TextView status, date;
    private LinearLayout strip, panel;
    private android.widget.FrameLayout page;
    private ScrollView scroll;
    private boolean full;
    private final java.util.List<MoodArt> shortcuts = new java.util.ArrayList<>();
    private boolean closed;

    private static String draftKey(LocalDate date, String id) {
        return "diaryDraft:" + (id == null ? "new:" + date : "edit:" + id);
    }

    static boolean hasEventDraft(Store store, String eventId) {
        return store.content.contains("diaryDraft:event:" + eventId);
    }

    static boolean hasDraft(Store store, LocalDate day) {
        return store.content.contains(draftKey(day, null));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new Store(this);
        day = LocalDate.parse(getIntent().getStringExtra(DATE));
        editId = getIntent().getStringExtra(NOTE_ID);
        original = editId == null ? new JSONObject() : Store.get(store.content, Reminders.NOTE + editId);
        if (editId != null && !original.has("id")) { finish(); return; }
        eventId = editId == null ? getIntent().getStringExtra(EVENT_ID) : original.optString(EVENT_ID);
        eventTitle = editId == null ? getIntent().getStringExtra(EVENT_TITLE) : original.optString(EVENT_TITLE);
        draftKey = editId == null && eventId != null ? "diaryDraft:event:" + eventId : draftKey(day, editId);
        JSONObject draft = Store.get(store.content, draftKey);
        boolean restored = draft.has("body");
        originalMood = MoodArt.fromRecord(original);
        mood = restored ? MoodArt.fromRecord(draft) : originalMood;
        full = state != null ? state.getBoolean("full") : editId != null || draft.optBoolean("full", restored);
        build(restored ? draft.optString("body") : original.optString("body"));
        status.setText(restored ? "已恢复草稿" : "");
        more.setVisibility(restored || editId != null ? View.VISIBLE : View.GONE);
        if (state != null) body.setSelection(Math.min(body.length(), Math.max(0, state.getInt("cursor"))));
    }

    private void build(String words) {
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(WHITE);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        page = new android.widget.FrameLayout(this);
        page.setOnClickListener(v -> leave());
        if (Build.VERSION.SDK_INT >= 35) {
            page.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        panel = new LinearLayout(this) {
            @Override protected void onMeasure(int width, int height) {
                int h = MeasureSpec.getSize(height);
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(full ? h : Math.min(h, dp(405)), MeasureSpec.EXACTLY));
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setClickable(true);
        panel.setPadding(dp(16), dp(8), dp(16), dp(10));
        page.addView(panel, new android.widget.FrameLayout.LayoutParams(-1, -1, Gravity.BOTTOM));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(header, -1, -2);
        date = text("", 18, INK);
        date.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(date, new LinearLayout.LayoutParams(0, -2, 1));
        more = button("更多", this::moreOptions);
        more.setBackground(null);
        header.addView(more, dp(52), dp(48));
        Button close = button("关闭", this::leave);
        close.setBackground(null);
        header.addView(close, dp(52), dp(48));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setFocusableInTouchMode(true);
        scroll.addView(sheet);
        if (eventTitle != null && !eventTitle.isEmpty()) sheet.addView(text("关联日程 · " + eventTitle, 14, MUTED));
        strip = new LinearLayout(this);
        sheet.addView(strip, -1, -2);
        java.util.List<JSONObject> notes = Store.list(store.content, Reminders.NOTE);
        notes.sort((a,b) -> Long.compare(b.optLong("created"), a.optLong("created")));
        for (JSONObject note : notes) {
            addChoice(MoodArt.fromRecord(note));
            if (shortcuts.size() >= 2) break;
        }
        for (MoodFace.Kind kind : new MoodFace.Kind[]{MoodFace.Kind.HAPPY, MoodFace.Kind.CALM,
                MoodFace.Kind.SPEECHLESS, MoodFace.Kind.SAD, MoodFace.Kind.EXCITED}) addChoice(MoodArt.preset(kind));
        updateMood();
        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        sheet.addView(tools, -1, -2);
        Button picker = button("全部表情  ›", this::pickMood);
        picker.setBackground(null);
        tools.addView(picker);
        Button draw = button("手绘", () -> new MoodDrawing(this, store, mood, (art, saved) -> choose(art)).show());
        draw.setBackground(null);
        tools.addView(draw);
        status = text("", 12, MUTED);
        status.setGravity(Gravity.END);
        tools.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        body = new EditText(this);
        body.setSaveEnabled(false);
        body.setContentDescription("日记正文");
        body.setHint("今天想记下什么？");
        body.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        body.setTextSize(19);
        body.setTextColor(INK);
        body.setHintTextColor(MUTED);
        body.setGravity(Gravity.TOP | Gravity.START);
        body.setLineSpacing(dp(3), 1.12f);
        body.setMinLines(3);
        body.setPadding(dp(13), dp(12), dp(13), dp(12));
        body.setText(words);
        body.setSelection(body.length());
        sheet.addView(body, new LinearLayout.LayoutParams(-1, -2, 1));
        body.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { changed(); }
        });
        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0,dp(8),0,0);
        panel.addView(actions, -1, -2);
        expand = button("", () -> {
            full = !full;
            applyMode(true);
            if (isChanged()) writeDraft(false);
        });
        expand.setBackground(null);
        actions.addView(expand, -2, dp(48));
        actions.addView(new View(this), new LinearLayout.LayoutParams(0,1,1));
        save = button("", this::publish);
        save.setBackground(surface(this, GREEN, 17, 0));
        save.setTextColor(WHITE);
        actions.addView(save, dp(104), dp(48));
        setContentView(page);
        sheet.requestFocus();
        applyMode(false);
        if (stateAnimations()) {
            panel.setTranslationY(dp(50));
            panel.setAlpha(.65f);
            panel.animate().alpha(1).translationY(0).setDuration(230).start();
        }
    }

    private boolean stateAnimations() { return android.animation.ValueAnimator.areAnimatorsEnabled(); }

    private void applyMode(boolean animate) {
        if (animate && stateAnimations()) {
            android.transition.ChangeBounds bounds = new android.transition.ChangeBounds();
            bounds.setDuration(275);
            bounds.setInterpolator(new android.view.animation.DecelerateInterpolator());
            android.transition.TransitionManager.beginDelayedTransition(page, bounds);
        }
        page.setBackgroundColor(full ? WHITE : 0x510f281e);
        android.graphics.drawable.GradientDrawable background = surface(this, WHITE, 0, 0);
        float radius = full ? 0 : dp(26);
        background.setCornerRadii(new float[]{radius,radius,radius,radius,0,0,0,0});
        panel.setBackground(background);
        panel.requestLayout();
        date.setText((!full && day.equals(LocalDate.now()) ? "今天 · " : "") +
                day.format(DateTimeFormatter.ofPattern(full || day.getYear() != LocalDate.now().getYear() ? "yyyy年M月d日  EEE" : "M月d日  EEE", Locale.CHINA)));
        body.setHint(full ? "写写这一天发生的事…" : "补一句，或者只留下表情…");
        body.setTextSize(full ? 19 : 17);
        body.setBackground(surface(this, full ? WHITE : PAPER, 16, full ? 0 : LINE));
        expand.setText(full ? "收起为快记 ↓" : "展开写日记 ↑");
        save.setText(full ? "保存日记" : "记下");
    }

    private void addChoice(MoodArt art) {
        if (art != null && shortcuts.stream().noneMatch(x -> x.key.equals(art.key))) shortcuts.add(art);
    }

    private void choose(MoodArt choice) {
        mood = choice;
        updateMood();
        changed();
        strip.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        if (mood != null && stateAnimations()) {
            View tile = strip.findViewWithTag(mood.key);
            if (tile != null) {
                tile.setScaleX(.86f); tile.setScaleY(.86f);
                tile.animate().scaleX(1).scaleY(1).setDuration(260)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(1.7f)).start();
            }
        }
    }

    private void updateMood() {
        strip.removeAllViews();
        java.util.List<MoodArt> shown = new java.util.ArrayList<>(shortcuts.subList(0,5));
        if (mood != null && shown.stream().noneMatch(x -> x.key.equals(mood.key))) shown.set(4, mood);
        for (MoodArt art : shown) {
            boolean selected = mood != null && mood.key.equals(art.key);
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setFocusable(true);
            tile.setSelected(selected);
            tile.setTag(art.key);
            tile.setContentDescription(art.name + (selected ? "，再次点击取消" : ""));
            tile.setOnClickListener(v -> choose(selected ? null : art));
            if (selected) tile.setBackground(surface(this, MINT, 16, GREEN));
            View face = art.view(this, 26);
            face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tile.addView(face, dp(44), dp(44));
            TextView caption = text(art.name, 12, selected ? GREEN : MUTED);
            caption.setSingleLine();
            caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
            caption.setGravity(Gravity.CENTER);
            caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tile.addView(caption, -1, -2);
            strip.addView(tile, new LinearLayout.LayoutParams(0,dp(76),1));
        }
    }

    private void pickMood() {
        MoodPicker picker = new MoodPicker(this, store, mood);
        ScrollView scroll = new ScrollView(this);
        scroll.setPadding(dp(12), dp(6), dp(12), dp(6));
        scroll.addView(picker);
        new AlertDialog.Builder(this).setTitle("日记表情").setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton("使用表情", (dialog, which) -> {
                    choose(picker.choice());
                }).show();
    }

    private boolean isChanged() {
        String before = originalMood == null ? "" : originalMood.key;
        String after = mood == null ? "" : mood.key;
        return !before.equals(after) || !original.optString("body").contentEquals(body.getText());
    }

    private void changed() {
        status.setText("");
        more.setVisibility(View.VISIBLE);
        handler.removeCallbacks(autosave);
        handler.postDelayed(autosave, 450);
    }

    private boolean writeDraft(boolean flush) {
        if (closed || body == null) return true;
        boolean dirty = isChanged();
        SharedPreferences.Editor change = store.content.edit();
        if (dirty) {
            JSONObject draft = Store.item("body", body.getText().toString(), "full", full);
            if (mood != null) Store.put(draft, MoodArt.FIELD, mood.data());
            change.putString(draftKey, draft.toString());
        } else change.remove(draftKey);
        boolean success = true;
        if (flush) success = change.commit();
        else change.apply();
        status.setText(!success ? "草稿保存失败" : dirty ? "已存草稿" : "");
        more.setVisibility(editId != null || dirty ? View.VISIBLE : View.GONE);
        return success;
    }

    private void moreOptions() {
        PopupMenu menu = new PopupMenu(this, more);
        if (isChanged()) menu.getMenu().add(0, 1, 0, "放弃草稿");
        if (editId != null) menu.getMenu().add(0, 2, 1, "删除日记");
        menu.setOnMenuItemClickListener(item -> {
            boolean delete = item.getItemId() == 2;
            new AlertDialog.Builder(this).setMessage(delete ? "删除这篇日记？" : "放弃这次编辑的草稿？")
                    .setNegativeButton("取消", null).setPositiveButton(delete ? "删除" : "放弃", (dialog, which) -> {
                        SharedPreferences.Editor change = store.content.edit().remove(draftKey);
                        if (delete) change.remove(Reminders.NOTE + editId);
                        if (!change.commit()) { toast("操作未完成，请重试"); return; }
                        if (delete) setResult(RESULT_OK, new Intent().putExtra(DATE, day.toString()));
                        closed = true;
                        finish();
                    }).show();
            return true;
        });
        menu.show();
    }

    private void publish() {
        String words = body.getText().toString().trim();
        if (words.isEmpty() && mood == null) { body.setError("写下文字或选个表情即可保存"); return; }
        String id = editId == null ? Store.id() : editId;
        JSONObject note = Store.item("id", id, DATE, day.toString(), "body", words,
                "created", original.optLong("created", System.currentTimeMillis()));
        if (mood != null) Store.put(note, MoodArt.FIELD, mood.data());
        if (eventId != null && !eventId.isEmpty()) {
            Store.put(note, EVENT_ID, eventId);
            Store.put(note, EVENT_TITLE, eventTitle);
        }
        if (!store.content.edit().putString(Reminders.NOTE + id, note.toString()).remove(draftKey).commit()) {
            toast("日记未保存，请重试");
            return;
        }
        closed = true;
        setResult(RESULT_OK, new Intent().putExtra(DATE, day.toString()).putExtra(NOTE_ID, id));
        finish();
    }

    private void leave() {
        if (!writeDraft(true)) { toast("草稿未保存，请重试"); return; }
        if (isChanged()) toast("草稿已保留");
        closed = true;
        finish();
    }

    @Override public void onBackPressed() { leave(); }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("full", full);
        if (body != null) state.putInt("cursor", body.getSelectionStart());
        super.onSaveInstanceState(state);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(autosave);
        writeDraft(true);
        super.onPause();
    }

    private int dp(int value) { return JournalStyle.dp(this, value); }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }

    private Button button(String label, Runnable action) {
        Button result = new Button(this);
        JournalStyle.button(result, false);
        result.setText(label);
        result.setOnClickListener(view -> action.run());
        return result;
    }

    private TextView text(String label, int size, int color) {
        TextView result = new TextView(this);
        result.setText(label);
        result.setTextColor(color);
        result.setTextSize(size);
        return result;
    }
}
