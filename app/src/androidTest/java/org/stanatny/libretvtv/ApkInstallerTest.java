package org.stanatny.libretvtv;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import java.io.File;
import java.io.IOException;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
@SuppressWarnings("deprecation")
public final class ApkInstallerTest {
    private final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test public void requiresEveryCurrentSignerExactlyOnce() {
        Signature a = new Signature(new byte[]{1});
        Signature b = new Signature(new byte[]{2});
        assertTrue(ApkInstaller.sameSigners(new Signature[]{a, b}, new Signature[]{b, a}));
        assertFalse(ApkInstaller.sameSigners(new Signature[]{a}, new Signature[]{b}));
        assertFalse(ApkInstaller.sameSigners(new Signature[]{a, b}, new Signature[]{a, a}));
        assertFalse(ApkInstaller.sameSigners(new Signature[]{a, a}, new Signature[]{a, a}));
        assertFalse(ApkInstaller.sameSigners(new Signature[]{a}, new Signature[]{a, b}));
        assertFalse(ApkInstaller.sameSigners(null, new Signature[]{a}));
        assertFalse(ApkInstaller.sameSigners(new Signature[]{a}, null));
        assertFalse(ApkInstaller.sameSigners(new Signature[0], new Signature[0]));
    }

    @Test public void rejectsReinstallAndUnreadableArchive() throws Exception {
        File self = new File(context.getApplicationInfo().sourceDir);
        assertThrows(IOException.class, () ->
                ApkInstaller.verify(context, self, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE));
        File invalid = File.createTempFile("invalid-update-", ".apk", context.getCacheDir());
        try {
            assertThrows(IOException.class, () -> ApkInstaller.verify(context, invalid, "1.2.0", 9999));
            assertThrows(IOException.class, () -> ApkInstaller.contentIntent(context, invalid));
        } finally {
            assertTrue(invalid.delete());
        }
    }

    private PackageInfo installedPackage() throws PackageManager.NameNotFoundException {
        int flags = Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        return context.getPackageManager().getPackageInfo(context.getPackageName(), flags);
    }

    private PackageInfo newerArchive(PackageInfo installed) {
        PackageInfo newer = context.getPackageManager().getPackageArchiveInfo(
                context.getApplicationInfo().sourceDir, ApkInstaller.archiveSigningFlags(Build.VERSION.SDK_INT));
        assertNotNull(newer);
        // The detached archive descriptor simulates metadata only, never an OS installation.
        newer.versionCode = installed.versionCode + 1;
        newer.versionName = "1.2.0-alpha.1";
        return newer;
    }

    @Test @SdkSuppress(minSdkVersion = 28)
    public void rejectsMatchingLegacySignaturesWithoutArchiveSigningInfo() throws Exception {
        PackageInfo installed = installedPackage();
        PackageInfo newer = newerArchive(installed);
        assertNotNull(installed.signingInfo);
        assertNotNull(newer.signingInfo);
        // GET_SIGNATURES triggers certificate collection on Android 9/10. It cannot replace current signers.
        Signature[] original = installed.signatures;
        try {
            installed.signatures = installed.signingInfo.getApkContentsSigners();
            newer.signatures = newer.signingInfo.getApkContentsSigners();
            assertTrue(ApkInstaller.sameSigners(installed.signatures, newer.signatures));
            ApkInstaller.requireUpdate(installed, newer, newer.versionName, newer.versionCode);
            newer.signingInfo = null;
            ApkInstaller.VerificationFailure failure = assertThrows(ApkInstaller.VerificationFailure.class,
                    () -> ApkInstaller.requireUpdate(installed, newer, newer.versionName, newer.versionCode));
            assertEquals(R.string.update_signers_missing, failure.explanation);
        } finally {
            installed.signatures = original;
        }
    }

    @Test public void distinguishesUnreadableArchiveFromIdentityMismatch() throws Exception {
        PackageInfo installed = installedPackage();
        PackageInfo newer = newerArchive(installed);
        long code = newer.versionCode;
        assertEquals(R.string.update_archive_error,
                assertThrows(ApkInstaller.VerificationFailure.class, () ->
                        ApkInstaller.requireUpdate(installed, null, newer.versionName, code)).explanation);
        assertEquals(R.string.update_identity_error,
                assertThrows(ApkInstaller.VerificationFailure.class, () ->
                        ApkInstaller.requireUpdate(installed, newer, newer.versionName, code + 1)).explanation);
    }

    @Test public void validatesArchivedIdentityVersionAndMinimumSdk() throws Exception {
        PackageInfo installed = installedPackage();
        PackageInfo newer = newerArchive(installed);
        int code = installed.versionCode + 1;
        ApkInstaller.requireUpdate(installed, newer, newer.versionName, code);
        assertThrows(IOException.class, () ->
                ApkInstaller.requireUpdate(installed, newer, newer.versionName, code + 1));
        assertThrows(IOException.class, () ->
                ApkInstaller.requireUpdate(installed, newer, "1.2.0", code));
        newer.packageName = "org.example.other";
        assertThrows(IOException.class, () ->
                ApkInstaller.requireUpdate(installed, newer, newer.versionName, code));
        newer.packageName = installed.packageName;
        if (Build.VERSION.SDK_INT >= 24) {
            newer.applicationInfo.minSdkVersion = Build.VERSION.SDK_INT + 1;
            assertThrows(IOException.class, () ->
                    ApkInstaller.requireUpdate(installed, newer, newer.versionName, code));
        }
    }

    @Test public void providerGrantsOnlyOneReadOnlyFile() throws Exception {
        // Never touch an existing download directory, even for debug builds.
        assumeTrue(context.getPackageName().endsWith(".debug"));
        File updates = new File(context.getCacheDir(), "updates");
        assumeTrue(updates.mkdir());
        File apk = new File(updates, "verified.apk");
        try {
            assertTrue(apk.createNewFile());
            Intent intent = ApkInstaller.contentIntent(context, apk);
            Uri uri = intent.getData();
            assertNotNull(uri);
            assertEquals("content", uri.getScheme());
            assertEquals(context.getPackageName() + ".updates", uri.getAuthority());
            assertEquals(uri, intent.getClipData().getItemAt(0).getUri());
            assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, intent.getFlags());
            ContentResolver resolver = context.getContentResolver();
            assertEquals(UpdateFileProvider.MIME, resolver.getType(uri));
            try (ParcelFileDescriptor descriptor = resolver.openFileDescriptor(uri, "r")) {
                assertNotNull(descriptor);
            }
            assertThrows(SecurityException.class, () -> resolver.openFileDescriptor(uri, "rw"));
            assertThrows(SecurityException.class, () -> resolver.delete(uri, null, null));
            Uri other = uri.buildUpon().path("/apk/another.apk").build();
            assertThrows(SecurityException.class, () -> resolver.openFileDescriptor(other, "r"));
        } finally {
            assertTrue(apk.delete());
            assertTrue(updates.delete());
        }
    }
}
