package org.stanatny.libretvtv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Synchronous LibreTV API client. Call network methods from a worker thread. */
public final class ApiClient {
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 30_000;
    private static final int MAX_RESPONSE_BYTES = 8 * 1024 * 1024;

    private final String baseUrl;
    private final URI baseUri;
    private final CookieManager cookieManager =
            new CookieManager(null, CookiePolicy.ACCEPT_ORIGINAL_SERVER);
    private final Object sessionLock = new Object();
    private long sessionGeneration;

    public ApiClient(String baseUrl) {
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.baseUri = URI.create(this.baseUrl);
    }

    public static String normalizeBaseUrl(String input) throws IllegalArgumentException {
        if (input == null || input.trim().isEmpty()) {
            throw ClientError.SERVER_ADDRESS.input();
        }
        try {
            String address = input.trim();
            if (!address.contains("://")) address = "http://" + address;
            URI uri = new URI(address);
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http")
                    && !scheme.equalsIgnoreCase("https"))) {
                throw ClientError.SERVER_SCHEME.input();
            }
            if (uri.getHost() == null || uri.getHost().isEmpty()
                    || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || uri.getRawAuthority() == null || uri.getRawAuthority().endsWith(":")) {
                throw ClientError.SERVER_ROOT.input();
            }
            String path = uri.getRawPath();
            if (path != null && !path.isEmpty() && !path.equals("/")) {
                throw ClientError.SERVER_PATH.input();
            }
            int port = uri.getPort();
            if (port == 0 || port > 65535 || port < -1) {
                throw ClientError.SERVER_PORT.input();
            }
            scheme = scheme.toLowerCase(Locale.US);
            if ((scheme.equals("http") && port == 80)
                    || (scheme.equals("https") && port == 443)) {
                port = -1;
            }
            return new URI(scheme, null, uri.getHost().toLowerCase(Locale.US), port,
                    null, null, null).toASCIIString();
        } catch (URISyntaxException error) {
            throw ClientError.SERVER_FORMAT.input();
        }
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public JSONObject status() throws Exception {
        return request("GET", "/api/status", null);
    }

    public synchronized void login(String password) throws Exception {
        if (password == null || password.isEmpty()) {
            throw ClientError.PASSWORD.input();
        }
        clearSession();
        try {
            JSONObject result = request("POST", "/api/auth",
                    new JSONObject().put("password", password));
            if (!result.optBoolean("success", false)) {
                throw ClientError.SIGN_IN.request();
            }
            String header = cookieHeader(baseUri.resolve("/api/status"));
            boolean hasSession = false;
            for (String part : header.split(";")) {
                String value = part.trim();
                if (value.startsWith("ltv_session=") && value.length() > "ltv_session=".length()) {
                    hasSession = true;
                    break;
                }
            }
            if (!hasSession) {
                throw ClientError.SESSION.request();
            }
        } catch (Exception error) {
            clearSession();
            throw error;
        }
    }

    public JSONObject search(String keyword, JSONArray sources) throws Exception {
        if (keyword == null || keyword.trim().isEmpty()) {
            throw ClientError.QUERY.input();
        }
        if (sources == null || sources.length() == 0) {
            throw ClientError.SOURCES.input();
        }
        return request("POST", "/api/search", new JSONObject()
                .put("wd", keyword.trim()).put("sources", sources).put("filterAdult", true));
    }

    public JSONObject detail(JSONObject source, String vodId) throws Exception {
        if (source == null || vodId == null || vodId.trim().isEmpty()) {
            throw ClientError.MOVIE.input();
        }
        return request("GET", "/api/detail?id=" + encode(vodId.trim())
                + "&source=" + encode(source.toString()), null);
    }

    public String proxyUrl(String mediaUrl) {
        if (mediaUrl == null || mediaUrl.trim().isEmpty()) {
            throw ClientError.MEDIA_MISSING.input();
        }
        String target = mediaUrl.trim();
        try {
            URI uri = new URI(target);
            String scheme = uri.getScheme();
            if (uri.getHost() == null || uri.getRawUserInfo() != null || scheme == null
                    || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                throw ClientError.MEDIA_UNSUPPORTED.input();
            }
        } catch (URISyntaxException error) {
            throw ClientError.MEDIA_INVALID.input();
        }
        return baseUrl + "/api/proxy?url=" + encode(target);
    }

    /** In-memory jar, also available to an origin-scoped Media3 data source. */
    public CookieManager getCookieManager() {
        return cookieManager;
    }

    /** Never sends the LibreTV session to a direct CDN or a different server port. */
    public String cookieHeader(URI uri) {
        synchronized (sessionLock) {
            return cookieHeaderLocked(uri);
        }
    }

    public void clearSession() {
        synchronized (sessionLock) {
            sessionGeneration++;
            cookieManager.getCookieStore().removeAll();
        }
    }

    private String cookieHeaderLocked(URI uri) {
        if (!sameOrigin(uri)) return "";
        try {
            Map<String, List<String>> headers = cookieManager.get(uri, Collections.emptyMap());
            StringBuilder result = new StringBuilder();
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (!"Cookie".equalsIgnoreCase(entry.getKey())) continue;
                for (String value : entry.getValue()) {
                    if (value == null || value.isEmpty()) continue;
                    if (result.length() > 0) result.append("; ");
                    result.append(value);
                }
            }
            return result.toString();
        } catch (IOException error) {
            return "";
        }
    }

    private boolean sameOrigin(URI uri) {
        return uri != null && uri.getRawUserInfo() == null
                && baseUri.getScheme().equalsIgnoreCase(uri.getScheme())
                && baseUri.getHost().equalsIgnoreCase(uri.getHost())
                && effectivePort(baseUri) == effectivePort(uri);
    }

    private static int effectivePort(URI uri) {
        return uri.getPort() >= 0 ? uri.getPort()
                : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
    }

    private JSONObject request(String method, String path, JSONObject payload) throws Exception {
        URI uri = URI.create(baseUrl + path);
        HttpURLConnection connection = null;
        final long generation;
        final String cookie;
        synchronized (sessionLock) {
            generation = sessionGeneration;
            cookie = cookieHeaderLocked(uri);
        }
        try {
            connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            // Do not forward a manually supplied Cookie header through redirects.
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestMethod(method);
            connection.setRequestProperty("Accept", "application/json");
            if (!cookie.isEmpty()) connection.setRequestProperty("Cookie", cookie);
            if (payload != null) {
                byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(bytes.length);
                try (java.io.OutputStream output = connection.getOutputStream()) {
                    output.write(bytes);
                }
            }
            int code = connection.getResponseCode();
            if (code == 401) {
                synchronized (sessionLock) {
                    if (generation == sessionGeneration) clearSession();
                }
                throw ClientError.UNAUTHORIZED.request(code);
            }
            if (code >= 300 && code < 400) {
                throw ClientError.REDIRECT.request(code);
            }
            if (code < 200 || code >= 300) throw httpFailure(code);
            synchronized (sessionLock) {
                if (generation == sessionGeneration) {
                    cookieManager.put(uri, connection.getHeaderFields());
                    // Modern Max-Age cookies can be guessed as RFC2965 v1 by Java;
                    // LibreTV expects its session value unquoted in Cookie headers.
                    for (HttpCookie storedCookie : cookieManager.getCookieStore().get(uri)) {
                        if ("ltv_session".equals(storedCookie.getName())) {
                            storedCookie.setVersion(0);
                        }
                    }
                }
            }
            byte[] bytes;
            try (InputStream input = connection.getInputStream()) {
                bytes = readBounded(input);
            }
            return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        } catch (ClientError.Request error) {
            throw error;
        } catch (SocketTimeoutException error) {
            throw ClientError.TIMEOUT.request();
        } catch (JSONException error) {
            throw ClientError.BAD_RESPONSE.request();
        } catch (IOException error) {
            throw ClientError.UNREACHABLE.request();
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream(16 * 1024);
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() > MAX_RESPONSE_BYTES - count) {
                throw ClientError.RESPONSE_LARGE.request();
            }
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static ClientError.Request httpFailure(int code) {
        if (code == 400) return ClientError.BAD_REQUEST.request(code);
        if (code == 403) return ClientError.FORBIDDEN.request(code);
        if (code == 404) return ClientError.NOT_FOUND.request(code);
        if (code == 429) return ClientError.RATE_LIMIT.request(code);
        return ClientError.HTTP.request(code);
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException("UTF-8 unavailable");
        }
    }

    public static boolean isUnauthorized(Throwable error) {
        return ClientError.of(error) == ClientError.UNAUTHORIZED;
    }
}
