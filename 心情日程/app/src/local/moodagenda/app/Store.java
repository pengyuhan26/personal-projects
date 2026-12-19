package local.moodagenda.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.UserManager;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class Store {
    final SharedPreferences content;
    final SharedPreferences timers;

    Store(Context context) {
        content = context.getSystemService(UserManager.class).isUserUnlocked()
                ? context.getSharedPreferences("entries", Context.MODE_PRIVATE) : null;
        timers = context.createDeviceProtectedStorageContext()
                .getSharedPreferences("timers", Context.MODE_PRIVATE);
    }

    static String id() {
        return UUID.randomUUID().toString();
    }

    static JSONObject item(Object... fields) {
        JSONObject result = new JSONObject();
        for (int i = 0; i < fields.length; i += 2) {
            put(result, (String) fields[i], fields[i + 1]);
        }
        return result;
    }

    static void put(JSONObject object, String key, Object value) {
        try {
            object.put(key, value);
        } catch (JSONException impossible) {
            throw new IllegalArgumentException(key, impossible);
        }
    }

    static JSONObject get(SharedPreferences prefs, String key) {
        try {
            return new JSONObject(prefs.getString(key, "{}"));
        } catch (JSONException invalid) {
            return new JSONObject();
        }
    }

    static List<JSONObject> list(SharedPreferences prefs, String prefix) {
        List<JSONObject> items = new ArrayList<>();
        for (String key : prefs.getAll().keySet()) {
            if (!key.startsWith(prefix)) continue;
            JSONObject item = get(prefs, key);
            if (item.has("id")) items.add(item);
        }
        return items;
    }

    static boolean save(SharedPreferences prefs, String prefix, JSONObject item) {
        return prefs.edit().putString(prefix + item.optString("id"), item.toString()).commit();
    }

    static boolean remove(SharedPreferences prefs, String prefix, String id) {
        return prefs.edit().remove(prefix + id).commit();
    }
}
