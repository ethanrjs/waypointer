package com.babbur.waypointer.location;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TabListTextsTest {

    @Test
    void frozenCorpseLinesNameTheirCorpse() {
        assertEquals("Lapis", TabListTexts.frozenCorpseName(" Lapis: NOT LOOTED"));
        assertEquals("Umber", TabListTexts.frozenCorpseName("§r §9Umber: §aLOOTED§r"));
        assertEquals("Tungsten", TabListTexts.frozenCorpseName("Tungsten:LOOTED"));
        assertNull(TabListTexts.frozenCorpseName("Frozen Corpses:"));
        assertNull(TabListTexts.frozenCorpseName(" Area: Glacite Mineshafts"));
        assertNull(TabListTexts.frozenCorpseName(null));
    }
}
