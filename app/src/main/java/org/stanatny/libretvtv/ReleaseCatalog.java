package org.stanatny.libretvtv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Selection is independent of transport and of the currently installed channel. */
final class ReleaseCatalog {
    static final String REPOSITORY = "stanatny/LibreTV-TV-App";
    static final String GITEE_REPOSITORY = "stanatbj/libretv-tv-app";
    static final int MAX_APK = 128 * 1024 * 1024;
    static final int MAX_MANIFEST = 64 * 1024;
    static final int MAX_SIGNATURE = 256;
    private static final String PRODUCT = "LibreTV-TV-";
    private static final String NUMBER = "(0|[1-9][0-9]*)";
    private static final Pattern VERSION = Pattern.compile(
            NUMBER + "\\." + NUMBER + "\\." + NUMBER + "(?:-alpha\\.([1-9][0-9]*))?");

    private ReleaseCatalog() {}

    static final class InvalidRelease extends IOException {}

    private static String downloadUrl(boolean gitee, String version, String name) {
        String base = gitee ? "https://gitee.com/" + GITEE_REPOSITORY : "https://github.com/" + REPOSITORY;
        return base + "/releases/download/v" + version + "/" + name;
    }

    static final class Asset {
        final String name, url;
        final long size;
        final boolean gitee;

        Asset(String name, String url, long size) {
            this(name, url, size, false);
        }

        private Asset(String name, String url, long size, boolean gitee) {
            this.gitee = gitee;
            this.name = name;
            this.url = url;
            this.size = size;
        }

        private Asset asGitee(String version) {
            return new Asset(name, downloadUrl(true, version, name), size, true);
        }

        void checkDownload(boolean apk) throws InvalidRelease {
            String suffix = apk ? ".apk" : name.endsWith(".json.sig") ? ".json.sig" : ".json";
            int limit = apk ? MAX_APK : suffix.equals(".json") ? MAX_MANIFEST : MAX_SIGNATURE;
            if (!name.startsWith(PRODUCT) || !name.endsWith(suffix)) throw new InvalidRelease();
            String version = name.substring(PRODUCT.length(), name.length() - suffix.length());
            // Gitee has no size field. Never start an APK transfer without a verified byte count.
            if (!validVersion(version) || (apk && size == 0) || !validFor(version, suffix, limit)) {
                throw new InvalidRelease();
            }
        }

        boolean validFor(String version, String suffix, int max) {
            String expected = PRODUCT + version + suffix;
            return expected.equals(name) && size >= (gitee ? 0 : 1) && size <= max
                    && downloadUrl(gitee, version, expected).equals(url);
        }
    }

    static final class Release {
        final String version, notes;
        final boolean alpha, gitee;
        final Asset apk, manifest, signature;

        Release(String version, String notes, boolean alpha, Asset apk, Asset manifest, Asset signature) {
            this(version, notes, alpha, apk, manifest, signature, false);
        }

        private Release(String version, String notes, boolean alpha, Asset apk, Asset manifest,
                        Asset signature, boolean gitee) {
            this.gitee = gitee;
            this.version = version;
            this.notes = notes;
            this.alpha = alpha;
            this.apk = apk;
            this.manifest = manifest;
            this.signature = signature;
        }

        Release withApkSize(long size) throws InvalidRelease {
            if (size < 1 || size > MAX_APK || apk == null || (apk.size != 0 && size != apk.size)) {
                throw new InvalidRelease();
            }
            return new Release(version, notes, alpha, new Asset(apk.name, apk.url, size, gitee),
                    manifest, signature, gitee);
        }

        /** Retry the exact version, file names and sizes already selected via GitHub. */
        Release asGitee() {
            if (gitee) return this;
            return new Release(version, notes, alpha, apk.asGitee(version), manifest.asGitee(version),
                    signature.asGitee(version), true);
        }
    }

    static List<Release> parse(String json) throws IOException {
        return parse(decode(json));
    }

    static JSONArray decode(String json) throws IOException {
        try {
            JSONTokener parser = new JSONTokener(json);
            Object data = parser.nextValue();
            if (data instanceof JSONArray && parser.nextClean() == 0) return (JSONArray) data;
        } catch (JSONException ignored) {
            // Do not include untrusted response text in UI errors or logs.
        }
        throw new IOException("Invalid release list");
    }

    static List<Release> parse(JSONArray page) throws IOException {
        return parse(page, false);
    }

    static List<Release> parse(JSONArray page, boolean gitee) throws IOException {
        List<Release> result = new ArrayList<>();
        for (int i = 0; i < page.length(); i++) {
            JSONObject item = page.optJSONObject(i);
            if (item == null || ((!gitee || item.has("draft")) && !(item.opt("draft") instanceof Boolean))) {
                throw new IOException("Incomplete release list");
            }
            if (item.optBoolean("draft")) continue;
            if (!(item.opt("tag_name") instanceof String) || !(item.opt("prerelease") instanceof Boolean)) {
                throw new IOException("Incomplete release metadata");
            }
            String tag = item.optString("tag_name");
            if (!tag.startsWith("v")) continue;
            String version = tag.substring(1);
            if (!validVersion(version)) continue;
            boolean alpha = item.optBoolean("prerelease");
            if (alpha != version.contains("-alpha.")) continue;

            JSONArray assets = item.optJSONArray("assets");
            String prefix = PRODUCT + version;
            String notes = item.opt("body") instanceof String ? item.optString("body") : "";
            // Display the release description as bounded plain text, never as a web page.
            if (notes.length() > 640) notes = notes.substring(0, 640) + "…";
            notes = notes.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]|[\u202A-\u202E\u2066-\u2069]", "").trim();
            result.add(new Release(version, notes, alpha, asset(assets, prefix + ".apk", gitee),
                    asset(assets, prefix + ".json", gitee), asset(assets, prefix + ".json.sig", gitee), gitee));
        }
        return result;
    }

    /** Preserve incomplete releases until selection so the newest broken one cannot be skipped. */
    private static Asset asset(JSONArray assets, String expected, boolean gitee) {
        if (assets == null) return null;
        Asset found = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject entry = assets.optJSONObject(i);
            if (entry == null || !expected.equals(entry.opt("name"))) continue;
            if (found != null || !(entry.opt("browser_download_url") instanceof String)) return null;
            String url = entry.optString("browser_download_url");
            if (gitee) {
                // v5 provides only name and browser_download_url. Sizes come from the signed manifest.
                if (entry.has("state") && !"uploaded".equals(entry.opt("state"))) return null;
                found = new Asset(expected, url, 0, true);
            } else {
                Object size = entry.opt("size");
                if (!"uploaded".equals(entry.opt("state"))
                        || !(size instanceof Integer || size instanceof Long)) return null;
                found = new Asset(expected, url, ((Number) size).longValue());
            }
        }
        return found;
    }

    static Release select(List<Release> all, String currentVersion, boolean includeAlpha)
            throws InvalidRelease {
        if (!validVersion(currentVersion)) throw new InvalidRelease();
        Release best = null;
        boolean duplicate = false;
        for (Release entry : all) {
            if (entry.alpha && !includeAlpha) continue;
            if (compare(entry.version, currentVersion) <= 0) continue;
            int order = best == null ? 1 : compare(entry.version, best.version);
            if (order > 0) {
                best = entry;
                duplicate = false;
            } else if (order == 0) {
                duplicate = true;
            }
        }
        if (best == null) return null;
        if (duplicate || best.apk == null || best.manifest == null || best.signature == null
                || !best.apk.validFor(best.version, ".apk", MAX_APK)
                || !best.manifest.validFor(best.version, ".json", MAX_MANIFEST)
                || !best.signature.validFor(best.version, ".json.sig", MAX_SIGNATURE)) {
            throw new InvalidRelease();
        }
        return best;
    }

    static boolean validVersion(String value) {
        return value != null && value.length() <= 96 && VERSION.matcher(value).matches();
    }

    static int compare(String left, String right) throws InvalidRelease {
        if (!validVersion(left) || !validVersion(right)) throw new InvalidRelease();
        Matcher a = VERSION.matcher(left), b = VERSION.matcher(right);
        a.matches();
        b.matches();
        for (int i = 1; i <= 4; i++) {
            String x = a.group(i), y = b.group(i);
            // A stable version sorts after every Alpha of the same core version.
            if (x == null || y == null) return x == y ? 0 : x == null ? 1 : -1;
            // Components have no leading zeroes, so width then digits compare without overflow.
            int cmp = x.length() == y.length() ? x.compareTo(y) : x.length() - y.length();
            if (cmp != 0) return cmp;
        }
        return 0;
    }
}
