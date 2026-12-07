package com.babbur.waypointer.i18n;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;

import static com.babbur.waypointer.i18n.PluralRules.Category.FEW;
import static com.babbur.waypointer.i18n.PluralRules.Category.MANY;
import static com.babbur.waypointer.i18n.PluralRules.Category.ONE;
import static com.babbur.waypointer.i18n.PluralRules.Category.OTHER;
import static com.babbur.waypointer.i18n.PluralRules.Category.TWO;
import static com.babbur.waypointer.i18n.PluralRules.Category.ZERO;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PluralRulesTest {

    @Test
    void slavicAndArabicCountsGetTheirOwnForms() {
        assertEquals(ONE, PluralRules.select("ru_ru", 21));
        assertEquals(FEW, PluralRules.select("ru_ru", 3));
        assertEquals(MANY, PluralRules.select("ru_ru", 12));
        assertEquals(MANY, PluralRules.select("uk_ua", 5));
        assertEquals(ONE, PluralRules.select("pl_pl", 1));
        assertEquals(FEW, PluralRules.select("pl_pl", 24));
        assertEquals(MANY, PluralRules.select("pl_pl", 21));
        assertEquals(FEW, PluralRules.select("cs_cz", 4));
        assertEquals(ZERO, PluralRules.select("ar_sa", 0));
        assertEquals(TWO, PluralRules.select("ar_sa", 2));
        assertEquals(FEW, PluralRules.select("ar_sa", 103));
        assertEquals(MANY, PluralRules.select("ar_sa", 11));
        assertEquals(OTHER, PluralRules.select("ar_sa", 100));
    }

    @Test
    void zeroIsSingularInFrenchButNotInEnglishAndJapaneseHasNoPlural() {
        assertEquals(ONE, PluralRules.select("fr_fr", 0));
        assertEquals(OTHER, PluralRules.select("en_us", 0));
        assertEquals(ONE, PluralRules.select("pt_br", 0));
        assertEquals(OTHER, PluralRules.select("pt_pt", 0));
        assertEquals(OTHER, PluralRules.select("ja_jp", 1));
        assertEquals(ONE, PluralRules.select("not_a_language", 1));
    }

    @Test
    void aCountUsesItsOwnFormFirstThenOtherThenTheOldOneOrManyKey() {
        Set<String> russian = Set.of("waypointer.count.route.one", "waypointer.count.route.few",
                "waypointer.count.route.many");
        assertEquals("waypointer.count.route.few", Counts.key("route", 3, "ru_ru", russian::contains));
        assertEquals("waypointer.count.route.many", Counts.key("route", 5, "ru_ru", russian::contains));

        // A catalog written before categories existed: one and many, where many meant "not one".
        Set<String> older = Set.of("waypointer.count.route.one", "waypointer.count.route.many");
        assertEquals("waypointer.count.route.many", Counts.key("route", 3, "ru_ru", older::contains));
        assertEquals("waypointer.count.route.many", Counts.key("route", 7, "en_us", older::contains));
        assertEquals("waypointer.count.route.one", Counts.key("route", 1, "en_us", older::contains));

        Set<String> withOther = Set.of("waypointer.count.route.one", "waypointer.count.route.other");
        assertEquals("waypointer.count.route.other", Counts.key("route", 2, "cs_cz", withOther::contains));
        assertEquals("waypointer.count.route.many", Counts.key("route", 2, "en_us", key -> false));
    }

    @Test
    void downloadedCatalogsMayAddPluralFormsEnglishDoesNotHave() throws IOException {
        TranslationCatalogValidator validator = new TranslationCatalogValidator();

        assertDoesNotThrow(() -> validate(validator, "{\"waypointer.count.route.few\":\"%s маршрута\"}"));
        assertThrows(IOException.class,
                () -> validate(validator, "{\"waypointer.count.route.few\":\"маршрута\"}"));
        assertThrows(IOException.class,
                () -> validate(validator, "{\"waypointer.count.nothing_here.few\":\"%s\"}"));
    }

    private static void validate(TranslationCatalogValidator validator, String json) throws Exception {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        validator.validate(bytes, new RemoteLocaleManifest.Entry(sha256, bytes.length), "ru_ru");
    }
}
