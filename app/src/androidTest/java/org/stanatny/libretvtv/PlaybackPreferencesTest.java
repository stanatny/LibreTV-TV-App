package org.stanatny.libretvtv;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import androidx.media3.common.C;
import androidx.media3.common.TrackSelectionParameters;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Parameter and persistence checks only, using isolated prefs and no media requests. */
@RunWith(AndroidJUnit4.class)
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class PlaybackPreferencesTest {
    private static final String TEST_PREFERENCES = "playback_preferences_synthetic_tests_v1";
    private Context isolatedContext;
    private SharedPreferences preferences;
    private PlaybackPreferences playback;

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
        playback = new PlaybackPreferences(isolatedContext);
    }

    @After public void tearDown() {
        if (preferences != null) assertTrue(preferences.edit().clear().commit());
    }

    @Test public void defaultsEnableTextTracksAndAutomaticQuality() {
        assertTrue(playback.subtitlesEnabled());
        assertTrue(playback.parameters().selectUndeterminedTextLanguage);
        assertEquals("auto", playback.qualityMode());
        TrackSelectionParameters parameters = playback.parameters();
        assertFalse(parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        assertFalse(parameters.forceLowestBitrate);
        assertFalse(parameters.forceHighestSupportedBitrate);
        assertUnboundedVideo(parameters);
    }

    @Test public void subtitleChoiceSurvivesNewInstanceAndCanBeReenabled() {
        playback.setSubtitlesEnabled(false);
        PlaybackPreferences reopened = new PlaybackPreferences(isolatedContext);
        assertFalse(reopened.subtitlesEnabled());
        assertTrue(reopened.parameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        reopened.setSubtitlesEnabled(true);
        assertTrue(playback.subtitlesEnabled());
        assertFalse(playback.parameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
    }

    @Test public void autoNextDefaultsToEnabled() {
        assertTrue(playback.autoNextEnabled());
        assertTrue(new PlaybackPreferences(isolatedContext).autoNextEnabled());
    }

    @Test public void autoNextChoiceSurvivesNewInstanceAndCanBeReenabled() {
        playback.setAutoNextEnabled(false);
        PlaybackPreferences reopened = new PlaybackPreferences(isolatedContext);
        assertFalse(reopened.autoNextEnabled());
        reopened.setAutoNextEnabled(true);
        assertTrue(playback.autoNextEnabled());
        assertTrue(new PlaybackPreferences(isolatedContext).autoNextEnabled());
    }

    @Test public void autoNextChoiceIsIndependentOfSubtitleAndQualityPreferences() {
        playback.setSubtitlesEnabled(false);
        playback.setQualityMode("smooth");
        playback.setAutoNextEnabled(false);
        PlaybackPreferences reopened = new PlaybackPreferences(isolatedContext);
        assertFalse(reopened.autoNextEnabled());
        assertFalse(reopened.subtitlesEnabled());
        assertEquals("smooth", reopened.qualityMode());
        assertEquals(720, reopened.parameters().maxVideoHeight);
        reopened.setAutoNextEnabled(true);
        assertFalse(playback.subtitlesEnabled());
        assertEquals("smooth", playback.qualityMode());
        playback.setSubtitlesEnabled(true);
        playback.setQualityMode("quality");
        assertTrue(playback.autoNextEnabled());
        assertTrue(playback.parameters().forceHighestSupportedBitrate);
    }

    @Test public void speedDefaultsToNormalAndEveryMenuChoicePersists() {
        assertEquals(1f, playback.playbackSpeed(), 0f);
        float[] expected = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
        float[] menu = PlaybackPreferences.playbackSpeeds();
        assertArrayEquals(expected, menu, 0f);
        menu[0] = 4f;
        assertArrayEquals(expected, PlaybackPreferences.playbackSpeeds(), 0f);
        for (float speed : expected) {
            playback.setPlaybackSpeed(speed);
            assertEquals(speed, new PlaybackPreferences(isolatedContext).playbackSpeed(), 0f);
        }
    }

    @Test public void unsupportedOrCorruptSpeedsFallBackToNormal() {
        for (float speed : new float[]{0f, -1f, 1.1f, 3f, Float.NaN, Float.POSITIVE_INFINITY}) {
            playback.setPlaybackSpeed(1.5f);
            playback.setPlaybackSpeed(speed);
            assertEquals(1f, playback.playbackSpeed(), 0f);
        }
        assertTrue(preferences.edit().putFloat("playback_speed", 9f).commit());
        assertEquals(1f, playback.playbackSpeed(), 0f);
        assertTrue(preferences.edit().putString("playback_speed", "wrong-type").commit());
        assertEquals(1f, playback.playbackSpeed(), 0f);
        playback.setPlaybackSpeed(1.25f);
        assertEquals(1.25f, playback.playbackSpeed(), 0f);
    }

    @Test public void playbackSpeedIsIndependentOfAutoplaySubtitlesAndQuality() {
        playback.setAutoNextEnabled(false);
        playback.setSubtitlesEnabled(false);
        playback.setQualityMode("smooth");
        playback.setPlaybackSpeed(1.75f);
        PlaybackPreferences reopened = new PlaybackPreferences(isolatedContext);
        assertFalse(reopened.autoNextEnabled());
        assertFalse(reopened.subtitlesEnabled());
        assertEquals("smooth", reopened.qualityMode());
        reopened.setAutoNextEnabled(true);
        reopened.setSubtitlesEnabled(true);
        reopened.setQualityMode("quality");
        assertEquals(1.75f, playback.playbackSpeed(), 0f);
    }

    @Test public void allQualityModesArePersistent() {
        for (String mode : new String[]{"smooth", "quality", "auto"}) {
            playback.setQualityMode(mode);
            assertEquals(mode, new PlaybackPreferences(isolatedContext).qualityMode());
        }
    }

    @Test public void invalidModeFallsBackToAutomatic() {
        playback.setQualityMode("quality");
        playback.setQualityMode("unsupported-fixture-mode");
        assertEquals("auto", playback.qualityMode());
        assertFalse(playback.parameters().forceHighestSupportedBitrate);
        playback.setQualityMode(null);
        assertEquals("auto", new PlaybackPreferences(isolatedContext).qualityMode());
    }

    @Test public void smoothUsesAdaptive720pAndBitratePreferences() {
        playback.setQualityMode("smooth");
        TrackSelectionParameters parameters = playback.parameters();
        assertEquals(1280, parameters.maxVideoWidth);
        assertEquals(720, parameters.maxVideoHeight);
        assertEquals(2_500_000, parameters.maxVideoBitrate);
        assertFalse(parameters.forceLowestBitrate);
        assertFalse(parameters.forceHighestSupportedBitrate);
        assertEquals(0, parameters.minVideoBitrate);
    }

    @Test public void qualityPrefersHighestSupportedAndRemovesPreviousSmoothCaps() {
        playback.setQualityMode("smooth");
        playback.parameters();
        playback.setQualityMode("quality");
        TrackSelectionParameters parameters = playback.parameters();
        assertTrue(parameters.forceHighestSupportedBitrate);
        assertFalse(parameters.forceLowestBitrate);
        assertUnboundedVideo(parameters);
    }

    @Test public void returningToAutomaticResetsForceAndConstraintSettings() {
        playback.setQualityMode("quality");
        assertTrue(playback.parameters().forceHighestSupportedBitrate);
        playback.setQualityMode("smooth");
        assertEquals(720, playback.parameters().maxVideoHeight);
        playback.setQualityMode("auto");
        TrackSelectionParameters parameters = playback.parameters();
        assertFalse(parameters.forceHighestSupportedBitrate);
        assertFalse(parameters.forceLowestBitrate);
        assertEquals(0, parameters.minVideoWidth);
        assertEquals(0, parameters.minVideoHeight);
        assertEquals(0, parameters.minVideoFrameRate);
        assertEquals(0, parameters.minVideoBitrate);
        assertUnboundedVideo(parameters);
    }

    @Test public void subtitleOffDoesNotDisableAudioVideoOrChangeQuality() {
        playback.setQualityMode("quality");
        playback.setSubtitlesEnabled(false);
        TrackSelectionParameters parameters = playback.parameters();
        assertTrue(parameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT));
        assertFalse(parameters.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO));
        assertFalse(parameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO));
        assertTrue(parameters.forceHighestSupportedBitrate);
        playback.setSubtitlesEnabled(true);
        assertEquals("quality", playback.qualityMode());
    }

    @Test public void malformedPreferenceValuesUseSafeDefaults() {
        assertTrue(preferences.edit().putString("subtitles_enabled", "wrong-type")
                .putString("auto_next_enabled", "wrong-type")
                .putInt("quality_mode", 7).commit());
        assertTrue(playback.subtitlesEnabled());
        assertTrue(playback.autoNextEnabled());
        assertEquals("auto", playback.qualityMode());
        assertTrue(preferences.edit().putString("quality_mode", "future-fixture-mode").commit());
        assertEquals("auto", playback.qualityMode());
        assertUnboundedVideo(playback.parameters());
    }

    private static void assertUnboundedVideo(TrackSelectionParameters parameters) {
        assertEquals(Integer.MAX_VALUE, parameters.maxVideoWidth);
        assertEquals(Integer.MAX_VALUE, parameters.maxVideoHeight);
        assertEquals(Integer.MAX_VALUE, parameters.maxVideoFrameRate);
        assertEquals(Integer.MAX_VALUE, parameters.maxVideoBitrate);
        assertEquals(Integer.MAX_VALUE, parameters.viewportWidth);
        assertEquals(Integer.MAX_VALUE, parameters.viewportHeight);
    }
}
