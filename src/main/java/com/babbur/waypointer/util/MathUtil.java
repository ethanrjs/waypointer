package com.babbur.waypointer.util;

/**
 * Clamps that never throw: unlike {@link Math#clamp}, a range with {@code min > max} gives
 * {@code max} (callers clamp against limits computed from layout, which can cross), and NaN
 * gives {@code min} instead of passing through.
 */
public final class MathUtil {

    private MathUtil() {}

    public static int clamp(int value, int min, int max) {
        return Math.min(max, Math.max(min, value));
    }

    public static double clamp(double value, double min, double max) {
        if (Double.isNaN(value)) return Math.min(max, min);
        return Math.min(max, Math.max(min, value));
    }

    /**
     * Exactly {@code Math.max(min, Math.min(max, value))}: when the bounds cross, {@code min} wins
     * (layout keeps its minimum size even when the room left is smaller), and NaN passes through.
     */
    public static int clampLowWins(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** See {@link #clampLowWins(int, int, int)}. */
    public static long clampLowWins(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    /** See {@link #clampLowWins(int, int, int)}. */
    public static float clampLowWins(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    /** See {@link #clampLowWins(int, int, int)}. */
    public static double clampLowWins(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    public static int clampByte(int value) {
        return clamp(value, 0, 255);
    }
}
