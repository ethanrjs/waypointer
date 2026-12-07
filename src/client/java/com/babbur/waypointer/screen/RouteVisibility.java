package com.babbur.waypointer.screen;

import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.dungeon.DungeonRoomRouteLibrary;
import com.babbur.waypointer.dungeon.DungeonRoomRouteSync;

import java.util.ArrayList;
import java.util.List;

import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isDungeonRoomsZone;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isTemporaryZone;

/**
 * Showing and hiding routes from the route menu. Every path (the row chip, Space, the context
 * menu, Hide all and Show all) goes through here, so they all persist the same way: dungeon
 * mirrors write through to their stored route, and each action fires one data event.
 */
final class RouteVisibility {

    private RouteVisibility() {}

    /** The enabled routes a zone (or the dungeon rooms bucket) shows. */
    static List<WaypointGroup> shownRoutes(ActiveGroupManager manager, String zoneId) {
        return routes(manager, zoneId, true);
    }

    /** The disabled routes a zone (or the dungeon rooms bucket) holds. */
    static List<WaypointGroup> hiddenRoutes(ActiveGroupManager manager, String zoneId) {
        return routes(manager, zoneId, false);
    }

    private static List<WaypointGroup> routes(ActiveGroupManager manager, String zoneId, boolean enabled) {
        List<WaypointGroup> out = new ArrayList<>();
        if (isTemporaryZone(zoneId)) return out;
        boolean dungeon = isDungeonRoomsZone(zoneId);
        for (WaypointGroup group : manager.allGroups()) {
            if (group == null || group.temp() || group.enabled() != enabled) continue;
            boolean inZone = dungeon
                    ? group.routeKind() == WaypointGroup.RouteKind.DUNGEON
                    : Zone.sharesRoutes(group.zoneId(), zoneId);
            if (inZone) out.add(group);
        }
        return out;
    }

    /** Flips one route and persists it (or the stored route a dungeon mirror stands for). */
    static void toggle(ActiveGroupManager manager, DungeonConfig dungeonConfig, WaypointGroup group) {
        if (manager == null || group == null) return;
        DungeonRoomRouteLibrary.setRouteEnabled(manager, dungeonConfig, group, !group.enabled());
        manager.fireDataChangedFor(DungeonRoomRouteLibrary.durableEditTarget(manager, group));
    }

    /** Sets every route to {@code enabled} with one data event; returns how many changed. */
    static int setAll(ActiveGroupManager manager, DungeonConfig dungeonConfig, List<WaypointGroup> groups,
                      boolean enabled) {
        List<WaypointGroup> changed = new ArrayList<>();
        DungeonRoomRouteSync.batched(() -> {
            for (WaypointGroup group : groups) {
                if (group == null || group.enabled() == enabled) continue;
                DungeonRoomRouteLibrary.setRouteEnabled(manager, dungeonConfig, group, enabled);
                changed.add(group);
            }
        });
        if (!changed.isEmpty()) manager.fireDataChangedFor(persistenceTargets(manager, changed));
        return changed.size();
    }

    static List<WaypointGroup> persistenceTargets(ActiveGroupManager manager, List<WaypointGroup> groups) {
        List<WaypointGroup> targets = new ArrayList<>(groups.size());
        for (WaypointGroup group : groups) {
            targets.add(DungeonRoomRouteLibrary.durableEditTarget(manager, group));
        }
        return targets;
    }
}
