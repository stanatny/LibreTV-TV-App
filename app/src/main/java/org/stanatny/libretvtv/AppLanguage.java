package org.stanatny.libretvtv;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import java.util.Locale;

/** UI-only choice. No process-wide locale change and no effect on server metadata. */
final class AppLanguage {
    static final String KEY = "interface_language";
    static final String SYSTEM = "system";
    static final String CHINESE = "zh";
    static final String ENGLISH = "en";

    private AppLanguage() {}

    static Locale resolve(String preference, Locale device) {
        if (CHINESE.equals(preference)) return Locale.SIMPLIFIED_CHINESE;
        if (ENGLISH.equals(preference)) return Locale.ENGLISH;
        return CHINESE.equals(device.getLanguage()) ? Locale.SIMPLIFIED_CHINESE : Locale.ENGLISH;
    }

    @SuppressWarnings("deprecation")
    static Resources resources(Context base, String preference) {
        Configuration device = base.getResources().getConfiguration();
        Configuration override = new Configuration();
        override.setLocale(resolve(preference, device.locale));
        return base.createConfigurationContext(override).getResources();
    }
}
