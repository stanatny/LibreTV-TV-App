package org.stanatny.libretvtv;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Accept only a newer build signed by the installed app's current signer set. */
@SuppressWarnings("deprecation")
public final class ApkInstaller {
    private ApkInstaller() {}

    static final class VerificationFailure extends IOException {
        final int explanation;

        VerificationFailure(int explanation) {
            super("APK verification failed");
            this.explanation = explanation;
        }
    }

    private static int signingFlags() {
        return Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
    }

    static int archiveSigningFlags(int sdk) {
        // Android 9 and 10 only collect archive certificates when GET_SIGNATURES is set.
        // Request both to handle TV firmware with this parser. On API 28+ we still
        // compare only SigningInfo.getApkContentsSigners(), never a past certificate.
        return sdk >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.GET_SIGNATURES
                : PackageManager.GET_SIGNATURES;
    }

    private static long versionCode(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    // Signing history may contain retired keys. Only the active keys may ship an update.
    private static Signature[] signers(PackageInfo info) {
        if (Build.VERSION.SDK_INT < 28) return info.signatures;
        return info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
    }

    static boolean sameSigners(Signature[] installed, Signature[] candidate) {
        if (installed == null || candidate == null || installed.length == 0
                || installed.length != candidate.length) return false;
        Set<Signature> expected = new HashSet<>(Arrays.asList(installed));
        return !expected.contains(null) && expected.size() == installed.length
                && expected.equals(new HashSet<>(Arrays.asList(candidate)));
    }

    /** Run off the UI thread, after verifying the signed manifest and download digest. */
    static void verify(Context context, File apk, String expectedVersion, long expectedCode) throws IOException {
        if (apk == null || !apk.isFile() || apk.length() == 0 || expectedVersion == null
                || expectedVersion.isEmpty() || expectedCode <= 0) {
            throw new VerificationFailure(R.string.update_archive_error);
        }
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo current = pm.getPackageInfo(context.getPackageName(), signingFlags());
            PackageInfo candidate = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                    archiveSigningFlags(Build.VERSION.SDK_INT));
            requireUpdate(current, candidate, expectedVersion, expectedCode);
        } catch (PackageManager.NameNotFoundException | RuntimeException failure) {
            throw new VerificationFailure(R.string.update_archive_error);
        }
    }

    static void requireUpdate(PackageInfo current, PackageInfo candidate,
                              String expectedVersion, long expectedCode) throws IOException {
        if (current == null || current.packageName == null || candidate == null
                || candidate.applicationInfo == null) {
            throw new VerificationFailure(R.string.update_archive_error);
        }
        if (!current.packageName.equals(candidate.packageName)
                || !expectedVersion.equals(candidate.versionName)
                || versionCode(candidate) != expectedCode || expectedCode <= versionCode(current)
                || (candidate.splitNames != null && candidate.splitNames.length != 0)
                || (Build.VERSION.SDK_INT >= 24 && candidate.applicationInfo.minSdkVersion > Build.VERSION.SDK_INT)) {
            throw new VerificationFailure(R.string.update_identity_error);
        }
        Signature[] installed = signers(current);
        Signature[] incoming = signers(candidate);
        if (installed == null || installed.length == 0 || incoming == null || incoming.length == 0) {
            throw new VerificationFailure(R.string.update_signers_missing);
        }
        if (!sameSigners(installed, incoming)) {
            throw new VerificationFailure(R.string.update_signers_mismatch);
        }
    }

    static boolean needsPermission(Context context) {
        try {
            if (Build.VERSION.SDK_INT >= 26) return !context.getPackageManager().canRequestPackageInstalls();
            return Settings.Secure.getInt(context.getContentResolver(),
                    Settings.Secure.INSTALL_NON_MARKET_APPS, 0) != 1;
        } catch (SecurityException restricted) {
            return true;
        }
    }

    static void requestPermission(Activity activity) throws IOException {
        Intent settings = Build.VERSION.SDK_INT >= 26
                ? new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.fromParts("package", activity.getPackageName(), null))
                : new Intent(Settings.ACTION_SECURITY_SETTINGS);
        launch(activity, settings);
    }

    static Intent contentIntent(Context context, File apk) throws IOException {
        Uri uri = UpdateFileProvider.uri(context, apk);
        Intent intent = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, UpdateFileProvider.MIME);
        intent.setClipData(ClipData.newRawUri("APK", uri));
        return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    private static Intent installIntent(Context context, File apk) throws IOException {
        Intent intent = contentIntent(context, apk);
        PackageManager pm = context.getPackageManager();
        for (ResolveInfo match : pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)) {
            ActivityInfo handler = match.activityInfo;
            if (handler == null || !handler.exported || handler.applicationInfo == null) continue;
            int system = ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP;
            if ((handler.applicationInfo.flags & system) != 0 && pm.checkPermission(
                    Manifest.permission.INSTALL_PACKAGES, handler.packageName) == PackageManager.PERMISSION_GRANTED) {
                return intent.setClassName(handler.packageName, handler.name);
            }
        }
        throw new IOException("No system package installer");
    }

    /** Must follow a user action. The operating system presents the installation confirmation. */
    static void install(Activity activity, File apk, String expectedVersion, long expectedCode) throws IOException {
        try {
            if (needsPermission(activity)) throw new IOException("Installation permission required");
            verify(activity, apk, expectedVersion, expectedCode);
            if (Build.VERSION.SDK_INT >= 24) {
                launch(activity, installIntent(activity, apk));
            } else {
                // Older system installers only accept file://. Use a private system session instead.
                UpdateFileProvider.uri(activity, apk);
                legacySession(activity, apk);
            }
        } catch (RuntimeException failure) {
            throw new IOException("Cannot open installer", failure);
        }
    }

    private static void ensureActive(Activity activity) throws IOException {
        if (activity.isFinishing() || activity.isDestroyed() || Thread.currentThread().isInterrupted()) {
            throw new IOException("Installation canceled");
        }
    }

    private static void launch(Activity activity, Intent intent) throws IOException {
        ensureActive(activity);
        FutureTask<Void> task = new FutureTask<>(() -> {
            ensureActive(activity);
            activity.startActivity(intent);
            return null;
        });
        if (Looper.myLooper() == Looper.getMainLooper()) task.run();
        else activity.runOnUiThread(task);
        try {
            task.get(10, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            task.cancel(false);
            Thread.currentThread().interrupt();
            throw new IOException("Installation canceled", interrupted);
        } catch (ExecutionException | TimeoutException unavailable) {
            task.cancel(false);
            throw new IOException("System UI unavailable", unavailable);
        }
    }

    // API 21–23 only. The system must fill in the pending-user-action status and confirmation intent.
    @SuppressLint("UnspecifiedImmutableFlag")
    private static void legacySession(Activity activity, File apk) throws IOException {
        ensureActive(activity);
        PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(activity.getPackageName());
        params.setSize(apk.length());
        int id = installer.createSession(params);
        boolean committed = false;
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (FileInputStream input = new FileInputStream(apk);
                 OutputStream output = session.openWrite("base.apk", 0, apk.length())) {
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = input.read(buffer)) != -1) output.write(buffer, 0, n);
                session.fsync(output);
            }
            Intent callback = new Intent(activity, LegacyConfirmation.class);
            PendingIntent status = PendingIntent.getBroadcast(activity, id, callback, PendingIntent.FLAG_ONE_SHOT);
            ensureActive(activity);
            session.commit(status.getIntentSender());
            committed = true;
        } finally {
            if (!committed) installer.abandonSession(id);
        }
    }

    /** This receiver is private. The explicit callback is passed only to PackageInstaller. */
    public static final class LegacyConfirmation extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent result) {
            if (Build.VERSION.SDK_INT >= 24 || result.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
                    != PackageInstaller.STATUS_PENDING_USER_ACTION) return;
            Intent confirmation = result.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirmation == null) return;
            try {
                context.startActivity(confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException unavailable) {
                int id = result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
                if (id >= 0) {
                    try { context.getPackageManager().getPackageInstaller().abandonSession(id); }
                    catch (RuntimeException ignored) { /* The system may already have closed it. */ }
                }
            }
        }
    }
}
