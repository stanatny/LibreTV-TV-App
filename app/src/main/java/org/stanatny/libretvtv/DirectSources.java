package org.stanatny.libretvtv;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The direct catalog stores only plain Apple CMS endpoints and per-device choices. */
final class DirectSources {
    private static final String CATALOG = "direct_catalog_v1";
    static final int LIMIT = 32;
    private DirectSources() {}

    /** Remote-friendly shortcut for manual entry only. Never rewrite URLs during import. */
    static String enteredUrl(String value) {
        String raw = value.trim();
        if (!raw.contains("://")) raw = "https://" + raw;
        URI parsed = URI.create(raw);
        String path = parsed.getRawPath();
        if ("".equals(path) || "/".equals(path)) {
            return ApiClient.normalizeBaseUrl(raw) + "/api.php/provide/vod";
        }
        return canonical(raw);
    }

    static String canonical(String raw) {
        if (raw == null || raw.length() > 512) throw new IllegalArgumentException();
        URI uri = URI.create(raw.trim());
        if (!"/api.php/provide/vod".equals(uri.getRawPath())
                && !"/api.php/provide/vod/".equals(uri.getRawPath())) throw new IllegalArgumentException();
        if (uri.getRawQuery() != null || uri.getRawFragment() != null
                || uri.getRawUserInfo() != null || uri.getHost() == null || uri.getScheme() == null) throw new IllegalArgumentException();
        return ApiClient.normalizeBaseUrl(uri.getScheme() + "://" + uri.getRawAuthority()) + "/api.php/provide/vod";
    }

    static JSONObject source(String name, String raw) {
        String endpoint = canonical(raw);
        String label = name == null ? "" : name.trim();
        if (label.isEmpty()) label = URI.create(endpoint).getHost();
        if (label.length() > 64 || label.matches("(?s).*[\\p{Cntrl}\\u202A-\\u202E\\u2066-\\u2069].*")) {
            throw new IllegalArgumentException();
        }
        // A stable, public identifier, independent of server ordering and display labels.
        String id = "direct_" + UUID.nameUUIDFromBytes(endpoint.getBytes(StandardCharsets.UTF_8));
        try {
            return new JSONObject().put("key", id).put("name", label).put("url", endpoint)
                    .put("isAdult", false).put("enabled", true);
        } catch (JSONException impossible) { throw new IllegalArgumentException(); }
    }

    static JSONArray load(SharedPreferences prefs) {
        if (!prefs.contains(CATALOG)) return presets();
        try { return read(new JSONArray(prefs.getString(CATALOG, "[]")), true); }
        catch (JSONException | RuntimeException ignored) { return new JSONArray(); }
    }

    static JSONArray presets() {
        try { return read(new JSONArray(BuildConfig.PUBLIC_SOURCES), false); }
        catch (JSONException ignored) { return new JSONArray(); }
    }

    static void save(SharedPreferences prefs, JSONArray sources) {
        JSONArray clean = read(sources, true);
        if (clean.length() != sources.length()) throw new IllegalArgumentException();
        prefs.edit().putString(CATALOG, clean.toString()).apply();
    }

    private static JSONArray read(JSONArray sources, boolean local) {
        JSONArray out = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < sources.length() && out.length() < LIMIT; i++) {
            JSONObject raw = sources.optJSONObject(i);
            if (raw == null || raw.optBoolean("isAdult")) continue;
            try {
                JSONObject src = source(raw.optString("name", ""), raw.optString("url", ""));
                if (local) src.put("enabled", raw.optBoolean("enabled", true));
                if (seen.add(src.getString("key"))) out.put(src);
            } catch (IllegalArgumentException | JSONException ignored) { /* Skip unsupported sources. */ }
        }
        return out;
    }

    static final class Merge {
        final JSONArray all;
        final Map<String, String> oldToNew = new HashMap<>();
        final Set<String> matched = new HashSet<>();
        int skipped;
        Merge(JSONArray existing, JSONArray extra) {
            all = read(existing, true);
            Set<String> seen = new HashSet<>();
            Set<String> ambiguous = new HashSet<>();
            for (int i = 0; i < all.length(); i++) seen.add(all.optJSONObject(i).optString("key"));
            for (int i = 0; i < extra.length(); i++) {
                JSONObject raw = extra.optJSONObject(i);
                if (raw == null || raw.optBoolean("isAdult")) { skipped++; continue; }
                JSONObject item;
                try { item = source(raw.optString("name", ""), raw.optString("url", "")); }
                catch (IllegalArgumentException ignored) { skipped++; continue; }
                String key = item.optString("key");
                if (!seen.contains(key)) {
                    if (all.length() == LIMIT) { skipped++; continue; }
                    all.put(item);
                    seen.add(key);
                }
                matched.add(key);
                String previous = raw.optString("key", "");
                if (!previous.matches("[A-Za-z0-9_.-]{1,256}") || ambiguous.contains(previous)) continue;
                String old = oldToNew.put(previous, key);
                if (old != null && !old.equals(key)) {
                    oldToNew.remove(previous);
                    ambiguous.add(previous);
                }
            }
        }

        String summary() {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < all.length(); i++) {
                JSONObject item = all.optJSONObject(i);
                if (!matched.contains(item.optString("key"))) continue;
                URI uri = URI.create(item.optString("url"));
                out.append("\n").append(item.optString("name")).append("  ·  ")
                        .append(uri.getScheme()).append("://").append(uri.getRawAuthority());
            }
            return out.toString();
        }
    }
}
