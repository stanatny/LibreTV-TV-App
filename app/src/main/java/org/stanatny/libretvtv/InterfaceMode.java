package org.stanatny.libretvtv;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;

/** Decide once at launch. Rotating the player must never change the input model. */
final class InterfaceMode {
    static final String KEY = "interface_mode";
    static final int AUTO = 0, LIVING_ROOM = 1, PHONE = 2;

    private InterfaceMode() {}

    static boolean detect(Activity host) {
        PackageManager pm = host.getPackageManager();
        int type = host.getResources().getConfiguration().uiMode & Configuration.UI_MODE_TYPE_MASK;
        return automatic(type, host.getIntent().hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
                pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK),
                android.os.Build.VERSION.SDK_INT >= 23 && pm.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE),
                pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN));
    }

    static boolean automatic(int type, boolean tvEntry, boolean leanback, boolean car, boolean touch) {
        return touch && !tvEntry && !leanback && !car && type != Configuration.UI_MODE_TYPE_TELEVISION
                && type != Configuration.UI_MODE_TYPE_CAR && type != Configuration.UI_MODE_TYPE_APPLIANCE;
    }

    static boolean phone(int choice, boolean automaticPhone) {
        if (choice == PHONE) return true;
        if (choice == LIVING_ROOM) return false;
        return automaticPhone;
    }

    static int orientation(boolean phone, boolean playing, boolean widePlayer) {
        if (!phone) return ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
        return playing && widePlayer ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
    }
}
