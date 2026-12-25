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
            throw new IllegalArgumentException("请输入 LibreTV 服务器地址。");
        }
        try {
            String address = input.trim();
            if (!address.contains("://")) address = "http://" + address;
            URI uri = new URI(address);
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http")
                    && !scheme.equalsIgnoreCase("https"))) {
                throw new IllegalArgumentException("服务器地址必须以 http:// 或 https:// 开头。");
            }
            if (uri.getHost() == null || uri.getHost().isEmpty()
                    || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || uri.getRawAuthority() == null || uri.getRawAuthority().endsWith(":")) {
                throw new IllegalArgumentException("请输入有效的服务器根地址，不要包含账号、查询参数或片段。");
            }
            String path = uri.getRawPath();
            if (path != null && !path.isEmpty() && !path.equals("/")) {
                throw new IllegalArgumentException("请输入服务器根地址，不要包含页面或 API 路径。");
            }
            int port = uri.getPort();
            if (port == 0 || port > 65535 || port < -1) {
                throw new IllegalArgumentException("服务器端口必须在 1 到 65535 之间。");
            }
            scheme = scheme.toLowerCase(Locale.US);
            if ((scheme.equals("http") && port == 80)
                    || (scheme.equals("https") && port == 443)) {
                port = -1;
            }
            return new URI(scheme, null, uri.getHost().toLowerCase(Locale.US), port,
                    null, null, null).toASCIIString();
        } catch (URISyntaxException error) {
            throw new IllegalArgumentException("服务器地址格式不正确，请检查主机名和端口。");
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
            throw new IllegalArgumentException("请输入访问密码。");
        }
        clearSession();
        try {
            JSONObject result = request("POST", "/api/auth",
                    new JSONObject().put("password", password));
            if (!result.optBoolean("success", false)) {
                throw new ApiFailure("登录未成功，请检查访问密码后重试。");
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
                throw new ApiFailure("服务器未返回可用的登录会话，请检查服务配置。");
            }
        } catch (Exception error) {
            clearSession();
            throw error;
        }
    }

    public JSONObject search(String keyword, JSONArray sources) throws Exception {
        if (keyword == null || keyword.trim().isEmpty()) {
            throw new IllegalArgumentException("请输入搜索关键词。");
        }
        if (sources == null || sources.length() == 0) {
            throw new IllegalArgumentException("请先选择至少一个点播源。");
        }
        return request("POST", "/api/search", new JSONObject()
                .put("wd", keyword.trim()).put("sources", sources).put("filterAdult", true));
    }

    public JSONObject detail(JSONObject source, String vodId) throws Exception {
        if (source == null || vodId == null || vodId.trim().isEmpty()) {
            throw new IllegalArgumentException("影片信息不完整，请重新选择搜索结果。");
        }
        return request("GET", "/api/detail?id=" + encode(vodId.trim())
                + "&source=" + encode(source.toString()), null);
    }

    public String proxyUrl(String mediaUrl) {
        if (mediaUrl == null || mediaUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("媒体地址为空，请尝试其他来源。");
        }
        String target = mediaUrl.trim();
        try {
            URI uri = new URI(target);
            String scheme = uri.getScheme();
            if (uri.getHost() == null || uri.getRawUserInfo() != null || scheme == null
                    || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))) {
                throw new IllegalArgumentException("媒体地址格式不受支持，请尝试其他来源。");
            }
        } catch (URISyntaxException error) {
            throw new IllegalArgumentException("媒体地址格式不正确，请尝试其他来源。");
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
                throw new ApiFailure(401, "未登录、密码不正确或登录已过期，请重新登录。");
            }
            if (code >= 300 && code < 400) {
                throw new ApiFailure("服务器返回重定向，请使用最终的 LibreTV 服务根地址。");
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
        } catch (ApiFailure error) {
            throw error;
        } catch (SocketTimeoutException error) {
            throw new IOException("连接或读取服务器超时，请检查电视与服务器的网络后重试。");
        } catch (JSONException error) {
            throw new IOException("服务器返回的数据格式不正确，请确认地址指向 LibreTV 服务。");
        } catch (IOException error) {
            throw new IOException("无法读取 LibreTV 服务，请检查服务器地址、服务状态和局域网连接。");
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
                throw new ApiFailure("服务器返回的数据过大，请减少搜索范围后重试。");
            }
            output.write(buffer, 0, count);
        }
        return output.toByteArray();
    }

    private static ApiFailure httpFailure(int code) {
        if (code == 400) return new ApiFailure("请求参数无效，请检查输入或数据源配置。");
        if (code == 403) return new ApiFailure("服务器拒绝了请求，请检查服务配置。");
        if (code == 404) return new ApiFailure("找不到 LibreTV 接口，请检查服务器地址和版本。");
        if (code == 429) return new ApiFailure("请求过于频繁，请稍后重试。");
        return new ApiFailure("LibreTV 服务暂时不可用（HTTP " + code + "），请稍后重试。");
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException("当前设备不支持 UTF-8 编码。");
        }
    }

    public static boolean isUnauthorized(Throwable error) {
        return error instanceof ApiFailure && ((ApiFailure) error).statusCode == 401;
    }

    private static final class ApiFailure extends IOException {
        final int statusCode;
        ApiFailure(String message) {
            this(0, message);
        }
        ApiFailure(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }
    }
}
