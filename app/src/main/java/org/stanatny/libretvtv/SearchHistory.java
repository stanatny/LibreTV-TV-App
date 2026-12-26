package org.stanatny.libretvtv;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import org.json.JSONArray;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Device-local recent search terms, independently scoped to each LibreTV origin. */
public final class SearchHistory {
    public static final String PREFERENCES_NAME = "search_history_v1";
    public static final int MAX_ENTRIES = 20;
    public static final int MAX_QUERY_CODE_POINTS = 200;
    private static final int MAX_SERIALIZED_CHARS = 64 * 1024;
    private static final Object LOCK = new Object();

    private final SharedPreferences preferences;

    public SearchHistory(Context context) {
        if (context == null) throw new IllegalArgumentException("需要应用上下文。");
        Context app = context.getApplicationContext();
        preferences = (app == null ? context : app).getSharedPreferences(
                PREFERENCES_NAME, Context.MODE_PRIVATE);
    }

    /** Returns a detached most-recent-first list; unreadable records behave as empty. */
    public List<String> list(String server) {
        String key = recordKey(server);
        synchronized (LOCK) {
            return readLocked(key);
        }
    }

    /** Adds a trimmed term, moving an existing exact match to the front. */
    public void add(String server, String query) {
        String key = recordKey(server);
        String normalized = normalizeQuery(query);
        if (normalized == null) return;
        synchronized (LOCK) {
            List<String> terms = readLocked(key);
            terms.remove(normalized);
            terms.add(0, normalized);
            while (terms.size() > MAX_ENTRIES) terms.remove(terms.size() - 1);
            writeLocked(key, terms);
        }
    }

    /** Removes one normalized term without changing another server's records. */
    public void remove(String server, String query) {
        String key = recordKey(server);
        String normalized = normalizeQuery(query);
        if (normalized == null) return;
        synchronized (LOCK) {
            List<String> terms = readLocked(key);
            terms.remove(normalized);
            writeLocked(key, terms);
        }
    }

    /** Clears only the selected origin, durably before this method returns. */
    public void clear(String server) {
        String key = recordKey(server);
        synchronized (LOCK) {
            if (!preferences.edit().remove(key).commit()) {
                throw new IllegalStateException("无法清除最近搜索，请重试。");
            }
        }
    }

    /** Keep existing direct searches first, preserving both lists' original order. */
    void copyToDirect(String server) {
        synchronized (LOCK) {
            String key = recordKey(DirectLibrary.ID);
            List<String> terms = readLocked(key);
            int initialSize = terms.size();
            for (String term : readLocked(recordKey(server))) {
                if (terms.size() == MAX_ENTRIES) break;
                if (!terms.contains(term)) terms.add(term);
            }
            if (terms.size() != initialSize) writeLocked(key, terms);
        }
    }

    private List<String> readLocked(String key) {
        List<String> result = new ArrayList<>();
        try {
            String encoded = preferences.getString(key, null);
            if (encoded == null || encoded.length() > MAX_SERIALIZED_CHARS) return result;
            JSONArray array = new JSONArray(encoded);
            for (int i = 0; i < array.length() && result.size() < MAX_ENTRIES; i++) {
                Object value = array.opt(i);
                if (!(value instanceof String)) continue;
                String term = normalizeQuery((String) value);
                if (term != null && !result.contains(term)) result.add(term);
            }
        } catch (Exception ignored) {
            // A partial/corrupt preference must not prevent opening the TV app.
            // The next add/remove replaces it with a valid bounded record.
            result.clear();
        }
        return result;
    }

    private void writeLocked(String key, List<String> terms) {
        SharedPreferences.Editor editor = preferences.edit();
        if (terms.isEmpty()) editor.remove(key);
        else {
            JSONArray array = new JSONArray();
            for (String term : terms) array.put(term);
            editor.putString(key, array.toString());
        }
        if (!editor.commit()) throw new IllegalStateException("无法保存最近搜索，请重试。");
    }

    private static String normalizeQuery(String query) {
        if (query == null) return null;
        String value = query.trim();
        if (value.isEmpty()) return null;
        if (value.codePointCount(0, value.length()) > MAX_QUERY_CODE_POINTS) {
            value = value.substring(0, value.offsetByCodePoints(0, MAX_QUERY_CODE_POINTS));
        }
        return value;
    }

    private static String recordKey(String server) {
        String normalized = DirectLibrary.normalizeOrigin(server);
        return "server." + Base64.encodeToString(normalized.getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }
}
