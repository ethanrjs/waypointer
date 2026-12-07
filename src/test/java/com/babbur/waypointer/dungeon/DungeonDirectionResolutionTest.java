package com.babbur.waypointer.dungeon;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.babbur.waypointer.dungeon.data.DungeonRoomData;
import com.babbur.waypointer.dungeon.data.DungeonRoomCatalogEntry;
import com.babbur.waypointer.dungeon.data.DungeonRoomFingerprint;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonDirectionResolutionTest {

    @Test
    void roomLocalWaypointsProjectOntoExpectedEastSideWhenDirectionIsNe() {
        int[] corner = DungeonMapMath.physicalCorner(
                Direction.NE,
                -104,
                -168,
                -104,
                -168);
        DungeonWaypoint first = waypointAt(25, 77, 2);
        DungeonWaypoint second = waypointAt(5, 59, 15);

        int[] firstWorld = DungeonMapMath.relativeToActual(
                Direction.NE,
                corner[0],
                corner[1],
                first.x(),
                first.y(),
                first.z());
        int[] secondWorld = DungeonMapMath.relativeToActual(
                Direction.NE,
                corner[0],
                corner[1],
                second.x(),
                second.y(),
                second.z());

        assertArrayEquals(new int[] { -76, 77, -143 }, firstWorld);
        assertArrayEquals(new int[] { -89, 59, -163 }, secondWorld);
    }

    @Test
    void fingerprintsAutoDetectUniqueNeDirection() {
        DungeonRoomCatalogEntry definition = new DungeonRoomCatalogEntry(
                "fingerprinted",
                "Fingerprinted",
                DungeonRoomType.ROOM,
                DungeonRoomShape.ONE_BY_ONE,
                List.of(),
                List.of(new DungeonRoomFingerprint(25, 77, 2, "gold_block")),
                -1, -1, -1);

        Direction direction = DungeonRoomOrientation.detectDirectionFromFingerprints(
                definition,
                List.of(DungeonRoom.packSegment(-104, -168)),
                new MapBlockLookup(Map.of(
                        MapBlockLookup.key(-76, 77, -143),
                        "minecraft:gold_block")));

        assertEquals(Direction.NE, direction);
    }

    @Test
    void fingerprintDirectionDetectionReturnsNullForAmbiguousMatches() {
        DungeonRoomCatalogEntry definition = new DungeonRoomCatalogEntry(
                "ambiguous",
                "Ambiguous",
                DungeonRoomType.ROOM,
                DungeonRoomShape.ONE_BY_ONE,
                List.of(),
                List.of(new DungeonRoomFingerprint(15, 70, 15, "minecraft:gold_block")),
                -1, -1, -1);

        Direction direction = DungeonRoomOrientation.detectDirectionFromFingerprints(
                definition,
                List.of(DungeonRoom.packSegment(-104, -168)),
                new MapBlockLookup(Map.of(
                        MapBlockLookup.key(-89, 70, -153),
                        "minecraft:gold_block")));

        assertNull(direction);
    }

    @Test
    void dropMarkerAutoDetectsNeDirection() {
        Direction direction = DungeonRoomOrientation.detectDirectionFromRoomMarker(
                List.of(DungeonRoom.packSegment(-104, -168)),
                69,
                new MapBlockLookup(Map.of(
                        MapBlockLookup.key(-74, 69, -168),
                        "minecraft:blue_terracotta")));

        assertEquals(Direction.NE, direction);
    }

    @Test
    void markerDetectionFallsBackFromUnreadyTopLayerToVisibleMarker() {
        Direction direction = DungeonRoomOrientation.detectDirectionFromRoomMarker(
                List.of(DungeonRoom.packSegment(-200, -136)),
                11,
                new MapBlockLookup(Map.of(
                        MapBlockLookup.key(-200, 69, -106),
                        "minecraft:blue_terracotta")));

        assertEquals(Direction.SW, direction);
    }

    @Test
    void markerDirectionDetectionReturnsNullForAmbiguousMarkers() {
        Direction direction = DungeonRoomOrientation.detectDirectionFromRoomMarker(
                List.of(DungeonRoom.packSegment(-104, -168)),
                69,
                new MapBlockLookup(Map.of(
                        MapBlockLookup.key(-104, 69, -168),
                        "minecraft:blue_terracotta",
                        MapBlockLookup.key(-74, 69, -168),
                        "minecraft:blue_terracotta")));

        assertNull(direction);
    }

    @Test
    void lShapeMarkerUsesComponentCornerAsAnchor() {
        List<Long> segments = List.of(
                DungeonRoom.packSegment(-200, -200),
                DungeonRoom.packSegment(-168, -200),
                DungeonRoom.packSegment(-200, -168));
        MapBlockLookup lookup = new MapBlockLookup(Map.of(
                MapBlockLookup.key(-138, 72, -200),
                "minecraft:blue_terracotta"));

        Direction direction = DungeonRoomOrientation.detectDirectionFromRoomMarker(segments, 72, lookup);
        int[] anchor = DungeonRoomOrientation.detectRoomMarkerAnchor(segments, 72, lookup);

        assertEquals(Direction.NE, direction);
        assertArrayEquals(new int[] { -138, -200 }, anchor);
    }

    @Test
    void odinPhysicalSegmentCornerMatchesOdinGridCenters() {
        assertArrayEquals(new int[] { -200, -200 },
                DungeonStateTracker.odinPhysicalSegmentCorner(-185.0, -185.0));
        assertArrayEquals(new int[] { -168, -136 },
                DungeonStateTracker.odinPhysicalSegmentCorner(-153.0, -121.0));
    }

    @Test
    void everyBlockOfARoomBelongsToThatRoom() {
        // A room covers 31 blocks from its corner, and its marker sits on the last of them. This
        // used to follow Odin in cutting the coordinate towards zero, which at negative
        // coordinates names the next block east and south: standing on a room's last column or
        // row (-169.1 is in block -170, the last of the room at -200) gave the room after it.
        for (int corner = -200; corner <= -40; corner += DungeonMapMath.SEGMENT_BLOCKS) {
            for (int offset = 0; offset <= 30; offset++) {
                double inBlock = corner + offset + 0.9;
                assertArrayEquals(new int[] { corner, corner },
                        DungeonStateTracker.odinPhysicalSegmentCorner(inBlock, inBlock),
                        "block " + (corner + offset));
            }
        }
    }

    @Test
    void theGapBetweenRoomsBelongsToTheRoomAfterIt() {
        assertArrayEquals(new int[] { -168, -168 },
                DungeonStateTracker.odinPhysicalSegmentCorner(-168.5, -168.5));
    }

    @Test
    void markerIsNotTrustedWhileACandidateCornerIsUnloaded() {
        DungeonRoomData.BlockLookup partlyLoaded = new DungeonRoomData.BlockLookup() {
            @Override
            public String blockIdAt(int x, int y, int z) {
                return x == -74 && y == 69 && z == -168 ? "minecraft:blue_terracotta" : "minecraft:air";
            }

            @Override
            public boolean isLoaded(int x, int z) {
                return x != -104 || z != -138;
            }
        };

        assertNull(DungeonRoomOrientation.detectDirectionFromRoomMarker(
                List.of(DungeonRoom.packSegment(-104, -168)), 69, partlyLoaded));
    }

    @Test
    void clearingAnOverrideOnAnLShapedRoomRestoresItsMarkerCorner() {
        DungeonStateTracker tracker = new DungeonStateTracker(
                new ActiveGroupManager(),
                new DungeonConfig());
        // The marker is on the east arm's south-east corner, which no bounding box corner matches.
        tracker.setCurrentRoom(lShapedRoom(Direction.SE, -138, -170));

        assertTrue(tracker.setDirectionOverride(Direction.NW));
        assertTrue(tracker.setDirectionOverride(Direction.SE));
        assertEquals(-138, tracker.currentRoom().physicalCornerX());
        assertEquals(-170, tracker.currentRoom().physicalCornerZ());

        assertTrue(tracker.setDirectionOverride(Direction.NW));
        assertTrue(tracker.setDirectionOverride(null));

        DungeonRoom restored = tracker.currentRoom();
        assertEquals(Direction.SE, restored.direction());
        assertEquals(-138, restored.physicalCornerX());
        assertEquals(-170, restored.physicalCornerZ());
    }

    @Test
    void overridingAnLShapedRoomNeverAnchorsInItsEmptyQuarter() {
        DungeonStateTracker tracker = new DungeonStateTracker(
                new ActiveGroupManager(),
                new DungeonConfig());
        DungeonRoom room = lShapedRoom(Direction.NE, -138, -200);
        tracker.setCurrentRoom(room);

        for (Direction direction : Direction.values()) {
            assertTrue(tracker.setDirectionOverride(direction));
            DungeonRoom rotated = tracker.currentRoom();
            assertTrue(insideASegment(room, rotated.physicalCornerX(), rotated.physicalCornerZ()),
                    direction + " anchored at " + rotated.physicalCornerX() + "," + rotated.physicalCornerZ());
        }
    }

    @Test
    void manualDirectionOverrideRecomputesPhysicalCornerFromSegments() {
        DungeonStateTracker tracker = new DungeonStateTracker(
                new ActiveGroupManager(),
                new DungeonConfig());
        DungeonRoom room = new DungeonRoom(
                DungeonRoomType.ROOM,
                DungeonRoomShape.ONE_BY_ONE,
                Direction.NW,
                -104,
                -168,
                List.of(DungeonRoom.packSegment(-104, -168)),
                "drop",
                "Drop",
                DungeonDetectionConfidence.CORE_CONFIRMED);
        tracker.setCurrentRoom(room);

        assertTrue(tracker.setDirectionOverride(Direction.NE));

        DungeonRoom rotated = tracker.currentRoom();
        assertNotNull(rotated);
        assertEquals(Direction.NE, rotated.direction());
        assertEquals(-74, rotated.physicalCornerX());
        assertEquals(-168, rotated.physicalCornerZ());

        DungeonWaypoint first = waypointAt(25, 77, 2);
        int[] firstWorld = DungeonMapMath.relativeToActual(
                rotated.direction(),
                rotated.physicalCornerX(),
                rotated.physicalCornerZ(),
                first.x(),
                first.y(),
                first.z());

        assertArrayEquals(new int[] { -76, 77, -143 }, firstWorld);
    }

    @Test
    void manualDirectionOverrideOnlyAppliesToItsRoomAssembly() {
        DungeonStateTracker tracker = new DungeonStateTracker(
                new ActiveGroupManager(),
                new DungeonConfig());
        DungeonRoom first = roomAt(-104, -168, Direction.NW, "first");
        DungeonRoom second = roomAt(-72, -168, Direction.SE, "second");
        tracker.setCurrentRoom(first);

        assertTrue(tracker.setDirectionOverride(Direction.NE));
        DungeonRoom rotatedFirst = tracker.currentRoom();
        assertNotNull(rotatedFirst);
        assertEquals(Direction.NE, rotatedFirst.direction());
        assertEquals(Direction.NE, tracker.directionOverride());

        tracker.setCurrentRoom(second);

        assertEquals(Direction.SE, tracker.currentRoom().direction());
        assertNull(tracker.directionOverride());

        tracker.setCurrentRoom(rotatedFirst);
        assertEquals(Direction.NE, tracker.directionOverride());
    }

    @Test
    void clearingManualDirectionRestoresDetectedDirection() {
        DungeonStateTracker tracker = new DungeonStateTracker(
                new ActiveGroupManager(),
                new DungeonConfig());
        tracker.setCurrentRoom(roomAt(-104, -168, Direction.SW, "clearable"));

        assertTrue(tracker.setDirectionOverride(Direction.NE));
        assertTrue(tracker.setDirectionOverride(null));

        DungeonRoom restored = tracker.currentRoom();
        assertNotNull(restored);
        assertEquals(Direction.SW, restored.direction());
        assertNull(tracker.directionOverride());
    }

    @Test
    void manualDirectionOverrideRequiresDetectedCurrentRoom() {
        DungeonStateTracker tracker = new DungeonStateTracker(
                new ActiveGroupManager(),
                new DungeonConfig());

        assertFalse(tracker.setDirectionOverride(Direction.NE));
        assertNull(tracker.directionOverride());
    }

    @Test
    void manualDirectionOverrideKeepsOtherResolvedRoomsCached() {
        DungeonStateTracker tracker = new DungeonStateTracker(
                new ActiveGroupManager(),
                new DungeonConfig());
        DungeonRoom first = roomAt(-104, -168, Direction.NW, "first");
        DungeonRoom second = roomAt(-72, -168, Direction.SE, "second");
        tracker.setCurrentRoom(first);
        tracker.applyCurrentRoomDefinition(first.roomId(), first.roomName());
        tracker.setCurrentRoom(second);
        tracker.applyCurrentRoomDefinition(second.roomId(), second.roomName());
        tracker.setCurrentRoom(first);

        assertTrue(tracker.setDirectionOverride(Direction.NE));

        assertEquals(2, tracker.knownRooms().size());
    }

    @Test
    void manualDirectionOverrideExpiresWhenDungeonRunEnds() {
        DungeonStateTracker tracker = new DungeonStateTracker(
                new ActiveGroupManager(),
                new DungeonConfig());
        DungeonRoom room = roomAt(-104, -168, Direction.NW, "run-scoped");
        tracker.onZoneChanged(new Zone("dungeon_f7", "Catacombs F7"));
        tracker.setCurrentRoom(room);
        assertTrue(tracker.setDirectionOverride(Direction.NE));

        tracker.onZoneChanged(new Zone("hub", "Hub"));
        tracker.onZoneChanged(new Zone("dungeon_f7", "Catacombs F7"));
        tracker.setCurrentRoom(room);

        assertNull(tracker.directionOverride());
        assertEquals(Direction.NW, tracker.currentRoom().direction());
    }

    private static DungeonRoom roomAt(int x, int z, Direction direction, String id) {
        return new DungeonRoom(
                DungeonRoomType.ROOM,
                DungeonRoomShape.ONE_BY_ONE,
                direction,
                x,
                z,
                List.of(DungeonRoom.packSegment(x, z)),
                id,
                id,
                DungeonDetectionConfidence.CORE_CONFIRMED);
    }

    /** Three segments around a missing south-east quarter. */
    private static DungeonRoom lShapedRoom(Direction direction, int cornerX, int cornerZ) {
        return new DungeonRoom(
                DungeonRoomType.ROOM,
                DungeonRoomShape.L_SHAPE,
                direction,
                cornerX,
                cornerZ,
                List.of(
                        DungeonRoom.packSegment(-200, -200),
                        DungeonRoom.packSegment(-168, -200),
                        DungeonRoom.packSegment(-200, -168)),
                "l-room",
                "L Room",
                DungeonDetectionConfidence.CORE_CONFIRMED);
    }

    private static boolean insideASegment(DungeonRoom room, int x, int z) {
        for (long segment : room.segments()) {
            int segmentX = DungeonRoom.segmentX(segment);
            int segmentZ = DungeonRoom.segmentZ(segment);
            if (x >= segmentX && x <= segmentX + 30 && z >= segmentZ && z <= segmentZ + 30) return true;
        }
        return false;
    }

    private static DungeonWaypoint waypointAt(int x, int y, int z) {
        return DungeonWaypoint.plain("projection-fixture", DungeonSecretCategory.DEFAULT, x, y, z, "");
    }

    private static final class MapBlockLookup implements DungeonRoomData.BlockLookup {
        private final Map<String, String> blocks;

        private MapBlockLookup(Map<String, String> blocks) {
            this.blocks = blocks == null ? Map.of() : Map.copyOf(blocks);
        }

        @Override
        public String blockIdAt(int x, int y, int z) {
            return blocks.getOrDefault(key(x, y, z), "minecraft:air");
        }

        private static String key(int x, int y, int z) {
            return x + "," + y + "," + z;
        }
    }
}
