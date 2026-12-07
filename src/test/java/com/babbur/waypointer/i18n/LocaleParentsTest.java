package com.babbur.waypointer.i18n;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LocaleParentsTest {
    @Test
    void regionalLocalesLoadTheirParentFirst() {
        assertEquals(List.of("es_es", "es_mx"), LocaleParents.chain("es_mx"));
        assertEquals(List.of("de_de", "de_at"), LocaleParents.chain("de_at"));
        assertEquals(List.of("fr_fr", "fr_ca"), LocaleParents.chain("fr_ca"));
    }

    @Test
    void baseLocalesSeparateLanguagesAndOtherLanguagesStandAlone() {
        assertEquals(List.of("es_es"), LocaleParents.chain("es_es"));
        assertEquals(List.of("pt_br"), LocaleParents.chain("pt_br"));
        assertEquals(List.of("en_gb"), LocaleParents.chain("en_gb"));
        // Andalusian and Asturian are languages of their own, not regions of es.
        assertEquals(List.of("esan"), LocaleParents.chain("esan"));
        assertEquals(List.of("ast_es"), LocaleParents.chain("ast_es"));
        assertEquals(List.of(), LocaleParents.chain(null));
    }
}
