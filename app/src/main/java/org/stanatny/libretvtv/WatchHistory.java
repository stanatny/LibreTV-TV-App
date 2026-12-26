package org.stanatny.libretvtv;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Device-local viewing positions, isolated by the normalized LibreTV origin. */
public final class WatchHistory {
    public static final String PREFERENCES_NAME = "watch_history_v1";
    private static final int MAX_ENTRIES = 50;
    private static final int MAX_PROGRESS = MAX_ENTRIES + FavoriteStore.MAX_ENTRIES;
    private static final int MAX_STORED_CHARS = 3 * 1024 * 1024;
    private static final Pattern SOURCE_ID = Pattern.compile("[A-Za-z0-9_.-]{1,256}");
    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{1,256}");
    private static final Object LOCK = FavoriteStore.LOCK;
    private final SharedPreferences preferences;
    private final FavoriteStore favorites;

    public WatchHistory(Context context) {
        if (context == null) throw new IllegalArgumentException("需要应用上下文。");
        preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
        favorites = new FavoriteStore(context);
    }

    /** Latest first; every returned list/record/movie is independent of stored data. */
    public List<JSONObject> list(String server) {
        String origin = DirectLibrary.normalizeOrigin(server);
        synchronized (LOCK) { return readLatest(origin, MAX_ENTRIES); }
    }

    /** Includes older bookmarks' progress without exposing it in the recent list. */
    public List<JSONObject> listWithFavorites(String server) {
        String origin = DirectLibrary.normalizeOrigin(server);
        synchronized (LOCK) { return read(origin); }
    }

    public JSONObject find(String server, String sourceKey, String vodId) {
        String origin = DirectLibrary.normalizeOrigin(server);
        String source = requireId(sourceKey, true);
        String id = requireId(vodId, false);
        synchronized (LOCK) {
            for (JSONObject record : read(origin)) {
                JSONObject movie = record.optJSONObject("movie");
                if (source.equals(movie.optString("sourceKey")) && id.equals(movie.optString("vodId"))) {
                    return record;
                }
            }
            return null;
        }
    }

    /** Call from a worker: durable commit may involve disk IO. */
    public void save(String server, JSONObject movie, int episodeIndex, long positionMs, long durationMs) {
        String origin = DirectLibrary.normalizeOrigin(server);
        JSONObject cleanMovie = sanitizeMovie(movie);
        if (cleanMovie == null) throw new IllegalArgumentException("影片信息不完整，无法保存观看记录。");
        synchronized (LOCK) {
            // Filter only after inserting the new play, when the 50th title may change.
            List<JSONObject> previous = readLatest(origin, MAX_PROGRESS);
            long updatedAt = Math.max(0, System.currentTimeMillis());
            for (JSONObject existing : previous) {
                long time = existing.optLong("updatedAt", 0);
                if (time >= updatedAt) updatedAt = time == Long.MAX_VALUE ? time : time + 1;
            }
            long position = Math.max(0, positionMs);
            long duration = Math.max(0, durationMs);
            boolean finished = isFinished(position, duration);
            try {
                JSONObject current = new JSONObject()
                        .put("movie", cleanMovie)
                        .put("episodeIndex", Math.max(0, episodeIndex))
                        .put("positionMs", finished ? 0 : position)
                        .put("durationMs", duration)
                        .put("finished", finished)
                        .put("updatedAt", updatedAt);
                List<JSONObject> output = new ArrayList<>();
                output.add(current);
                String identity = identity(cleanMovie);
                for (JSONObject existing : previous) {
                    if (!identity.equals(identity(existing.optJSONObject("movie")))) {
                        output.add(existing);
                    }
                }
                retainFavoritesBeyondRecent(origin, output);
                write(origin, output);
            } catch (JSONException error) {
                throw new IllegalStateException("无法保存观看记录，请重试。");
            }
        }
    }

    public void remove(String server, String sourceKey, String vodId) {
        String origin = DirectLibrary.normalizeOrigin(server);
        String source = requireId(sourceKey, true);
        String id = requireId(vodId, false);
        synchronized (LOCK) {
            List<JSONObject> output = new ArrayList<>();
            for (JSONObject record : read(origin)) {
                JSONObject movie = record.optJSONObject("movie");
                if (!source.equals(movie.optString("sourceKey")) || !id.equals(movie.optString("vodId"))) output.add(record);
            }
            write(origin, output);
        }
    }

    public void clear(String server) {
        String origin = DirectLibrary.normalizeOrigin(server);
        synchronized (LOCK) {
            if (!preferences.edit().remove(recordKey(origin)).commit()) {
                throw new IllegalStateException("无法清除观看记录，请重试。");
            }
        }
    }

    /** Caller holds LOCK. Preserve completion flags and timestamps, including after a retry. */
    void copyToDirect(String origin, Map<String, String> keys) {
        List<JSONObject> records = read(DirectLibrary.ID);
        int initialSize = records.size();
        for (JSONObject record : read(origin)) {
            if (DirectLibrary.remap(record.optJSONObject("movie"), keys)) records.add(record);
        }
        if (records.size() == initialSize) return;
        // Stable sort keeps the local entry on ties. Apply retention after merging all
        // candidates so a long list of non-favorites cannot displace an older bookmark.
        List<JSONObject> merged = latestUnique(records, records.size());
        retainFavoritesBeyondRecent(DirectLibrary.ID, merged);
        write(DirectLibrary.ID, merged);
    }

    private List<JSONObject> read(String origin) {
        List<JSONObject> records = readLatest(origin, MAX_PROGRESS);
        retainFavoritesBeyondRecent(origin, records);
        return records;
    }

    private List<JSONObject> readLatest(String origin, int limit) {
        ArrayList<JSONObject> records = new ArrayList<>();
        try {
            String raw = preferences.getString(recordKey(origin), null);
            if (raw == null || raw.length() > MAX_STORED_CHARS) return records;
            JSONArray saved = new JSONArray(raw);
            for (int i = 0; i < saved.length(); i++) {
                JSONObject record = sanitizeRecord(saved.optJSONObject(i));
                if (record != null) records.add(record);
            }
        } catch (JSONException | ClassCastException error) {
            // A malformed origin's history must not prevent opening the app.
            return new ArrayList<>();
        }
        return latestUnique(records, limit);
    }

    private static List<JSONObject> latestUnique(List<JSONObject> records, int limit) {
        Collections.sort(records, new Comparator<JSONObject>() {
            @Override public int compare(JSONObject left, JSONObject right) {
                return Long.compare(right.optLong("updatedAt", 0), left.optLong("updatedAt", 0));
            }
        });
        ArrayList<JSONObject> latest = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (JSONObject record : records) {
            if (seen.add(identity(record.optJSONObject("movie")))) latest.add(record);
            if (latest.size() == limit) break;
        }
        return latest;
    }

    private void retainFavoritesBeyondRecent(String origin, List<JSONObject> records) {
        if (records.size() <= MAX_ENTRIES) return;
        Set<String> ids = new HashSet<>();
        for (JSONObject movie : favorites.list(origin)) ids.add(identity(movie));
        for (int i = records.size() - 1; i >= MAX_ENTRIES; i--) {
            if (!ids.contains(identity(records.get(i).optJSONObject("movie")))) records.remove(i);
        }
    }

    private void write(String origin, List<JSONObject> records) {
        String raw = new JSONArray(records).toString();
        if (raw == null || raw.length() > MAX_STORED_CHARS
                || !preferences.edit().putString(recordKey(origin), raw).commit()) {
            throw new IllegalStateException("无法保存观看记录，请重试。");
        }
    }

    private static JSONObject sanitizeRecord(JSONObject record) {
        if (record == null) return null;
        JSONObject movie = sanitizeMovie(record.optJSONObject("movie"));
        if (movie == null) return null;
        long position = Math.max(0, record.optLong("positionMs", 0));
        long duration = Math.max(0, record.optLong("durationMs", 0));
        long episode = Math.max(0, Math.min(Integer.MAX_VALUE, record.optLong("episodeIndex", 0)));
        boolean finished = record.optBoolean("finished", false) || isFinished(position, duration);
        try {
            return new JSONObject().put("movie", movie).put("episodeIndex", (int) episode)
                    .put("positionMs", finished ? 0 : position).put("durationMs", duration)
                    .put("finished", finished).put("updatedAt", Math.max(0, record.optLong("updatedAt", 0)));
        } catch (JSONException error) { return null; }
    }

    // Both saved lists persist the same allowlisted metadata and use the same identity.
    static JSONObject sanitizeMovie(JSONObject movie) {
        if (movie == null || movie.isNull("sourceKey") || movie.isNull("vodId")) return null;
        if (!(movie.opt("sourceKey") instanceof String)
                || !(movie.opt("vodId") instanceof String || movie.opt("vodId") instanceof Number)) return null;
        try {
            String source = requireId(movie.optString("sourceKey", ""), true);
            String id = requireId(movie.optString("vodId", ""), false);
            String name = safeText(movie, "name", 512);
            // The UI supplies missing-title text in the current language.
            // Whitelisting prevents cached media URLs, auth data or arbitrary
            // response fields from being written into viewing history.
            return new JSONObject().put("sourceKey", source).put("vodId", id)
                    .put("sourceName", safeText(movie, "sourceName", 256))
                    .put("name", name).put("year", safeText(movie, "year", 64))
                    .put("area", safeText(movie, "area", 128))
                    .put("remarks", safeText(movie, "remarks", 512));
        } catch (IllegalArgumentException | JSONException error) { return null; }
    }

    private static String safeText(JSONObject object, String key, int maxLength) {
        Object value = object.opt(key);
        String text = value instanceof String || value instanceof Number ? String.valueOf(value).trim() : "";
        return text.length() > maxLength ? text.substring(0, maxLength) : text;
    }

    static String requireId(String value, boolean sourceKey) {
        String id = value == null ? "" : value.trim();
        if (!(sourceKey ? SOURCE_ID : VIDEO_ID).matcher(id).matches()) {
            throw new IllegalArgumentException("影片标识无效，请重新选择内容。");
        }
        return id;
    }

    private static boolean isFinished(long position, long duration) {
        // Opening a short clip at position zero is not already a completed watch.
        return duration > 0 && position > 0 && position >= Math.max(0, duration - 5000);
    }

    static String identity(JSONObject movie) {
        return movie.optString("sourceKey") + "\n" + movie.optString("vodId");
    }

    private static String recordKey(String origin) {
        return "server." + Base64.encodeToString(origin.getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }
}
