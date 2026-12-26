package org.stanatny.libretvtv;

import org.json.JSONArray;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Anonymous release transport, independent of LibreTV server settings and its cookie jar. */
final class ReleaseNetwork {
    private static final String API = "https://api.github.com/repos/" + ReleaseCatalog.REPOSITORY
            + "/releases?per_page=100&page=";
    private static final String GITEE_API = "https://gitee.com/api/v5/repos/" + ReleaseCatalog.GITEE_REPOSITORY
            + "/releases?per_page=100&page=";
    private static final int MAX_PAGE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_PAGES = 100;
    private static final Pattern NEXT = Pattern.compile(
            "(?:^|;)\\s*rel\\s*=\\s*[\"']?next[\"']?(?=\\s*[,;]|\\s*$)", Pattern.CASE_INSENSITIVE);

    interface Opener { HttpURLConnection open(URL url) throws IOException; }
    private static final Opener HTTPS = url -> (HttpURLConnection) url.openConnection();

    interface Progress { void onBytes(long received, long total); }

    static final class RateLimited extends IOException {
        final long retryAtMillis;
        RateLimited(long retryAtMillis) { this.retryAtMillis = retryAtMillis; }
    }

    private ReleaseNetwork() {}

    static List<ReleaseCatalog.Release> list() throws IOException {
        return list(HTTPS);
    }

    static List<ReleaseCatalog.Release> list(Opener opener) throws IOException {
        return list(opener, false);
    }

    static List<ReleaseCatalog.Release> giteeList() throws IOException {
        return giteeList(HTTPS);
    }

    static List<ReleaseCatalog.Release> giteeList(Opener opener) throws IOException {
        return list(opener, true);
    }

    private static List<ReleaseCatalog.Release> list(Opener opener, boolean gitee) throws IOException {
        List<ReleaseCatalog.Release> entries = new ArrayList<>();
        for (int page = 1; page <= MAX_PAGES; page++) {
            checkCancelled();
            HttpURLConnection connection = opener.open(new URL((gitee ? GITEE_API : API) + page));
            try {
                configure(connection, true, gitee);
                requireSuccess(connection, connection.getResponseCode());
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                copy(connection, bytes, MAX_PAGE_BYTES, false, null);
                JSONArray items = ReleaseCatalog.decode(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
                entries.addAll(ReleaseCatalog.parse(items, gitee));
                // Never fetch a URL supplied in a Link header. Increment this fixed repo's page.
                String link = connection.getHeaderField("Link");
                boolean more = link == null ? items.length() >= 100 : NEXT.matcher(link).find();
                if (!more) return Collections.unmodifiableList(entries);
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many release pages");
    }

    static byte[] read(ReleaseCatalog.Asset asset) throws IOException {
        return read(asset, HTTPS);
    }

    static byte[] read(ReleaseCatalog.Asset asset, Opener opener) throws IOException {
        asset.checkDownload(false);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream((int) asset.size);
        fetch(asset, bytes, null, opener);
        return bytes.toByteArray();
    }

    /** The destination is a new file in the app's private cache. Never overwrite a previous APK. */
    static void download(ReleaseCatalog.Asset asset, File destination, Progress progress) throws IOException {
        download(asset, destination, progress, HTTPS);
    }

    static void download(ReleaseCatalog.Asset asset, File destination, Progress progress, Opener opener)
            throws IOException {
        asset.checkDownload(true);
        File parent = destination.getAbsoluteFile().getParentFile();
        if (parent == null || !destination.getCanonicalFile().equals(new File(parent.getCanonicalFile(), destination.getName()))
                || (destination.exists() && (!destination.isFile() || destination.length() != 0))) {
            throw new IOException("Expected an empty cache file");
        }
        boolean success = false;
        try {
            try (FileOutputStream output = new FileOutputStream(destination)) {
                fetch(asset, output, progress, opener);
            }
            success = true;
        } finally {
            if (!success && destination.exists()) destination.delete();
        }
    }

    private static void fetch(ReleaseCatalog.Asset asset, OutputStream output, Progress progress,
                              Opener opener) throws IOException {
        URL next = new URL(asset.url);
        for (int redirects = 0; redirects <= 3; redirects++) {
            checkCancelled();
            HttpURLConnection connection = opener.open(next);
            try {
                configure(connection, false, asset.gitee);
                int code = connection.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    next = redirect(connection.getHeaderField("Location"), asset);
                    continue;
                }
                requireSuccess(connection, code);
                if (asset.gitee) {
                    String type = connection.getHeaderField("Content-Type");
                    if (type != null && type.toLowerCase(Locale.US).contains("text/html")) {
                        throw new IOException("Gitee returned a web page");
                    }
                }
                // Unknown lengths are accepted only for the two bounded Gitee metadata files.
                long limit = asset.size > 0 ? asset.size : asset.name.endsWith(".json")
                        ? ReleaseCatalog.MAX_MANIFEST : ReleaseCatalog.MAX_SIGNATURE;
                copy(connection, output, limit, asset.size > 0, progress);
                return;
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many asset redirects");
    }

    private static URL redirect(String location, ReleaseCatalog.Asset asset) throws IOException {
        if (location == null) throw new IOException("Missing asset redirect");
        try {
            URI uri = new URI(location);
            if (asset.gitee && location.startsWith("/") && !location.startsWith("//")) {
                uri = new URI("https://gitee.com" + location);
            }
            String host = uri.getHost();
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getRawUserInfo() == null
                    && uri.getRawFragment() == null && (uri.getPort() == -1 || uri.getPort() == 443)
                    && host != null) {
                if (asset.gitee) {
                    String path = uri.getRawPath();
                    String name = Pattern.quote(asset.name);
                    if ("gitee.com".equalsIgnoreCase(host) && uri.getRawQuery() == null
                            && path.matches("/" + Pattern.quote(ReleaseCatalog.GITEE_REPOSITORY)
                            + "/attach_files/[0-9]+/download/" + name)) return uri.toURL();
                    // Gitee's file service lowercases names and can add a suffix. Only accept
                    // a single file component under its numeric attachment ID. The authenticated
                    // manifest still binds the original release name, version, size and digest.
                    if ("foruda.gitee.com".equalsIgnoreCase(host)
                            && path.matches("/attach_file/[0-9]+/[a-zA-Z0-9_-][a-zA-Z0-9._-]{0,254}")) {
                        return uri.toURL();
                    }
                } else if ("release-assets.githubusercontent.com".equalsIgnoreCase(host)
                        || "objects.githubusercontent.com".equalsIgnoreCase(host)
                        || "github-releases.githubusercontent.com".equalsIgnoreCase(host)) {
                    return uri.toURL();
                }
            }
        } catch (URISyntaxException ignored) {
            // Signed CDN query strings must not appear in error messages.
        }
        throw new IOException("Unexpected release host");
    }

    private static void configure(HttpURLConnection connection, boolean api, boolean gitee) throws IOException {
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(20_000);
        connection.setUseCaches(false);
        connection.setRequestMethod("GET");
        connection.setRequestProperty("User-Agent", "LibreTV-TV-App");
        connection.setRequestProperty("Accept-Encoding", "identity");
        connection.setRequestProperty("Accept", !api ? "application/octet-stream"
                : gitee ? "application/json" : "application/vnd.github+json");
        if (api && !gitee) connection.setRequestProperty("X-GitHub-Api-Version", "2026-03-10");
    }

    private static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    private static void copy(HttpURLConnection connection, OutputStream output, long limit,
                             boolean exact, Progress progress) throws IOException {
        String header = connection.getHeaderField("Content-Length");
        if (header != null) {
            long size = seconds(header);
            if (size < 0 || size > limit || (exact && size != limit)) {
                throw new IOException("Invalid response size");
            }
        }
        byte[] buffer = new byte[32 * 1024];
        long received = 0;
        try (InputStream input = connection.getInputStream()) {
            while (true) {
                checkCancelled();
                int size = input.read(buffer);
                checkCancelled();
                if (size < 0) break;
                received += size;
                if (received > limit) throw new IOException("Response too large");
                output.write(buffer, 0, size);
                if (progress != null) progress.onBytes(received, limit);
            }
        }
        if (exact && received != limit) throw new IOException("Truncated asset");
    }

    private static long seconds(String value) {
        if (value == null) return -1;
        try { return Long.parseLong(value.trim()); }
        catch (NumberFormatException ignored) { return -1; }
    }

    private static void requireSuccess(HttpURLConnection connection, int status) throws IOException {
        if (status == 200) return;
        if (status == 429 || (status == 403 && isRateLimit(connection))) {
            long now = System.currentTimeMillis();
            long after = seconds(connection.getHeaderField("Retry-After"));
            long retry = after >= 0 ? now + Math.min(after, 86_400L) * 1000
                    : connection.getHeaderFieldDate("Retry-After", 0);
            if (retry <= now && "0".equals(connection.getHeaderField("X-RateLimit-Remaining"))) {
                long reset = seconds(connection.getHeaderField("X-RateLimit-Reset"));
                if (reset > 0 && reset <= Long.MAX_VALUE / 1000) retry = reset * 1000;
            }
            throw new RateLimited(retry > now ? retry : now + 60_000);
        }
        throw new IOException("Release HTTP " + status);
    }

    private static boolean isRateLimit(HttpURLConnection connection) throws IOException {
        if (connection.getHeaderField("Retry-After") != null
                || "0".equals(connection.getHeaderField("X-RateLimit-Remaining"))) return true;
        // A secondary limit sometimes has no Retry-After and leaves primary quota available.
        try (InputStream input = connection.getErrorStream()) {
            if (input == null) return false;
            byte[] data = new byte[4096];
            int count = 0;
            while (count < data.length) {
                checkCancelled();
                int n = input.read(data, count, data.length - count);
                if (n <= 0) break;
                count += n;
            }
            return new String(data, 0, count, StandardCharsets.UTF_8)
                    .toLowerCase(Locale.US).contains("rate limit");
        }
    }
}
