package com.babbur.waypointer.screen.ui;

/** Pointer gestures shared by every list that supports dragging rows. */
public final class Pointer {

    /** A press only becomes a drag after moving this far (squared, in GUI pixels). */
    public static final double DRAG_THRESHOLD_SQUARED = 16.0;

    private Pointer() {}

    /** Whether a press has moved far enough from where it started to count as a drag. */
    public static boolean isDrag(double dx, double dy) {
        return dx * dx + dy * dy >= DRAG_THRESHOLD_SQUARED;
    }
}
