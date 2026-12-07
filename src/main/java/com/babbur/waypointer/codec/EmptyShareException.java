package com.babbur.waypointer.codec;

import com.babbur.waypointer.core.WaypointGroup;

import java.util.Collection;

/** A share or import with no waypoints in any of its routes: there is nothing to share. */
public final class EmptyShareException extends IllegalArgumentException {

    public static final String MESSAGE = "share is empty: its routes contain no waypoints";

    public EmptyShareException() {
        super(MESSAGE);
    }

    public static boolean isEmpty(Collection<WaypointGroup> groups) {
        if (groups == null) return true;
        for (WaypointGroup group : groups) {
            if (group != null && !group.isEmpty()) return false;
        }
        return true;
    }

    public static void requireWaypoints(Collection<WaypointGroup> groups) {
        if (isEmpty(groups)) throw new EmptyShareException();
    }
}
