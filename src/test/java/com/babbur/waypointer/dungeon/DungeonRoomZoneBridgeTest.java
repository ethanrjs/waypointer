package com.babbur.waypointer.dungeon;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.babbur.waypointer.dungeon.data.DungeonRoomData;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonRoomZoneBridgeTest {

    @Test
    void namedRoomZoneTemporarilyActivatesRoomRoutesThenRestoresBroadDungeonZone() {
        assertNotNull(DungeonRoomData.entry("spider"));
        ActiveGroupManager manager = new ActiveGroupManager();
        DungeonStateTracker tracker = new DungeonStateTracker(manager, new DungeonConfig());
        DungeonRoomZoneBridge bridge = new DungeonRoomZoneBridge(manager, tracker);
        DungeonRoomRouteSync sync = new DungeonRoomRouteSync(manager, tracker);
        WaypointGroup floorRoute = route("F7 Route", "dungeon_f7", 0);
        WaypointGroup roomRoute = route("Spider Route", "spider", 1);
        roomRoute.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        manager.add(floorRoute);
        manager.add(roomRoute);
        bridge.install();
        sync.install();

        try {
            Zone broadFloor = new Zone("dungeon_f7", "Catacombs F7");
            tracker.onZoneChanged(broadFloor);
            manager.onZoneChanged(broadFloor);
            manager.setInDungeonBoss(true);

            assertEquals(List.of(floorRoute), manager.activeGroups());

            tracker.setCurrentRoom(namedSpiderRoom());

            assertEquals("spider", manager.currentZone().id());
            List<WaypointGroup> active = manager.activeGroups();
            assertEquals(1, active.size());
            assertEquals("Spider Route", active.get(0).name());
            assertTrue(active.get(0).runtimeOnly());

            tracker.setCurrentRoom(null);

            assertEquals("dungeon_f7", manager.currentZone().id());
            assertEquals(List.of(floorRoute), manager.activeGroups());
        } finally {
            sync.uninstall();
        }
    }

    @Test
    void theStartingRoomHasNoRoomRoutes() {
        DungeonRoom entrance = namedSpiderRoom();
        DungeonRoom start = new DungeonRoom(DungeonRoomType.ENTRANCE, entrance.shape(), entrance.direction(),
                entrance.physicalCornerX(), entrance.physicalCornerZ(), entrance.segments(),
                "entrance", "Entrance", entrance.confidence());
        assertFalse(DungeonRoomZoneBridge.hasRoutes(start));
        assertTrue(DungeonRoomZoneBridge.hasRoutes(entrance));
        assertFalse(DungeonRoomZoneBridge.hasRoutes(null));
    }

    private static WaypointGroup route(String name, String zoneId, int x) {
        WaypointGroup group = WaypointGroup.create(name, zoneId);
        group.add(Waypoint.at(x, 70, 0));
        return group;
    }

    private static DungeonRoom namedSpiderRoom() {
        return new DungeonRoom(
                DungeonRoomType.ROOM,
                DungeonRoomShape.ONE_BY_ONE,
                Direction.NW,
                -8,
                24,
                List.of(DungeonRoom.packSegment(-8, 24)),
                "spider",
                "Spider",
                DungeonDetectionConfidence.CORE_CONFIRMED);
    }
}
