package org.stanatny.libretvtv;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public final class LibraryEntryTest {
    @Test
    public void historyKeepsEachMovieWithItsRecordInInputOrder() throws Exception {
        JSONObject recent = record(movie("b", "2"), 3, 75_000L, false);
        JSONObject older = record(movie("a", "1"), 0, 12_000L, false);

        List<LibraryEntry> entries = LibraryEntry.fromHistory(Arrays.asList(recent, older));

        assertEquals(2, entries.size());
        assertSame(recent.getJSONObject("movie"), entries.get(0).movie);
        assertSame(recent, entries.get(0).progress);
        assertSame(older.getJSONObject("movie"), entries.get(1).movie);
        assertSame(older, entries.get(1).progress);
    }

    @Test
    public void favoritesKeepSavedOrderAndMatchSameTitleBySourceAndId() throws Exception {
        JSONObject first = movie("a", "1");
        JSONObject otherSource = movie("b", "1");
        JSONObject otherId = movie("a", "2");
        JSONObject unwatched = movie("b", "2");
        JSONObject recent = record(movie("a", "2"), 3, 5_000L, false);
        JSONObject unrelated = record(movie("c", "3"), 7, 6_000L, false);
        JSONObject older = record(movie("b", "1"), 1, 7_000L, false);
        JSONObject oldest = record(movie("a", "1"), 2, 8_000L, false);

        List<LibraryEntry> entries = LibraryEntry.fromFavorites(
                Arrays.asList(first, otherSource, otherId, unwatched),
                Arrays.asList(recent, unrelated, older, oldest));

        assertEquals(4, entries.size());
        assertSame(first, entries.get(0).movie);
        assertSame(oldest, entries.get(0).progress);
        assertSame(otherSource, entries.get(1).movie);
        assertSame(older, entries.get(1).progress);
        assertSame(otherId, entries.get(2).movie);
        assertSame(recent, entries.get(2).progress);
        assertSame(unwatched, entries.get(3).movie);
        assertNull(entries.get(3).progress);
    }

    @Test
    public void favoriteWithoutHistoryRequiresEpisodeSelection() throws Exception {
        LibraryEntry entry = LibraryEntry.fromFavorites(
                Collections.singletonList(movie("a", "1")), Collections.emptyList()).get(0);

        assertEquals(-1, entry.resumeIndex(12, true));
        assertEquals(-1, entry.resumeIndex(12, false));
        assertEquals(0L, entry.positionFor(0));
    }

    @Test
    public void resumesOnlyThePreviouslyWatchedEpisode() throws Exception {
        LibraryEntry entry = entry(2, 87_654L, false);

        assertEquals(2, entry.resumeIndex(3, true));
        assertEquals(2, entry.resumeIndex(3, false));
        assertEquals(87_654L, entry.positionFor(2));
        assertEquals(0L, entry.positionFor(1));
        assertEquals(0L, entry.positionFor(3));
    }

    @Test
    public void unavailableOrInvalidEpisodeRequiresSelectionInsteadOfStartingOver() throws Exception {
        LibraryEntry entry = entry(2, 20_000L, false);

        assertEquals(-1, entry.resumeIndex(2, true));
        assertEquals(-1, entry.resumeIndex(2, false));
        assertEquals(-1, entry.resumeIndex(0, true));
        assertEquals(-1, entry(-1, 20_000L, false).resumeIndex(3, true));
    }

    @Test
    public void finishedEpisodeAdvancesOnlyWhenRequestedAndNeverReusesPosition() throws Exception {
        LibraryEntry entry = entry(0, 55_000L, true);

        assertEquals(1, entry.resumeIndex(2, true));
        assertEquals(0, entry.resumeIndex(2, false));
        assertEquals(0L, entry.positionFor(0));
        assertEquals(0L, entry.positionFor(1));
    }

    @Test
    public void finishedFinalEpisodeWaitsForSelectionUntilAnotherEpisodeAppears() throws Exception {
        LibraryEntry entry = entry(4, 0L, true);

        assertEquals(-1, entry.resumeIndex(5, true));
        assertEquals(4, entry.resumeIndex(5, false));
        assertEquals(5, entry.resumeIndex(6, true));
    }

    @Test
    public void negativePositionIsClampedWithoutChangingEpisode() throws Exception {
        LibraryEntry entry = entry(0, -1_000L, false);

        assertEquals(0, entry.resumeIndex(1, true));
        assertEquals(0L, entry.positionFor(0));
    }

    private static JSONObject movie(String source, String id) throws Exception {
        return new JSONObject().put("sourceKey", source).put("vodId", id).put("name", "星河漫游");
    }

    private static JSONObject record(JSONObject movie, int index, long positionMs, boolean finished)
            throws Exception {
        return new JSONObject().put("movie", movie).put("episodeIndex", index)
                .put("positionMs", positionMs).put("finished", finished);
    }

    private static LibraryEntry entry(int index, long positionMs, boolean finished) throws Exception {
        JSONObject movie = movie("a", "1");
        return new LibraryEntry(movie, record(movie, index, positionMs, finished));
    }
}
