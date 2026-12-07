package com.babbur.waypointer.core;

import com.babbur.waypointer.util.MathUtil;

public record SequenceVisibility(int previous, boolean current, int next) {

    public static final int MAX_CONTEXT_WAYPOINTS = 32;
    public static final int ALL = MAX_CONTEXT_WAYPOINTS + 1;
    public static final SequenceVisibility DEFAULT = new SequenceVisibility(1, true, 1);

    public SequenceVisibility {
        previous = clampCount(previous);
        next = clampCount(next);
    }

    public boolean allPrevious() {
        return previous == ALL;
    }

    public boolean allNext() {
        return next == ALL;
    }

    public int previousLimit(int available) {
        return allPrevious() ? Math.max(0, available) : previous;
    }

    public int nextLimit(int available) {
        return allNext() ? Math.max(0, available) : next;
    }

    private static int clampCount(int value) {
        if (value == ALL) return ALL;
        return MathUtil.clamp(value, 0, MAX_CONTEXT_WAYPOINTS);
    }
}
