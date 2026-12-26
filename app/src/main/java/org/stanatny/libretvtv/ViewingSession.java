package org.stanatny.libretvtv;

import org.json.JSONArray;
import org.json.JSONObject;

/** Never construct a LibreTV session in direct mode, even when a saved server exists. */
final class ViewingSession {
    final ApiClient server;
    private final DirectVod direct;

    private ViewingSession(ApiClient server) {
        this.server = server;
        direct = server == null ? new DirectVod() : null;
    }

    static ViewingSession local() { return new ViewingSession(null); }
    static ViewingSession connected(ApiClient server) {
        if (server == null) throw new IllegalArgumentException();
        return new ViewingSession(server);
    }
    boolean isDirect() { return direct != null; }
    String libraryId() { return isDirect() ? DirectLibrary.ID : server.getBaseUrl(); }
    void clearSession() { if (!isDirect()) server.clearSession(); }
    JSONObject search(String keyword, JSONArray sources, DirectVod.Progress progress) throws Exception {
        return isDirect() ? direct.search(keyword, sources, progress) : server.search(keyword, sources);
    }
    JSONObject detail(JSONObject source, String id) throws Exception {
        return isDirect() ? direct.detail(source, id) : server.detail(source, id);
    }
}
