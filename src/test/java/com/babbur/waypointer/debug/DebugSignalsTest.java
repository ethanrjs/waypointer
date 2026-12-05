package com.babbur.waypointer.debug;

import com.babbur.waypointer.crystal.CrystalHollowsStructure;
import com.babbur.waypointer.crystal.SightingConfidence;
import com.babbur.waypointer.crystal.StructureSighting;
import com.babbur.waypointer.dungeon.Direction;
import com.babbur.waypointer.dungeon.DungeonRoom;
import com.babbur.waypointer.dungeon.DungeonRoomShape;
import com.babbur.waypointer.dungeon.DungeonRoomType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class DebugSignalsTest {
    @Test
    void structureEvidenceKeepsGeometryAndProvenanceWithoutRawSourceOrNotes() {
        var sighting = new StructureSighting(
                CrystalHollowsStructure.MINES_OF_DIVAN, 606, 88, 265,
                SightingConfidence.SHARED_REMOTE,
                "PrivatePlayer token=private-token", 1L, List.of(CrystalHollowsStructure.MINES_OF_DIVAN),
                "private note", SightingConfidence.COMPASS);
        String line = DebugSignals.structureEvidenceLine(sighting);
        assertTrue(line.contains("x=606, y=88, z=265"));
        assertTrue(line.contains("remoteEvidence=COMPASS"));
        org.junit.jupiter.api.Assertions.assertFalse(line.contains("PrivatePlayer"));
        org.junit.jupiter.api.Assertions.assertFalse(line.contains("private"));
        assertTrue(DebugSignals.compassSolutionLine(null).contains("No solution"));
    }


    @Test
    void dungeonRoomLineShowsMapFallbackAsLowerConfidence() {
        DungeonRoom room = new DungeonRoom(
                DungeonRoomType.ROOM,
                DungeonRoomShape.ONE_BY_ONE,
                Direction.NW,
                0,
                0,
                List.of(DungeonRoom.packSegment(0, 0)));

        String line = DebugSignals.dungeonRoomLine(true, room, null);

        assertTrue(line.contains("room=1x1 Room"));
        assertTrue(line.contains("id=<unmatched>"));
        assertTrue(line.contains("confidence=map fallback (lower confidence)"));
    }

    @Test
    void crystalHollowsLineLabelsUnknownIdentityAndDay() {
        String line = DebugSignals.crystalHollowsLine(
                false, null, -1, 0, null, null, "not installed", 0, null);

        assertTrue(line.contains("serverId=(none)"));
        assertTrue(line.contains("day=unknown"));
        assertTrue(line.contains("sidebarStructure=(none)"));
        assertTrue(line.contains("divanCentre=(none)"));
        assertTrue(line.contains("lastEvent=(none)"));
    }
}
