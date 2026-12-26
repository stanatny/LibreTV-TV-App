package org.stanatny.libretvtv;

import android.content.Context;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Map;

/** A local, non-network library. Only the caller's authenticated source mappings are eligible. */
final class DirectLibrary {
    // This value cannot be a normalized server root. It is never used as a network address.
    static final String ID = "local:direct";

    private final SearchHistory searches;
    private final FavoriteStore favorites;
    private final WatchHistory history;

    DirectLibrary(Context context) {
        searches = new SearchHistory(context);
        favorites = new FavoriteStore(context);
        history = new WatchHistory(context);
    }

    static String normalizeOrigin(String scope) {
        return ID.equals(scope) ? ID : ApiClient.normalizeBaseUrl(scope);
    }

    /**
     * Worker only. Each store merges into the direct library without modifying the server's
     * records. A failed disk write can be retried without duplicating or re-dating records.
     */
    void copyFrom(String server, Map<String, String> keyMap) {
        String origin = ApiClient.normalizeBaseUrl(server);
        Map<String, String> keys = new HashMap<>(keyMap);
        if (keys.isEmpty()) return;
        for (Map.Entry<String, String> mapping : keys.entrySet()) {
            mapping.setValue(WatchHistory.requireId(mapping.getValue(), true));
        }
        synchronized (FavoriteStore.LOCK) {
            // Progress outside the most recent 50 is retained only for existing favorites.
            favorites.copyToDirect(origin, keys);
            history.copyToDirect(origin, keys);
        }
        // Search terms belong to an origin, not to individual providers.
        searches.copyToDirect(origin);
    }

    /** Only called on detached, allowlisted metadata from a store read. */
    static boolean remap(JSONObject movie, Map<String, String> keys) {
        String direct = keys.get(movie.optString("sourceKey"));
        if (direct == null) return false;
        try {
            movie.put("sourceKey", direct);
            return true;
        } catch (JSONException invalid) {
            throw new IllegalArgumentException(invalid);
        }
    }
}
