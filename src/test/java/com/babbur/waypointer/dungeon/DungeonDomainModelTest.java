package com.babbur.waypointer.dungeon;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DungeonDomainModelTest {

    @Test
    void packSegmentRoundTripsNegativeAndPositiveCoordinates() {
        long packed = DungeonRoom.packSegment(-40, 88);

        assertEquals(-40, DungeonRoom.segmentX(packed));
        assertEquals(88, DungeonRoom.segmentZ(packed));
    }

    @Test
    void identityKeyIgnoresSegmentCoordinatesButTracksCount() {
        DungeonRoom oneSegment = new DungeonRoom(
                DungeonRoomType.PUZZLE,
                DungeonRoomShape.ONE_BY_ONE,
                Direction.SE,
                100,
                200,
                List.of(DungeonRoom.packSegment(100, 200)));
        DungeonRoom twoSegments = new DungeonRoom(
                DungeonRoomType.PUZZLE,
                DungeonRoomShape.ONE_BY_ONE,
                Direction.SE,
                100,
                200,
                List.of(
                        DungeonRoom.packSegment(100, 200),
                        DungeonRoom.packSegment(132, 200)));

        assertEquals("PUZZLE:ONE_BY_ONE:SE:100,200:n=1", oneSegment.identityKey());
        assertEquals("PUZZLE:ONE_BY_ONE:SE:100,200:n=2", twoSegments.identityKey());
    }

    @Test
    void secretCategoryLookupIsCaseInsensitiveAndFallsBackToDefault() {
        assertEquals(DungeonSecretCategory.CHEST, DungeonSecretCategory.fromId(" chest "));
        assertEquals(DungeonSecretCategory.FAIRYSOUL, DungeonSecretCategory.fromId("FAIRYSOUL"));
        assertEquals(DungeonSecretCategory.DEFAULT, DungeonSecretCategory.fromId("not-real"));
        assertEquals(DungeonSecretCategory.DEFAULT, DungeonSecretCategory.fromId(""));
        assertEquals(DungeonSecretCategory.DEFAULT, DungeonSecretCategory.fromId(null));
    }
}
