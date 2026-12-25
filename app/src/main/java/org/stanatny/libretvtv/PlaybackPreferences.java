package org.stanatny.libretvtv;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.media3.common.C;
import androidx.media3.common.TrackSelectionParameters;
import java.util.Locale;

/** Persistent local playback preferences; performs no transcoding. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class PlaybackPreferences {
    public static final String PREFERENCES_NAME = "playback_preferences_v1";
    public static final String MODE_AUTO = "auto";
    public static final String MODE_SMOOTH = "smooth";
    public static final String MODE_QUALITY = "quality";
    public static final int SMOOTH_MAX_WIDTH = 1280;
    public static final int SMOOTH_MAX_HEIGHT = 720;
    public static final int SMOOTH_MAX_BITRATE = 2_500_000;
    private static final String SUBTITLES = "subtitles_enabled";
    private static final String QUALITY = "quality_mode";
    private static final String AUTO_NEXT = "auto_next_enabled";
    private static final String SPEED = "playback_speed";
    private static final float NORMAL_SPEED = 1f;
    private static final float[] SPEEDS = {0.5f, 0.75f, NORMAL_SPEED, 1.25f, 1.5f, 1.75f, 2f};
    private static final Object LOCK = new Object();

    private final SharedPreferences preferences;

    public PlaybackPreferences(Context context) {
        if (context == null) throw new IllegalArgumentException("需要应用上下文。");
        Context app = context.getApplicationContext();
        preferences = (app == null ? context : app).getSharedPreferences(
                PREFERENCES_NAME, Context.MODE_PRIVATE);
    }

    public boolean subtitlesEnabled() {
        synchronized (LOCK) {
            try { return preferences.getBoolean(SUBTITLES, true); }
            catch (ClassCastException ignored) { return true; }
        }
    }

    public void setSubtitlesEnabled(boolean enabled) {
        synchronized (LOCK) {
            if (!preferences.edit().putBoolean(SUBTITLES, enabled).commit()) {
                throw new IllegalStateException("无法保存字幕设置，请重试。");
            }
        }
    }

    /** Defaults to the existing playlist behavior: continue to the next episode. */
    public boolean autoNextEnabled() {
        synchronized (LOCK) {
            try { return preferences.getBoolean(AUTO_NEXT, true); }
            catch (ClassCastException ignored) { return true; }
        }
    }

    public void setAutoNextEnabled(boolean enabled) {
        synchronized (LOCK) {
            if (!preferences.edit().putBoolean(AUTO_NEXT, enabled).commit()) {
                throw new IllegalStateException("无法保存联播设置，请重试。");
            }
        }
    }

    public static float[] playbackSpeeds() {
        return SPEEDS.clone();
    }

    public float playbackSpeed() {
        synchronized (LOCK) {
            try { return normalizeSpeed(preferences.getFloat(SPEED, NORMAL_SPEED)); }
            catch (ClassCastException ignored) { return NORMAL_SPEED; }
        }
    }

    public void setPlaybackSpeed(float speed) {
        synchronized (LOCK) {
            if (!preferences.edit().putFloat(SPEED, normalizeSpeed(speed)).commit()) {
                throw new IllegalStateException("无法保存播放倍速，请重试。");
            }
        }
    }

    private static float normalizeSpeed(float speed) {
        for (float option : SPEEDS) {
            if (speed == option) return option;
        }
        return NORMAL_SPEED;
    }

    public String qualityMode() {
        synchronized (LOCK) {
            try { return normalizeMode(preferences.getString(QUALITY, MODE_AUTO)); }
            catch (ClassCastException ignored) { return MODE_AUTO; }
        }
    }

    public void setQualityMode(String mode) {
        String normalized = normalizeMode(mode);
        synchronized (LOCK) {
            if (!preferences.edit().putString(QUALITY, normalized).commit()) {
                throw new IllegalStateException("无法保存画质设置，请重试。");
            }
        }
    }

    /**
     * Creates fresh parameters each time, so returning to auto never retains a
     * previous bitrate/size cap or force-highest setting. A smooth preference
     * selects suitable variants when offered; DefaultTrackSelector's normal
     * constraint fallback still permits an only-original source to be played.
     * Text disable affects separate text tracks, not subtitles burned into video.
     */
    public TrackSelectionParameters parameters() {
        synchronized (LOCK) {
            String mode = qualityMode();
            TrackSelectionParameters.Builder builder = new TrackSelectionParameters.Builder()
                    .setMaxVideoSize(Integer.MAX_VALUE, Integer.MAX_VALUE)
                    .setMaxVideoFrameRate(Integer.MAX_VALUE)
                    .setMaxVideoBitrate(Integer.MAX_VALUE)
                    .setMinVideoSize(0, 0)
                    .setMinVideoFrameRate(0)
                    .setMinVideoBitrate(0)
                    .clearViewportSizeConstraints()
                    .setForceLowestBitrate(false)
                    .setForceHighestSupportedBitrate(false)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesEnabled())
                    .setPreferredTextLanguages("zh", "en")
                    .setSelectUndeterminedTextLanguage(true);
            if (MODE_SMOOTH.equals(mode)) {
                builder.setMaxVideoSize(SMOOTH_MAX_WIDTH, SMOOTH_MAX_HEIGHT)
                        .setMaxVideoBitrate(SMOOTH_MAX_BITRATE);
            } else if (MODE_QUALITY.equals(mode)) {
                builder.setForceHighestSupportedBitrate(true);
            }
            return builder.build();
        }
    }

    private static String normalizeMode(String mode) {
        if (mode == null) return MODE_AUTO;
        String normalized = mode.trim().toLowerCase(Locale.ROOT);
        if (MODE_SMOOTH.equals(normalized) || MODE_QUALITY.equals(normalized)) return normalized;
        return MODE_AUTO;
    }
}
