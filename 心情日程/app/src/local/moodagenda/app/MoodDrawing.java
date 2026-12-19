package local.moodagenda.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.content.Context;
import android.os.Build;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.function.BiConsumer;
import static local.moodagenda.app.JournalStyle.*;

final class MoodDrawing {
    private static final int[] BASES = {0, 0xffffd38c, 0xffc3ddae, 0xffbbdbe1, 0xfff5c2cc, 0xffdbccea};
    private static final String[] BASE_NAMES = {"透明", "蜂蜜黄", "鼠尾草绿", "雾蓝", "桃粉", "淡紫"};
    private static final String[] INK_NAMES = {"墨绿", "草绿", "珊瑚", "金黄", "紫色"};
    private final Activity context;
    private final Store store;
    private final MoodArt original;
    private final BiConsumer<MoodArt, Boolean> complete;
    private final Dialog dialog;
    private MoodCanvas canvas;

    MoodDrawing(Activity context, Store store, MoodArt original, BiConsumer<MoodArt, Boolean> complete) {
        this.context = context;
        this.store = store;
        this.original = original != null && original.strokes != null ? original : null;
        this.complete = complete;
        dialog = new Dialog(context, android.R.style.Theme_Material_Light_NoActionBar);
    }

    void show() {
        LinearLayout page = new LinearLayout(context);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(PAPER);
        LinearLayout bar = row();
        bar.setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 4));
        page.addView(bar, -1, -2);
        bar.addView(action("取消", dialog::dismiss), dp(context, 69), dp(context, 46));
        TextView heading = text("画出我的心情", 19);
        heading.setGravity(Gravity.CENTER);
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        bar.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        Button use = action("使用", () -> use(null, false));
        bar.addView(use, dp(context, 69), dp(context, 46));
        ScrollView scroll = new ScrollView(context);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(dp(context, 16), dp(context, 6), dp(context, 16), dp(context, 18));
        scroll.addView(body);
        int base = original == null ? BASES[1] : original.base;
        canvas = new MoodCanvas(context, original == null ? null : original.strokes, base, true);
        canvas.setBackground(surface(context, WHITE, 20, LINE));
        int width = context.getResources().getDisplayMetrics().widthPixels - dp(context, 44);
        int side = Math.min(dp(context, 370), width);
        body.addView(canvas, side, side);
        LinearLayout tools = row();
        body.addView(tools, -1, -2);
        Button draw = action("画笔", () -> {});
        Button erase = action("橡皮", () -> {});
        draw.setOnClickListener(view -> selectTool(draw, erase, false));
        erase.setOnClickListener(view -> selectTool(draw, erase, true));
        selectTool(draw, erase, false);
        addWeighted(tools, draw);
        addWeighted(tools, erase);
        Button undo = action("撤销", canvas::undo);
        Button redo = action("重做", canvas::redo);
        Button clear = action("清空", canvas::clearDrawing);
        addWeighted(tools, undo);
        addWeighted(tools, redo);
        addWeighted(tools, clear);

        LinearLayout widthTools = row();
        body.addView(widthTools, -1, -2);
        widthTools.addView(text("粗细", 14));
        SeekBar widthSlider = new SeekBar(context);
        widthSlider.setMax(38);
        widthSlider.setProgress(8);
        widthSlider.setContentDescription("笔刷粗细");
        widthTools.addView(widthSlider, new LinearLayout.LayoutParams(0, dp(context, 42), 1));
        widthSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                canvas.setStrokeWidth(4 + progress);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        LinearLayout palette = row();
        body.addView(palette, -1, -2);
        for (int i = 0; i < MoodCanvas.COLORS.length; i++) {
            final int swatch = MoodCanvas.COLORS[i];
            Button color = action(i == 0 ? "✓" : "", () -> {
                for (int item = 0; item < palette.getChildCount(); item++) {
                    ((Button) palette.getChildAt(item)).setText(MoodCanvas.COLORS[item] == swatch ? "✓" : "");
                }
                canvas.setInkColor(swatch);
                selectTool(draw, erase, false);
            });
            color.setBackground(surface(context, swatch, 20, 0));
            color.setTextColor(i == 3 ? INK : WHITE);
            color.setContentDescription(INK_NAMES[i]);
            addWeighted(palette, color);
        }
        LinearLayout options = row();
        body.addView(options, -1, -2);
        addWeighted(options, action("底坯颜色", this::selectBase));
        Button save = action("存到我的表情", this::askName);
        addWeighted(options, save);
        Runnable update = () -> {
            undo.setEnabled(canvas.canUndo());
            redo.setEnabled(canvas.canRedo());
            clear.setEnabled(canvas.hasInk());
            use.setEnabled(canvas.hasInk());
            save.setEnabled(canvas.hasInk());
        };
        canvas.onHistoryChanged(update);
        update.run();
        if (Build.VERSION.SDK_INT >= 35) {
            page.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        dialog.setContentView(page);
        Window window = dialog.getWindow();
        window.setStatusBarColor(PAPER);
        window.setNavigationBarColor(PAPER);
        window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        dialog.show();
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private void selectBase() {
        int selected = 0;
        for (int i = 0; i < BASES.length; i++) if (BASES[i] == canvas.base()) selected = i;
        new AlertDialog.Builder(context).setTitle("底坯颜色")
                .setSingleChoiceItems(BASE_NAMES, selected, (sheet, which) -> {
                    canvas.setBaseColor(BASES[which]);
                    sheet.dismiss();
                }).setNegativeButton("取消", null).show();
    }

    private void askName() {
        EditText name = new EditText(context);
        name.setSingleLine(true);
        name.setHint("给表情起个名字");
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
        if (original != null && !original.key.startsWith("legacy:")) name.setText(original.name);
        LinearLayout input = new LinearLayout(context);
        input.setPadding(dp(context, 20), 0, dp(context, 20), 0);
        input.addView(name, -1, -2);
        AlertDialog naming = new AlertDialog.Builder(context).setTitle("存到我的表情").setView(input)
                .setNegativeButton("取消", null).setPositiveButton("保存并使用", null).create();
        naming.show();
        naming.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        name.requestFocus();
        naming.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String title = name.getText().toString().trim();
            if (title.isEmpty()) { name.setError("请输入名称"); return; }
            if (use(title, true)) naming.dismiss();
        });
    }

    private boolean use(String name, boolean keep) {
        if (!canvas.hasInk()) return false;
        String id = Store.id();
        String label = name == null ? original == null ? "手绘心情" : original.name : name;
        MoodArt art = MoodArt.drawing("drawing:" + id, label, canvas.data(), canvas.base());
        if (keep && !Store.save(store.content, MoodArt.LIBRARY, Store.item("id", id,
                "created", System.currentTimeMillis(), MoodArt.FIELD, art.data()))) {
            Toast.makeText(context, "表情未保存，请重试", Toast.LENGTH_SHORT).show();
            return false;
        }
        dialog.dismiss();
        complete.accept(art, keep);
        return true;
    }

    private void selectTool(Button draw, Button erase, boolean erasing) {
        canvas.setErasing(erasing);
        draw.setSelected(!erasing);
        erase.setSelected(erasing);
        draw.setBackground(surface(context, erasing ? WHITE : MINT, 14, LINE));
        erase.setBackground(surface(context, erasing ? MINT : WHITE, 14, LINE));
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private void addWeighted(LinearLayout row, Button button) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -2, 1);
        size.setMargins(dp(context, 2), dp(context, 4), dp(context, 2), dp(context, 3));
        row.addView(button, size);
    }

    private Button action(String label, Runnable invoke) {
        Button button = new Button(context);
        JournalStyle.button(button, false);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{0xff7a8c80, GREEN}));
        button.setOnClickListener(view -> invoke.run());
        return button;
    }

    private TextView text(String label, int size) {
        TextView text = new TextView(context);
        text.setTextColor(INK);
        text.setTextSize(size);
        text.setText(label);
        return text;
    }
}
