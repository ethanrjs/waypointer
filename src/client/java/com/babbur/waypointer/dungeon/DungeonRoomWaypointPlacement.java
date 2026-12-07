package com.babbur.waypointer.dungeon;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.crystal.CrystalHollowsStructureRoutes;
import com.babbur.waypointer.crystal.StructurePlacement;
import net.minecraft.network.chat.Component;

import java.util.function.Supplier;

public final class DungeonRoomWaypointPlacement {

    /** The dungeon room the player is in; set once by the client from its dungeon tracker. */
    private static volatile Supplier<DungeonRoom> currentRoom = () -> null;

    /** Rooms come from {@code roomSource} (the dungeon tracker's current room) from now on. */
    public static void useRoomsFrom(Supplier<DungeonRoom> roomSource) {
        currentRoom = roomSource == null ? () -> null : roomSource;
    }

    /** The room the player is in, or null outside a known room. */
    public static DungeonRoom currentRoom() {
        return currentRoom.get();
    }

    private DungeonRoomWaypointPlacement() {}

    public static Waypoint toStoredWaypoint(WaypointGroup group, Waypoint actualWaypoint) {
        if (CrystalHollowsStructureRoutes.isStructureRoute(group)) {
            StructurePlacement placement = CrystalHollowsStructureRoutes.placementForEdit(group);
            return placement == null ? null : actualWaypoint.withPreciseTransform(placement::toLocalPrecise);
        }
        DungeonRoom room = currentRoomFor(group);
        if (!canPlaceInRoom(group, room)) return null;
        return toStoredWaypoint(room, actualWaypoint);
    }

    public static boolean canPlaceInCurrentRoom(WaypointGroup group) {
        if (CrystalHollowsStructureRoutes.isStructureRoute(group)) {
            return CrystalHollowsStructureRoutes.placementForEdit(group) != null;
        }
        return canPlaceInRoom(group, currentRoomFor(group));
    }

    public static Waypoint editorDefaultWaypoint(WaypointGroup group, Waypoint playerWaypoint) {
        if (CrystalHollowsStructureRoutes.isStructureRoute(group)) {
            StructurePlacement placement = CrystalHollowsStructureRoutes.placementForEdit(group);
            return placement == null ? playerWaypoint.withPos(0, 0, 0)
                    : playerWaypoint.withPreciseTransform(placement::toLocalPrecise);
        }
        return toStoredWaypoint(group, playerWaypoint);
    }

    private static boolean canPlaceInRoom(WaypointGroup group, DungeonRoom room) {
        return group != null && (group.routeKind() != WaypointGroup.RouteKind.DUNGEON || room != null);
    }

    public static Component unavailableMessage(WaypointGroup group) {
        if (CrystalHollowsStructureRoutes.isStructureRoute(group)) {
            return CrystalHollowsStructureRoutes.unavailableMessage(group);
        }
        return unavailableMessage();
    }

    public static Component unavailableMessage() {
        return Component.translatable("waypointer.dungeon.edit.requires_room");
    }

    public static Waypoint toStoredWaypoint(DungeonRoom room, Waypoint actualWaypoint) {
        return room == null ? actualWaypoint : toRoomLocal(room, actualWaypoint);
    }

    public static Waypoint toActualWaypoint(WaypointGroup group, Waypoint storedWaypoint) {
        if (CrystalHollowsStructureRoutes.isStructureRoute(group)) {
            StructurePlacement placement = CrystalHollowsStructureRoutes.placementFor(group);
            return placement == null ? storedWaypoint : storedWaypoint.withPreciseTransform(placement::toWorldPrecise);
        }
        DungeonRoom room = currentRoomFor(group);
        return toActualWaypoint(room, storedWaypoint);
    }

    public static Waypoint toActualWaypoint(DungeonRoom room, Waypoint storedWaypoint) {
        if (room == null) return storedWaypoint;
        int[] actual = DungeonMapMath.relativePreciseToActual(
                room.direction(),
                room.physicalCornerX(),
                room.physicalCornerZ(),
                storedWaypoint.preciseX(),
                storedWaypoint.preciseY(),
                storedWaypoint.preciseZ());
        return new Waypoint(
                0,
                0,
                0,
                storedWaypoint.name(),
                storedWaypoint.color(),
                storedWaypoint.flags(),
                storedWaypoint.customRadius(),
                storedWaypoint.tempMode(),
                storedWaypoint.expiresAtMillis(),
                actual[0],
                actual[1],
                actual[2]).withStyleOverride(storedWaypoint.styleOverride());
    }

    public static int[] toStoredPrecisePosition(WaypointGroup group,
                                                int actualPreciseX,
                                                int actualPreciseY,
                                                int actualPreciseZ) {
        if (CrystalHollowsStructureRoutes.isStructureRoute(group)) {
            StructurePlacement placement = CrystalHollowsStructureRoutes.placementForEdit(group);
            return placement == null ? null
                    : placement.toLocalPrecise(actualPreciseX, actualPreciseY, actualPreciseZ);
        }
        DungeonRoom room = currentRoomFor(group);
        if (!canPlaceInRoom(group, room)) return null;
        if (room == null) {
            return new int[] { actualPreciseX, actualPreciseY, actualPreciseZ };
        }
        return DungeonMapMath.actualPreciseToRelative(
                room.direction(),
                room.physicalCornerX(),
                room.physicalCornerZ(),
                actualPreciseX,
                actualPreciseY,
                actualPreciseZ);
    }

    public static boolean moveWaypointToStoredPosition(WaypointGroup group, int index,
                                                     int actualX, int actualY, int actualZ) {
        Waypoint actualWaypoint = group.get(index).withPos(actualX, actualY, actualZ);
        Waypoint storedWaypoint = toStoredWaypoint(group, actualWaypoint);
        if (storedWaypoint == null) return false;
        group.moveWaypointToPrecise(index,
                storedWaypoint.preciseX(),
                storedWaypoint.preciseY(),
                storedWaypoint.preciseZ());
        return true;
    }

    static Waypoint toRoomLocal(DungeonRoom room, Waypoint actualWaypoint) {
        int[] relative = DungeonMapMath.actualPreciseToRelative(
                room.direction(),
                room.physicalCornerX(),
                room.physicalCornerZ(),
                actualWaypoint.preciseX(),
                actualWaypoint.preciseY(),
                actualWaypoint.preciseZ());
        return new Waypoint(
                0,
                0,
                0,
                actualWaypoint.name(),
                actualWaypoint.color(),
                actualWaypoint.flags(),
                actualWaypoint.customRadius(),
                actualWaypoint.tempMode(),
                actualWaypoint.expiresAtMillis(),
                relative[0],
                relative[1],
                relative[2]).withStyleOverride(actualWaypoint.styleOverride());
    }

    private static DungeonRoom currentRoomFor(WaypointGroup group) {
        if (group == null || group.temp() || group.runtimeOnly()) return null;
        if (group.routeKind() != WaypointGroup.RouteKind.DUNGEON) return null;

        DungeonRoom room = currentRoom.get();
        if (room == null || !room.hasRoomId()) return null;
        return group.zoneId().equals(room.roomId()) ? room : null;
    }
}
