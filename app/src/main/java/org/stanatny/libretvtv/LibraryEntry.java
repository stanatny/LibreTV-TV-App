package org.stanatny.libretvtv;

import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A movie and its optional position, joined within a single server. */
final class LibraryEntry {
    final JSONObject movie;
    final JSONObject progress;

    LibraryEntry(JSONObject movie, JSONObject progress) {
        this.movie = movie;
        this.progress = progress;
    }

    static List<LibraryEntry> fromHistory(List<JSONObject> history) {
        List<LibraryEntry> entries = new ArrayList<>();
        for (JSONObject record : history) entries.add(new LibraryEntry(record.optJSONObject("movie"), record));
        return entries;
    }

    static List<LibraryEntry> fromFavorites(List<JSONObject> saved, List<JSONObject> history) {
        Map<String, JSONObject> positions = new HashMap<>();
        for (JSONObject record : history) {
            positions.put(WatchHistory.identity(record.optJSONObject("movie")), record);
        }
        List<LibraryEntry> entries = new ArrayList<>();
        for (JSONObject movie : saved) {
            entries.add(new LibraryEntry(movie, positions.get(WatchHistory.identity(movie))));
        }
        return entries;
    }

    /** Check against the fresh episode list. -1 means ask the viewer to pick. */
    int resumeIndex(int count, boolean advanceFinished) {
        if (progress == null) return -1;
        int index = progress.optInt("episodeIndex", -1);
        if (index < 0 || index >= count) return -1;
        if (advanceFinished && progress.optBoolean("finished")) {
            return index + 1 < count ? index + 1 : -1;
        }
        return index;
    }

    long positionFor(int index) {
        if (progress == null || progress.optBoolean("finished") || index != progress.optInt("episodeIndex", -1)) return 0;
        return Math.max(0, progress.optLong("positionMs"));
    }
}
