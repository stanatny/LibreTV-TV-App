package org.stanatny.libretvtv;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Synthetic terms only, in a dedicated preference file; never reads user history. */
@RunWith(AndroidJUnit4.class)
public final class SearchHistoryTest {
    private static final String TEST_PREFERENCES = "search_history_synthetic_tests_v1";
    private static final String SERVER_A = "http://history-a.invalid:8899";
    private static final String SERVER_B = "http://history-b.invalid:8899";
    private Context isolatedContext;
    private SharedPreferences preferences;
    private SearchHistory history;

    @Before public void setUp() {
        final Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        isolatedContext = new ContextWrapper(target) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return target.getSharedPreferences(TEST_PREFERENCES, mode);
            }
        };
        preferences = target.getSharedPreferences(TEST_PREFERENCES, Context.MODE_PRIVATE);
        assertTrue(preferences.edit().clear().commit());
        history = new SearchHistory(isolatedContext);
    }

    @After public void tearDown() {
        if (preferences != null) assertTrue(preferences.edit().clear().commit());
    }

    @Test public void emptyTermsDoNotCreateHistory() {
        assertTrue(history.list(SERVER_A).isEmpty());
        history.add(SERVER_A, null);
        history.add(SERVER_A, "");
        history.add(SERVER_A, " \t\n ");
        assertTrue(history.list(SERVER_A).isEmpty());
        assertTrue(preferences.getAll().isEmpty());
    }

    @Test public void trimsAndMovesDuplicateToMostRecentWithoutFoldingOtherTerms() {
        history.add(SERVER_A, "  合成影片甲  ");
        history.add(SERVER_A, "合成影片乙");
        history.add(SERVER_A, "合成影片丙");
        history.add(SERVER_A, "\t合成影片甲\n");
        assertEquals(Arrays.asList("合成影片甲", "合成影片丙", "合成影片乙"), history.list(SERVER_A));
        history.add(SERVER_A, "Fixture Title");
        history.add(SERVER_A, "fixture title");
        assertEquals("fixture title", history.list(SERVER_A).get(0));
        assertEquals("Fixture Title", history.list(SERVER_A).get(1));
    }

    @Test public void keepsLatestTwentyAndDiscardsOldest() {
        for (int i = 0; i < 25; i++) history.add(SERVER_A, "合成片名-" + i);
        List<String> terms = history.list(SERVER_A);
        assertEquals(20, terms.size());
        assertEquals("合成片名-24", terms.get(0));
        assertEquals("合成片名-5", terms.get(19));
        assertFalse(terms.contains("合成片名-4"));
    }

    @Test public void capsTermsAtTwoHundredUnicodeCodePointsWithoutBreakingPairs() {
        StringBuilder longTitle = new StringBuilder();
        for (int i = 0; i < 205; i++) longTitle.append("🙂");
        history.add(SERVER_A, longTitle.toString());
        String saved = history.list(SERVER_A).get(0);
        assertEquals(200, saved.codePointCount(0, saved.length()));
        assertEquals(400, saved.length());
        assertTrue(Character.isHighSurrogate(saved.charAt(saved.length() - 2)));
        assertTrue(Character.isLowSurrogate(saved.charAt(saved.length() - 1)));
    }

    @Test public void newInstanceRecoversPersistedHistory() {
        history.add(SERVER_A, "合成影片甲");
        history.add(SERVER_A, "合成影片乙");
        assertEquals(Arrays.asList("合成影片乙", "合成影片甲"),
                new SearchHistory(isolatedContext).list(SERVER_A));
    }

    @Test public void removesOnlyRequestedTermAndKeepsOrder() {
        history.add(SERVER_A, "合成影片甲");
        history.add(SERVER_A, "合成影片乙");
        history.add(SERVER_A, "合成影片丙");
        history.remove(SERVER_A, "  合成影片乙  ");
        assertEquals(Arrays.asList("合成影片丙", "合成影片甲"),
                new SearchHistory(isolatedContext).list(SERVER_A));
        history.remove(SERVER_A, "不存在的合成片名");
        assertEquals(2, history.list(SERVER_A).size());
    }

    @Test public void clearAffectsOnlySelectedServerAndIsDurable() {
        history.add(SERVER_A, "合成影片甲");
        history.add(SERVER_B, "合成影片乙");
        history.clear(SERVER_A);
        SearchHistory reopened = new SearchHistory(isolatedContext);
        assertTrue(reopened.list(SERVER_A).isEmpty());
        assertEquals(Arrays.asList("合成影片乙"), reopened.list(SERVER_B));
    }

    @Test public void normalizesRootsAndSeparatesHostPortAndScheme() {
        history.add("HTTP://HISTORY-A.INVALID:80/", "合成影片甲");
        assertEquals(Arrays.asList("合成影片甲"), history.list("history-a.invalid"));
        assertTrue(history.list(SERVER_A).isEmpty());
        assertTrue(history.list("https://history-a.invalid").isEmpty());
        assertTrue(history.list("http://history-b.invalid").isEmpty());
        history.add(SERVER_A, "端口专用合成片名");
        assertEquals(Arrays.asList("端口专用合成片名"), history.list(SERVER_A));
        assertEquals(Arrays.asList("合成影片甲"), history.list("http://history-a.invalid"));
    }

    @Test public void malformedRecordsReadEmptyAndAreReplacedByNextAdd() {
        history.add(SERVER_A, "合成影片甲");
        String key = preferences.getAll().keySet().iterator().next();
        assertTrue(preferences.edit().putString(key, "{broken-json").commit());
        assertTrue(history.list(SERVER_A).isEmpty());
        history.add(SERVER_A, "恢复后的合成片名");
        assertEquals(Arrays.asList("恢复后的合成片名"), history.list(SERVER_A));
        assertTrue(preferences.edit().putInt(key, 7).commit());
        assertTrue(history.list(SERVER_A).isEmpty());
        history.add(SERVER_A, "再次恢复的合成片名");
        assertEquals(Arrays.asList("再次恢复的合成片名"), history.list(SERVER_A));
    }
}
