package org.stanatny.libretvtv;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Local bookmarks. Progress belongs only to WatchHistory and can be cleared independently. */
public final class FavoriteStore {
    public static final String PREFERENCES_NAME = "favorites_v1";
    public static final int MAX_ENTRIES = 200;
    private static final int MAX_STORED_CHARS = 2 * 1024 * 1024;
    // WatchHistory also uses this lock when retaining progress for saved titles.
    static final Object LOCK = new Object();
    private final SharedPreferences preferences;

    public FavoriteStore(Context context) {
        if (context == null) throw new IllegalArgumentException("需要应用上下文。");
        preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
    }

    /** Most recently opened or added first. Returned movies are detached from persisted data. */
    public List<JSONObject> list(String server) {
        String key = recordKey(server);
        synchronized (LOCK) { return read(key); }
    }

    public boolean contains(String server, JSONObject movie) {
        JSONObject clean = WatchHistory.sanitizeMovie(movie);
        return clean != null && indexOf(list(server), clean) >= 0;
    }

    /** Run writes on a worker. Refreshing an existing bookmark never uses another slot. */
    public void add(String server, JSONObject movie) {
        String key = recordKey(server);
        JSONObject clean = WatchHistory.sanitizeMovie(movie);
        if (clean == null) throw ClientError.FAVORITE_ADD.input();
        synchronized (LOCK) {
            List<JSONObject> items = read(key);
            int index = indexOf(items, clean);
            if (index >= 0) items.remove(index);
            if (items.size() >= MAX_ENTRIES) {
                throw ClientError.FAVORITES_FULL.storage();
            }
            items.add(0, clean);
            write(key, items);
        }
    }

    /** Reorder the saved row only. An in-flight open must never restore a removed favorite. */
    void moveToFront(String server, JSONObject movie) {
        String key = recordKey(server);
        JSONObject clean = WatchHistory.sanitizeMovie(movie);
        if (clean == null) return;
        synchronized (LOCK) {
            List<JSONObject> items = read(key);
            int index = indexOf(items, clean);
            if (index <= 0) return;
            items.add(0, items.remove(index));
            write(key, items);
        }
    }

    public void remove(String server, JSONObject movie) {
        String key = recordKey(server);
        JSONObject clean = WatchHistory.sanitizeMovie(movie);
        if (clean == null) throw ClientError.FAVORITE_REMOVE.input();
        synchronized (LOCK) {
            List<JSONObject> items = read(key);
            int index = indexOf(items, clean);
            if (index < 0) return;
            items.remove(index);
            write(key, items);
        }
    }

    public void clear(String server) {
        String key = recordKey(server);
        synchronized (LOCK) {
            if (!preferences.edit().remove(key).commit()) {
                throw ClientError.FAVORITES_CLEAR.storage();
            }
        }
    }

    /** Caller holds LOCK. Never evict a local bookmark or silently truncate an import. */
    void copyToDirect(String server, Map<String, String> keys) {
        String key = recordKey(DirectLibrary.ID);
        List<JSONObject> items = read(key);
        int initialSize = items.size();
        for (JSONObject movie : read(recordKey(server))) {
            if (!DirectLibrary.remap(movie, keys) || indexOf(items, movie) >= 0) continue;
            if (items.size() >= MAX_ENTRIES) throw ClientError.FAVORITES_FULL.storage();
            items.add(movie);
        }
        if (items.size() != initialSize) write(key, items);
    }

    private List<JSONObject> read(String key) {
        List<JSONObject> items = new ArrayList<>();
        try {
            String raw = preferences.getString(key, null);
            if (raw == null || raw.length() > MAX_STORED_CHARS) return items;
            JSONArray saved = new JSONArray(raw);
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < saved.length() && items.size() < MAX_ENTRIES; i++) {
                JSONObject movie = WatchHistory.sanitizeMovie(saved.optJSONObject(i));
                if (movie != null && seen.add(WatchHistory.identity(movie))) items.add(movie);
            }
        } catch (JSONException | ClassCastException ignored) {
            // A malformed preference must not block other servers or the rest of the app.
            items.clear();
        }
        return items;
    }

    private void write(String key, List<JSONObject> items) {
        SharedPreferences.Editor editor = preferences.edit();
        if (items.isEmpty()) editor.remove(key);
        else {
            String raw = new JSONArray(items).toString();
            if (raw == null || raw.length() > MAX_STORED_CHARS) {
                throw ClientError.FAVORITES_LARGE.storage();
            }
            editor.putString(key, raw);
        }
        if (!editor.commit()) throw ClientError.FAVORITES_SAVE.storage();
    }

    private static int indexOf(List<JSONObject> items, JSONObject movie) {
        String id = WatchHistory.identity(movie);
        for (int i = 0; i < items.size(); i++) {
            if (id.equals(WatchHistory.identity(items.get(i)))) return i;
        }
        return -1;
    }

    private static String recordKey(String server) {
        String origin = DirectLibrary.normalizeOrigin(server);
        return "server." + Base64.encodeToString(origin.getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }
}
