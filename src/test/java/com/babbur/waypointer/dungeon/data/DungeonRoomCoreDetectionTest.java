package com.babbur.waypointer.dungeon.data;

import com.babbur.waypointer.dungeon.DungeonRoomShape;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DungeonRoomCoreDetectionTest {

    @Test
    void parsesWaypointFreeCatalogMetadata() {
        Map<String, DungeonRoomCatalogEntry> entries = DungeonRoomData.parseEntries("""
                {"rooms":[{"id":"core-room","name":"Core Room","type":"ROOM",
                "shape":"ONE_BY_ONE","coreHashes":[123,-456],"fingerprints":[],
                "waypoints":[{"id":"legacy-route-data-is-ignored"}]}]}
                """);

        DungeonRoomCatalogEntry entry = entries.get("core-room");
        assertEquals(List.of(123, -456), entry.coreHashes());
        assertEquals(DungeonRoomShape.ONE_BY_ONE, entry.shape());
    }

    @Test
    void entryForCoreHashRejectsAmbiguousOrRemovedHash() {
        assertNull(DungeonRoomData.entryForCoreHash(-318865360));
        assertEquals("long-hall", DungeonRoomData.entryForCoreHash(587195362).id());
    }
}
