package org.stanatny.libretvtv;

import android.content.Context;
import android.content.res.Configuration;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.util.Locale;

import static org.junit.Assert.*;

/** Always use detached configurations. Tests never change a device or app locale. */
@RunWith(AndroidJUnit4.class)
public final class UiErrorsTest {
    private static Context localized(Locale locale) {
        Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Configuration config = new Configuration(target.getResources().getConfiguration());
        config.setLocale(locale);
        return target.createConfigurationContext(config);
    }

    @Test public void eachReasonResolvesInBothLanguagesAtDisplayTime() {
        Context en = localized(Locale.US);
        Context zh = localized(Locale.SIMPLIFIED_CHINESE);
        for (ClientError reason : ClientError.values()) {
            Throwable error = reason.request(503);
            String english = UiErrors.message(en, error);
            String chinese = UiErrors.message(zh, error);
            assertFalse(english.trim().isEmpty());
            assertFalse(chinese.trim().isEmpty());
            assertNotEquals(reason.name(), english, chinese);
            if (reason != ClientError.GENERIC) {
                assertNotEquals(reason.name(), en.getString(R.string.err_generic), english);
                assertNotEquals(reason.name(), zh.getString(R.string.err_generic), chinese);
            }
        }
        assertTrue(UiErrors.message(en, ClientError.HTTP.request(503)).contains("503"));
        assertTrue(UiErrors.message(zh, ClientError.FAVORITES_FULL.storage())
                .contains(String.valueOf(FavoriteStore.MAX_ENTRIES)));
    }

    @Test public void invalidAddressAndLocalFailureFollowActivityLocale() {
        Context en = localized(Locale.US);
        Context zh = localized(Locale.SIMPLIFIED_CHINESE);
        try {
            ApiClient.normalizeBaseUrl("example.org:0");
            fail("Expected an invalid port");
        } catch (IllegalArgumentException invalidPort) {
            assertEquals("Enter a port between 1 and 65535.", UiErrors.message(en, invalidPort));
            assertEquals("服务器端口必须在 1 到 65535 之间。", UiErrors.message(zh, invalidPort));
        }
        RuntimeException error = UiErrors.failure(R.string.err_session);
        assertEquals(en.getString(R.string.err_session), UiErrors.message(en, error));
        assertEquals(zh.getString(R.string.err_session), UiErrors.message(zh, error));
    }

    @Test public void unknownTextCannotExposeSecretsOrTriggerSignIn() {
        Context en = localized(Locale.US);
        Throwable unknown = new IOException("重新登录 Sign in again fixture-secret");
        assertEquals(en.getString(R.string.err_generic), UiErrors.message(en, unknown));
        assertEquals(en.getString(R.string.err_generic), UiErrors.message(en, null));
        assertFalse(UiErrors.needsLogin(unknown));
        assertFalse(UiErrors.needsLogin(ClientError.FORBIDDEN.request(403)));
        assertTrue(UiErrors.needsLogin(ClientError.UNAUTHORIZED.request(401)));
    }
}
