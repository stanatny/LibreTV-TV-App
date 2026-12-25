package org.stanatny.libretvtv;

import static org.junit.Assert.assertEquals;
import java.util.Locale;
import org.junit.Test;

public final class AppLanguageTest {
    @Test public void followsMainDeviceLanguageAndFallsBackToEnglish() {
        assertEquals(Locale.SIMPLIFIED_CHINESE, AppLanguage.resolve("system", Locale.TAIWAN));
        assertEquals(Locale.ENGLISH, AppLanguage.resolve("system", Locale.US));
        assertEquals(Locale.ENGLISH, AppLanguage.resolve("system", Locale.JAPAN));
        assertEquals(Locale.SIMPLIFIED_CHINESE, AppLanguage.resolve("invalid", Locale.CHINA));
    }

    @Test public void explicitChoiceOverridesDeviceLanguage() {
        assertEquals(Locale.SIMPLIFIED_CHINESE, AppLanguage.resolve("zh", Locale.UK));
        assertEquals(Locale.ENGLISH, AppLanguage.resolve("en", Locale.CHINA));
    }
}
