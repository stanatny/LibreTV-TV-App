package org.stanatny.libretvtv;

import org.json.JSONObject;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

/** Uses a throwaway in-memory test key. The real release key is never needed. */
public final class UpdateManifestTest {
    private static final String VERSION = "1.3.0-alpha.10";
    private static final String APK = "LibreTV-TV-" + VERSION + ".apk";
    private static final String ABC_HASH =
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
    private static KeyPair fixture;

    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @BeforeClass public static void makeFixture() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        fixture = generator.generateKeyPair();
    }

    private static JSONObject fields() throws Exception {
        return new JSONObject().put("packageName", "org.stanatny.libretvtv")
                .put("version", VERSION).put("versionCode", 42).put("minSdk", 21)
                .put("abi", "universal").put("fileName", APK).put("size", 3).put("sha256", ABC_HASH);
    }

    private static byte[] sign(byte[] bytes) throws Exception {
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(fixture.getPrivate());
        signer.update(bytes);
        return signer.sign();
    }

    private static UpdateManifest check(byte[] bytes, byte[] signature) throws IOException {
        return UpdateManifest.parseSigned(fixture.getPublic().getEncoded(),
                bytes, signature, VERSION, APK, 3, 31);
    }

    private static UpdateManifest signed(JSONObject document) throws Exception {
        byte[] bytes = (document.toString() + "\n").getBytes(StandardCharsets.UTF_8);
        return check(bytes, sign(bytes));
    }

    @Test public void validatesExactMetadataAndPayload() throws Exception {
        UpdateManifest result = signed(fields());
        assertEquals(42, result.versionCode);
        File apk = temporary.newFile();
        Files.write(apk.toPath(), new byte[]{'a', 'b', 'c'});
        result.verify(apk);
        Files.write(apk.toPath(), new byte[]{'x', 'b', 'c'});
        assertThrows(IOException.class, () -> result.verify(apk));
        Files.write(apk.toPath(), new byte[]{'a', 'b'});
        assertThrows(IOException.class, () -> result.verify(apk));
    }

    @Test public void acceptsStableVersionOnMinimumSdk() throws Exception {
        String name = "LibreTV-TV-1.3.0.apk";
        byte[] bytes = fields().put("version", "1.3.0").put("fileName", name)
                .toString().getBytes(StandardCharsets.UTF_8);
        assertEquals(42, UpdateManifest.parseSigned(fixture.getPublic().getEncoded(),
                bytes, sign(bytes), "1.3.0", name, 3, 21).versionCode);
    }

    @Test public void bindsExactBytesAndRejectsUnofficialSigners() throws Exception {
        byte[] bytes = fields().toString().getBytes(StandardCharsets.UTF_8);
        byte[] signature = sign(bytes);
        assertThrows(IOException.class, () -> UpdateManifest.parse(bytes, signature, VERSION, APK, 3, 31));
        byte[] changed = Arrays.copyOf(bytes, bytes.length + 1);
        changed[bytes.length] = '\n';
        assertThrows(IOException.class, () -> check(changed, signature));
        assertThrows(IOException.class, () -> check(bytes, new byte[]{1, 2}));
        assertThrows(IOException.class, () -> check(bytes, null));
        assertThrows(IOException.class, () -> check(bytes, new byte[ReleaseCatalog.MAX_SIGNATURE + 1]));
    }

    @Test public void rejectsInvalidDocumentsEvenWithTrustedSignatures() throws Exception {
        for (String bad : new String[]{"", "invalid", "[]", "{}", fields().toString() + "{}"}) {
            byte[] bytes = bad.getBytes(StandardCharsets.UTF_8);
            assertThrows(IOException.class, () -> check(bytes, sign(bytes)));
        }
        byte[] oversized = new byte[ReleaseCatalog.MAX_MANIFEST + 1];
        assertThrows(IOException.class, () -> check(oversized, sign(oversized)));
        assertThrows(IOException.class, () -> signed(fields().put("sha256", JSONObject.NULL)));
        assertThrows(IOException.class, () -> signed(fields().put("sha256", "ABC")));
        assertThrows(IOException.class, () -> signed(fields().put("versionCode", "42")));
        assertThrows(IOException.class, () -> signed(fields().put("versionCode", 42.5)));
        assertThrows(IOException.class, () -> signed(fields().put("versionCode", 0)));
        assertThrows(IOException.class, () -> signed(fields().put("versionCode", 2147483648L)));
    }

    @Test public void checksReleaseAndPlatformBeforeAcceptingDownload() throws Exception {
        assertThrows(IOException.class, () -> signed(fields().put("packageName", "other.app")));
        assertThrows(IOException.class, () -> signed(fields().put("abi", "arm64-v8a")));
        assertThrows(IOException.class, () -> signed(fields().put("fileName", "other.apk")));
        assertThrows(IOException.class, () -> signed(fields().put("size", 4)));
        assertThrows(IOException.class, () -> signed(fields().put("version", "1.3.0")));
        assertThrows(UpdateManifest.Incompatible.class, () -> signed(fields().put("minSdk", 32)));
    }

    @Test public void giteeLengthMustBeBoundedAndSignedEvenWithoutAnApiSize() throws Exception {
        byte[] key = fixture.getPublic().getEncoded();
        byte[] bytes = fields().toString().getBytes(StandardCharsets.UTF_8);
        byte[] sig = sign(bytes);
        assertEquals(3, UpdateManifest.parseSigned(key, bytes, sig, VERSION, APK, 0, 31, true).size);
        assertThrows(IOException.class, () -> UpdateManifest.parseSigned(key, bytes, sig, VERSION, APK, 0, 31));
        assertThrows(IOException.class, () -> UpdateManifest.parseGitee(bytes, sig, VERSION, APK, 31));
        for (long size : new long[]{0, -1, ReleaseCatalog.MAX_APK + 1L}) {
            byte[] bad = fields().put("size", size).toString().getBytes(StandardCharsets.UTF_8);
            assertThrows(IOException.class, () -> UpdateManifest.parseSigned(key, bad, sign(bad),
                    VERSION, APK, 0, 31, true));
        }
    }
}
