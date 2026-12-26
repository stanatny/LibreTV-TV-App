package org.stanatny.libretvtv;

import android.content.pm.PackageManager;

import org.junit.Test;

import static org.junit.Assert.*;

/** The Android 9/10 archive parser collects certificates only when GET_SIGNATURES is present. */
@SuppressWarnings("deprecation")
public final class ApkFlagsTest {
    @Test public void pieAndQCollectAndExposeCurrentSigners() {
        for (int api : new int[]{28, 29}) {
            int flags = ApkInstaller.archiveSigningFlags(api);
            assertTrue("API " + api + " must collect APK certificates",
                    (flags & PackageManager.GET_SIGNATURES) != 0);
            assertTrue("API " + api + " must expose current signers",
                    (flags & PackageManager.GET_SIGNING_CERTIFICATES) != 0);
        }
    }

    @Test public void preserveLegacyAndModernApis() {
        for (int api : new int[]{21, 23, 27}) {
            assertEquals(PackageManager.GET_SIGNATURES, ApkInstaller.archiveSigningFlags(api));
        }
        for (int api : new int[]{30, 31, 35}) {
            assertTrue((ApkInstaller.archiveSigningFlags(api) & PackageManager.GET_SIGNING_CERTIFICATES) != 0);
        }
    }
}
