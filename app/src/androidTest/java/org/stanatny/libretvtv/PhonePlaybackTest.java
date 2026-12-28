package org.stanatny.libretvtv;

import android.content.pm.ActivityInfo;
import android.view.View;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.SilenceMediaSource;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;

import static org.junit.Assert.*;

/** TV emulators may keep the display fixed even when the phone UI requests rotation. */
@RunWith(AndroidJUnit4.class)
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class PhonePlaybackTest {
    private ExoPlayer original;

    @Test public void rotateInPlaceAndGoBackFromLandscapeWithControlsVisible() {
        try (ActivityScenario<MainActivity> screen = ActivityScenario.launch(MainActivity.class)) {
            screen.onActivity(activity -> {
                try {
                    field("phone").setBoolean(activity, true);
                    field("client").set(activity, ViewingSession.local());
                    field("selectedMovie").set(activity, new JSONObject());
                    JSONArray episodes = new JSONArray();
                    field("episodes").set(activity, episodes);
                    Method show = MainActivity.class.getDeclaredMethod("showPlayback");
                    show.setAccessible(true);
                    show.invoke(activity);
                    // Supply the episode after setup so the player never opens a URL.
                    episodes.put("one");
                    original = (ExoPlayer) field("player").get(activity);
                    assertNotNull(original);
                    original.pause();
                    original.setMediaSource(new SilenceMediaSource.Factory()
                            .setDurationUs(60_000_000).createMediaSource());
                    original.prepare();
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError(error);
                }
            });
            rotate(screen, R.string.phone_landscape, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            rotate(screen, R.string.phone_portrait, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            rotate(screen, R.string.phone_landscape, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            screen.onActivity(activity -> {
                try {
                    assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.getRequestedOrientation());
                    assertSame(original, field("player").get(activity));
                    assertTrue(((View) field("playbackHud").get(activity)).isShown());
                    activity.onBackPressed();
                    assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.getRequestedOrientation());
                    assertEquals(field("DETAIL").getInt(null), field("state").getInt(activity));
                    assertNull(field("player").get(activity));
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError(error);
                }
            });
        }
    }

    private void rotate(ActivityScenario<MainActivity> screen, int label, int orientation) {
        screen.onActivity(activity -> {
            try {
                assertEquals(orientation, activity.getRequestedOrientation());
                assertSame(original, field("player").get(activity));
                assertFalse(original.getPlayWhenReady());
                View hud = (View) field("playbackHud").get(activity);
                ArrayList<View> matches = new ArrayList<>();
                hud.findViewsWithText(matches, activity.getString(label), View.FIND_VIEWS_WITH_TEXT);
                assertEquals(1, matches.size());
                assertTrue(matches.get(0).performClick());
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        });
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field field = MainActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
