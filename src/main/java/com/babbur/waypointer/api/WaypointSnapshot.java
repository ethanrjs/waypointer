package com.babbur.waypointer.api;

import com.babbur.waypointer.core.Waypoint;

public record WaypointSnapshot(
        int x,
        int y,
        int z,
        String name,
        int color,
        int flags,
        double radius,
        boolean temporary,
        int preciseX,
        int preciseY,
        int preciseZ) {

    public WaypointSnapshot {
        WaypointSpec.requireSameBlock(x, preciseX, "x");
        WaypointSpec.requireSameBlock(y, preciseY, "y");
        WaypointSpec.requireSameBlock(z, preciseZ, "z");
    }

    public WaypointSnapshot(int x, int y, int z, String name, int color, int flags,
                            double radius, boolean temporary) {
        this(x, y, z, name, color, flags, radius, temporary,
                Waypoint.preciseBlockCenter(x),
                Waypoint.preciseBlockCenter(y),
                Waypoint.preciseBlockCenter(z));
    }
}
