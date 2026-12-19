package local.moodagenda.app;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

final class MoodArt {
    static final String FIELD = "moodArt";
    static final String LIBRARY = "moodSticker:";
    private static final String[] LEGACY = {"😊", "😌", "😐", "😣", "😢", "😴"};
    private static final String[] LEGACY_NAMES = {"开心", "放松", "平常", "紧张", "难过", "疲倦"};
    private static final int[] LEGACY_BACKGROUNDS = {
            0xfffae8a9, 0xffd8edcd, 0xffdae9e6, 0xffffe2bc, 0xffe2e1f3, 0xffdbe9f7
    };
    final String key;
    final String name;
    final MoodFace.Kind preset;
    final String emoji;
    final JSONArray strokes;
    final int base;

    private MoodArt(String key, String name, MoodFace.Kind preset, String emoji, JSONArray strokes, int base) {
        this.key = key;
        this.name = name;
        this.preset = preset;
        this.emoji = emoji;
        this.strokes = strokes;
        this.base = base;
    }

    static MoodArt preset(MoodFace.Kind face) {
        return new MoodArt("face:" + face.name(), face.title, face, "", null, 0);
    }

    static MoodArt drawing(String key, String name, JSONArray strokes, int base) {
        return new MoodArt(key, name, null, "", strokes, base);
    }

    private static MoodArt emoji(String value) {
        String name = value;
        for (int i = 0; i < LEGACY.length; i++) if (LEGACY[i].equals(value)) name = LEGACY_NAMES[i];
        return new MoodArt("emoji:" + value, name, null, value, null, 0);
    }

    static MoodArt fromRecord(JSONObject entry) {
        if (entry == null) return null;
        JSONObject data = entry.optJSONObject(FIELD);
        if (data != null) {
            String preset = data.optString("preset");
            for (MoodFace.Kind face : MoodFace.Kind.values()) if (face.name().equals(preset)) return preset(face);
            JSONArray strokes = data.optJSONArray("strokes");
            if (strokes != null && strokes.length() > 0) {
                return drawing(data.optString("key"), data.optString("name", "手绘心情"), strokes, data.optInt("base"));
            }
            String emoji = data.optString("emoji");
            if (!emoji.isEmpty()) return emoji(emoji);
        }
        JSONArray old = entry.optJSONArray("drawing");
        if (old != null && old.length() > 0) {
            return drawing("legacy:" + entry.optString("id"), "手绘心情", old, 0);
        }
        String value = entry.optString("mood");
        return value.isEmpty() ? null : emoji(value);
    }

    JSONObject data() {
        return Store.item("key", key, "name", name, "preset", preset == null ? "" : preset.name(),
                "emoji", emoji, "strokes", strokes, "base", base);
    }

    int calendarBackground() {
        if (strokes != null && base == 0) return 0xfffff7df;
        for (int i = 0; i < LEGACY.length; i++) if (LEGACY[i].equals(emoji)) return LEGACY_BACKGROUNDS[i];
        return android.graphics.Color.TRANSPARENT;
    }

    View view(Context context, int emojiSize) {
        View face;
        if (preset != null) face = new MoodFace(context, preset);
        else if (strokes != null) face = new MoodCanvas(context, strokes, base, false);
        else {
            TextView symbol = new TextView(context);
            symbol.setText(emoji);
            symbol.setGravity(Gravity.CENTER);
            symbol.setTextSize(emojiSize);
            face = symbol;
        }
        face.setContentDescription(strokes != null ? "手绘心情 · " + name : name);
        return face;
    }
}
