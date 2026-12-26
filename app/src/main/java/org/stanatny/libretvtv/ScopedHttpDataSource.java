package org.stanatny.libretvtv;

import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSpec;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Sends the LibreTV session only to its exact origin, including on redirects. */
@androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
public final class ScopedHttpDataSource extends BaseDataSource {
    private final ApiClient client;
    private HttpURLConnection connection;
    private InputStream input;
    private Uri uri;
    private long remaining;
    private boolean opened;

    public ScopedHttpDataSource(ApiClient client) {
        super(true);
        this.client = client;
    }

    @Override public long open(DataSpec spec) throws IOException {
        transferInitializing(spec);
        URL next = new URL(spec.uri.toString());
        for (int redirects = 0; redirects <= 5; redirects++) {
            if (!"http".equals(next.getProtocol()) && !"https".equals(next.getProtocol())) {
                throw new IOException("播放地址只支持 HTTP 或 HTTPS");
            }
            connection = (HttpURLConnection) next.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(20000);
            connection.setRequestProperty("User-Agent", "LibreTV-LivingRoom/" + BuildConfig.VERSION_NAME);
            connection.setRequestProperty("Accept-Encoding", "identity");
            for (Map.Entry<String, String> header : spec.httpRequestHeaders.entrySet()) {
                if (!"Cookie".equalsIgnoreCase(header.getKey()) && !"Authorization".equalsIgnoreCase(header.getKey())) {
                    connection.setRequestProperty(header.getKey(), header.getValue());
                }
            }
            try {
                String cookie = client == null ? "" : client.cookieHeader(new URI(next.toString()));
                if (!cookie.isEmpty()) connection.setRequestProperty("Cookie", cookie);
            } catch (java.net.URISyntaxException e) {
                throw new IOException("播放地址格式无效", e);
            }
            if (spec.position != 0 || spec.length != C.LENGTH_UNSET) {
                String range = "bytes=" + spec.position + "-";
                if (spec.length != C.LENGTH_UNSET) range += spec.position + spec.length - 1;
                connection.setRequestProperty("Range", range);
            }
            connection.connect();
            int code = connection.getResponseCode();
            if (code >= 300 && code <= 399) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                connection = null;
                if (location == null || redirects == 5) throw new IOException("播放地址重定向失败");
                next = new URL(next, location);
                continue;
            }
            if (code < 200 || code > 299) {
                connection.disconnect();
                connection = null;
                throw new IOException(code == 401 ? "登录会话已失效，请返回重新登录" : "播放请求失败（HTTP " + code + "）");
            }
            uri = Uri.parse(next.toString());
            long contentLength = C.LENGTH_UNSET;
            String length = connection.getHeaderField("Content-Length");
            if (length != null) {
                try { contentLength = Long.parseLong(length); } catch (NumberFormatException ignored) { }
            }
            input = connection.getInputStream();
            long skip = code == 200 ? spec.position : 0;
            while (skip > 0) {
                long skipped = input.skip(skip);
                if (skipped == 0) {
                    if (input.read() == -1) throw new EOFException("无法定位到该播放位置");
                    skipped = 1;
                }
                skip -= skipped;
            }
            remaining = spec.length != C.LENGTH_UNSET ? spec.length
                : contentLength == C.LENGTH_UNSET ? C.LENGTH_UNSET : Math.max(0, contentLength - (code == 200 ? spec.position : 0));
            opened = true;
            transferStarted(spec);
            return remaining;
        }
        throw new IOException("播放地址重定向过多");
    }

    @Override public int read(byte[] buffer, int offset, int length) throws IOException {
        if (length == 0) return 0;
        if (remaining == 0) return C.RESULT_END_OF_INPUT;
        int count = input.read(buffer, offset, remaining == C.LENGTH_UNSET ? length : (int) Math.min(length, remaining));
        if (count == -1) {
            if (remaining > 0) throw new EOFException("播放数据提前结束，请重试或更换来源");
            return C.RESULT_END_OF_INPUT;
        }
        if (remaining != C.LENGTH_UNSET) remaining -= count;
        bytesTransferred(count);
        return count;
    }

    @Override public Uri getUri() { return uri; }

    @Override public Map<String, List<String>> getResponseHeaders() {
        if (connection == null) return Collections.emptyMap();
        Map<String, List<String>> headers = new HashMap<>();
        for (Map.Entry<String, List<String>> entry : connection.getHeaderFields().entrySet()) {
            if (entry.getKey() != null) headers.put(entry.getKey(), entry.getValue());
        }
        return headers;
    }

    @Override public void close() throws IOException {
        try { if (input != null) input.close(); }
        finally {
            input = null;
            if (connection != null) connection.disconnect();
            connection = null;
            uri = null;
            if (opened) { opened = false; transferEnded(); }
        }
    }
}
