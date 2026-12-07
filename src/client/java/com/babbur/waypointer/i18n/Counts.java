package com.babbur.waypointer.i18n;

import net.minecraft.client.Minecraft;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.function.Predicate;

/** "3 routes" in the selected language's plural form for 3 (see {@link PluralRules}). */
public final class Counts {

    private Counts() {}

    public static MutableComponent of(String noun, long count) {
        Language language = Language.getInstance();
        String locale = selectedLocale();
        return Component.translatable(key(noun, count, locale, key -> translated(language, locale, key)), count);
    }

    /**
     * Whether the selected language has its own text for {@code key}. English is underneath every
     * language, so a key the language has not translated still resolves, to English text that only
     * fits English plural rules: Russian's category for 21 would pick "%s route".
     */
    private static boolean translated(Language language, String locale, String key) {
        if (!language.has(key)) return false;
        return locale == null || locale.regionMatches(true, 0, "en_", 0, 3)
                || RemoteLocales.translates(locale, key);
    }

    /** The first of {@link PluralRules#keys} the language has; the old one/many key otherwise. */
    static String key(String noun, long count, String locale, Predicate<String> translated) {
        String[] keys = PluralRules.keys("waypointer.count." + noun, PluralRules.select(locale, count), count);
        for (String key : keys) {
            if (translated.test(key)) return key;
        }
        return keys[keys.length - 1];
    }

    private static String selectedLocale() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft == null || minecraft.getLanguageManager() == null
                ? "en_us" : minecraft.getLanguageManager().getSelected();
    }
}
