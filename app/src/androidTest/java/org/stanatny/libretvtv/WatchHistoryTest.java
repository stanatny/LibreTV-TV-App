package org.stanatny.libretvtv;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.util.Base64;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.*;

/** Synthetic metadata only; every test redirects both stores to isolated preferences. */
@RunWith(AndroidJUnit4.class)
public final class WatchHistoryTest {
    private static final String A = "http://history-a.invalid:8899";
    private static final String B = "http://history-b.invalid:8899";
    private Context context;
    private SharedPreferences testPreferences;
    private SharedPreferences testFavorites;
    private WatchHistory history;

    @Before public void setUp() {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String filename = "watch_history_test_" + UUID.randomUUID();
        testPreferences = target.getSharedPreferences(filename, Context.MODE_PRIVATE);
        testFavorites = target.getSharedPreferences(filename + "_favorites", Context.MODE_PRIVATE);
        context = new ContextWrapper(target) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                if (WatchHistory.PREFERENCES_NAME.equals(name)) return testPreferences;
                if (FavoriteStore.PREFERENCES_NAME.equals(name)) return testFavorites;
                throw new AssertionError("Unexpected preference file requested by history");
            }
        };
        history = new WatchHistory(context);
    }

    @After public void tearDown() {
        if (testPreferences != null) testPreferences.edit().clear().commit();
        if (testFavorites != null) testFavorites.edit().clear().commit();
    }

    private JSONObject movie(String id) throws Exception {
        return new JSONObject().put("sourceKey", "fixture_source").put("sourceName", "本地夹具")
                .put("vodId", id).put("name", "合成标题 " + id).put("year", "2026")
                .put("area", "本机").put("remarks", "仅元数据");
    }

    @Test public void roundTripNewInstanceAndDefensiveCopiesExcludeUnneededFields() throws Exception {
        assertTrue(history.list(A).isEmpty());
        assertNull(history.find(A, "fixture_source", "one"));
        JSONObject input = movie("one").put("sourceUrl", "https://media.invalid/private.m3u8")
                .put("pic", "https://media.invalid/cover.jpg").put("password", "fixture-secret")
                .put("cookie", "fixture-cookie").put("episodes", new org.json.JSONArray().put("https://media.invalid/video.m3u8"));
        history.save(A, input, 2, 12345, 60000);
        input.put("name", "changed after save");
        WatchHistory reopened = new WatchHistory(context);
        JSONObject record = reopened.find(A, "fixture_source", "one");
        assertEquals(2, record.getInt("episodeIndex"));
        assertEquals(12345, record.getLong("positionMs"));
        assertEquals(60000, record.getLong("durationMs"));
        assertTrue(record.getLong("updatedAt") > 0);
        assertFalse(record.getBoolean("finished"));
        assertEquals("合成标题 one", record.getJSONObject("movie").getString("name"));
        assertEquals(7, record.getJSONObject("movie").length());
        String persisted = testPreferences.getAll().toString();
        assertFalse(persisted.contains("media.invalid"));
        assertFalse(persisted.contains("fixture-secret"));
        assertFalse(persisted.contains("fixture-cookie"));
        record.getJSONObject("movie").put("name", "changed returned object");
        List<JSONObject> list = reopened.list(A);
        list.get(0).put("positionMs", 999);
        list.clear();
        assertEquals(12345, reopened.find(A, "fixture_source", "one").getLong("positionMs"));
        assertEquals("合成标题 one", reopened.find(A, "fixture_source", "one").getJSONObject("movie").getString("name"));
    }

    @Test public void untitledMoviesDoNotPersistUiLanguage() throws Exception {
        JSONObject item = movie("unnamed").put("name", "  ");
        history.save(A, item, 0, 1000, 60000);
        assertEquals("", history.list(A).get(0).getJSONObject("movie").getString("name"));
        FavoriteStore favorites = new FavoriteStore(context);
        favorites.add(A, item);
        assertEquals("", favorites.list(A).get(0).getString("name"));
    }

    @Test public void newestFirstAndRepeatedMovieReplaceInsteadOfDuplicating() throws Exception {
        history.save(A, movie("one"), 0, 1000, 60000);
        history.save(A, movie("two"), 1, 2000, 60000);
        history.save(A, movie("one"), 3, 4000, 60000);
        List<JSONObject> entries = history.list(A);
        assertEquals(2, entries.size());
        assertEquals("one", entries.get(0).getJSONObject("movie").getString("vodId"));
        assertEquals("two", entries.get(1).getJSONObject("movie").getString("vodId"));
        assertEquals(3, entries.get(0).getInt("episodeIndex"));
        assertTrue(entries.get(0).getLong("updatedAt") > entries.get(1).getLong("updatedAt"));
    }

    @Test public void keepsOnlyFiftyMostRecentEntries() throws Exception {
        for (int i = 0; i < 55; i++) history.save(A, movie("id_" + i), 0, 1000, 60000);
        List<JSONObject> entries = new WatchHistory(context).list(A);
        assertEquals(50, entries.size());
        assertEquals("id_54", entries.get(0).getJSONObject("movie").getString("vodId"));
        assertEquals("id_5", entries.get(49).getJSONObject("movie").getString("vodId"));
        assertNull(history.find(A, "fixture_source", "id_0"));
    }

    @Test public void favoritesRetainProgressBeyondFiftyButOnlyOnTheirOwnServer() throws Exception {
        FavoriteStore favorites = new FavoriteStore(context);
        history.save(A, movie("saved"), 4, 17000, 60000);
        history.save(A, movie("other"), 2, 12000, 60000);
        favorites.add(A, movie("saved"));
        favorites.add(B, movie("other"));
        for (int i = 0; i < 52; i++) history.save(A, movie("new_" + i), 0, 1000, 60000);

        WatchHistory reopened = new WatchHistory(context);
        assertEquals(50, reopened.list(A).size());
        assertEquals("new_2", reopened.list(A).get(49).getJSONObject("movie").getString("vodId"));
        assertEquals(51, reopened.listWithFavorites(A).size());
        JSONObject saved = reopened.find(A, "fixture_source", "saved");
        assertEquals(4, saved.getInt("episodeIndex"));
        assertEquals(17000, saved.getLong("positionMs"));
        assertNull(reopened.find(A, "fixture_source", "other"));
        reopened.save(A, movie("saved"), 5, 5000, 60000);
        assertEquals(50, reopened.listWithFavorites(A).size());
        assertEquals(5, reopened.list(A).get(0).getInt("episodeIndex"));
    }

    @Test public void unfavoritingDropsOnlyOlderProgressAndClearHistoryForgetsAllPositions() throws Exception {
        FavoriteStore favorites = new FavoriteStore(context);
        for (String id : new String[]{"old", "older", "recent"}) {
            favorites.add(A, movie(id));
            history.save(A, movie(id), 2, 12000, 60000);
        }
        for (int i = 0; i < 49; i++) history.save(A, movie("new_" + i), 0, 1000, 60000);
        assertEquals(52, history.listWithFavorites(A).size());
        favorites.remove(A, movie("old"));
        assertNull(history.find(A, "fixture_source", "old"));
        assertNotNull(history.find(A, "fixture_source", "older"));
        favorites.remove(A, movie("recent"));
        assertNotNull(history.find(A, "fixture_source", "recent"));
        assertEquals(50, history.list(A).size());
        history.clear(A);
        assertTrue(new WatchHistory(context).listWithFavorites(A).isEmpty());
        assertTrue(favorites.contains(A, movie("older")));
    }

    @Test public void allTwoHundredFavoritesCanCoexistWithFiftyRecentTitles() throws Exception {
        FavoriteStore favorites = new FavoriteStore(context);
        JSONArray saved = new JSONArray();
        JSONArray positions = new JSONArray();
        for (int i = 0; i < 250; i++) {
            JSONObject item = movie("item_" + i);
            if (i >= 50) saved.put(item);
            positions.put(new JSONObject().put("movie", item).put("updatedAt", 250 - i)
                    .put("episodeIndex", i).put("positionMs", 20000).put("durationMs", 60000));
        }
        String key = "server." + Base64.encodeToString(ApiClient.normalizeBaseUrl(A).getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        assertTrue(testFavorites.edit().putString(key, saved.toString()).commit());
        assertTrue(testPreferences.edit().putString(key, positions.toString()).commit());
        history.save(A, movie("new"), 1, 8000, 60000);
        assertEquals(250, history.listWithFavorites(A).size());
        assertNull(history.find(A, "fixture_source", "item_49"));
        assertEquals(249, history.find(A, "fixture_source", "item_249").getInt("episodeIndex"));
        favorites.clear(A);
        assertEquals(50, history.listWithFavorites(A).size());
        assertNotNull(history.find(A, "fixture_source", "item_48"));
        assertNull(history.find(A, "fixture_source", "item_50"));
        history.save(A, movie("new"), 1, 10000, 60000);
        assertEquals(50, new JSONArray(testPreferences.getString(key, "[]")).length());
    }

    @Test public void removeAffectsOnlyOneMovieInSelectedOrigin() throws Exception {
        history.save(A, movie("one"), 0, 1000, 60000);
        history.save(A, movie("two"), 0, 1000, 60000);
        history.save(B, movie("one"), 0, 2000, 60000);
        history.remove(A, "fixture_source", "one");
        assertNull(new WatchHistory(context).find(A, "fixture_source", "one"));
        assertNotNull(history.find(A, "fixture_source", "two"));
        assertNotNull(history.find(B, "fixture_source", "one"));
        history.remove(A, "fixture_source", "missing");
        assertEquals(1, history.list(A).size());
    }

    @Test public void clearAffectsOnlySelectedServer() throws Exception {
        history.save(A, movie("one"), 0, 1000, 60000);
        history.save(A, movie("two"), 0, 1000, 60000);
        history.save(B, movie("one"), 0, 2000, 60000);
        history.clear(A);
        assertTrue(new WatchHistory(context).list(A).isEmpty());
        assertEquals(1, history.list(B).size());
        history.clear(A);
        assertTrue(history.list(A).isEmpty());
    }

    @Test public void originsAreIsolatedAndEquivalentRootsShareHistory() throws Exception {
        history.save("HTTP://HISTORY-A.INVALID:80/", movie("one"), 0, 1000, 60000);
        assertNotNull(history.find("history-a.invalid", "fixture_source", "one"));
        assertTrue(history.list(A).isEmpty());
        assertTrue(history.list("https://history-a.invalid").isEmpty());
        assertTrue(history.list(B).isEmpty());
        history.save(A, movie("one"), 0, 3000, 60000);
        assertEquals(1000, history.find("http://history-a.invalid", "fixture_source", "one").getLong("positionMs"));
        assertEquals(3000, history.find(A, "fixture_source", "one").getLong("positionMs"));
    }

    @Test public void negativeAndUnknownProgressIsClamped() throws Exception {
        history.save(A, movie("one"), -4, -100, Long.MIN_VALUE);
        JSONObject record = history.find(A, "fixture_source", "one");
        assertEquals(0, record.getInt("episodeIndex"));
        assertEquals(0, record.getLong("positionMs"));
        assertEquals(0, record.getLong("durationMs"));
        assertFalse(record.getBoolean("finished"));
        history.save(A, movie("two"), 2, 4000, -1);
        record = history.find(A, "fixture_source", "two");
        assertEquals(4000, record.getLong("positionMs"));
        assertEquals(0, record.getLong("durationMs"));
        assertFalse(record.getBoolean("finished"));
    }

    @Test public void completedEntriesKeepFlagButRestartAtZero() throws Exception {
        history.save(A, movie("one"), 2, 56000, 60000);
        JSONObject record = new WatchHistory(context).find(A, "fixture_source", "one");
        assertTrue(record.getBoolean("finished"));
        assertEquals(0, record.getLong("positionMs"));
        assertEquals(60000, record.getLong("durationMs"));
        assertEquals(2, record.getInt("episodeIndex"));
        history.save(A, movie("one"), 2, 0, 60000);
        assertFalse(history.find(A, "fixture_source", "one").getBoolean("finished"));
        history.save(A, movie("short"), 0, 0, 3000);
        assertFalse(history.find(A, "fixture_source", "short").getBoolean("finished"));
        history.save(A, movie("short"), 0, 2000, 3000);
        assertTrue(history.find(A, "fixture_source", "short").getBoolean("finished"));
    }

    @Test public void invalidMetadataIsRejectedAndCorruptOriginLoadsEmpty() throws Exception {
        try {
            history.save(A, movie("one").put("vodId", ""), 0, 1000, 60000);
            fail("Missing identifier must be rejected");
        } catch (IllegalArgumentException expected) { assertTrue(history.list(A).isEmpty()); }
        try {
            history.save(A, movie("one").put("sourceKey", "https://invalid.example/path"), 0, 1000, 60000);
            fail("A URL is not a valid source identifier");
        } catch (IllegalArgumentException expected) { assertTrue(history.list(A).isEmpty()); }
        history.save(B, movie("two"), 0, 2000, 60000);
        String key = "server." + Base64.encodeToString(ApiClient.normalizeBaseUrl(A).getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        assertTrue(testPreferences.edit().putString(key, "{broken fixture").commit());
        assertTrue(history.list(A).isEmpty());
        assertNull(history.find(A, "fixture_source", "one"));
        assertEquals(1, history.list(B).size());
        assertTrue(testPreferences.edit().putString(key, "[null,{}]").commit());
        assertTrue(history.list(A).isEmpty());
        history.save(A, movie("fresh"), 0, 1000, 60000);
        assertEquals(1, history.list(A).size());
    }
}
