package org.stanatny.libretvtv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.SocketTimeoutException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Anonymous Apple CMS metadata only. Has no reference to the LibreTV session or its cookie jar. */
final class DirectVod {
    interface Progress { void onResults(JSONObject snapshot); }

    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_SOURCES = 32;
    private static final int MAX_EPISODES = 3000;
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_.-]{1,256}");
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,256}");
    private static final Pattern ADULT = Pattern.compile(
            "伦理|倫理|情色|色情|成人|三级|三級|福利|里番|裏番|无码|無碼|有码|有碼|日韩AV|日本AV|"
            + "AV女优|AV女優|成人视频|性虐|强奸|強姦|乱伦|亂倫|激情片|限制级|限制級|"
            + "\\b(?:xxx|porn|adult|hentai|r[ -]?18)\\b", Pattern.CASE_INSENSITIVE);
    // Bound active requests even if a TV's DNS resolver ignores thread interruption.
    private static final ExecutorService NETWORK = Executors.newFixedThreadPool(4);
    private final int timeoutMs;

    DirectVod() { this(12_000); }
    DirectVod(int timeoutMs) { this.timeoutMs = timeoutMs; }

    /** Call on a worker. Append in completion order so earlier results retain focus. */
    JSONObject search(String keyword, JSONArray sources, Progress progress) throws Exception {
        if (keyword == null || keyword.trim().isEmpty() || keyword.length() > 512) throw ClientError.QUERY.input();
        if (sources == null || sources.length() == 0 || sources.length() > MAX_SOURCES) throw ClientError.SOURCES.input();
        String query = "ac=videolist&wd=" + URLEncoder.encode(keyword.trim(), "UTF-8") + "&pg=1";
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        JSONArray list = new JSONArray(), failures = new JSONArray();
        JSONObject result = new JSONObject().put("list", list).put("failures", failures);
        ExecutorCompletionService<JSONArray> done = new ExecutorCompletionService<>(NETWORK);
        Map<Future<JSONArray>, String> pending = new LinkedHashMap<>();
        try {
            for (int i = 0; i < sources.length(); i++) {
                JSONObject source = sources.optJSONObject(i);
                String key = field(source, "key", 256);
                pending.put(done.submit(() -> movies(source, fetch(source, query, deadline))),
                        KEY.matcher(key).matches() ? key : "");
            }
            while (!pending.isEmpty()) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) break;
                Future<JSONArray> next = done.poll(remaining, TimeUnit.NANOSECONDS);
                if (next == null) break;
                String key = pending.remove(next);
                try {
                    JSONArray hits = next.get();
                    for (int i = 0; i < hits.length() && list.length() < 1500; i++) list.put(hits.get(i));
                } catch (ExecutionException error) {
                    failures.put(new JSONObject().put("sourceKey", key));
                }
                // Each callback may be queued on the UI thread while other sources finish.
                if (progress != null && !pending.isEmpty()) progress.onResults(new JSONObject(result.toString()));
            }
            for (String key : pending.values()) failures.put(new JSONObject().put("sourceKey", key));
            return result;
        } finally {
            for (Future<?> work : pending.keySet()) work.cancel(true);
        }
    }

    JSONObject detail(JSONObject source, String vodId) throws Exception {
        if (vodId == null || !ID.matcher(vodId).matches()) throw ClientError.MOVIE.input();
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        JSONArray rows = fetch(source, "ac=detail&ids=" + vodId, deadline);
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (!vodId.equals(field(row, "vod_id", 257))) continue;
            if (adult(row)) throw ClientError.FORBIDDEN.request();
            String desc = field(row, "vod_content", 4096);
            if (desc.isEmpty()) desc = field(row, "vod_blurb", 4096);
            JSONObject info = new JSONObject().put("title", field(row, "vod_name", 512)).put("desc", desc);
            return new JSONObject().put("videoInfo", info).put("episodes", episodes(row));
        }
        throw ClientError.MEDIA_MISSING.request();
    }

    private static JSONArray movies(JSONObject source, JSONArray rows) throws JSONException {
        JSONArray hits = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < rows.length() && hits.length() < 100; i++) {
            JSONObject row = rows.optJSONObject(i);
            String id = field(row, "vod_id", 257), name = field(row, "vod_name", 512);
            if (name.isEmpty() || !ID.matcher(id).matches() || adult(row) || !seen.add(id)) continue;
            String type = field(row, "type_name", 128);
            String remarks = field(row, "vod_remarks", 512);
            hits.put(new JSONObject().put("sourceKey", source.optString("key"))
                    .put("sourceName", source.optString("name"))
                    .put("vodId", id).put("name", name).put("typeName", type)
                    .put("year", field(row, "vod_year", 64)).put("area", field(row, "vod_area", 128))
                    .put("remarks", remarks.isEmpty() ? type : remarks));
        }
        return hits;
    }

    private static boolean adult(JSONObject row) {
        return row.optBoolean("isAdult") || ADULT.matcher(field(row, "type_name", 256)).find()
                || ADULT.matcher(field(row, "vod_class", 512)).find()
                || ADULT.matcher(field(row, "vod_name", 512)).find()
                || ADULT.matcher(field(row, "vod_tag", 512)).find();
    }

    private static String field(JSONObject row, String key, int max) {
        Object value = row == null ? null : row.opt(key);
        if (!(value instanceof String || value instanceof Number)) return "";
        String text = value.toString().trim();
        return text.length() > max ? text.substring(0, max) : text;
    }

    /** Select a single complete lane. Mixing or dropping entries would shift saved episode indexes. */
    private static JSONArray episodes(JSONObject row) throws IOException {
        String[] lanes = field(row, "vod_play_url", MAX_BYTES).split("\\$\\$\\$", 17);
        String[] kinds = field(row, "vod_play_from", 2048).split("\\$\\$\\$", 17);
        JSONArray best = new JSONArray();
        int bestRank = 0;
        for (int i = 0; i < lanes.length && i < 16; i++) {
            String lane = lanes[i].trim();
            if (lane.endsWith("#")) lane = lane.substring(0, lane.length() - 1);
            String[] entries = lane.split("#", MAX_EPISODES + 1);
            if (entries.length > MAX_EPISODES) continue;
            boolean hls = i < kinds.length && kinds[i].toLowerCase(Locale.ROOT).contains("m3u8");
            JSONArray urls = new JSONArray();
            int rank = 3;
            for (String entry : entries) {
                String url = entry.trim();
                if (!url.regionMatches(true, 0, "http", 0, 4)) url = url.substring(url.indexOf('$') + 1).trim();
                URI media = httpUri(url);
                if (media == null) { rank = 0; break; }
                String path = media.getPath().toLowerCase(Locale.ROOT);
                if (path.endsWith(".html") || path.endsWith(".htm")) { rank = 0; break; }
                if (!path.endsWith(".m3u8")) {
                    boolean video = path.matches(".*\\.(mp4|m4v|webm|mkv|mov|ts|flv)$");
                    rank = Math.min(rank, video ? 2 : hls ? 3 : 1);
                }
                urls.put(url);
            }
            if (rank > 0 && (rank > bestRank || (rank == bestRank && urls.length() > best.length()))) {
                best = urls;
                bestRank = rank;
            }
        }
        if (best.length() == 0) throw ClientError.MEDIA_MISSING.request();
        return best;
    }

    private static URI httpUri(String url) {
        if (url.isEmpty() || url.length() > 8192) return null;
        try {
            URI uri = URI.create(url);
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null
                    || uri.getRawAuthority().endsWith(":") || uri.getPort() == 0 || uri.getPort() > 65535) return null;
            return uri;
        } catch (IllegalArgumentException ignored) { return null; }
    }

    private static JSONArray fetch(JSONObject source, String query, long deadline) throws ClientError.Request {
        if (source == null || source.optBoolean("isAdult") || !KEY.matcher(source.optString("key")).matches()
                || field(source, "name", 256).isEmpty() || source.optString("name").length() > 256) {
            throw ClientError.SOURCES.request();
        }
        URI endpoint = httpUri(source.optString("url"));
        if (endpoint == null || endpoint.getRawQuery() != null) throw ClientError.SOURCES.request();
        HttpURLConnection request = null;
        try {
            int timeout = remainingMillis(deadline);
            request = (HttpURLConnection) URI.create(endpoint.toASCIIString() + "?" + query).toURL().openConnection();
            request.setUseCaches(false);
            request.setInstanceFollowRedirects(false);
            request.setConnectTimeout(Math.min(timeout, 5000));
            request.setReadTimeout(Math.min(timeout, 7000));
            request.setRequestProperty("Accept", "application/json");
            request.setRequestProperty("User-Agent", "LibreTV-TV-App");
            int status = request.getResponseCode();
            // A source denying access is never an expired LibreTV login.
            if (status == 401 || status == 403) throw ClientError.FORBIDDEN.request();
            if (status == 429) throw ClientError.RATE_LIMIT.request();
            if (status != 200) throw ClientError.MEDIA_MISSING.request();
            if (request.getContentLength() > MAX_BYTES) throw ClientError.RESPONSE_LARGE.request();
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream input = request.getInputStream()) {
                byte[] buffer = new byte[8192];
                for (int count; (count = input.read(buffer)) != -1; ) {
                    remainingMillis(deadline);
                    if (bytes.size() + count > MAX_BYTES) throw ClientError.RESPONSE_LARGE.request();
                    bytes.write(buffer, 0, count);
                }
            }
            String body = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            JSONObject json = new JSONObject(body.startsWith("\uFEFF") ? body.substring(1) : body);
            if (json.has("code") && json.optInt("code", 0) != 1) throw ClientError.MEDIA_MISSING.request();
            return json.getJSONArray("list");
        } catch (ClientError.Request error) {
            throw error;
        } catch (SocketTimeoutException error) {
            throw ClientError.TIMEOUT.request();
        } catch (IOException | JSONException | IllegalArgumentException error) {
            // Never propagate server text, request paths or a signed playback URL.
            throw ClientError.MEDIA_MISSING.request();
        } finally {
            if (request != null) request.disconnect();
        }
    }

    private static int remainingMillis(long deadline) throws SocketTimeoutException {
        long left = deadline - System.nanoTime();
        if (left <= 0 || Thread.currentThread().isInterrupted()) throw new SocketTimeoutException();
        return (int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(left));
    }
}
