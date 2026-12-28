package org.stanatny.libretvtv;

import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.stanatny.libretvtv.InterfaceMode.*;

public class InterfaceModeTest {
    @Test public void ordinaryTouchDeviceDefaultsToPhone() {
        assertTrue(automatic(Configuration.UI_MODE_TYPE_NORMAL, false, false, false, true));
        assertFalse(automatic(Configuration.UI_MODE_TYPE_NORMAL, false, false, false, false));
    }

    @Test public void remoteOrPassengerScreenKeepsLandscapeEvenWithTouch() {
        assertFalse(automatic(Configuration.UI_MODE_TYPE_TELEVISION, false, false, false, true));
        assertFalse(automatic(Configuration.UI_MODE_TYPE_CAR, false, false, false, true));
        assertFalse(automatic(Configuration.UI_MODE_TYPE_NORMAL, true, false, false, true));
        assertFalse(automatic(Configuration.UI_MODE_TYPE_NORMAL, false, true, false, true));
        assertFalse(automatic(Configuration.UI_MODE_TYPE_NORMAL, false, false, true, true));
    }

    @Test public void explicitChoiceOverridesDetectionUntilReset() {
        assertTrue(phone(PHONE, false));
        assertFalse(phone(LIVING_ROOM, true));
        assertTrue(phone(AUTO, true));
        assertFalse(phone(AUTO, false));
    }

    @Test public void landscapeIsScopedToTheCurrentPhonePlayer() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, orientation(true, false, true));
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, orientation(true, true, false));
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, orientation(true, true, true));
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, orientation(false, true, false));
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, orientation(false, false, false));
    }
}
