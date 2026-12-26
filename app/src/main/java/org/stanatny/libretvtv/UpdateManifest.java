package org.stanatny.libretvtv;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;

/** Authenticates the exact release document before interpreting any of its fields. */
final class UpdateManifest {
    // X.509 SubjectPublicKeyInfo for the independent P-256 release key.
    private static final String PUBLIC_KEY_HEX = "3059301306072a8648ce3d020106082a8648ce3d030107034200049333e48ae23b87668d78b9746044dfd2f5cf72090dfdc4c9aadfa148358de87cdc5296b9612880ef5a50c06453ff1538058bfaaa4b0577deddef46a77c8af1aa";
    private static final String PACKAGE = "org.stanatny.libretvtv";
    final long versionCode;
    final long size;
    private final byte[] sha256;

    private UpdateManifest(long versionCode, long size, byte[] sha256) {
        this.versionCode = versionCode;
        this.size = size;
        this.sha256 = sha256;
    }

    static final class Incompatible extends IOException {
        Incompatible() { super("Android version below the required minimum"); }
    }

    static UpdateManifest parse(byte[] json, byte[] signature, String expectedVersion,
            String expectedName, long expectedSize, int deviceSdk) throws IOException {
        return parseSigned(hex(PUBLIC_KEY_HEX), json, signature, expectedVersion, expectedName,
                expectedSize, deviceSdk);
    }

    /** Gitee omits asset lengths. Read the APK length only after verifying the signed bytes. */
    static UpdateManifest parseGitee(byte[] json, byte[] signature, String expectedVersion,
            String expectedName, int deviceSdk) throws IOException {
        return parseSigned(hex(PUBLIC_KEY_HEX), json, signature, expectedVersion, expectedName,
                0, deviceSdk, true);
    }

    /** The trust anchor is supplied by parse(), never by a release asset or the catalog. */
    static UpdateManifest parseSigned(byte[] publicKey, byte[] json, byte[] signature,
            String expectedVersion, String expectedName, long expectedSize, int deviceSdk)
            throws IOException {
        return parseSigned(publicKey, json, signature, expectedVersion, expectedName, expectedSize, deviceSdk, false);
    }

    static UpdateManifest parseSigned(byte[] publicKey, byte[] json, byte[] signature,
            String expectedVersion, String expectedName, long expectedSize, int deviceSdk, boolean gitee)
            throws IOException {
        if (json == null || json.length == 0 || json.length > ReleaseCatalog.MAX_MANIFEST
                || signature == null || signature.length == 0 || signature.length > ReleaseCatalog.MAX_SIGNATURE) {
            throw new IOException("Invalid update metadata size");
        }
        try {
            Signature verifier = Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(KeyFactory.getInstance("EC")
                    .generatePublic(new X509EncodedKeySpec(publicKey)));
            verifier.update(json);
            if (!verifier.verify(signature)) throw new IOException("Invalid update signature");
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new IOException("Cannot verify update signature", e);
        }

        try {
            JSONTokener reader = new JSONTokener(new String(json, StandardCharsets.UTF_8));
            JSONObject fields = new JSONObject(reader);
            long code = integer(fields, "versionCode");
            long sdk = integer(fields, "minSdk");
            long length = integer(fields, "size");
            Object digest = fields.get("sha256");
            if (reader.nextClean() != 0 || fields.length() != 8
                    || !PACKAGE.equals(fields.get("packageName"))
                    || !"universal".equals(fields.get("abi"))
                    || !ReleaseCatalog.validVersion(expectedVersion)
                    || !expectedVersion.equals(fields.get("version"))
                    || !("LibreTV-TV-" + expectedVersion + ".apk").equals(expectedName)
                    || !expectedName.equals(fields.get("fileName"))
                    || code < 1 || code > Integer.MAX_VALUE || sdk < 21 || sdk > Integer.MAX_VALUE
                    || length < 1 || length > ReleaseCatalog.MAX_APK || (!gitee && length != expectedSize)
                    || !(digest instanceof String) || !((String) digest).matches("[0-9a-f]{64}")) {
                throw new IOException("Update metadata does not match the selected release");
            }
            if (sdk > deviceSdk) throw new Incompatible();
            return new UpdateManifest(code, length, hex((String) digest));
        } catch (JSONException e) {
            throw new IOException("Invalid update metadata", e);
        }
    }

    /** Refuse string and floating-point coercions in signed version and size fields. */
    private static long integer(JSONObject fields, String key) throws JSONException, IOException {
        Object value = fields.get(key);
        if (!(value instanceof Integer || value instanceof Long)) {
            throw new IOException("Expected integer update metadata");
        }
        return ((Number) value).longValue();
    }

    void verify(File apk) throws IOException {
        if (!apk.isFile() || apk.length() != size) throw new IOException("Unexpected APK size");
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (GeneralSecurityException e) {
            throw new IOException("Cannot verify APK digest", e);
        }
        long count = 0;
        byte[] buffer = new byte[65536];
        try (FileInputStream in = new FileInputStream(apk)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                count += read;
                if (count > size) throw new IOException("APK exceeds expected size");
                digest.update(buffer, 0, read);
            }
        }
        if (count != size || !MessageDigest.isEqual(sha256, digest.digest())) {
            throw new IOException("APK digest mismatch");
        }
    }

    private static byte[] hex(String text) {
        byte[] bytes = new byte[text.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(text.substring(i * 2, i * 2 + 2), 16);
        }
        return bytes;
    }
}
