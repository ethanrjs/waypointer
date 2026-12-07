package com.babbur.waypointer.crystal;

import com.babbur.waypointer.core.Waypoint;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Navigation marks on the compass target and the generated structure waypoints. Marks belong to
 * the waypoint object, not its value: a structure waypoint and the compass marker often share a
 * place and a name and must still be told apart. Code that swaps a marked waypoint for an edited
 * copy moves its marks with {@link #transfer}; all marks go when the lobby is left.
 */
public final class CompassMarkerState {
    private enum Mark { TARGET, ARRIVED, DEFOCUSED, REGION_EXITED }

    private static final Map<Waypoint, Set<Mark>> marks = new IdentityHashMap<>();

    private static int version;

    private CompassMarkerState() {}

    public static int version() {
        return version;
    }

    public static boolean arrived(Waypoint waypoint) {
        return has(waypoint, Mark.ARRIVED);
    }

    public static boolean isTarget(Waypoint waypoint) {
        return has(waypoint, Mark.TARGET);
    }

    public static boolean regionExited(Waypoint waypoint) {
        return has(waypoint, Mark.REGION_EXITED);
    }

    public static boolean navigationStopped(Waypoint waypoint) {
        return arrived(waypoint) || regionExited(waypoint) || defocused(waypoint);
    }

    public static boolean defocused(Waypoint waypoint) {
        return has(waypoint, Mark.DEFOCUSED);
    }

    static void clear() {
        if (marks.isEmpty()) return;
        marks.clear();
        version++;
    }

    static void markDefocused(Waypoint waypoint) {
        mark(waypoint, Mark.DEFOCUSED);
    }

    static void markRegionExited(Waypoint waypoint) {
        mark(waypoint, Mark.REGION_EXITED);
    }

    static void markTarget(Waypoint waypoint) {
        mark(waypoint, Mark.TARGET);
    }

    static void markArrived(Waypoint waypoint) {
        mark(waypoint, Mark.ARRIVED);
    }

    /** Moves every mark of {@code from} to its replacement {@code to}. */
    static void transfer(Waypoint from, Waypoint to) {
        if (from == null || to == null || from == to) return;
        Set<Mark> moved = marks.remove(from);
        if (moved == null) return;
        marks.computeIfAbsent(to, ignored -> EnumSet.noneOf(Mark.class)).addAll(moved);
        version++;
    }

    /** Drops the marks of a waypoint that is going away. */
    static void forget(Waypoint waypoint) {
        if (waypoint != null && marks.remove(waypoint) != null) version++;
    }

    private static void mark(Waypoint waypoint, Mark mark) {
        if (waypoint == null) return;
        if (marks.computeIfAbsent(waypoint, ignored -> EnumSet.noneOf(Mark.class)).add(mark)) version++;
    }

    private static boolean has(Waypoint waypoint, Mark mark) {
        if (waypoint == null || marks.isEmpty()) return false;
        Set<Mark> set = marks.get(waypoint);
        return set != null && set.contains(mark);
    }
}
