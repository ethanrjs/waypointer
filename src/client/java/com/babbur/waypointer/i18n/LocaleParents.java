package com.babbur.waypointer.i18n;

import java.util.List;
import java.util.Map;

/**
 * Regional locales that build on another locale's file: es_mx loads es_es first and then its own file on top,
 * so a regional file only needs the strings that differ. English variants need no parent (the bundled en_us is
 * already underneath every language), and pt_br and pt_pt stay separate languages.
 */
final class LocaleParents {
    /** Language code to the locale every other region of that language builds on. */
    private static final Map<String, String> PARENT_BY_LANGUAGE = Map.of(
            "de", "de_de",
            "es", "es_es",
            "fr", "fr_fr",
            "nl", "nl_nl");

    private LocaleParents() {}

    /** The locale {@code locale} builds on, or null when it stands alone. */
    static String parent(String locale) {
        if (locale == null) return null;
        int separator = locale.indexOf('_');
        if (separator <= 0 || separator != locale.lastIndexOf('_')) return null;
        String parent = PARENT_BY_LANGUAGE.get(locale.substring(0, separator));
        return parent == null || parent.equals(locale) ? null : parent;
    }

    /** The files that make up {@code locale}, the one loaded first (lowest priority) first. */
    static List<String> chain(String locale) {
        if (locale == null) return List.of();
        String parent = parent(locale);
        return parent == null ? List.of(locale) : List.of(parent, locale);
    }
}
