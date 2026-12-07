package com.babbur.waypointer.codec;

/** Test helpers for share codes. */
public final class ShareCodes {

    private ShareCodes() {}

    /** Whether {@code text} decodes, as a native share code, to at least one waypoint. */
    public static boolean decodesToWaypoints(String text) {
        if (text == null) return false;
        try {
            return !EmptyShareException.isEmpty(WaypointCodec.decodeFull(text).groups());
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }
}
