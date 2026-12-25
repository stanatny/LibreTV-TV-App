package org.stanatny.libretvtv;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class ReleaseCatalogTest {
    static JSONObject release(String version) throws Exception {
        JSONArray assets = new JSONArray();
        for (String suffix : new String[]{".apk", ".json", ".json.sig"}) {
            String name = "LibreTV-TV-" + version + suffix;
            assets.put(new JSONObject().put("name", name).put("state", "uploaded").put("size", 3L)
                    .put("browser_download_url", "https://github.com/stanatny/LibreTV-TV-App/"
                            + "releases/download/v" + version + "/" + name));
        }
        return new JSONObject().put("tag_name", "v" + version)
                .put("draft", false).put("prerelease", version.contains("-alpha."))
                .put("assets", assets).put("body", "Release notes");
    }

    private static List<ReleaseCatalog.Release> catalog(String... versions) throws Exception {
        JSONArray json = new JSONArray();
        for (String version : versions) json.put(release(version));
        return ReleaseCatalog.parse(json.toString());
    }

    private static void channels(String current, String stable, String optedIn, String... available)
            throws Exception {
        List<ReleaseCatalog.Release> all = catalog(available);
        ReleaseCatalog.Release withAlpha = ReleaseCatalog.select(all, current, true);
        ReleaseCatalog.Release withoutAlpha = ReleaseCatalog.select(all, current, false);
        assertEquals(stable, withoutAlpha == null ? null : withoutAlpha.version);
        assertEquals(optedIn, withAlpha == null ? null : withAlpha.version);
    }

    @Test public void channelChoiceIsIndependentOfInstalledVersionAndCanBeRevoked() throws Exception {
        channels("1.2.0-alpha.2", null, "1.2.0-alpha.10", "1.2.0-alpha.10", "1.1.9");
        channels("1.2.0-alpha.10", "1.2.0", "1.2.0", "1.2.0", "1.2.0-alpha.11");
        channels("1.2.0-alpha.2", "1.2.0", "1.3.0-alpha.1", "1.3.0-alpha.1", "1.2.0");
        channels("1.2.0", null, "1.3.0-alpha.1", "1.3.0-alpha.1", "1.2.0");
        channels("1.2.0", "1.2.1", "1.2.1", "1.2.1", "1.2.1-alpha.2");
        channels("1.3.0-alpha.1", null, null, "1.2.1", "1.3.0-alpha.1");
        channels("0.1.5", null, null);
    }

    @Test public void comparesNumbersWithoutOverflowAndRejectsNonCanonicalVersions() throws Exception {
        channels("1.9.9", "1.10.11", "1.10.11", "1.10.11", "1.10.3", "1.9.99999999");
        assertTrue(ReleaseCatalog.compare("123456789012345678901.0.0", "10000000000000000000.0.0") > 0);
        for (String bad : new String[]{"v1.0.0", "0.0", "1.0.0.0", "1.0.0-beta.1", "1.0.0-alpha",
                "1.0.0-alpha.0", "1.0.0-alpha.02", "01.0.0", "1.0.0+meta", " 1.0.0", "1.0.0\n",
                "1.0.0-debug", "1.0.0-alpha.-1", "../1.2.3", "1.2.3?query"}) {
            assertFalse(bad, ReleaseCatalog.validVersion(bad));
        }
        assertThrows(ReleaseCatalog.InvalidRelease.class, () -> ReleaseCatalog.select(catalog(), "bad", false));
    }

    @Test public void draftsOtherChannelsAndConflictingFlagsAreExcluded() throws Exception {
        JSONArray all = new JSONArray().put(release("3.1.0").put("draft", true))
                .put(release("2.2.0-alpha.5").put("prerelease", false))
                .put(release("2.1.0").put("prerelease", true)).put(release("3.1.0-beta.1"))
                .put(release("3.0.0").put("tag_name", "3.0.0"))
                .put(release("1.1.0-alpha.1")).put(release("1.0.1"));
        List<ReleaseCatalog.Release> entries = ReleaseCatalog.parse(all.toString());
        assertEquals(2, entries.size());
        ReleaseCatalog.Release chosen = ReleaseCatalog.select(entries, "1.0.0", true);
        assertTrue(chosen.alpha);
        assertEquals("1.1.0-alpha.1", chosen.version);
        assertEquals("Release notes", chosen.notes);
        assertEquals("LibreTV-TV-1.1.0-alpha.1.apk", chosen.apk.name);
        assertEquals("LibreTV-TV-1.1.0-alpha.1.json", chosen.manifest.name);
        assertEquals("LibreTV-TV-1.1.0-alpha.1.json.sig", chosen.signature.name);
        assertEquals("1.0.1", ReleaseCatalog.select(entries, "1.0.0", false).version);
    }

    @Test public void brokenHighestReleaseFailsClosedOnlyInItsEligibleChannel() throws Exception {
        JSONObject broken = release("1.4.0-alpha.1");
        broken.getJSONArray("assets").remove(2);
        JSONArray all = new JSONArray().put(broken).put(release("1.3.0"));
        List<ReleaseCatalog.Release> entries = ReleaseCatalog.parse(all);
        assertEquals("1.3.0", ReleaseCatalog.select(entries, "1.2.0", false).version);
        assertThrows(ReleaseCatalog.InvalidRelease.class, () -> ReleaseCatalog.select(entries, "1.2.0", true));
        assertNull(ReleaseCatalog.select(entries, "1.4.0", true));
        all.put(release("1.4.0"));
        assertEquals("1.4.0", ReleaseCatalog.select(ReleaseCatalog.parse(all), "1.2.0", true).version);
    }

    @Test public void rejectsDuplicateAssetsAndAmbiguousTopVersion() throws Exception {
        JSONObject item = release("1.1.0");
        JSONArray assets = item.getJSONArray("assets");
        assets.put(assets.getJSONObject(1));
        assertInvalid(item);
        assertThrows(ReleaseCatalog.InvalidRelease.class,
                () -> ReleaseCatalog.select(catalog("1.1.0", "1.1.0"), "1.0.0", true));
    }

    @Test public void assetsMustMatchExactFilenameOriginTagStateAndSize() throws Exception {
        JSONObject item = release("1.1.0");
        JSONObject apk = item.getJSONArray("assets").getJSONObject(0);
        String url = apk.getString("browser_download_url");
        for (String bad : new String[]{url.replace("https:", "http:"), url + "?token=fake",
                url.replace("github.com", "github.com.example.org"), url.replace("v1.1.0/", "v1.2.0/"),
                url.replace("stanatny", "other"), url.replace("TV-App/", "TV-App/../"),
                url.replace("github.com", "user@github.com")}) {
            apk.put("browser_download_url", bad);
            assertInvalid(item);
        }
        apk.put("browser_download_url", url);
        for (Object wrong : new Object[]{0, -1, "3", 1.5, 128L * 1024 * 1024 + 1}) {
            apk.put("size", wrong);
            assertInvalid(item);
        }
        apk.put("size", 3).put("state", "starter");
        assertInvalid(item);
        apk.put("state", "uploaded").put("name", "unrelated.apk");
        assertInvalid(item);
        item = release("1.1.0");
        item.getJSONArray("assets").getJSONObject(1).put("size", 65537);
        assertInvalid(item);
        item = release("1.1.0");
        item.getJSONArray("assets").getJSONObject(2).put("size", 257);
        assertInvalid(item);
    }

    @Test public void invalidCatalogDoesNotMeanNoUpdate() {
        for (String text : new String[]{"{}", "[null]", "[{}]", "[] trailing", "<html>"}) {
            assertThrows(IOException.class, () -> ReleaseCatalog.parse(text));
        }
    }

    private static void assertInvalid(JSONObject item) throws Exception {
        List<ReleaseCatalog.Release> all = ReleaseCatalog.parse(new JSONArray().put(release("1.0.1")).put(item));
        assertThrows(ReleaseCatalog.InvalidRelease.class, () -> ReleaseCatalog.select(all, "1.0.0", true));
    }
}
