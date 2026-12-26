package org.stanatny.libretvtv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.format.Formatter;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Checks never use the LibreTV session. APK transfer and installation require a user gesture. */
final class UpdateController {
    private static final String AUTO = "automatic", ALPHA = "alpha", NEXT = "next_check",
            LIMIT = "rate_limit", MIRROR_LIMIT = "gitee_rate_limit",
            FAILURES = "failures", HINT = "available_version";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Activity host;
    private final SharedPreferences prefs;
    private final File target;
    private Button opener, tryMirror;
    private boolean fromMirror;
    private AlertDialog dialog;
    private CheckBox automatic, alpha;
    private TextView status, hint, notes;
    private boolean active, checking, waitingForPermission, returnedFromInstaller, verified;
    private volatile boolean foreground;
    private volatile int generation;
    private Future<?> task;
    private ReleaseCatalog.Release release;
    private UpdateManifest manifest;
    private int message, percent;
    private boolean downloading, installing;

    UpdateController(Activity activity) {
        host = activity;
        active = true;
        prefs = activity.getSharedPreferences("updates", Context.MODE_PRIVATE);
        target = new File(activity.getCacheDir(), "updates/verified.apk");
    }

    private boolean optedIn() { return prefs.getBoolean(ALPHA, false); }

    void start() {
        if (BuildConfig.DEBUG) return;
        boolean upgraded = prefs.getInt("installed", 0) != BuildConfig.VERSION_CODE;
        if (upgraded) {
            prefs.edit().putInt("installed", BuildConfig.VERSION_CODE).remove(HINT)
                    .remove(NEXT).remove(FAILURES).apply();
        }
        IO.execute(() -> {
            File[] files = target.getParentFile().listFiles();
            if (files != null) for (File f : files) {
                if (f.getName().endsWith(".part") || f.equals(target)) f.delete();
            }
        });
        refreshBadge();
        if (UpdatePolicy.due(prefs.getBoolean(AUTO, true), System.currentTimeMillis(),
                prefs.getLong(NEXT, 0), 0)) check(false);
    }

    void bind(Button button) { opener = button; refreshBadge(); }
    void setEnabled(boolean enabled) { if (opener != null) opener.setEnabled(enabled); }
    private void refreshBadge() {
        if (opener != null) opener.setText(prefs.contains(HINT) ? R.string.update_badge : R.string.update_title);
    }

    private TextView text(int size) {
        TextView view = new TextView(host);
        view.setTextSize(size);
        view.setTextColor(Color.WHITE);
        view.setPadding(0, dp(4), 0, dp(4));
        return view;
    }

    private int dp(int value) {
        return Math.round(host.getResources().getDisplayMetrics().density * value);
    }

    private CheckBox option(int label, boolean checked) {
        CheckBox box = new CheckBox(host);
        box.setText(label);
        box.setTextSize(18);
        box.setTextColor(Color.WHITE);
        box.setChecked(checked);
        box.setMinHeight(dp(46));
        return box;
    }

    void show() {
        if (dialog != null || !active) return;
        if (BuildConfig.DEBUG) {
            Toast.makeText(host, R.string.update_debug, Toast.LENGTH_LONG).show();
            return;
        }
        LinearLayout body = new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(22), dp(4), dp(22), dp(8));
        automatic = option(R.string.update_automatic, prefs.getBoolean(AUTO, true));
        alpha = option(R.string.update_alpha, optedIn());
        automatic.setOnCheckedChangeListener((v, enabled) -> {
            prefs.edit().putBoolean(AUTO, enabled).apply();
            if (enabled && !checking) check(false);
        });
        alpha.setOnCheckedChangeListener((v, enabled) -> {
            prefs.edit().putBoolean(ALPHA, enabled).remove(HINT).apply();
            invalidateOffer();
            refreshBadge();
            if (!checking) check(false);
        });
        body.addView(automatic);
        body.addView(alpha);
        hint = text(15);
        status = text(18);
        status.setTextColor(Color.rgb(80, 219, 194));
        notes = text(15);
        body.addView(hint);
        body.addView(status);
        tryMirror = new Button(host);
        tryMirror.setText(R.string.update_try_gitee);
        tryMirror.setAllCaps(false);
        tryMirror.setMinHeight(dp(48));
        tryMirror.setOnClickListener(v -> check(true));
        body.addView(tryMirror);
        body.addView(notes);
        ScrollView scroll = new ScrollView(host);
        scroll.addView(body);
        dialog = new AlertDialog.Builder(host)
                .setTitle(host.getString(R.string.update_current, BuildConfig.VERSION_NAME))
                .setView(scroll)
                .setNegativeButton(R.string.update_close, null)
                .setNeutralButton(R.string.update_check, null)
                .setPositiveButton(R.string.update_install, null).create();
        dialog.setOnDismissListener(d -> {
            if (downloading) cancelDownload();
            waitingForPermission = false;
            dialog = null;
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> check(false));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (verified) continueInstall();
            else download();
        });
        render();
        if (!checking && release == null && message == 0) check(false);
    }

    private void render() {
        if (dialog == null) return;
        boolean locked = downloading || installing || waitingForPermission;
        automatic.setEnabled(!locked);
        alpha.setEnabled(!locked);
        tryMirror.setEnabled(!locked && !checking);
        hint.setText(optedIn() ? R.string.update_alpha_hint : R.string.update_explain);
        String title = "";
        if (checking) title = host.getString(R.string.update_checking);
        else if (release != null) {
            title = host.getString(R.string.update_available, release.version,
                    host.getString(release.alpha ? R.string.update_alpha_channel : R.string.update_stable),
                    Formatter.formatFileSize(host, release.apk.size));
        }
        if (!checking && message != 0) {
            String extra;
            if (message == R.string.update_rate) {
                String time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT,
                        host.getResources().getConfiguration().locale).format(new Date(prefs.getLong(fromMirror ? MIRROR_LIMIT : LIMIT, 0)));
                extra = host.getString(message, time);
            } else if (message == R.string.update_download) extra = host.getString(message, percent);
            else if (message == R.string.update_archive_error || message == R.string.update_signers_missing) {
                extra = host.getString(message, Build.VERSION.SDK_INT);
            } else extra = host.getString(message);
            title = title.isEmpty() ? extra : title + "\n" + extra;
        }
        status.setText(host.getString(R.string.update_source, fromMirror ? "Gitee" : "GitHub", title));
        String description = release == null ? "" : release.notes;
        notes.setVisibility(description.isEmpty() || locked ? View.GONE : View.VISIBLE);
        notes.setText(description);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(!locked && !checking);
        Button install = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        install.setVisibility(release == null || checking ? View.GONE : View.VISIBLE);
        install.setText(verified ? R.string.update_open : R.string.update_install);
        install.setEnabled(!locked);
        Button close = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        close.setText(downloading ? R.string.update_cancel : R.string.update_close);
        close.setEnabled(!installing);
        dialog.setCancelable(!installing);
        dialog.setCanceledOnTouchOutside(!installing);
    }

    private void invalidateOffer() {
        release = null;
        manifest = null;
        verified = false;
        message = 0;
    }

    private void post(int id, Runnable action) {
        main.post(() -> { if (active && generation == id) action.run(); });
    }

    private boolean githubLimited() {
        return prefs.getLong(LIMIT, 0) > System.currentTimeMillis();
    }

    private UpdateRoute route(int id, boolean useMirror) {
        return new UpdateRoute(useMirror, prefs.getLong(MIRROR_LIMIT, 0), new UpdateRoute.Observer() {
            @Override public boolean cancelled() { return generation != id; }

            @Override public void switchedToMirror() {
                post(id, () -> {
                    fromMirror = true;
                    percent = 0;
                    render();
                });
            }

            @Override public void limited(boolean gitee, long retryAt) {
                prefs.edit().putLong(gitee ? MIRROR_LIMIT : LIMIT,
                        Math.max(retryAt, System.currentTimeMillis() + 1000)).apply();
            }
        });
    }

    private void check(boolean mirrorOnly) {
        if (!active || checking || downloading || installing || waitingForPermission) return;
        invalidateOffer();
        checking = true;
        int id = ++generation;
        boolean includeAlpha = optedIn();
        fromMirror = mirrorOnly || githubLimited();
        UpdateRoute route = route(id, fromMirror);
        String known = prefs.getString(HINT, null);
        render();
        task = IO.submit(() -> {
            int failure = R.string.update_failed;
            try {
                List<ReleaseCatalog.Release> list = route.request(gitee ->
                        gitee ? ReleaseNetwork.giteeList() : ReleaseNetwork.list());
                ReleaseCatalog.Release candidate = ReleaseCatalog.select(list, BuildConfig.VERSION_NAME, includeAlpha);
                if (route.onMirror() && UpdateRoute.behind(known, candidate)) {
                    failure = R.string.update_behind;
                    throw new IOException();
                }
                ReleaseCatalog.Release selected = candidate;
                UpdateManifest signed = null;
                if (candidate != null) {
                    // A metadata transport failure retries both files for this exact version.
                    // Signature checks happen outside the retry boundary.
                    byte[][] pair = route.request(gitee -> {
                        ReleaseCatalog.Release src = gitee && !candidate.gitee ? candidate.asGitee() : candidate;
                        return new byte[][]{ReleaseNetwork.read(src.manifest), ReleaseNetwork.read(src.signature)};
                    });
                    failure = R.string.update_invalid;
                    signed = candidate.gitee
                            ? UpdateManifest.parseGitee(pair[0], pair[1], candidate.version,
                                    candidate.apk.name, Build.VERSION.SDK_INT)
                            : UpdateManifest.parse(pair[0], pair[1], candidate.version, candidate.apk.name,
                                    candidate.apk.size, Build.VERSION.SDK_INT);
                    if (signed.versionCode <= BuildConfig.VERSION_CODE) throw new UpdateManifest.Incompatible();
                    if (route.onMirror()) {
                        selected = candidate.gitee ? candidate.withApkSize(signed.size) : candidate.asGitee();
                    }
                }
                ReleaseCatalog.Release newest = selected;
                UpdateManifest result = signed;
                post(id, () -> {
                    checking = false;
                    if (includeAlpha != optedIn()) { check(mirrorOnly); return; }
                    release = newest;
                    manifest = result;
                    SharedPreferences.Editor edit = prefs.edit().putLong(NEXT,
                            System.currentTimeMillis() + UpdatePolicy.DAY).remove(FAILURES);
                    if (newest == null) {
                        edit.remove(HINT);
                        message = list.isEmpty() ? R.string.update_empty : R.string.update_latest;
                    } else {
                        edit.putString(HINT, newest.version);
                        if (dialog == null && foreground && opener != null && opener.isShown()) {
                            Toast.makeText(host, host.getString(R.string.update_found, newest.version),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                    edit.apply();
                    refreshBadge();
                    render();
                });
            } catch (IOException | RuntimeException error) {
                int reason = error instanceof ReleaseNetwork.RateLimited ? R.string.update_rate
                        : error instanceof UpdateManifest.Incompatible ? R.string.update_blocked
                        : error instanceof ReleaseCatalog.InvalidRelease ? R.string.update_invalid : failure;
                post(id, () -> {
                    checking = false;
                    if (includeAlpha != optedIn()) { check(mirrorOnly); return; }
                    int attempts = Math.min(10, prefs.getInt(FAILURES, 0) + 1);
                    prefs.edit().putInt(FAILURES, attempts)
                            .putLong(NEXT, System.currentTimeMillis() + UpdatePolicy.retryDelay(attempts)).apply();
                    message = reason;
                    render();
                });
            }
        });
    }

    private boolean eligible(ReleaseCatalog.Release item, UpdateManifest proof) {
        return item != null && proof != null && UpdatePolicy.allowed(item.alpha, optedIn(),
                BuildConfig.VERSION_CODE, proof.versionCode);
    }

    private void cancelDownload() {
        generation++;
        if (task != null) task.cancel(true);
        downloading = false;
        message = 0;
    }

    private void download() {
        if (downloading || checking || installing || !eligible(release, manifest)) return;
        ReleaseCatalog.Release item = release;
        UpdateManifest proof = manifest;
        int id = ++generation;
        fromMirror = item.gitee || githubLimited();
        UpdateRoute route = route(id, fromMirror);
        percent = 0;
        downloading = true;
        message = R.string.update_download;
        render();
        task = IO.submit(() -> {
            File temp = null;
            int failure = R.string.update_storage_error;
            boolean moved = false;
            try {
                File folder = target.getParentFile();
                if (folder == null || (!folder.isDirectory() && !folder.mkdirs())
                        || folder.getUsableSpace() < item.apk.size * 2) throw new IOException();
                temp = File.createTempFile("download-", ".part", folder);
                File destination = temp;
                failure = R.string.update_download_failed;
                route.request(gitee -> {
                    ReleaseCatalog.Release src = gitee && !item.gitee ? item.asGitee() : item;
                    final int[] last = {-1};
                    ReleaseNetwork.download(src.apk, destination, (received, total) -> {
                        int progress = (int) (received * 100 / total);
                        if (progress == last[0]) return;
                        last[0] = progress;
                        post(id, () -> { percent = progress; render(); });
                    });
                    return null;
                });
                failure = R.string.update_bad_apk;
                post(id, () -> { message = R.string.update_verifying; render(); });
                proof.verify(temp);
                failure = R.string.update_blocked;
                if (id != generation || !eligible(item, proof)) throw new IOException();
                failure = R.string.update_storage_error;
                if (!temp.renameTo(target)) throw new IOException();
                moved = true;
                failure = R.string.update_archive_error;
                ApkInstaller.verify(host, target, item.version, proof.versionCode);
                post(id, () -> {
                    downloading = false;
                    verified = true;
                    message = R.string.update_ready;
                    render();
                    if (foreground && dialog != null) continueInstall();
                });
            } catch (IOException | RuntimeException error) {
                if (moved) target.delete();
                int reason = error instanceof ApkInstaller.VerificationFailure
                        ? ((ApkInstaller.VerificationFailure) error).explanation : failure;
                post(id, () -> {
                    downloading = false;
                    message = error instanceof ReleaseNetwork.RateLimited ? R.string.update_rate : reason;
                    render();
                });
            } finally {
                if (temp != null && temp.exists()) temp.delete();
            }
        });
    }

    private void continueInstall() {
        if (!foreground || !verified || installing || waitingForPermission
                || !eligible(release, manifest) || dialog == null) return;
        try {
            if (ApkInstaller.needsPermission(host)) {
                waitingForPermission = true;
                message = R.string.update_permission;
                render();
                ApkInstaller.requestPermission(host);
                return;
            }
        } catch (IOException | RuntimeException failure) {
            waitingForPermission = false;
            message = R.string.update_permission_failed;
            render();
            return;
        }
        int id = ++generation;
        ReleaseCatalog.Release item = release;
        UpdateManifest proof = manifest;
        installing = true;
        message = R.string.update_installer;
        render();
        task = IO.submit(() -> {
            boolean validated = false;
            try {
                // Permission settings may have kept us away for some time.
                proof.verify(target);
                validated = true;
                if (!foreground || generation != id || !eligible(item, proof)) throw new IOException();
                ApkInstaller.install(host, target, item.version, proof.versionCode);
                post(id, () -> {
                    installing = false;
                    returnedFromInstaller = true;
                    render();
                });
            } catch (IOException | RuntimeException error) {
                boolean valid = validated && !(error instanceof ApkInstaller.VerificationFailure);
                int reason = error instanceof ApkInstaller.VerificationFailure
                        ? ((ApkInstaller.VerificationFailure) error).explanation : R.string.update_bad_apk;
                if (!valid) target.delete();
                post(id, () -> {
                    installing = false;
                    verified = valid;
                    message = valid ? R.string.update_installer_failed : reason;
                    render();
                });
            }
        });
    }

    void onPause() { foreground = false; }

    void onResume() {
        foreground = true;
        if (waitingForPermission) {
            waitingForPermission = false;
            boolean allowed;
            try { allowed = !ApkInstaller.needsPermission(host); }
            catch (RuntimeException error) { allowed = false; }
            if (allowed) continueInstall();
            else {
                message = R.string.update_permission_failed;
                render();
            }
        } else if (returnedFromInstaller) {
            returnedFromInstaller = false;
            message = R.string.update_ready;
            render();
        }
    }

    void close() {
        active = false;
        generation++;
        if (task != null) task.cancel(true);
        if (dialog != null) dialog.dismiss();
        main.removeCallbacksAndMessages(null);
    }
}
