package org.stanatny.libretvtv;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Loopback metadata fixtures. No dependency on a LibreTV server or a public media host. */
public final class DirectVodTest {
    private final DirectVod vod = new DirectVod();
    private MockWebServer server;
    private String origin;

    @Before public void setup() throws Exception {
        server = new MockWebServer();
        server.start(InetAddress.getByName("127.0.0.1"), 0);
        origin = "http://127.0.0.1:" + server.getPort();
    }

    @After public void stop() throws Exception { server.shutdown(); }

    private JSONObject source(String key) throws Exception {
        return new JSONObject().put("key", key).put("name", "Source " + key)
                .put("url", origin + "/" + key + "/api.php/provide/vod");
    }

    private static JSONObject item(int id) throws Exception {
        return new JSONObject().put("vod_id", id).put("vod_name", "Galaxy " + id);
    }

    private static MockResponse reply(JSONObject... rows) throws Exception {
        JSONArray list = new JSONArray();
        for (JSONObject row : rows) list.put(row);
        return new MockResponse().setBody(new JSONObject().put("code", 1).put("list", list).toString());
    }

    @Test public void searchEncodesKeywordAndWhitelistsOnlyPublicMetadata() throws Exception {
        JSONObject row = item(71).put("vod_year", 2026).put("vod_area", "Moon")
                .put("type_name", "Drama").put("vod_play_url", "private-playback")
                .put("vod_pwd", "private-token");
        server.enqueue(reply(row, row, item(72).put("type_name", "伦理片"),
                item(73).put("vod_class", "成人"), item(74).put("vod_id", "query&injection")));
        JSONObject config = source("a").put("cookie", "private-cookie").put("apiKey", "private-key");
        JSONObject result = vod.search("  星河 +?&pg=4  ", new JSONArray().put(config), null);
        RecordedRequest request = server.takeRequest(1, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals("GET", request.getMethod());
        assertEquals("星河 +?&pg=4", request.getRequestUrl().queryParameter("wd"));
        assertEquals("videolist", request.getRequestUrl().queryParameter("ac"));
        assertEquals("1", request.getRequestUrl().queryParameter("pg"));
        assertEquals(3, request.getRequestUrl().querySize());
        assertNull(request.getHeader("Cookie"));
        assertNull(request.getHeader("Authorization"));
        assertFalse(request.getPath().contains("private-"));
        assertFalse(result.toString().contains("private-"));
        assertEquals(1, result.getJSONArray("list").length());
        JSONObject movie = result.getJSONArray("list").getJSONObject(0);
        assertEquals("71", movie.getString("vodId"));
        assertEquals("Galaxy 71", movie.getString("name"));
        assertEquals("a", movie.getString("sourceKey"));
        assertEquals("Source a", movie.getString("sourceName"));
        assertEquals("2026", movie.getString("year"));
        assertEquals("Moon", movie.getString("area"));
        assertEquals("Drama", movie.getString("remarks"));
    }

    @Test public void deliversIndependentProgressBeforeSlowSourceReturns() throws Exception {
        CountDownLatch received = new CountDownLatch(1);
        MockResponse fast = reply(item(1)), slow = reply(item(2));
        server.setDispatcher(new Dispatcher() {
            @Override public MockResponse dispatch(RecordedRequest request) throws InterruptedException {
                if (request.getPath().startsWith("/fast/")) return fast;
                return received.await(3, TimeUnit.SECONDS) ? slow : new MockResponse().setResponseCode(500);
            }
        });
        List<JSONObject> updates = new ArrayList<>();
        JSONObject result = vod.search("Galaxy", new JSONArray().put(source("slow")).put(source("fast")),
                snapshot -> { updates.add(snapshot); received.countDown(); });
        assertEquals(1, updates.size());
        JSONArray partial = updates.get(0).getJSONArray("list");
        assertEquals(1, partial.length());
        assertEquals("fast", partial.getJSONObject(0).getString("sourceKey"));
        partial.getJSONObject(0).put("name", "modified");
        assertEquals(2, result.getJSONArray("list").length());
        assertEquals("Galaxy 1", result.getJSONArray("list").getJSONObject(0).getString("name"));
        assertEquals("slow", result.getJSONArray("list").getJSONObject(1).getString("sourceKey"));
        assertEquals(0, result.getJSONArray("failures").length());
    }

    @Test public void partialFailuresAndRedirectsDoNotHideGoodResults() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(302).addHeader("Location", origin + "/elsewhere"));
        server.enqueue(new MockResponse().setBody("not JSON"));
        server.enqueue(new MockResponse().setBody("{\"code\":0,\"list\":[]}"));
        server.enqueue(reply(item(8)));
        JSONArray sources = new JSONArray();
        for (int i = 0; i < 4; i++) sources.put(source("x" + i));
        JSONObject result = vod.search("Galaxy", sources, null);
        assertEquals(4, server.getRequestCount());
        assertEquals(1, result.getJSONArray("list").length());
        assertEquals(3, result.getJSONArray("failures").length());
        assertFalse(result.getJSONArray("failures").toString().contains(origin));
    }

    @Test public void totalDeadlineReportsMissingSourcesInsteadOfWaitingForEach() throws Exception {
        JSONArray sources = new JSONArray();
        for (int i = 0; i < 8; i++) {
            server.enqueue(reply(item(i)).setBodyDelay(1, TimeUnit.SECONDS));
            sources.put(source("x" + i));
        }
        long start = System.nanoTime();
        JSONObject result = new DirectVod(180).search("Galaxy", sources, null);
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(2));
        assertEquals(8, result.getJSONArray("failures").length());
        assertEquals(0, result.getJSONArray("list").length());
    }

    @Test public void rejectsCredentialBearingOrAdultMetadataSourcesWithoutRequests() throws Exception {
        JSONArray sources = new JSONArray().put(source("blocked").put("isAdult", true));
        String[] invalid = {"https://user:private@example.invalid/api", origin + "/api?token=private",
                origin + "/api#private", "file:///tmp/private", "ftp://example.invalid/private"};
        for (String url : invalid) sources.put(source("a").put("url", url));
        JSONObject result = vod.search("Galaxy", sources, null);
        assertEquals(sources.length(), result.getJSONArray("failures").length());
        assertFalse(result.toString().contains("private"));
        assertEquals(0, server.getRequestCount());
    }

    @Test public void detailMatchesIdAndKeepsOneOrderedHlsLaneIncludingSignedQuery() throws Exception {
        String first = "https://cdn.invalid/a.m3u8?sig=a+b&part=1";
        String second = "https://cdn.invalid/b.m3u8";
        server.enqueue(reply(item(9), item(71).put("vod_content", "Episode summary")
                .put("vod_play_from", "web$$$hlsm3u8")
                .put("vod_play_url", "1$https://web.invalid/watch/1#2$https://web.invalid/watch/2"
                        + "$$$第01集$" + first + "#第02集$" + second + "#")));
        JSONObject result = vod.detail(source("b"), "71");
        RecordedRequest request = server.takeRequest(1, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals("/b/api.php/provide/vod?ac=detail&ids=71", request.getPath());
        assertNull(request.getHeader("Cookie"));
        assertEquals("Galaxy 71", result.getJSONObject("videoInfo").getString("title"));
        assertEquals("Episode summary", result.getJSONObject("videoInfo").getString("desc"));
        assertEquals(2, result.getJSONArray("episodes").length());
        assertEquals(first, result.getJSONArray("episodes").getString(0));
        assertEquals(second, result.getJSONArray("episodes").getString(1));
        assertEquals(1, server.getRequestCount());
    }

    @Test public void detailRejectsBrokenLanesWithoutShiftingEpisodeIndexes() throws Exception {
        String safe = origin + "/clip.mp4";
        server.enqueue(reply(item(1).put("vod_play_url",
                "1$https://cdn.invalid/1.m3u8#2$file:///private#3$https://cdn.invalid/3.m3u8$$$" + safe)));
        assertEquals(safe, vod.detail(source("a"), "1").getJSONArray("episodes").getString(0));
        server.enqueue(reply(item(1).put("vod_play_url", "https://user:private@cdn.invalid/a")));
        expectDetailFailure(ClientError.MEDIA_MISSING);
        server.enqueue(reply(item(99).put("vod_play_url", safe)));
        expectDetailFailure(ClientError.MEDIA_MISSING);
        server.enqueue(reply(item(1).put("type_name", "成人").put("vod_play_url", safe)));
        expectDetailFailure(ClientError.FORBIDDEN);
    }

    @Test public void sourceAuthDoesNotTriggerLibreTvLoginAndResponseSizeIsBounded() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(401).setBody("private"));
        expectDetailFailure(ClientError.FORBIDDEN);
        server.enqueue(new MockResponse().setHeader("Content-Length", 3 * 1024 * 1024));
        expectDetailFailure(ClientError.RESPONSE_LARGE);
    }

    private void expectDetailFailure(ClientError reason) throws Exception {
        try {
            vod.detail(source("a"), "1");
            fail("expected rejection");
        } catch (ClientError.Request error) {
            assertEquals(reason, ClientError.of(error));
            assertFalse(error.getMessage().contains("private"));
            assertFalse(ApiClient.isUnauthorized(error));
        }
    }
}
