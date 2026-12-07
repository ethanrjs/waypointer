package com.babbur.waypointer.crystal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CrystalHollowsEntityAnchorTest {

    @Test
    void mapsKeeperNamesToDivanCentreOffsets() {
        assertKeeper("§6Keeper of Diamond", 33, 3);
        assertKeeper("Keeper of Lapis 20k❤", -33, -3);
        assertKeeper("[NPC] Keeper of Diamond", 33, 3);
    }

    @Test
    void requiresBossIdentityRatherThanSharedTreasuriteFactionName() {
        assertTrue(CrystalHollowsEntityAnchor.match("Team Treasurite").isEmpty());
        assertTrue(CrystalHollowsEntityAnchor.match("[Lv100] Grunt 30k❤").isEmpty());
        assertTrue(CrystalHollowsEntityAnchor.match("Not Boss Corleone").isEmpty());
        assertTrue(CrystalHollowsEntityAnchor.match("Boss Corleone Fan").isEmpty());
        assertStructure("§8[§7Lv200§8] §cBoss Corleone §a1M§c❤", CrystalHollowsStructure.CORLEONE);
        assertTrue(CrystalHollowsEntityAnchor.isCorleoneProfile("Team Treasurite", 1_000_000));
        assertTrue(CrystalHollowsEntityAnchor.isCorleoneProfile("Team Treasurite", 2_000_000));
        for (double health : new double[] {20, 30_000, 60_000, 100_000, 200_000, Double.NaN}) {
            assertTrue(!CrystalHollowsEntityAnchor.isCorleoneProfile("Team Treasurite", health));
        }
        assertTrue(!CrystalHollowsEntityAnchor.isCorleoneProfile("ordinary player", 1_000_000));
    }

    @Test
    void goldenDragonPetTagsAreNotTheLair() {
        assertStructure("Golden Dragon", CrystalHollowsStructure.DRAGONS_LAIR);
        assertStructure("[NPC] Golden Dragon", CrystalHollowsStructure.DRAGONS_LAIR);
        assertTrue(CrystalHollowsEntityAnchor.match("[Lvl 100] Golden Dragon").isEmpty());
        assertTrue(CrystalHollowsEntityAnchor.match("Steve's Golden Dragon").isEmpty());
        assertTrue(CrystalHollowsEntityAnchor.match("[Lvl 200] [MVP+] Steve's Golden Dragon").isEmpty());
    }

    private static void assertKeeper(String name, int x, int z) {
        CrystalHollowsEntityAnchor.Match match = CrystalHollowsEntityAnchor.match(name).orElseThrow();
        assertEquals(CrystalHollowsStructure.MINES_OF_DIVAN, match.structure());
        assertEquals(x, match.offsetX());
        assertEquals(z, match.offsetZ());
        assertTrue(match.divanKeeper());
    }

    private static void assertStructure(String name, CrystalHollowsStructure structure) {
        assertEquals(structure, CrystalHollowsEntityAnchor.match(name).orElseThrow().structure());
    }
}
