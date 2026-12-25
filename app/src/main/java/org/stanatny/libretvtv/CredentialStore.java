package org.stanatny.libretvtv;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.KeyPairGeneratorSpec;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.JSONObject;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.security.auth.x500.X500Principal;

/**
 * Device-local remembered passwords, scoped to a normalized LibreTV origin.
 * Only ciphertext and public encryption parameters are persisted. AndroidKeyStore
 * retains the non-exportable key; API 21/22 records use a wrapped random AES key.
 * No cookie or plaintext fallback is stored. Call potentially slow methods off
 * the UI thread where practical. Exclude this preference file from backups.
 */
public final class CredentialStore {
    public static final String PREFERENCES_NAME = "remembered_credentials_v1";
    private static final String ANDROID_KEY_STORE = "AndroidKeyStore";
    private static final String AES_ALIAS = "org.stanatny.libretvtv.remembered.aes.v1";
    private static final String RSA_ALIAS = "org.stanatny.libretvtv.remembered.rsa.v1";
    private static final String AES_GCM = "AES/GCM/NoPadding";
    private static final String RSA_WRAP = "RSA/ECB/PKCS1Padding";
    private static final String KEY_PREFIX = "server.";
    private static final String MODE_AES = "keystore-aes-gcm";
    private static final String MODE_WRAPPED_AES = "rsa-wrapped-aes-gcm";
    private static final int RECORD_VERSION = 1;
    private static final int GCM_TAG_BITS = 128;
    private static final int IV_BYTES = 12;
    private static final int MAX_PASSWORD_BYTES = 16 * 1024;
    private static final int MAX_RECORD_CHARS = 64 * 1024;
    private static final Object LOCK = new Object();

    private final Context applicationContext;
    private final SharedPreferences preferences;

    public CredentialStore(Context context) {
        if (context == null) throw new IllegalArgumentException("需要应用上下文。");
        Context app = context.getApplicationContext();
        applicationContext = app == null ? context : app;
        preferences = applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
    }

    /** Returns null if not remembered; corruption/key loss throws a sanitized error. */
    public String load(String normalizedServer) throws Exception {
        final String server = normalize(normalizedServer);
        synchronized (LOCK) {
            try {
                String encoded = preferences.getString(recordKey(server), null);
                if (encoded == null) return null;
                if (encoded.length() > MAX_RECORD_CHARS) throw invalidRecord();
                JSONObject record = new JSONObject(encoded);
                if (record.getInt("version") != RECORD_VERSION) throw invalidRecord();
                String mode = record.getString("mode");
                byte[] iv = decode(record.getString("iv"));
                byte[] ciphertext = decode(record.getString("ciphertext"));
                if (iv.length != IV_BYTES || ciphertext.length < GCM_TAG_BITS / 8
                        || ciphertext.length > MAX_PASSWORD_BYTES + GCM_TAG_BITS / 8) {
                    throw invalidRecord();
                }

                SecretKey key;
                if (MODE_AES.equals(mode)) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) throw invalidRecord();
                    key = getAesKey(false);
                } else if (MODE_WRAPPED_AES.equals(mode)) {
                    byte[] wrapped = decode(record.getString("wrappedKey"));
                    if (wrapped.length != 256) throw invalidRecord();
                    Cipher unwrap = Cipher.getInstance(RSA_WRAP);
                    unwrap.init(Cipher.DECRYPT_MODE, getLegacyPrivateKey());
                    byte[] rawKey = unwrap.doFinal(wrapped);
                    try {
                        if (rawKey.length != 32) throw invalidRecord();
                        key = new SecretKeySpec(rawKey, "AES");
                    } finally {
                        Arrays.fill(rawKey, (byte) 0);
                    }
                } else {
                    throw invalidRecord();
                }

                Cipher cipher = Cipher.getInstance(AES_GCM);
                cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
                cipher.updateAAD(server.getBytes(StandardCharsets.UTF_8));
                byte[] plaintext = cipher.doFinal(ciphertext);
                try {
                    if (plaintext.length == 0 || plaintext.length > MAX_PASSWORD_BYTES) throw invalidRecord();
                    return new String(plaintext, StandardCharsets.UTF_8);
                } finally {
                    Arrays.fill(plaintext, (byte) 0);
                }
            } catch (Exception error) {
                // Do not expose raw records, passwords, provider messages or key material.
                throw new GeneralSecurityException("无法读取已保存的密码，请清除记录后重新输入。");
            }
        }
    }

    /** Replaces one origin's password only after encryption and a successful disk commit. */
    public void save(String normalizedServer, String password) throws Exception {
        final String server = normalize(normalizedServer);
        if (password == null || password.isEmpty()) throw new IllegalArgumentException("不能记住空密码。");
        byte[] plaintext = password.getBytes(StandardCharsets.UTF_8);
        if (plaintext.length > MAX_PASSWORD_BYTES) {
            Arrays.fill(plaintext, (byte) 0);
            throw new IllegalArgumentException("密码过长，无法在本机保存。");
        }
        synchronized (LOCK) {
            try {
                JSONObject record = new JSONObject().put("version", RECORD_VERSION);
                Cipher cipher = Cipher.getInstance(AES_GCM);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    cipher.init(Cipher.ENCRYPT_MODE, getAesKey(true));
                    record.put("mode", MODE_AES);
                } else {
                    // AndroidKeyStore symmetric keys were added in API 23. Older TVs
                    // encrypt with a fresh software AES key, wrapped by their Keystore RSA key.
                    byte[] rawKey = new byte[32];
                    new SecureRandom().nextBytes(rawKey);
                    try {
                        Cipher wrap = Cipher.getInstance(RSA_WRAP);
                        wrap.init(Cipher.ENCRYPT_MODE, getLegacyPublicKey(true));
                        record.put("wrappedKey", encode(wrap.doFinal(rawKey)));
                        byte[] iv = new byte[IV_BYTES];
                        new SecureRandom().nextBytes(iv);
                        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(rawKey, "AES"),
                                new GCMParameterSpec(GCM_TAG_BITS, iv));
                        record.put("mode", MODE_WRAPPED_AES);
                    } finally {
                        Arrays.fill(rawKey, (byte) 0);
                    }
                }
                byte[] iv = cipher.getIV();
                if (iv == null || iv.length != IV_BYTES) throw invalidRecord();
                cipher.updateAAD(server.getBytes(StandardCharsets.UTF_8));
                record.put("iv", encode(iv));
                record.put("ciphertext", encode(cipher.doFinal(plaintext)));
                if (!preferences.edit().putString(recordKey(server), record.toString()).commit()) {
                    throw new GeneralSecurityException("无法写入密码记录。");
                }
            } catch (Exception error) {
                throw new GeneralSecurityException("此设备暂时无法安全保存密码，本次登录仍可继续。");
            } finally {
                Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    /** Removes this origin synchronously, without disturbing any other saved server. */
    public void remove(String normalizedServer) {
        final String server = normalize(normalizedServer);
        synchronized (LOCK) {
            if (!preferences.edit().remove(recordKey(server)).commit()) {
                throw new IllegalStateException("无法清除已保存的密码，请重试。");
            }
        }
    }

    /** Deletes remembered records synchronously. Does not affect current in-memory login. */
    public void clearAll() {
        synchronized (LOCK) {
            if (!preferences.edit().clear().commit()) {
                throw new IllegalStateException("无法清除已保存的密码，请重试。");
            }
        }
    }

    /** Presence check only; load() performs decryption and integrity verification. */
    public boolean has(String normalizedServer) {
        final String server = normalize(normalizedServer);
        synchronized (LOCK) {
            return preferences.contains(recordKey(server));
        }
    }

    private static String normalize(String server) {
        return ApiClient.normalizeBaseUrl(server);
    }

    private static String recordKey(String server) {
        return KEY_PREFIX + Base64.encodeToString(server.getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    private static String encode(byte[] value) {
        return Base64.encodeToString(value, Base64.NO_WRAP);
    }

    private static byte[] decode(String value) {
        return Base64.decode(value, Base64.NO_WRAP);
    }

    private static GeneralSecurityException invalidRecord() {
        return new GeneralSecurityException("无效的密码记录。");
    }

    private static KeyStore keystore() throws Exception {
        KeyStore store = KeyStore.getInstance(ANDROID_KEY_STORE);
        store.load(null);
        return store;
    }

    @TargetApi(Build.VERSION_CODES.M)
    private static SecretKey getAesKey(boolean create) throws Exception {
        KeyStore store = keystore();
        if (!store.containsAlias(AES_ALIAS)) {
            if (!create) throw invalidRecord();
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE);
            generator.init(new KeyGenParameterSpec.Builder(AES_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .setUserAuthenticationRequired(false)
                    .build());
            generator.generateKey();
        }
        KeyStore.Entry entry = store.getEntry(AES_ALIAS, null);
        if (!(entry instanceof KeyStore.SecretKeyEntry)) throw invalidRecord();
        return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
    }

    @SuppressWarnings("deprecation")
    private PublicKey getLegacyPublicKey(boolean create) throws Exception {
        KeyStore store = keystore();
        if (!store.containsAlias(RSA_ALIAS)) {
            if (!create) throw invalidRecord();
            Calendar end = Calendar.getInstance();
            end.add(Calendar.YEAR, 30);
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA", ANDROID_KEY_STORE);
            generator.initialize(new KeyPairGeneratorSpec.Builder(applicationContext)
                    .setAlias(RSA_ALIAS)
                    .setSubject(new X500Principal("CN=LibreTV Remembered Passwords"))
                    .setSerialNumber(BigInteger.ONE)
                    .setStartDate(new Date(System.currentTimeMillis() - 24L * 60 * 60 * 1000))
                    .setEndDate(end.getTime())
                    .setKeySize(2048)
                    .build());
            generator.generateKeyPair();
        }
        if (store.getCertificate(RSA_ALIAS) == null) throw invalidRecord();
        return store.getCertificate(RSA_ALIAS).getPublicKey();
    }

    private static PrivateKey getLegacyPrivateKey() throws Exception {
        KeyStore store = keystore();
        if (!store.containsAlias(RSA_ALIAS)) throw invalidRecord();
        KeyStore.Entry entry = store.getEntry(RSA_ALIAS, null);
        if (!(entry instanceof KeyStore.PrivateKeyEntry)) throw invalidRecord();
        return ((KeyStore.PrivateKeyEntry) entry).getPrivateKey();
    }
}
