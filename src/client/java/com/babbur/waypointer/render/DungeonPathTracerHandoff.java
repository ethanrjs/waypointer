package com.babbur.waypointer.render;

import com.babbur.waypointer.core.WaypointGroup;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Which dungeon routes draw their walking path to the next waypoint, so the tracers leave out the
 * straight tracer to the same target. The world renderer decides once per frame; tracers may run
 * before or after it, so a decision counts for its own frame and the one after.
 */
final class DungeonPathTracerHandoff {

    private record Decision(long frame, boolean drawn) {}

    private static final Map<WaypointGroup, Decision> DECISIONS = new IdentityHashMap<>();
    private static long frame;
    private static boolean keepStraightTracers;

    private DungeonPathTracerHandoff() {}

    /**
     * Starts a frame. {@code keepStraightTracers}: the immediate-mode renderer with the Iris HUD
     * fallback, where a shader pack may hide world lines, so the straight tracer stays.
     */
    static void beginFrame(long frameToken, boolean keepStraightTracers) {
        frame = frameToken;
        DungeonPathTracerHandoff.keepStraightTracers = keepStraightTracers;
        DECISIONS.values().removeIf(decision -> decision.frame() < frameToken - 1);
    }

    /** The retained renderer prepared this route's path for the overlay pass later this frame. */
    static void recordPrepared(WaypointGroup group, boolean drawable) {
        if (group != null) DECISIONS.put(group, new Decision(frame, drawable));
    }

    /** This route's path was (or failed to be) submitted for drawing this frame. */
    static void recordSubmitted(WaypointGroup group, boolean drawn) {
        if (group != null) DECISIONS.put(group, new Decision(frame, drawn));
    }

    static boolean suppressesStraightTracer(WaypointGroup group) {
        if (group == null || keepStraightTracers) return false;
        Decision decision = DECISIONS.get(group);
        return decision != null && decision.drawn() && decision.frame() >= frame - 1;
    }

    static void clear() {
        DECISIONS.clear();
        keepStraightTracers = false;
    }
}
