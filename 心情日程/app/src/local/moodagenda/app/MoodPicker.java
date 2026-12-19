package local.moodagenda.app;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.ArrayList;

import java.util.List;

import static local.moodagenda.app.JournalStyle.*;

final class MoodPicker extends LinearLayout {
    private static final String LIBRARY_TAB = "moodLibraryTab";
    private final Activity activity;
    private final Store store;
    private final Button presetsTab;
    private final Button libraryTab;
    private final Button draw;
    private final Button clear;
    private final LinearLayout gallery;
    private final LinearLayout selection;
    private final LinearLayout artwork;
    private final TextView caption;
    private final LinearLayout tabs;
    private boolean showLibrary;
    private MoodArt selected;

    MoodPicker(Activity activity, Store store, MoodArt original) {
        super(activity);
        this.activity = activity;
        this.store = store;
        setOrientation(VERTICAL);
        selected = original;
        showLibrary = store.content.getBoolean(LIBRARY_TAB, false);

        selection = new LinearLayout(activity);
        selection.setGravity(Gravity.CENTER_VERTICAL);
        selection.setMinimumHeight(size(52));
        addView(selection, -1, -2);
        artwork = new LinearLayout(activity);
        selection.addView(artwork, size(50), size(50));
        caption = label("", 15);
        caption.setPadding(size(6), 0, size(5), 0);
        selection.addView(caption, new LayoutParams(0, -2, 1));
        clear = button("清除表情", () -> choose(null));
        selection.addView(clear, -2, -2);

        tabs = new LinearLayout(activity);
        presetsTab = button("内置表情", () -> switchTab(false));
        libraryTab = button("我的表情", () -> switchTab(true));
        tabs.addView(presetsTab, spaced(0, -2, 1));
        tabs.addView(libraryTab, spaced(0, -2, 1));
        addView(tabs, -1, -2);
        gallery = new LinearLayout(activity);
        gallery.setOrientation(VERTICAL);
        addView(gallery, -1, -2);

        draw = button("画出我的心情", () -> new MoodDrawing(activity, store, selected, (art, saved) -> {
            selected = art;
            if (saved) switchTab(true);
            else refresh();
        }).show());
        addView(draw, spaced(-1, -2, 0));
        refresh();
    }

    MoodArt choice() { return selected; }

    

    private void switchTab(boolean library) {
        showLibrary = library;
        store.content.edit().putBoolean(LIBRARY_TAB, library).apply();
        refresh();
    }

    private void choose(MoodArt art) {
        selected = art;
        refresh();
    }

    private void refresh() {
        artwork.removeAllViews();
        artwork.setVisibility(selected == null ? GONE : VISIBLE);
        clear.setVisibility(selected == null ? GONE : VISIBLE);
        caption.setText(selected != null ? selected.name : "选个表情");
        caption.setSingleLine(true);
        caption.setEllipsize(TextUtils.TruncateAt.END);
        if (selected != null) artwork.addView(selected.view(activity, 28), -1, -1);
        draw.setText(selected != null && selected.strokes != null ? "继续画这张表情" : "画出我的心情");
        tabStyle(presetsTab, !showLibrary);
        tabStyle(libraryTab, showLibrary);
        gallery.removeAllViews();

        List<MoodArt> entries = new ArrayList<>();
        if (showLibrary) {
            List<JSONObject> saved = Store.list(store.content, MoodArt.LIBRARY);
            saved.sort((first, second) -> Long.compare(second.optLong("created"), first.optLong("created")));
            for (JSONObject item : saved) {
                MoodArt art = MoodArt.fromRecord(item);
                if (art != null) entries.add(art);
            }
        } else {
            for (MoodFace.Kind face : MoodFace.Kind.values()) entries.add(MoodArt.preset(face));
        }
        if (entries.isEmpty()) {
            TextView empty = label("画一个表情存到这里，下次就能直接选。", 14);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(size(12), size(18), size(12), size(18));
            gallery.addView(empty, -1, -2);
        }
        for (int start = 0; start < entries.size(); start += 3) {
            LinearLayout row = new LinearLayout(activity);
            gallery.addView(row, -1, -2);
            for (int column = 0; column < 3; column++) {
                int index = start + column;
                View cell = index < entries.size() ? card(entries.get(index)) : new View(activity);
                row.addView(cell, spaced(0, size(82), 1));
            }
        }
    }

    private View card(MoodArt art) {
        boolean checked = selected != null && art.key.equals(selected.key);
        LinearLayout tile = new LinearLayout(activity);
        tile.setOrientation(VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setSelected(checked);
        tile.setFocusable(true);
        tile.setContentDescription(art.name);
        tile.setBackground(new RippleDrawable(ColorStateList.valueOf(0x254e8662),
                surface(activity, checked ? MINT : WHITE, 14, checked ? GREEN : LINE), null));
        tile.setOnClickListener(view -> choose(art));
        View face = art.view(activity, 30);
        face.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        tile.addView(face, size(54), size(54));
        TextView name = label(art.name, 13);
        name.setGravity(Gravity.CENTER);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(size(5), 0, size(5), 0);
        name.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (checked) name.setTypeface(Typeface.DEFAULT_BOLD);
        tile.addView(name, -1, -2);
        return tile;
    }

    private void tabStyle(Button tab, boolean active) {
        tab.setSelected(active);
        tab.setBackground(new RippleDrawable(ColorStateList.valueOf(0x254e8662),
                surface(activity, active ? MINT : WHITE, 14, active ? GREEN : LINE), null));
    }

    private Button button(String title, Runnable action) {
        Button button = new Button(activity);
        JournalStyle.button(button, false);
        button.setAllCaps(false);
        button.setText(title);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private TextView label(String title, int size) {
        TextView text = new TextView(activity);
        text.setText(title);
        text.setTextSize(size);
        text.setTextColor(INK);
        return text;
    }

    private LayoutParams spaced(int width, int height, float weight) {
        LayoutParams parameters = new LayoutParams(width, height, weight);
        parameters.setMargins(size(3), size(3), size(3), size(3));
        return parameters;
    }

    private int size(int dp) {
        return JournalStyle.dp(activity, dp);
    }
}
