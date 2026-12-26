package org.stanatny.libretvtv;

import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.SilenceMediaSource;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.*;

/** Exercise the real playback screen without a server or a third-party video. */
@RunWith(AndroidJUnit4.class)
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class PlaybackHudTest {
    private ActivityScenario<MainActivity> screen;
    private View controls, next, picture;
    private ExoPlayer player;

    @Before public void start() {
        screen = ActivityScenario.launch(MainActivity.class);
        screen.onActivity(activity -> {
            // Attach the production controls to a local Media3 timeline. Start with no network URLs.
            try {
                field("selectedMovie").set(activity, new JSONObject());
                Method show = MainActivity.class.getDeclaredMethod("showPlayback");
                show.setAccessible(true);
                show.invoke(activity);
                JSONArray episodes = (JSONArray) field("episodes").get(activity);
                episodes.put("one").put("two");
                controls = (View) field("playbackHud").get(activity);
                next = (View) field("nextEpisodeButton").get(activity);
                picture = (View) field("playerView").get(activity);
                player = (ExoPlayer) field("player").get(activity);
                player.setMediaSources(Arrays.asList(
                        new SilenceMediaSource.Factory().setDurationUs(60_000_000).createMediaSource(),
                        new SilenceMediaSource.Factory().setDurationUs(60_000_000).createMediaSource()));
                player.prepare();
                player.play();
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        });
        await("Local timeline should play", player::isPlaying, 6000);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        screen.onActivity(activity -> assertTrue("Next must have focus", next.hasFocus()));
    }

    @After public void stop() { if (screen != null) screen.close(); }

    @Test public void focusedButtonDoesNotPinControls() {
        await("Idle controls must hide even when Next has focus", () -> !controls.isShown(), 6200);
        assertWatching();
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        screen.onActivity(activity -> assertTrue(controls.isShown() && controls.hasFocus()));
    }

    @Test public void backClosesControlsBeforeLeavingVideo() {
        press(KeyEvent.KEYCODE_BACK);
        assertWatching();
        press(KeyEvent.KEYCODE_BACK);
        screen.onActivity(activity -> assertFalse("Second Back leaves playback", picture.isAttachedToWindow()));
    }

    @Test public void hidingControlsWhilePausedDoesNotResumeOrExit() {
        press(KeyEvent.KEYCODE_MEDIA_PAUSE);
        await("Playback should pause", () -> !player.getPlayWhenReady(), 2000);
        press(KeyEvent.KEYCODE_BACK);
        screen.onActivity(activity -> {
            assertTrue(picture.isShown());
            assertFalse(controls.isShown());
            assertFalse(player.getPlayWhenReady());
        });
    }

    private void assertWatching() {
        screen.onActivity(activity -> {
            assertTrue("Should stay on video", picture.isShown());
            assertFalse(controls.isShown());
            assertTrue("D-pad must target the video again", picture.hasFocus());
            assertTrue(player.isPlaying());
            assertEquals(0, player.getCurrentMediaItemIndex());
        });
    }

    private interface Condition { boolean ready(); }

    private void await(String message, Condition ready, long timeoutMs) {
        long until = SystemClock.uptimeMillis() + timeoutMs;
        AtomicBoolean result = new AtomicBoolean();
        do {
            screen.onActivity(activity -> result.set(ready.ready()));
            if (result.get()) return;
            SystemClock.sleep(80);
        } while (SystemClock.uptimeMillis() < until);
        fail(message);
    }

    private static void press(int key) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(key);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field field = MainActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
