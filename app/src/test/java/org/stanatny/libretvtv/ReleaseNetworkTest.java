package org.stanatny.libretvtv;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class ReleaseNetworkTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private static final String FIRST = "https://api.github.com/repos/stanatny/LibreTV-TV-App/"
            + "releases?per_page=100&page=";

    /** All connections are in memory. No test URL is ever sent over a network. */
    private static class Reply extends HttpURLConnection {
        final Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        final byte[] bytes;
        boolean closed;

        Reply(int code, String body) {
            super(null);
            responseCode = code;
            bytes = body.getBytes(StandardCharsets.UTF_8);
        }

        Reply header(String name, String value) { headers.put(name, value); return this; }

        @Override public void connect() {}
        @Override public void disconnect() { closed = true; }
        @Override public boolean usingProxy() { return false; }
        @Override public int getResponseCode() { return responseCode; }
        @Override public String getHeaderField(String name) { return headers.get(name); }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
        @Override public InputStream getErrorStream() { return new ByteArrayInputStream(bytes); }
    }

    private static final class Requests implements ReleaseNetwork.Opener {
        final ArrayDeque<Reply> queue;
        final List<String> urls = new ArrayList<>();

        Requests(Reply... replies) { queue = new ArrayDeque<>(Arrays.asList(replies)); }

        @Override public HttpURLConnection open(URL url) {
            urls.add(url.toString());
            return queue.remove();
        }
    }

    private static Reply page(String version) throws Exception {
        return new Reply(200, new JSONArray().put(ReleaseCatalogTest.release(version)).toString());
    }

    private static ReleaseCatalog.Release candidate() throws Exception {
        return ReleaseNetwork.list(new Requests(page("1.0.1"))).get(0);
    }

    @Test public void paginationAlwaysUsesFixedRepoAndNoCredentials() throws Exception {
        Reply first = page("1.0.1").header("Link", "<https://api.github.com/repositories/1/releases?page=2>;"
                + " rel=\"next\", <https://example.org/>; rel=\"last\"");
        Reply last = page("1.0.2-alpha.2").header("Link", "<https://example.org/>; rel=\"prev\"");
        Requests requests = new Requests(first, last);
        List<ReleaseCatalog.Release> all = ReleaseNetwork.list(requests);
        assertEquals("1.0.2-alpha.2", ReleaseCatalog.select(all, "1.0.0", true).version);
        assertEquals("1.0.1", ReleaseCatalog.select(all, "1.0.0", false).version);
        assertEquals(Arrays.asList(FIRST + "1", FIRST + "2"), requests.urls);
        for (Reply page : Arrays.asList(first, last)) {
            assertTrue(page.closed);
            assertFalse(page.getInstanceFollowRedirects());
            assertNull(page.getRequestProperty("Authorization"));
            assertNull(page.getRequestProperty("Cookie"));
            assertTrue(page.getConnectTimeout() > 0 && page.getReadTimeout() > 0);
        }
    }

    @Test public void failedPageOrRedirectCannotReturnPartialCatalog() throws Exception {
        Reply first = page("1.0.1").header("Link", "<https://example.org/>; rel=\"next\"");
        for (Reply last : Arrays.asList(new Reply(503, ""), new Reply(200, "<html>"),
                new Reply(302, "").header("Location", "https://example.org/"))) {
            assertThrows(IOException.class, () -> ReleaseNetwork.list(new Requests(first, last)));
            assertTrue(last.closed);
        }
        assertTrue(ReleaseNetwork.list(new Requests(new Reply(200, "[]"))).isEmpty());
    }

    @Test public void quotaAndPermissionErrorsRemainDistinct() {
        IOException denied = assertThrows(IOException.class, () ->
                ReleaseNetwork.list(new Requests(new Reply(403, "Permission denied"))));
        assertFalse(denied instanceof ReleaseNetwork.RateLimited);
        long reset = System.currentTimeMillis() / 1000 + 300;
        Reply primary = new Reply(403, "").header("X-RateLimit-Remaining", "0")
                .header("X-RateLimit-Reset", Long.toString(reset));
        ReleaseNetwork.RateLimited rate = assertThrows(ReleaseNetwork.RateLimited.class,
                () -> ReleaseNetwork.list(new Requests(primary)));
        assertEquals(reset * 1000, rate.retryAtMillis);
        Reply secondary = new Reply(403, "You have exceeded a secondary rate limit");
        assertThrows(ReleaseNetwork.RateLimited.class, () -> ReleaseNetwork.list(new Requests(secondary)));
        long now = System.currentTimeMillis();
        Reply retry = new Reply(429, "").header("Retry-After", "137");
        rate = assertThrows(ReleaseNetwork.RateLimited.class, () -> ReleaseNetwork.list(new Requests(retry)));
        assertTrue(rate.retryAtMillis >= now + 137_000);
    }

    @Test public void unpublishedOrUntrustedAssetsNeverReachTheDownloader() throws Exception {
        ReleaseCatalog.Asset apk = candidate().apk;
        Requests requests = new Requests();
        assertThrows(IOException.class, () -> ReleaseNetwork.read(apk, requests));
        ReleaseCatalog.Asset wrong = new ReleaseCatalog.Asset(apk.name,
                apk.url.replace("stanatny", "other"), apk.size);
        assertThrows(IOException.class,
                () -> ReleaseNetwork.download(wrong, temporary.newFile(), null, requests));
        assertTrue(requests.urls.isEmpty());
    }

    @Test public void eachAssetHopRechecksTheDestinationAndLength() throws Exception {
        ReleaseCatalog.Asset manifest = candidate().manifest;
        String cdn = "https://release-assets.githubusercontent.com/path?temporary=value";
        Reply first = new Reply(302, "").header("Location", cdn);
        Reply last = new Reply(200, "abc").header("Content-Length", "3");
        Requests requests = new Requests(first, last);
        assertArrayEquals("abc".getBytes(StandardCharsets.UTF_8), ReleaseNetwork.read(manifest, requests));
        assertEquals(Arrays.asList(manifest.url, cdn), requests.urls);
        assertTrue(first.closed && last.closed);
        assertNull(last.getRequestProperty("Authorization"));
        assertNull(last.getRequestProperty("Cookie"));

        for (String target : new String[]{"http://objects.githubusercontent.com/x",
                "https://release-assets.githubusercontent.com.example.org/x",
                "https://objects.githubusercontent.com:444/x", "https://other@objects.githubusercontent.com/x",
                "file:///tmp/x", "https://127.0.0.1/x"}) {
            Requests bad = new Requests(new Reply(302, "").header("Location", cdn),
                    new Reply(302, "").header("Location", target));
            assertThrows(IOException.class, () -> ReleaseNetwork.read(manifest, bad));
            assertEquals(2, bad.urls.size());
        }
    }

    @Test public void interruptedOrPartialDownloadRemovesTemporaryFile() throws Exception {
        ReleaseCatalog.Asset apk = candidate().apk;
        for (Reply reply : Arrays.asList(new Reply(200, "ab"), new Reply(200, "abcd"),
                new Reply(200, "abc").header("Content-Length", "5"), new Reply(206, "abc"))) {
            File file = temporary.newFile();
            assertThrows(IOException.class,
                    () -> ReleaseNetwork.download(apk, file, null, new Requests(reply)));
            assertFalse(file.exists());
            assertTrue(reply.closed);
        }

        File file = temporary.newFile();
        try {
            assertThrows(InterruptedIOException.class, () -> ReleaseNetwork.download(apk, file,
                    (received, total) -> Thread.currentThread().interrupt(), new Requests(new Reply(200, "abc"))));
            assertFalse(file.exists());
        } finally {
            Thread.interrupted();
        }
    }

    @Test public void mirrorRestartsAtByteZeroAfterGitHubStopsAtOneQuarter() throws Exception {
        JSONObject entry = ReleaseCatalogTest.release("0.2.0-alpha.4");
        entry.getJSONArray("assets").getJSONObject(0).put("size", 4);
        ReleaseCatalog.Release item = ReleaseCatalog.select(
                ReleaseCatalog.parse(new JSONArray().put(entry)), "0.2.0-alpha.3", true);

        // Different first bytes expose a stale prefix even if the final size looks right.
        for (IOException failure : new IOException[]{null, new SocketTimeoutException(),
                new SocketException("Connection reset")}) {
            Reply primary = new Reply(200, "!") {
                @Override public InputStream getInputStream() {
                    return new FilterInputStream(super.getInputStream()) {
                        @Override public int read(byte[] bytes, int offset, int length) throws IOException {
                            int n = super.read(bytes, offset, length);
                            if (n < 0 && failure != null) throw failure;
                            return n;
                        }
                    };
                }
            }.header("Content-Length", "4");
            Requests requests = new Requests(primary, new Reply(200, "abcd"));
            File destination = temporary.newFile();
            long[] received = new long[2];
            UpdateRoute route = new UpdateRoute(false, 0, new UpdateRoute.Observer() {
                @Override public boolean cancelled() { return false; }
                @Override public void limited(boolean gitee, long retryAt) { throw new AssertionError(); }
                @Override public void switchedToMirror() {
                    assertEquals(1, received[0]);
                    assertTrue(primary.closed);
                    assertFalse(destination.exists());
                }
            });
            route.request(gitee -> {
                ReleaseCatalog.Release src = gitee ? item.asGitee() : item;
                ReleaseNetwork.download(src.apk, destination, (bytes, total) -> {
                    assertEquals(4, total);
                    received[gitee ? 1 : 0] = bytes;
                }, requests);
                return null;
            });
            assertEquals(Arrays.asList(item.apk.url, item.asGitee().apk.url), requests.urls);
            assertEquals(4, received[1]);
            assertArrayEquals("abcd".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(destination.toPath()));
        }
    }

    @Test public void completeApkReportsProgressAndExistingFilesAreProtected() throws Exception {
        ReleaseCatalog.Asset apk = candidate().apk;
        File file = temporary.newFile();
        List<Long> progress = new ArrayList<>();
        ReleaseNetwork.download(apk, file, (bytes, total) -> {
            assertEquals(apk.size, total);
            progress.add(bytes);
        }, new Requests(new Reply(200, "abc")));
        assertEquals(apk.size, progress.get(progress.size() - 1).longValue());
        assertThrows(IOException.class, () -> ReleaseNetwork.download(apk, file, null, new Requests()));
        assertArrayEquals("abc".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(file.toPath()));
    }

    private static final String MIRROR = "https://gitee.com/" + ReleaseCatalog.GITEE_REPOSITORY;

    private static JSONObject giteeRelease(String version) throws Exception {
        JSONObject item = ReleaseCatalogTest.release(version);
        item.remove("draft");
        JSONArray assets = item.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            asset.remove("size");
            asset.remove("state");
            asset.put("browser_download_url", MIRROR + "/releases/download/v" + version
                    + "/" + asset.getString("name"));
        }
        return item;
    }

    private static Reply giteePage(JSONObject item) {
        return new Reply(200, new JSONArray().put(item).toString());
    }

    private static ReleaseCatalog.Release mirror() throws Exception {
        return ReleaseCatalog.select(ReleaseNetwork.giteeList(new Requests(giteePage(giteeRelease("1.0.1")))),
                "1.0.0", false);
    }

    @Test public void giteePaginatesOldestFirstUsingOnlyItsOwnApi() throws Exception {
        Reply first = giteePage(giteeRelease("1.0.1")).header("Link",
                "<https://example.org/>; rel='next', <https://example.org/>; rel='last'");
        Reply last = giteePage(giteeRelease("1.1.0-alpha.2")).header("Link",
                "<https://example.org/>; rel='prev'");
        Requests requests = new Requests(first, last);
        List<ReleaseCatalog.Release> entries = ReleaseNetwork.giteeList(requests);
        String endpoint = "https://gitee.com/api/v5/repos/" + ReleaseCatalog.GITEE_REPOSITORY
                + "/releases?per_page=100&page=";
        assertEquals(Arrays.asList(endpoint + "1", endpoint + "2"), requests.urls);
        assertEquals("1.0.1", ReleaseCatalog.select(entries, "1.0.0", false).version);
        assertEquals("1.1.0-alpha.2", ReleaseCatalog.select(entries, "1.0.0", true).version);
        assertNull(ReleaseCatalog.select(entries, "1.1.0-alpha.2", true));
        assertEquals("application/json", first.getRequestProperty("Accept"));
        assertNull(first.getRequestProperty("X-GitHub-Api-Version"));
        assertNull(first.getRequestProperty("Authorization"));
        assertNull(first.getRequestProperty("Cookie"));
        assertTrue(first.closed && last.closed);
        assertThrows(IOException.class, () -> ReleaseNetwork.list(
                new Requests(giteePage(giteeRelease("1.0.1")))));
        assertThrows(IOException.class, () -> ReleaseNetwork.giteeList(
                new Requests(first, new Reply(503, ""))));
    }

    @Test public void giteeEnforcesEveryAssetOriginAndChannel() throws Exception {
        JSONObject bad = giteeRelease("1.0.1");
        JSONObject meta = bad.getJSONArray("assets").getJSONObject(1);
        String original = meta.getString("browser_download_url");
        for (String url : new String[]{original + "?x", original.replace(MIRROR, "https://gitee.com/other/repo"),
                original.replace("v1.0.1/", "v1.0.2/"), original.replace("https://", "http://"),
                original.replace("gitee.com", "github.com")}) {
            meta.put("browser_download_url", url);
            assertThrows(ReleaseCatalog.InvalidRelease.class, () -> ReleaseCatalog.select(
                    ReleaseNetwork.giteeList(new Requests(giteePage(bad))), "1.0.0", true));
        }
        meta.put("browser_download_url", original);
        bad.getJSONArray("assets").put(meta);
        assertThrows(ReleaseCatalog.InvalidRelease.class, () -> ReleaseCatalog.select(
                ReleaseNetwork.giteeList(new Requests(giteePage(bad))), "1.0.0", true));
        JSONObject alpha = giteeRelease("1.0.1-alpha.1").put("prerelease", false);
        assertTrue(ReleaseNetwork.giteeList(new Requests(giteePage(alpha))).isEmpty());
        JSONObject draft = giteeRelease("1.0.1").put("draft", true);
        assertTrue(ReleaseNetwork.giteeList(new Requests(giteePage(draft))).isEmpty());
    }

    @Test public void giteeMetadataFollowsOnlyAttachmentRedirectsAndCapsUnknownSizes() throws Exception {
        ReleaseCatalog.Release item = mirror();
        assertTrue(item.gitee);
        String first = MIRROR + "/attach_files/123/download/" + item.manifest.name;
        String cdn = "https://foruda.gitee.com/attach_file/456/libretv-tv-1.0.1.json?temporary=value";
        Requests requests = new Requests(new Reply(302, "").header("Location", first),
                new Reply(302, "").header("Location", cdn), new Reply(200, "{}"));
        assertArrayEquals("{}".getBytes(StandardCharsets.UTF_8), ReleaseNetwork.read(item.manifest, requests));
        assertEquals(Arrays.asList(item.manifest.url, first, cdn), requests.urls);
        for (String bad : new String[]{first + "?x", first + ".sig", first.replace(MIRROR, "https://gitee.com/x/y"),
                cdn.replace("foruda.", "other."), cdn.replace("https:", "http:"),
                cdn.replace("foruda.", "user@foruda."), cdn.replace("456/", "../"),
                cdn.replace("456/", "456/subdir/"), cdn.replace("456/", "456/%2F"),
                cdn.replace("foruda.gitee.com", "release-assets.githubusercontent.com")}) {
            Requests badRoute = new Requests(new Reply(302, "").header("Location", bad));
            assertThrows(IOException.class, () -> ReleaseNetwork.read(item.manifest, badRoute));
            assertEquals(1, badRoute.urls.size());
        }
        Requests signature = new Requests(new Reply(302, "").header("Location",
                "https://foruda.gitee.com/attach_file/123/libretv-tv-1.0.1.json.sig.txt?temp=value"),
                new Reply(200, "sig"));
        assertArrayEquals("sig".getBytes(StandardCharsets.UTF_8), ReleaseNetwork.read(item.signature, signature));
        assertThrows(IOException.class, () -> ReleaseNetwork.read(item.manifest,
                new Requests(new Reply(200, "").header("Content-Length", "65537"))));
        assertThrows(IOException.class, () -> ReleaseNetwork.read(item.signature,
                new Requests(new Reply(200, new String(new char[257])))));
        assertThrows(IOException.class, () -> ReleaseNetwork.read(item.manifest,
                new Requests(new Reply(200, "login").header("Content-Type", "text/html; charset=utf-8"))));
    }

    @Test public void giteeDownloadRequiresBoundedSizeAndUsesExactBytes() throws Exception {
        ReleaseCatalog.Release pending = mirror();
        assertEquals(0, pending.apk.size);
        assertThrows(IOException.class, () -> ReleaseNetwork.download(pending.apk, temporary.newFile(),
                null, new Requests()));
        assertThrows(IOException.class, () -> pending.withApkSize(0));
        assertThrows(IOException.class, () -> pending.withApkSize(ReleaseCatalog.MAX_APK + 1L));
        ReleaseCatalog.Release ready = pending.withApkSize(3);
        assertThrows(IOException.class, () -> ReleaseNetwork.download(ready.apk, temporary.newFile(),
                null, new Requests(new Reply(200, "abcd"))));
        ReleaseCatalog.Release github = candidate();
        assertFalse(github.gitee);
        ReleaseCatalog.Release fallback = github.asGitee();
        assertTrue(fallback.gitee);
        assertEquals(github.version, fallback.version);
        assertEquals(github.apk.size, fallback.apk.size);
        assertEquals(ready.apk.url, fallback.apk.url);
        assertThrows(IOException.class, () -> fallback.withApkSize(4));
        File file = temporary.newFile();
        ReleaseNetwork.download(fallback.apk, file, null, new Requests(new Reply(200, "abc")));
        assertEquals(3, file.length());
    }
}
