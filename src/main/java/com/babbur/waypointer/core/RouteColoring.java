package com.babbur.waypointer.core;

import com.babbur.waypointer.color.GradientColorizer;

import java.util.List;

/** The colour modes that recolour a route's waypoints: a gradient from start to end, or one colour. */
final class RouteColoring {
    private RouteColoring() {}

    /**
     * Main waypoints take their place on the start-to-end gradient, subwaypoints their main
     * waypoint's colour; locked colours stay, and a locked main colour passes to its children.
     */
    static void applyGradient(List<Waypoint> waypoints, int mainCount, int startColor, int endColor) {
        int n = waypoints.size();
        if (n == 0 || mainCount == 0) return;
        GradientColorizer.Gradient gradient = GradientColorizer.between(startColor, endColor);
        int mainOrdinal = 0;
        int currentMainColor = waypoints.get(0).color();
        for (int i = 0; i < n; i++) {
            Waypoint waypoint = waypoints.get(i);
            boolean locked = waypoint.hasFlag(Waypoint.FLAG_LOCKED_COLOR);
            int target;
            if (waypoint.isSubwaypoint()) {
                target = currentMainColor;
            } else {
                target = gradient.colorAt(mainOrdinal++, mainCount);
                currentMainColor = locked ? waypoint.color() : target;
            }
            if (!locked && waypoint.color() != target) waypoints.set(i, waypoint.withColor(target));
        }
    }

    /** Every waypoint takes {@code color}. */
    static void applyStatic(List<Waypoint> waypoints, int color) {
        int target = color & 0xFFFFFF;
        for (int i = 0; i < waypoints.size(); i++) {
            Waypoint waypoint = waypoints.get(i);
            if (waypoint.color() != target) waypoints.set(i, waypoint.withColor(target));
        }
    }
}
