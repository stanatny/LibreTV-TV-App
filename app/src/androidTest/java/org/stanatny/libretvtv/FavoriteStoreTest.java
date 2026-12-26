package org.stanatny.libretvtv;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.*;

/** Synthetic metadata and per-test preference files only. */
@RunWith(AndroidJUnit4.class)
public final class FavoriteStoreTest {
    private static final String A = "http://favorite-a.invalid:8899";
    private static final String B = "http://favorite-b.invalid:8899";
    private Context context;
    private SharedPreferences bookmarks;
    private SharedPreferences history;
    private FavoriteStore store;

    @Before public void setUp() {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String filename = "favorites_test_" + UUID.randomUUID();
        bookmarks = target.getSharedPreferences(filename, Context.MODE_PRIVATE);
        history = target.getSharedPreferences(filename + "_history", Context.MODE_PRIVATE);
        context = new ContextWrapper(target) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                if (FavoriteStore.PREFERENCES_NAME.equals(name)) return bookmarks;
                if (WatchHistory.PREFERENCES_NAME.equals(name)) return history;
                throw new AssertionError("Unexpected preference file requested by favorites");
            }
        };
        store = new FavoriteStore(context);
    }

    @After public void tearDown() {
        if (bookmarks != null) bookmarks.edit().clear().commit();
        if (history != null) history.edit().clear().commit();
    }

    private JSONObject movie(String id) throws Exception {
        return new JSONObject().put("sourceKey", "fixture_source").put("vodId", id)
                .put("sourceName", "合成片源").put("name", "合成剧集").put("year", 2026)
                .put("area", "本机").put("remarks", "仅元数据");
    }

    @Test public void reopenReturnsDetachedMoviesWithoutCredentialsPlaybackUrlsOrProgress() throws Exception {
        JSONObject input = movie("one").put("sourceUrl", "https://media.invalid/api")
                .put("password", "fixture-secret").put("cookie", "fixture-cookie")
                .put("episodes", new JSONArray().put("https://media.invalid/private.m3u8"))
                .put("pic", "https://media.invalid/cover.jpg").put("positionMs", 20000);
        store.add(A, input);
        input.put("name", "changed after save");
        FavoriteStore reopened = new FavoriteStore(context);
        List<JSONObject> list = reopened.list(A);
        assertEquals(1, list.size());
        assertEquals("one", list.get(0).getString("vodId"));
        assertEquals("合成剧集", list.get(0).getString("name"));
        assertEquals(7, list.get(0).length());
        assertFalse(list.get(0).has("positionMs"));
        String raw = bookmarks.getAll().toString();
        assertFalse(raw.contains("fixture-secret"));
        assertFalse(raw.contains("fixture-cookie"));
        assertFalse(raw.contains("media.invalid"));
        list.get(0).put("name", "changed after read");
        list.clear();
        assertEquals("合成剧集", reopened.list(A).get(0).getString("name"));
        assertTrue(reopened.contains(A, movie("one")));
    }

    @Test public void duplicateRefreshesAtFrontOnlyForMatchingSourceAndId() throws Exception {
        JSONObject alternate = movie("1").put("sourceKey", "other_source");
        store.add(A, movie("1"));
        store.add(A, alternate);
        store.add(A, movie("2"));
        store.add(A, movie("1").put("vodId", 1).put("name", "新标题"));
        List<JSONObject> items = store.list(A);
        assertEquals(3, items.size());
        assertEquals("新标题", items.get(0).getString("name"));
        assertEquals("2", items.get(1).getString("vodId"));
        assertEquals("other_source", items.get(2).getString("sourceKey"));
        store.remove(A, movie("1"));
        store.remove(A, movie("1"));
        assertFalse(store.contains(A, movie("1")));
        assertTrue(store.contains(A, alternate));
        assertTrue(store.contains(A, movie("2")));
    }

    @Test public void openingMovesOnlyThatFavoriteAndKeepsItsProgressAfterReopen() throws Exception {
        JSONObject first = movie("1");
        JSONObject otherSource = movie("1").put("sourceKey", "other_source");
        store.add(A, first);
        store.add(A, otherSource);
        store.add(A, movie("2"));
        store.add(B, first);
        store.add(B, movie("3"));
        WatchHistory positions = new WatchHistory(context);
        positions.save(A, first, 2, 20100, 60000);

        store.moveToFront(A, movie("1").put("name", "Changed search result"));
        FavoriteStore reopened = new FavoriteStore(context);
        List<JSONObject> list = reopened.list(A);
        assertEquals(3, list.size());
        assertEquals(WatchHistory.identity(first), WatchHistory.identity(list.get(0)));
        assertEquals(first.getString("name"), list.get(0).getString("name"));
        assertEquals("2", list.get(1).getString("vodId"));
        assertEquals(WatchHistory.identity(otherSource), WatchHistory.identity(list.get(2)));
        assertEquals("3", reopened.list(B).get(0).getString("vodId"));
        assertEquals(20100, positions.find(A, "fixture_source", "1").getLong("positionMs"));
        positions.clear(A);
        assertEquals(WatchHistory.identity(first), WatchHistory.identity(reopened.list(A).get(0)));
    }

    @Test public void openingDoesNotAddOrRestoreMissingFavorites() throws Exception {
        store.add(DirectLibrary.ID, movie("1"));
        store.add(DirectLibrary.ID, movie("2"));
        store.remove(DirectLibrary.ID, movie("1"));
        store.moveToFront(DirectLibrary.ID, movie("1"));
        store.moveToFront(DirectLibrary.ID, movie("3"));
        store.moveToFront(DirectLibrary.ID, movie("2"));
        assertEquals(1, store.list(DirectLibrary.ID).size());
        assertEquals("2", store.list(DirectLibrary.ID).get(0).getString("vodId"));
    }

    @Test public void onlyEquivalentServerRootsShareBookmarks() throws Exception {
        store.add("HTTP://FAVORITE-A.INVALID:80/", movie("one"));
        assertTrue(store.contains("favorite-a.invalid", movie("one")));
        assertFalse(store.contains("https://favorite-a.invalid", movie("one")));
        assertTrue(store.list(A).isEmpty());
        assertTrue(store.list(B).isEmpty());
        store.add(A, movie("one"));
        store.add(B, movie("one"));
        store.clear(A);
        store.clear(A);
        assertTrue(new FavoriteStore(context).list(A).isEmpty());
        assertTrue(store.contains(B, movie("one")));
        assertTrue(store.contains("favorite-a.invalid", movie("one")));
    }

    @Test public void historyAndBookmarksCanBeClearedIndependently() throws Exception {
        WatchHistory positions = new WatchHistory(context);
        positions.save(A, movie("one"), 3, 20100, 60000);
        store.add(A, movie("one"));
        store.clear(A);
        assertEquals(20100, positions.find(A, "fixture_source", "one").getLong("positionMs"));
        store.add(A, movie("one"));
        positions.clear(A);
        assertTrue(positions.listWithFavorites(A).isEmpty());
        assertTrue(new FavoriteStore(context).contains(A, movie("one")));
    }

    @Test public void fullListRejectsNewTitlesWithoutEvictingOrBlockingRefresh() throws Exception {
        store.add(A, movie("0"));
        String key = bookmarks.getAll().keySet().iterator().next();
        JSONArray seed = new JSONArray();
        for (int i = 198; i >= 0; i--) seed.put(movie(String.valueOf(i)));
        assertTrue(bookmarks.edit().putString(key, seed.toString()).commit());
        store.add(A, movie("199"));
        try {
            store.add(A, movie("200"));
            fail("Adding the 201st title should report a full list");
        } catch (IllegalStateException expected) {
            assertEquals(ClientError.FAVORITES_FULL, ClientError.of(expected));
        }
        List<JSONObject> items = new FavoriteStore(context).list(A);
        assertEquals(200, items.size());
        assertEquals("199", items.get(0).getString("vodId"));
        assertEquals("0", items.get(199).getString("vodId"));
        store.moveToFront(A, movie("0"));
        assertEquals("0", store.list(A).get(0).getString("vodId"));
        assertEquals(200, store.list(A).size());
        store.add(A, movie("1"));
        assertEquals("1", store.list(A).get(0).getString("vodId"));
        store.remove(A, movie("199"));
        store.add(A, movie("200"));
        assertTrue(store.contains(A, movie("200")));
        assertEquals(200, store.list(A).size());
    }

    @Test public void invalidMetadataCannotOverwriteExistingBookmarks() throws Exception {
        store.add(A, movie("one"));
        for (JSONObject invalid : new JSONObject[]{null, movie(""), movie("one").put("vodId", JSONObject.NULL),
                movie("one").put("sourceKey", "https://media.invalid/api"), movie("one").put("vodId", true)}) {
            assertFalse(store.contains(A, invalid));
            try {
                store.add(A, invalid);
                fail("Invalid movie must not be saved");
            } catch (IllegalArgumentException expected) {
                assertTrue(store.contains(A, movie("one")));
            }
        }
        assertEquals(1, store.list(A).size());
    }

    @Test public void corruptDataIsIsolatedAndValidUniqueRowsSurvive() throws Exception {
        store.add(A, movie("one"));
        String key = bookmarks.getAll().keySet().iterator().next();
        store.add(B, movie("two"));
        assertTrue(bookmarks.edit().putString(key, "{broken").commit());
        assertTrue(store.list(A).isEmpty());
        assertTrue(bookmarks.edit().putBoolean(key, true).commit());
        assertTrue(store.list(A).isEmpty());
        store.add(A, movie("fresh"));
        assertTrue(store.contains(A, movie("fresh")));
        JSONArray mixed = new JSONArray().put(JSONObject.NULL).put(new JSONObject())
                .put(movie("one")).put(movie("one").put("name", "stale")).put(movie("two"));
        assertTrue(bookmarks.edit().putString(key, mixed.toString()).commit());
        List<JSONObject> items = store.list(A);
        assertEquals(2, items.size());
        assertEquals("合成剧集", items.get(0).getString("name"));
        assertEquals("two", items.get(1).getString("vodId"));
        assertTrue(store.contains(B, movie("two")));
    }
}
