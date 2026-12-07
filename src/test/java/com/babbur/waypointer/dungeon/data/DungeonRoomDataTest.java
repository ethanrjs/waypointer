package com.babbur.waypointer.dungeon.data;

import com.babbur.waypointer.dungeon.DungeonRoomType;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DungeonRoomDataTest {

    @Test
    void parsesAndNormalizesCatalogEntries() {
        Map<String, DungeonRoomCatalogEntry> entries = DungeonRoomData.parseEntries("""
                {"rooms":[{"id":"Test Room","name":"Test","type":"ROOM","shape":"ONE_BY_ONE",
                "coreHashes":[12],"secrets":3,"crypts":1,"trappedChests":0}]}
                """);

        DungeonRoomCatalogEntry entry = entries.get("test-room");
        assertNotNull(entry);
        assertEquals(3, entry.secretCount());
        assertEquals(1, entry.cryptCount());
        assertEquals(0, entry.trappedChestCount());
    }

    @Test
    void missingCountsAreUnknownRatherThanZero() {
        DungeonRoomCatalogEntry unknown = DungeonRoomData.parseEntries(
                "{\"rooms\":[{\"id\":\"new-room\"}]}").get("new-room");
        assertNotNull(unknown);
        assertEquals(DungeonRoomCatalogEntry.UNKNOWN_COUNT, unknown.secretCount());
        assertEquals(DungeonRoomCatalogEntry.UNKNOWN_COUNT, unknown.cryptCount());
        assertEquals(DungeonRoomCatalogEntry.UNKNOWN_COUNT, unknown.trappedChestCount());
    }

    @Test
    void rejectsDuplicateNormalizedIds() {
        assertThrows(IllegalArgumentException.class, () -> DungeonRoomData.parseEntries("""
                {"rooms":[{"id":"Same Room"},{"id":"same-room"}]}
                """));
    }

    @Test
    void unrecognizedTypeStillLoadsAsAnOrdinaryRoom() {
        Map<String, DungeonRoomCatalogEntry> entries = DungeonRoomData.parseEntries("""
                {"rooms":[{"id":"odd-room","type":"not-a-type"},{"id":"trap-room","type":"trap"}]}
                """);

        assertEquals(DungeonRoomType.ROOM, entries.get("odd-room").type());
        assertEquals(DungeonRoomType.TRAP, entries.get("trap-room").type());
    }

    @Test
    void rejectsACatalogWithAnotherSchema() {
        assertThrows(IllegalArgumentException.class, () -> DungeonRoomData.parseEntries(
                "{\"schema\":2,\"rooms\":[{\"id\":\"new-room\"}]}"));
        assertNotNull(DungeonRoomData.parseEntries(
                "{\"schema\":1,\"rooms\":[{\"id\":\"new-room\"}]}").get("new-room"));
    }

    @Test
    void bundledRareRoomsKeepTheirType() {
        assertEquals(DungeonRoomType.RARE, DungeonRoomData.entry("trinity").type());
    }
}
