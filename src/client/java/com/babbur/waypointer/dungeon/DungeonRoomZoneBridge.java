package com.babbur.waypointer.dungeon;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.dungeon.data.DungeonRoomData;

/**
 * Tells the route manager which dungeon room the player stands in, so that room's routes show.
 * The room is laid over the Catacombs floor zone ({@link ActiveGroupManager#setDungeonRoom}); it is
 * never reported as a zone change.
 */
public final class DungeonRoomZoneBridge {

    private static volatile DebugSnapshot debugSnapshot = DebugSnapshot.NOT_INSTALLED;

    private final ActiveGroupManager manager;
    private final DungeonStateTracker tracker;

    public DungeonRoomZoneBridge(ActiveGroupManager manager, DungeonStateTracker tracker) {
        this.manager = manager;
        this.tracker = tracker;
    }

    public void install() {
        manager.addZoneListener(this::onZoneChanged);
        tracker.addRoomListener(this::onRoomChanged);
        publishDebugSnapshot("installed", "initial listener registration");
        Zone currentZone = manager.locationZone();
        if (currentZone != null) onZoneChanged(currentZone);
        DungeonRoom currentRoom = tracker.currentRoom();
        if (currentRoom != null) onRoomChanged(currentRoom);
    }

    private void onZoneChanged(Zone zone) {
        // A move drops the room the manager had; back on a floor, the tracker's room comes back.
        if (zone == null || !Zone.isCatacombsFloor(zone.id())) {
            publishDebugSnapshot("left dungeon context", describeZone(zone));
            return;
        }
        DungeonRoom room = tracker.currentRoom();
        if (tracker.inDungeon() && hasRoutes(room)) {
            applyRoomZone(room, "broad dungeon update");
            return;
        }
        publishDebugSnapshot("entered broad dungeon", describeZone(zone));
    }

    private void onRoomChanged(DungeonRoom room) {
        if (!tracker.inDungeon()) {
            manager.setDungeonRoom(null);
            publishDebugSnapshot("room outside dungeon", describeRoom(room));
            return;
        }
        if (hasRoutes(room)) {
            applyRoomZone(room, "room tracker update");
            return;
        }
        boolean hadRoom = manager.dungeonRoom() != null;
        manager.setDungeonRoom(null);
        publishDebugSnapshot(hadRoom ? "restored broad dungeon" : "room unmatched", describeRoom(room));
    }

    /** Rooms that get their own routes: every identified room except the starting room. */
    static boolean hasRoutes(DungeonRoom room) {
        return room != null && room.hasRoomId() && room.type() != DungeonRoomType.ENTRANCE;
    }

    private void applyRoomZone(DungeonRoom room, String reason) {
        Zone roomZone = new Zone(room.roomId(), room.displayName());
        boolean changed = !roomZone.equals(manager.dungeonRoom());
        manager.setDungeonRoom(roomZone);
        publishDebugSnapshot(changed ? "applied room zone" : "kept room zone", reason);
    }

    /** A Catacombs floor, or a dungeon room standing in for one (tests and stored room routes). */
    public static boolean isDungeonContextZone(Zone zone) {
        return zone != null && (Zone.isCatacombsFloor(zone.id()) || DungeonRoomData.entry(zone.id()) != null);
    }

    public static DebugSnapshot debugSnapshot() {
        return debugSnapshot;
    }

    private void publishDebugSnapshot(String action, String reason) {
        debugSnapshot = new DebugSnapshot(true, describeZone(manager.locationZone()),
                describeZone(manager.dungeonRoom()), action, reason);
    }

    private static String describeZone(Zone zone) {
        if (zone == null) return "(none)";
        return zone.displayName() + " (" + zone.id() + ")";
    }

    private static String describeRoom(DungeonRoom room) {
        if (room == null) return "(none)";
        String roomId = room.hasRoomId() ? room.roomId() : "<unmatched>";
        return room.displayName() + " (" + roomId + ")";
    }

    /** What the bridge last did, for the debug report. */
    public record DebugSnapshot(boolean installed, String locationZone, String dungeonRoom,
                                String lastAction, String lastReason) {
        static final DebugSnapshot NOT_INSTALLED =
                new DebugSnapshot(false, "(none)", "(none)", "not installed", "(none)");

        public DebugSnapshot {
            locationZone = normalize(locationZone);
            dungeonRoom = normalize(dungeonRoom);
            lastAction = normalize(lastAction);
            lastReason = normalize(lastReason);
        }

        private static String normalize(String value) {
            if (value == null) return "(none)";
            String trimmed = value.trim();
            return trimmed.isEmpty() ? "(none)" : trimmed;
        }
    }
}
