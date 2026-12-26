package org.stanatny.libretvtv;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class DirectSourcesTest {
    private static final String URL = "https://video.example/api.php/provide/vod";

    @Test public void shortManualEntryAndStableIdentity() throws Exception {
        assertEquals(URL, DirectSources.enteredUrl(" VIDEO.example:443 "));
        assertEquals(URL, DirectSources.enteredUrl(URL + "/"));
        assertEquals("http://example.test:7890/api.php/provide/vod",
                DirectSources.enteredUrl("http://EXAMPLE.test:7890/"));
        JSONObject named = DirectSources.source("Test", URL);
        JSONObject unnamed = DirectSources.source("", URL + "/");
        assertEquals("video.example", unnamed.getString("name"));
        assertEquals(named.getString("key"), unnamed.getString("key"));
        assertNotEquals(named.getString("key"),
                DirectSources.source("Test", URL.replace("video", "another")).getString("key"));
    }

    @Test public void refuseCredentialsAndUnrecognizedPaths() {
        for (String raw : new String[]{URL + "?key=private", "https://user:pw@video.example",
                URL + "#secret", "https://video.example/?auth=key", "ftp://example.test/",
                "file:///dir", "https://example.test/api.php/token/provide/vod",
                "https://example.test:65536", "https://a.test/path", "", "https://a.test:0"}) {
            assertThrows(IllegalArgumentException.class, () -> DirectSources.enteredUrl(raw));
        }
    }

    @Test public void mergeDoesNotCopyCredentialsOrOverrideLocalChoice() throws Exception {
        JSONObject disabled = DirectSources.source("Local", URL).put("enabled", false);
        JSONObject server = new JSONObject().put("key","env_0").put("url",URL + "/")
                .put("name","Elsewhere").put("password","private").put("headers","private");
        JSONArray incoming = new JSONArray().put(server)
                .put(new JSONObject().put("url",URL+"?token=private"))
                .put(new JSONObject().put("url",URL).put("isAdult",true));
        DirectSources.Merge merge = new DirectSources.Merge(new JSONArray().put(disabled), incoming);
        assertEquals(1, merge.all.length());
        assertEquals(2, merge.skipped);
        assertEquals(disabled.getString("key"), merge.oldToNew.get("env_0"));
        assertFalse(merge.all.getJSONObject(0).getBoolean("enabled"));
        assertFalse(merge.all.toString().contains("private"));
        assertFalse(new DirectSources.Merge(new JSONArray(), incoming).all.toString().contains("private"));
    }

    @Test public void ambiguousServerKeyNeverAssociatesHistory() throws Exception {
        JSONArray input = new JSONArray();
        for (String host : new String[]{"one","two","three"}) {
            input.put(new JSONObject().put("url",URL.replace("video", host)).put("key","env_0"));
        }
        DirectSources.Merge merge = new DirectSources.Merge(new JSONArray(),input);
        assertTrue(merge.oldToNew.isEmpty());
        assertEquals(3,merge.all.length());
    }
}
