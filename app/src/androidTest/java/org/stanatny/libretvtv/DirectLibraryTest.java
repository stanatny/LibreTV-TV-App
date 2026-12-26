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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.Assert.*;

/** No network, real server configuration, credentials or user preferences are accessed. */
@RunWith(AndroidJUnit4.class)
public final class DirectLibraryTest {
    private static final String SERVER = "http://library.invalid";
    private static final String DIRECT = DirectLibrary.ID;
    private static final String SOURCE = "env_0";
    private static final String LOCAL = "direct_abc";
    private final Map<String, String> keys = Collections.singletonMap(SOURCE, LOCAL);
    private Context context;
    private SharedPreferences bookmarks, history, queries;
    private FavoriteStore favorites;
    private WatchHistory positions;
    private SearchHistory searches;
    private DirectLibrary library;

    @Before public void setUp() {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String filename = "direct_test_" + UUID.randomUUID();
        bookmarks = target.getSharedPreferences(filename + "_favorites", Context.MODE_PRIVATE);
        history = target.getSharedPreferences(filename + "_history", Context.MODE_PRIVATE);
        queries = target.getSharedPreferences(filename + "_queries", Context.MODE_PRIVATE);
        context = new ContextWrapper(target) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                if (FavoriteStore.PREFERENCES_NAME.equals(name)) return bookmarks;
                if (WatchHistory.PREFERENCES_NAME.equals(name)) return history;
                if (SearchHistory.PREFERENCES_NAME.equals(name)) return queries;
                throw new AssertionError("Unexpected preference file requested");
            }
        };
        favorites = new FavoriteStore(context);
        positions = new WatchHistory(context);
        searches = new SearchHistory(context);
        library = new DirectLibrary(context);
    }

    @After public void tearDown() {
        for (SharedPreferences file : new SharedPreferences[]{bookmarks, history, queries}) {
            if (file != null) assertTrue(file.edit().clear().commit());
        }
    }

    private static String key(String scope) {
        return "server." + Base64.encodeToString(scope.getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private static JSONObject movie(String source, int id) throws Exception {
        return new JSONObject().put("sourceKey", source).put("vodId", id).put("name", "Fixture " + id);
    }

    private static JSONObject progress(String source, int id, int episode, long time) throws Exception {
        return new JSONObject().put("movie", movie(source, id)).put("updatedAt", time)
                .put("episodeIndex", episode).put("positionMs", 12000).put("durationMs", 60000);
    }

    @Test public void onlyMappedSourcesAreCopiedAndClearingDirectLeavesOriginalsUntouched() throws Exception {
        searches.add(SERVER, "Synthetic title");
        searches.add("https://library.invalid", "Different origin");
        favorites.add(SERVER, movie(SOURCE, 1));
        favorites.add(SERVER, movie("unknown", 1));
        positions.save(SERVER, movie(SOURCE, 1), 3, 23000, 60000);
        positions.save(SERVER, movie(SOURCE, 2), 4, 60000, 60000);
        positions.save(SERVER, movie("unknown", 3), 5, 11000, 60000);
        Map<String, ?> savedBookmarks = bookmarks.getAll(), savedProgress = history.getAll();
        Map<String, ?> savedQueries = queries.getAll();
        library.copyFrom("HTTP://LIBRARY.INVALID:80/", keys);

        assertEquals(Collections.singletonList("Synthetic title"), new SearchHistory(context).list(DIRECT));
        assertEquals(1, new FavoriteStore(context).list(DIRECT).size());
        assertTrue(favorites.contains(DIRECT, movie(LOCAL, 1)));
        assertEquals(2, positions.list(DIRECT).size());
        JSONObject watched = new WatchHistory(context).find(DIRECT, LOCAL, "1");
        assertEquals(23000, watched.getLong("positionMs"));
        assertEquals(3, watched.getInt("episodeIndex"));
        assertEquals(positions.find(SERVER, SOURCE, "1").getLong("updatedAt"), watched.getLong("updatedAt"));
        assertTrue(positions.find(DIRECT, LOCAL, "2").getBoolean("finished"));
        assertNull(positions.find(DIRECT, "unknown", "3"));

        favorites.clear(DIRECT);
        searches.clear(DIRECT);
        positions.clear(DIRECT);
        assertEquals(savedBookmarks, bookmarks.getAll());
        assertEquals(savedProgress, history.getAll());
        assertEquals(savedQueries, queries.getAll());
    }

    @Test public void retryKeepsNewerProgressAndDirectOrderIncludingTimestampTies() throws Exception {
        favorites.add(DIRECT, movie(LOCAL, 1).put("name", "Direct title"));
        favorites.add(SERVER, movie(SOURCE, 1));
        favorites.add(SERVER, movie(SOURCE, 2));
        JSONArray local = new JSONArray(), imported = new JSONArray();
        for (int i = 1; i <= 3; i++) {
            local.put(progress(LOCAL, i, 8, 12));
            imported.put(progress(SOURCE, i, 1, 10 + i));
        }
        assertTrue(history.edit().putString(key(DIRECT), local.toString())
                .putString(key(SERVER), imported.toString()).commit());
        searches.add(DIRECT, "shared");
        searches.add(DIRECT, "direct");
        searches.add(SERVER, "shared");
        searches.add(SERVER, "imported");
        library.copyFrom(SERVER, keys);
        Map<String, ?> first = history.getAll();
        new DirectLibrary(context).copyFrom(SERVER, keys);
        assertEquals(first, history.getAll());
        assertEquals(3, positions.list(DIRECT).size());
        assertEquals(8, positions.find(DIRECT, LOCAL, "1").getInt("episodeIndex"));
        assertEquals(8, positions.find(DIRECT, LOCAL, "2").getInt("episodeIndex"));
        assertEquals(1, positions.find(DIRECT, LOCAL, "3").getInt("episodeIndex"));
        assertEquals(2, favorites.list(DIRECT).size());
        assertEquals("Direct title", favorites.list(DIRECT).get(0).getString("name"));
        assertEquals(Arrays.asList("direct", "shared", "imported"), searches.list(DIRECT));
    }

    @Test public void matchingAliasesMergeOnceWithoutCopyingExtraneousFields() throws Exception {
        Map<String, String> aliases = new HashMap<>(keys);
        aliases.put("env_1", LOCAL);
        JSONObject unsafe = movie(SOURCE, 9).put("password", "fixture-password")
                .put("cookie", "fixture-cookie").put("sourceUrl", "https://private.invalid/api?token=bad")
                .put("episodes", new JSONArray().put("https://private.invalid/secret.m3u8"));
        JSONArray rows = new JSONArray().put(unsafe).put(movie("env_1", 9));
        assertTrue(bookmarks.edit().putString(key(SERVER), rows.toString()).commit());
        JSONArray records = new JSONArray().put(progress(SOURCE, 9, 4, 99).put("movie", unsafe)
                .put("authorization", "fixture-bearer")).put(progress("env_1", 9, 2, 88));
        assertTrue(history.edit().putString(key(SERVER), records.toString()).commit());
        library.copyFrom(SERVER, aliases);
        assertEquals(1, favorites.list(DIRECT).size());
        assertEquals(1, positions.list(DIRECT).size());
        assertEquals(4, positions.find(DIRECT, LOCAL, "9").getInt("episodeIndex"));
        for (SharedPreferences file : new SharedPreferences[]{bookmarks, history}) {
            String raw = file.getString(key(DIRECT), "");
            assertTrue(raw.contains(LOCAL));
            assertFalse(raw.contains("private.invalid"));
            assertFalse(raw.contains("fixture-"));
            assertFalse(raw.contains("env_"));
        }
    }

    @Test public void mergedHistoryKeepsFiftyRecentAndAllOlderBookmarkedPositions() throws Exception {
        JSONArray recent = new JSONArray(), older = new JSONArray(), saved = new JSONArray();
        for (int i = 0; i < 50; i++) recent.put(progress(LOCAL, i, 1, 1000 + i));
        for (int i = 50; i < 300; i++) {
            older.put(progress(SOURCE, i, 7, 300 - i));
            if (i >= 100) saved.put(movie(SOURCE, i));
        }
        assertTrue(history.edit().putString(key(DIRECT), recent.toString())
                .putString(key(SERVER), older.toString()).commit());
        assertTrue(bookmarks.edit().putString(key(SERVER), saved.toString()).commit());
        library.copyFrom(SERVER, keys);
        assertEquals(50, positions.list(DIRECT).size());
        assertEquals(250, positions.listWithFavorites(DIRECT).size());
        assertNull(positions.find(DIRECT, LOCAL, "50"));
        assertEquals(7, positions.find(DIRECT, LOCAL, "299").getInt("episodeIndex"));
        assertEquals(200, favorites.list(DIRECT).size());
    }

    @Test public void fullBookmarkListRejectsImportBeforeAnyWrite() throws Exception {
        JSONArray saved = new JSONArray();
        for (int i = 0; i < FavoriteStore.MAX_ENTRIES; i++) saved.put(movie(LOCAL, i));
        assertTrue(bookmarks.edit().putString(key(DIRECT), saved.toString()).commit());
        favorites.add(SERVER, movie(SOURCE, 300));
        positions.save(SERVER, movie(SOURCE, 300), 2, 3000, 60000);
        searches.add(SERVER, "Not yet imported");
        Map<String, ?> state = bookmarks.getAll();
        try {
            library.copyFrom(SERVER, keys);
            fail("The direct library is full");
        } catch (IllegalStateException expected) {
            assertEquals(ClientError.FAVORITES_FULL, ClientError.of(expected));
        }
        assertEquals(state, bookmarks.getAll());
        assertTrue(searches.list(DIRECT).isEmpty());
        assertTrue(positions.list(DIRECT).isEmpty());
    }

    @Test public void invalidServerOrKeyCannotBecomeAnImportSource() throws Exception {
        favorites.add(SERVER, movie(SOURCE, 1));
        searches.add(SERVER, "Not imported");
        library.copyFrom(SERVER, Collections.emptyMap());
        try {
            library.copyFrom(SERVER, Collections.singletonMap(SOURCE, "https://private.invalid?token=bad"));
            fail("A URL cannot be a source ID");
        } catch (IllegalArgumentException expected) {
            assertTrue(favorites.list(DIRECT).isEmpty());
        }
        try {
            library.copyFrom(DIRECT, keys);
            fail("The direct library is not a server");
        } catch (IllegalArgumentException expected) {
            assertTrue(searches.list(DIRECT).isEmpty());
        }
    }
}
