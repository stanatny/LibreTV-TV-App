package org.stanatny.libretvtv;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.util.Base64;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Device functional tests using synthetic origins/passwords only, with no network calls. */
@RunWith(AndroidJUnit4.class)
public final class CredentialStoreTest {
    private static final String SERVER_A = "http://fixture-a.invalid:8899";
    private static final String SERVER_B = "http://fixture-b.invalid:8899";
    private static final String PASSWORD_A = "fixture-password-a-é-密码-🙂";
    private static final String PASSWORD_B = "fixture-password-b-0123456789";

    private Context context;
    private CredentialStore store;

    @Before public void setUp() {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context = new ContextWrapper(target) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return target.getSharedPreferences("credential_store_synthetic_tests_v1", mode);
            }
        };
        store = new CredentialStore(context);
        store.clearAll();
    }

    @After public void tearDown() {
        if (store != null) store.clearAll();
    }

    @Test public void noSavedPasswordReturnsNull() throws Exception {
        assertFalse(store.has(SERVER_A));
        assertNull(store.load(SERVER_A));
    }

    @Test public void unicodePasswordRoundTripsAndSurvivesNewInstance() throws Exception {
        store.save(SERVER_A, PASSWORD_A);
        assertTrue(store.has(SERVER_A));
        assertEquals(PASSWORD_A, store.load(SERVER_A));
        CredentialStore reopened = new CredentialStore(context);
        assertTrue(reopened.has(SERVER_A));
        assertEquals(PASSWORD_A, reopened.load(SERVER_A));
    }

    @Test public void passwordsAreIsolatedByHostPortAndScheme() throws Exception {
        store.save(SERVER_A, PASSWORD_A);
        assertNull(store.load(SERVER_B));
        assertNull(store.load("http://fixture-a.invalid:8898"));
        assertNull(store.load("https://fixture-a.invalid:8899"));
        store.save(SERVER_B, PASSWORD_B);
        assertEquals(PASSWORD_A, store.load(SERVER_A));
        assertEquals(PASSWORD_B, store.load(SERVER_B));
    }

    @Test public void equivalentNormalizedRootUsesSameRecord() throws Exception {
        store.save("HTTP://FIXTURE-A.INVALID:80/", PASSWORD_A);
        assertTrue(store.has("http://fixture-a.invalid"));
        assertEquals(PASSWORD_A, store.load("fixture-a.invalid/"));
        assertNull(store.load(SERVER_A));
    }

    @Test public void replacingPasswordChangesOnlySelectedServer() throws Exception {
        store.save(SERVER_A, PASSWORD_A);
        store.save(SERVER_B, PASSWORD_B);
        String replacement = "fixture-new-password-同一服务器";
        store.save(SERVER_A, replacement);
        assertEquals(replacement, new CredentialStore(context).load(SERVER_A));
        assertEquals(PASSWORD_B, store.load(SERVER_B));
    }

    @Test public void removeImmediatelyForgetsOnlySelectedServer() throws Exception {
        store.save(SERVER_A, PASSWORD_A);
        store.save(SERVER_B, PASSWORD_B);
        store.remove(SERVER_A);
        assertFalse(store.has(SERVER_A));
        assertNull(new CredentialStore(context).load(SERVER_A));
        assertEquals(PASSWORD_B, store.load(SERVER_B));
        store.remove(SERVER_A);
        assertNull(store.load(SERVER_A));
    }

    @Test public void clearAllImmediatelyForgetsAllRememberedPasswords() throws Exception {
        store.save(SERVER_A, PASSWORD_A);
        store.save(SERVER_B, PASSWORD_B);
        store.clearAll();
        CredentialStore reopened = new CredentialStore(context);
        assertFalse(reopened.has(SERVER_A));
        assertFalse(reopened.has(SERVER_B));
        assertNull(reopened.load(SERVER_A));
        assertNull(reopened.load(SERVER_B));
        assertTrue(context.getSharedPreferences(CredentialStore.PREFERENCES_NAME,
                Context.MODE_PRIVATE).getAll().isEmpty());
    }

    @Test public void storedPreferencesContainNeitherPlainPasswordNorPlainBase64() throws Exception {
        store.save(SERVER_A, PASSWORD_A);
        SharedPreferences preferences = context.getSharedPreferences(
                CredentialStore.PREFERENCES_NAME, Context.MODE_PRIVATE);
        String stored = preferences.getAll().toString();
        assertFalse(preferences.getAll().isEmpty());
        assertFalse(stored.contains(PASSWORD_A));
        assertFalse(stored.contains(Base64.encodeToString(PASSWORD_A.getBytes(
                StandardCharsets.UTF_8), Base64.NO_WRAP)));
        assertEquals(PASSWORD_A, store.load(SERVER_A));
    }

    @Test public void emptyPasswordIsRejectedWithoutSavingRecord() throws Exception {
        try {
            store.save(SERVER_A, "");
            fail("Empty credentials must not be remembered");
        } catch (IllegalArgumentException expected) {
            assertFalse(store.has(SERVER_A));
            assertNull(store.load(SERVER_A));
        }
    }
}
