package com.babbur.waypointer.location;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TabListTextsTest {

    @Test
    void frozenCorpseLinesNameTheirCorpse() {
        assertEquals("Lapis", TabListTexts.frozenCorpseName(" Lapis: NOT LOOTED"));
        assertEquals("Umber", TabListTexts.frozenCorpseName("\u00A7r \u00A79Umber: \u00A7aLOOTED\u00A7r"));
        assertEquals("Tungsten", TabListTexts.frozenCorpseName("Tungsten:LOOTED"));
        assertNull(TabListTexts.frozenCorpseName("Frozen Corpses:"));
        assertNull(TabListTexts.frozenCorpseName(" Area: Glacite Mineshafts"));
        assertNull(TabListTexts.frozenCorpseName(null));
    }

    @Test
    void aCorpseNameTakesTheColourItIsWrittenIn() {
        Component legacy = Component.literal("§r §7Tungsten§f: §aLOOTED");
        assertEquals(TextColor.fromLegacyFormat(ChatFormatting.GRAY).getValue(),
                TabListTexts.colorOf(legacy, "Tungsten"));

        Component styled = Component.literal(" ")
                .append(Component.literal("Umber").withStyle(ChatFormatting.GOLD))
                .append(Component.literal(": NOT LOOTED").withStyle(ChatFormatting.RED));
        assertEquals(TextColor.fromLegacyFormat(ChatFormatting.GOLD).getValue(),
                TabListTexts.colorOf(styled, "Umber"));

        assertNull(TabListTexts.colorOf(Component.literal(" Lapis: NOT LOOTED"), "Lapis"));
    }
}
