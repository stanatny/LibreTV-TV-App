package org.stanatny.libretvtv;

import org.json.JSONArray;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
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
    private static final class Reply extends HttpURLConnection {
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
}
