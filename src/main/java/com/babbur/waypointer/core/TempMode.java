package com.babbur.waypointer.core;

/**
 * How a temporary waypoint goes away. {@link #code()} is the number {@code config.json} and
 * config share codes store for the default mode; waypoints never store their mode.
 */
public enum TempMode {
    /** Not temporary. */
    NONE(0),
    /** Gone at {@link Waypoint#expiresAtMillis()}. */
    TIME(1),
    /** Gone once the player reaches it. */
    UNTIL_REACHED(2),
    /** Gone when the player leaves the zone. */
    UNTIL_LEAVE(3);

    private static final TempMode[] BY_CODE = values();

    private final int code;

    TempMode(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public boolean isTemporary() {
        return this != NONE;
    }

    /** The mode stored as {@code code}, or {@code null} when no mode has that code. */
    public static TempMode fromCode(int code) {
        return code >= 0 && code < BY_CODE.length ? BY_CODE[code] : null;
    }

    /** Whether {@code code} names a temporary mode (not {@link #NONE}). */
    public static boolean isTemporaryCode(int code) {
        TempMode mode = fromCode(code);
        return mode != null && mode.isTemporary();
    }

    /**
     * A temporary mode for {@code mode}: {@link #NONE} or {@code null} becomes
     * {@link #UNTIL_LEAVE}, the mode temporary waypoints get when nobody chose one: it always
     * ends, unlike a timed waypoint without a time.
     */
    public static TempMode temporaryOrDefault(TempMode mode) {
        return mode == null || !mode.isTemporary() ? UNTIL_LEAVE : mode;
    }
}
