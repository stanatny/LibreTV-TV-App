package org.stanatny.libretvtv;

import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okio.Buffer;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.CookieHandler;
import java.net.HttpCookie;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Synthetic metadata/auth fixtures only. Never contacts a deployed LibreTV or media host. */
public final class ApiClientTest {
    private static final String PASSWORD = "fixture-password";
    private static final String SESSION = "fixture-session-0123";
    private static final int MAX_RESPONSE_BYTES = 8 * 1024 * 1024;

    private MockWebServer server;
    private String baseUrl;
    private ApiClient client;
    private volatile boolean redirectStatus;
    private volatile boolean oversizedStatus;
    private volatile int errorStatus;
    private volatile String detailRawQuery;
    private final AtomicInteger authRequests = new AtomicInteger();
    private final AtomicInteger redirectTargetRequests = new AtomicInteger();
    private final AtomicReference<JSONObject> searchBody = new AtomicReference<>();
    private final AtomicReference<Map<String, String>> detailQuery = new AtomicReference<>();

    @Before
    public void setUp() throws Exception {
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                return handleRequest(request);
            }
        });
        server.start(InetAddress.getByName("127.0.0.1"), 0);
        baseUrl = "http://127.0.0.1:" + server.getPort();
        client = new ApiClient(baseUrl);
    }

    @After
    public void tearDown() throws Exception {
        if (server != null) server.shutdown();
    }

    @Test
    public void normalizesSupportedRootUrls() {
        assertEquals("http://192.0.2.40:8899",
                ApiClient.normalizeBaseUrl(" 192.0.2.40:8899/ "));
        assertEquals("http://libretv.local", ApiClient.normalizeBaseUrl("libretv.local"));
        assertEquals("http://example.com", ApiClient.normalizeBaseUrl("HTTP://EXAMPLE.COM:80/"));
        assertEquals("https://example.com", ApiClient.normalizeBaseUrl("https://EXAMPLE.COM:443"));
        assertEquals("https://example.com:9443", ApiClient.normalizeBaseUrl("https://example.com:9443/"));
        assertEquals("http://[::1]:8899", ApiClient.normalizeBaseUrl("[::1]:8899"));
        assertEquals(baseUrl, new ApiClient(baseUrl + "/").getBaseUrl());
    }

    @Test
    public void rejectsInvalidRootUrls() {
        String[] invalid = {null, "", "  ", "ftp://example.com", "file:///tmp/fixture",
                "http://", "http://user:password@example.com", "user@example.com:8899",
                "http://example.com/watch", "example.com/api/status", "http://example.com//",
                "example.com?token=fixture", "http://example.com/#fixture", "http://example.com:0",
                "http://example.com:65536", "http://example.com:", "http://example.com:word",
                "http://bad host", "//example.com", "https:example.com"};
        for (String value : invalid) {
            try {
                ApiClient.normalizeBaseUrl(value);
                fail("Expected invalid root URL to be rejected");
            } catch (IllegalArgumentException expected) {
                assertNotNull(expected.getMessage());
                assertNotEquals(ClientError.GENERIC, ClientError.of(expected));
            }
        }
    }

    @Test
    public void invalidInputHasStableReasonsAndDoesNotReflectSecrets() throws Exception {
        assertFailure(ClientError.SERVER_ADDRESS, () -> ApiClient.normalizeBaseUrl(""));
        assertFailure(ClientError.SERVER_PORT, () -> ApiClient.normalizeBaseUrl("example.org:0"));
        assertFailure(ClientError.SERVER_PATH, () -> ApiClient.normalizeBaseUrl("example.org/watch"));
        try {
            ApiClient.normalizeBaseUrl("https://viewer:" + PASSWORD + "@example.org/");
            fail("Expected credentials in a URL to be rejected");
        } catch (IllegalArgumentException error) {
            assertEquals(ClientError.SERVER_ROOT, ClientError.of(error));
            assertFalse(error.getMessage().contains(PASSWORD));
        }
    }

    @Test
    public void loginStoresBareMemoryOnlyCookieFromMaxAgeOnlyResponse() throws Exception {
        CookieHandler originalGlobalHandler = CookieHandler.getDefault();
        client.login(PASSWORD);
        assertSame(originalGlobalHandler, CookieHandler.getDefault());
        assertEquals("ltv_session=" + SESSION, client.cookieHeader(URI.create(baseUrl + "/api/status")));
        assertTrue(client.status().getBoolean("verified"));
        assertFalse(client.getCookieManager().getCookieStore().getCookies().isEmpty());
        HttpCookie stored = client.getCookieManager().getCookieStore().getCookies().get(0);
        assertEquals("ltv_session", stored.getName());
        assertEquals(0, stored.getVersion());
        assertEquals("/", stored.getPath());
        assertTrue(stored.isHttpOnly());
        assertTrue(stored.getMaxAge() > 0);
        assertTrue(stored.getMaxAge() <= 90L * 24 * 60 * 60);
        assertEquals("", new ApiClient(baseUrl).cookieHeader(URI.create(baseUrl + "/api/status")));
        client.clearSession();
        assertEquals("", client.cookieHeader(URI.create(baseUrl + "/api/status")));
    }

    @Test
    public void wrongPasswordClearsSessionAndDoesNotRetry() throws Exception {
        client.login(PASSWORD);
        assertFailure(ClientError.UNAUTHORIZED, () -> client.login("wrong-fixture-password"));
        assertEquals(2, authRequests.get());
        assertEquals("", client.cookieHeader(URI.create(baseUrl + "/api/status")));
        assertFailure(ClientError.UNAUTHORIZED, () -> client.search("西游记", fixtureSources()));
    }

    @Test
    public void unauthorizedClassificationDoesNotConfuseNetworkFailure() throws Exception {
        try {
            client.login("incorrect-fixture-password");
            fail("Expected authentication rejection");
        } catch (Exception error) {
            assertTrue(ApiClient.isUnauthorized(error));
        }
        assertFalse(ApiClient.isUnauthorized(new java.io.IOException("fixture offline")));
        assertFalse(ApiClient.isUnauthorized(null));
    }

    @Test
    public void sendsSearchAndUrlEncodedDetailContract() throws Exception {
        client.login(PASSWORD);
        JSONArray sources = fixtureSources();
        JSONObject result = client.search("  西游记  ", sources);
        assertEquals("西游记", searchBody.get().getString("wd"));
        assertTrue(searchBody.get().getBoolean("filterAdult"));
        assertEquals(1, searchBody.get().getJSONArray("sources").length());
        assertEquals(sources.getJSONObject(0).getString("url"),
                searchBody.get().getJSONArray("sources").getJSONObject(0).getString("url"));
        assertEquals(0, result.getJSONArray("failures").length());
        assertEquals("fixture_0", result.getJSONArray("list").getJSONObject(0).getString("sourceKey"));

        String vodId = "id + 中文/&?";
        JSONObject detail = client.detail(sources.getJSONObject(0), vodId);
        assertEquals(vodId, detailQuery.get().get("id"));
        JSONObject decodedSource = new JSONObject(detailQuery.get().get("source"));
        assertEquals(sources.getJSONObject(0).getString("name"), decodedSource.getString("name"));
        assertEquals(sources.getJSONObject(0).getString("url"), decodedSource.getString("url"));
        assertTrue(detailRawQuery.contains("source=%7B%22"));
        assertFalse(detailRawQuery.contains("\""));
        assertEquals(1, detail.getJSONArray("episodes").length());
        assertEquals("Synthetic title", detail.getJSONObject("videoInfo").getString("title"));
    }

    @Test
    public void neverReleasesCookieOutsideConfiguredOrigin() throws Exception {
        client.login(PASSWORD);
        int port = server.getPort();
        int otherPort = port == 65535 ? 1 : port + 1;
        assertFalse(client.cookieHeader(URI.create(baseUrl + "/api/proxy")).isEmpty());
        assertEquals("", client.cookieHeader(URI.create("http://localhost:" + port + "/api/proxy")));
        assertEquals("", client.cookieHeader(URI.create("http://127.0.0.1:" + otherPort + "/api/proxy")));
        assertEquals("", client.cookieHeader(URI.create("https://127.0.0.1:" + port + "/api/proxy")));
        assertEquals("", client.cookieHeader(URI.create("http://user@127.0.0.1:" + port + "/api/proxy")));
        assertEquals("", client.cookieHeader(URI.create("https://cdn.invalid/fixture.m3u8")));
        assertEquals("", client.cookieHeader(URI.create("/api/status")));
        assertEquals("", client.cookieHeader(null));
    }

    @Test
    public void refusesApiRedirectWithoutRequestingTarget() throws Exception {
        client.login(PASSWORD);
        redirectStatus = true;
        assertFailure(ClientError.REDIRECT, () -> client.status());
        assertEquals(0, redirectTargetRequests.get());
    }

    @Test
    public void serverFailuresKeepStatusButNeverEchoRemoteContent() throws Exception {
        int[] codes = {400, 401, 403, 404, 429, 503, 200};
        ClientError[] reasons = {ClientError.BAD_REQUEST, ClientError.UNAUTHORIZED,
                ClientError.FORBIDDEN, ClientError.NOT_FOUND, ClientError.RATE_LIMIT,
                ClientError.HTTP, ClientError.BAD_RESPONSE};
        for (int i = 0; i < codes.length; i++) {
            errorStatus = codes[i];
            try {
                client.status();
                fail("Expected server failure");
            } catch (ClientError.Request error) {
                assertEquals(reasons[i], ClientError.of(error));
                if (codes[i] != 200) assertEquals(codes[i], error.statusCode);
                assertEquals(codes[i] == 401, ApiClient.isUnauthorized(error));
                assertFalse(error.getMessage().contains(PASSWORD));
            }
        }
    }

    @Test
    public void rejectsResponsesLargerThanEightMiB() throws Exception {
        oversizedStatus = true;
        assertFailure(ClientError.RESPONSE_LARGE, () -> client.status());
    }

    @Test
    public void buildsQueryProxyUrlWithoutFetchingMedia() throws Exception {
        String target = "https://cdn.invalid/fixture.m3u8?name=测试&episode=1";
        assertEquals(baseUrl + "/api/proxy?url=" + URLEncoder.encode(target, "UTF-8"),
                client.proxyUrl(target));
        assertFailure(ClientError.MEDIA_UNSUPPORTED, () -> client.proxyUrl("file:///synthetic/fixture"));
    }

    private static JSONArray fixtureSources() throws Exception {
        return new JSONArray().put(new JSONObject().put("key", "fixture_0")
                .put("name", "测试 源").put("url", "https://metadata.invalid/api.php?test=one&mode=two"));
    }

    private MockResponse handleRequest(RecordedRequest request) {
        try {
            URI uri = URI.create(baseUrl + request.getPath());
            String path = uri.getPath();
            if ("/api/auth".equals(path)) {
                authRequests.incrementAndGet();
                if (!"POST".equals(request.getMethod())) {
                    return reply(405, "{}");
                }
                JSONObject body = new JSONObject(request.getBody().readUtf8());
                if (!PASSWORD.equals(body.optString("password"))) {
                    return reply(401, "{\"success\":false}");
                }
                // Deliberately omit Expires: Max-Age alone triggers Java's v1 guessing.
                return reply(200, "{\"success\":true}")
                        .addHeader("Set-Cookie", "ltv_session=" + SESSION
                                + "; Path=/; Max-Age=7776000; HttpOnly; SameSite=Lax");
            } else if ("/api/status".equals(path)) {
                if (errorStatus != 0) return reply(errorStatus, PASSWORD);
                if (redirectStatus) {
                    return reply(302, "").addHeader("Location", baseUrl + "/redirect-target");
                } else if (oversizedStatus) {
                    byte[] payload = new byte[MAX_RESPONSE_BYTES + 1024];
                    Arrays.fill(payload, (byte) 'a');
                    byte[] prefix = "{\"padding\":\"".getBytes(StandardCharsets.UTF_8);
                    byte[] suffix = "\"}".getBytes(StandardCharsets.UTF_8);
                    System.arraycopy(prefix, 0, payload, 0, prefix.length);
                    System.arraycopy(suffix, 0, payload, payload.length - suffix.length, suffix.length);
                    return new MockResponse().setResponseCode(200)
                            .setHeader("Content-Type", "application/json")
                            .setBody(new Buffer().write(payload));
                } else {
                    return reply(200, new JSONObject().put("version", "2.24.4")
                            .put("passwordRequired", true).put("verified", hasSession(request))
                            .put("defaultSources", fixtureSources()).toString());
                }
            } else if ("/api/search".equals(path)) {
                if (!hasSession(request)) {
                    return reply(401, "{}");
                }
                searchBody.set(new JSONObject(request.getBody().readUtf8()));
                return reply(200, new JSONObject().put("failures", new JSONArray())
                        .put("list", new JSONArray().put(new JSONObject().put("sourceKey", "fixture_0")
                                .put("vodId", "synthetic-id").put("name", "西游记"))).toString());
            } else if ("/api/detail".equals(path)) {
                if (!hasSession(request)) {
                    return reply(401, "{}");
                }
                detailRawQuery = uri.getRawQuery();
                detailQuery.set(decodeQuery(detailRawQuery));
                return reply(200, new JSONObject()
                        .put("episodes", new JSONArray().put("https://cdn.invalid/fixture.m3u8"))
                        .put("videoInfo", new JSONObject().put("title", "Synthetic title")).toString());
            } else if ("/redirect-target".equals(path)) {
                redirectTargetRequests.incrementAndGet();
                return reply(200, "{}");
            } else {
                return reply(404, "{}");
            }
        } catch (Exception error) {
            return reply(500, "{\"error\":\"synthetic fixture failure\"}");
        }
    }

    private static boolean hasSession(RecordedRequest request) {
        return ("ltv_session=" + SESSION).equals(request.getHeader("Cookie"));
    }

    private static MockResponse reply(int code, String text) {
        return new MockResponse().setResponseCode(code)
                .setHeader("Content-Type", "application/json; charset=utf-8").setBody(text);
    }

    private static Map<String, String> decodeQuery(String query) throws Exception {
        Map<String, String> result = new HashMap<>();
        for (String part : query.split("&")) {
            String[] pair = part.split("=", 2);
            result.put(URLDecoder.decode(pair[0], "UTF-8"),
                    URLDecoder.decode(pair.length > 1 ? pair[1] : "", "UTF-8"));
        }
        return result;
    }

    private static void assertFailure(ClientError reason, ThrowingAction action) throws Exception {
        try {
            action.run();
            fail("Expected operation to fail");
        } catch (Exception expected) {
            assertEquals(reason, ClientError.of(expected));
        }
    }

    private interface ThrowingAction {
        void run() throws Exception;
    }
}
