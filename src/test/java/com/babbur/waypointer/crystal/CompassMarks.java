package com.babbur.waypointer.crystal;

import com.babbur.waypointer.core.Waypoint;

/** Marks compass waypoints the way the compass solver does, for tests outside this package. */
public final class CompassMarks {
    private CompassMarks() {}

    public static void markTarget(Waypoint waypoint) {
        CompassMarkerState.markTarget(waypoint);
    }

    public static void markRegionExited(Waypoint waypoint) {
        CompassMarkerState.markRegionExited(waypoint);
    }
}
