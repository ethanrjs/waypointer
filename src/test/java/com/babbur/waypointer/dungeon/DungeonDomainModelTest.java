package com.babbur.waypointer.dungeon;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
    void nearestEntityTriggerUsesDistanceAndTriggerType() {
        DungeonRoom room = new DungeonRoom(
                DungeonRoomType.ROOM,
                DungeonRoomShape.ONE_BY_ONE,
                Direction.NW,
                -8,
                24,
                List.of(DungeonRoom.packSegment(-8, 24)));
        DungeonWaypoint first = entityWaypoint("first", DungeonWaypointTrigger.PICKUP_ITEM, 1);
        DungeonWaypoint second = entityWaypoint("second", DungeonWaypointTrigger.PICKUP_ITEM, 10);
        DungeonWaypoint wrongTrigger = entityWaypoint("bat", DungeonWaypointTrigger.KILL_BAT, 10);
        DungeonWaypoint support = entityWaypoint("support", DungeonWaypointTrigger.PICKUP_ITEM, 0, 10);

        DungeonWaypoint selected = DungeonTriggerSelection.nearestEntityTrigger(
                room,
                List.of(first, support, second, wrongTrigger),
                DungeonWaypointTrigger.PICKUP_ITEM,
                2.6,
                70.5,
                25.5,
                200.0);

        assertEquals(second, selected);
        assertNull(DungeonTriggerSelection.nearestEntityTrigger(
                room,
                List.of(first, second),
                DungeonWaypointTrigger.PICKUP_ITEM,
                100.0,
                70.5,
                100.0,
                4.0));
    }

    @Test
    void superboomTriggerRequiresExactItemName() {
        assertTrue(DungeonTriggerSelection.itemNameMatchesSuperboom("Superboom TNT"));
        assertTrue(DungeonTriggerSelection.itemNameMatchesSuperboom("\u00A7aSuperboom TNT"));
        assertFalse(DungeonTriggerSelection.itemNameMatchesSuperboom("Not Superboom TNT"));
        assertFalse(DungeonTriggerSelection.itemNameMatchesSuperboom("Superboom Fragment"));
    }

    @Test
    void chatTriggerMatchesWholeAuthoredPhraseOnly() {
        DungeonWaypoint named = new DungeonWaypoint(
                "chat-secret",
                1,
                DungeonSecretCategory.DEFAULT,
                DungeonWaypointTrigger.CHAT_MESSAGE,
                1,
                70,
                1,
                "Secret Found",
                List.of());
        DungeonWaypoint unnamedDefault = new DungeonWaypoint(
                "chat-default",
                2,
                DungeonSecretCategory.DEFAULT,
                DungeonWaypointTrigger.CHAT_MESSAGE,
                1,
                70,
                1,
                "",
                List.of());
        DungeonWaypoint unnamedCategory = new DungeonWaypoint(
                "chat-wither",
                3,
                DungeonSecretCategory.WITHER,
                DungeonWaypointTrigger.CHAT_MESSAGE,
                1,
                70,
                1,
                "",
                List.of());

        assertTrue(DungeonTriggerSelection.chatMessageMatchesWaypoint(
                "Party > Secret Found!", named));
        assertFalse(DungeonTriggerSelection.chatMessageMatchesWaypoint(
                "Party > secret founded by someone else", named));
        assertFalse(DungeonTriggerSelection.chatMessageMatchesWaypoint(
                "The default setting changed.", unnamedDefault));
        assertTrue(DungeonTriggerSelection.chatMessageMatchesWaypoint(
                "You found wither essence!", unnamedCategory));
    }

    @Test
    void secretCategoryLookupIsCaseInsensitiveAndFallsBackToDefault() {
        assertEquals(DungeonSecretCategory.CHEST, DungeonSecretCategory.fromId(" chest "));
        assertEquals(DungeonSecretCategory.FAIRYSOUL, DungeonSecretCategory.fromId("FAIRYSOUL"));
        assertEquals(DungeonSecretCategory.DEFAULT, DungeonSecretCategory.fromId("not-real"));
        assertEquals(DungeonSecretCategory.DEFAULT, DungeonSecretCategory.fromId(""));
        assertEquals(DungeonSecretCategory.DEFAULT, DungeonSecretCategory.fromId(null));
    }

    private static DungeonWaypoint entityWaypoint(
            String id,
            DungeonWaypointTrigger trigger,
            int x) {
        return entityWaypoint(id, trigger, x, x);
    }

    private static DungeonWaypoint entityWaypoint(
            String id,
            DungeonWaypointTrigger trigger,
            int secretIndex,
            int x) {
        return new DungeonWaypoint(
                id,
                secretIndex,
                DungeonSecretCategory.ITEM,
                trigger,
                x,
                70,
                1,
                id,
                List.of());
    }
}
