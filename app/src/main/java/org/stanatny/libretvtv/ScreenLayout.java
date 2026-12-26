package org.stanatny.libretvtv;

/** Available app window in dp, independent of panel size, resolution and model. */
final class ScreenLayout {
    final int width, height, gutter, contentWidth, results, episodes;
    final boolean compact, shortScreen;
    final float scale;

    ScreenLayout(int widthDp, int heightDp, float fontScale) {
        width = widthDp;
        height = heightDp;
        scale = Math.max(1f, fontScale);
        compact = width < 900 * scale || height < 480;
        shortScreen = height < 400 * scale;
        gutter = compact ? Math.min(24, width / 36) : Math.min(60, width * 44 / 1000);
        contentWidth = width - 2 * gutter;
        // Count full cells, including horizontal gaps. Cap columns on panoramic displays.
        results = Math.max(1, Math.min(5, (int) (contentWidth / (224 * scale))));
        episodes = Math.max(1, Math.min(10, (int) (contentWidth / (138 * scale))));
    }
}
