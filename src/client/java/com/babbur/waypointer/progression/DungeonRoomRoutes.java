package com.babbur.waypointer.progression;

import com.babbur.waypointer.core.WaypointGroup;

/** The one answer to "does this route progress like a dungeon room route?". */
public final class DungeonRoomRoutes {

    private DungeonRoomRoutes() {}

    /**
     * A saved route that runs in dungeon steps: a dungeon room route, or a Catacombs floor route
     * with dungeon actions. Such a route never loops: finished by walking or by the skip key, it
     * stays complete until its room is entered again.
     */
    public static boolean isDungeonRoomRoute(WaypointGroup group) {
        return group != null && !group.temp() && group.usesDungeonSteps();
    }
}
