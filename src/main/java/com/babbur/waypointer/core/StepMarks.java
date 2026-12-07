package com.babbur.waypointer.core;

import java.util.Arrays;

/**
 * Which members of a dungeon step are done, by waypoint index. Empty until the first mark;
 * kept in step with the waypoint list as waypoints are inserted and removed.
 */
final class StepMarks {
    private static final boolean[] NONE = new boolean[0];

    /** Null while nothing is marked. */
    private boolean[] done;

    boolean isEmpty() {
        return done == null;
    }

    boolean isDone(int index) {
        return done != null && index >= 0 && index < done.length && done[index];
    }

    void mark(int index, int size) {
        done = done == null ? new boolean[size] : Arrays.copyOf(done, size);
        done[index] = true;
    }

    /** Appended waypoints start not done; marks on the existing ones stay put. */
    void growTo(int size) {
        if (done != null && done.length < size) done = Arrays.copyOf(done, size);
    }

    /** A waypoint was inserted at {@code index} into a list of {@code oldSize}: later marks move up. */
    void insertAt(int index, int oldSize) {
        if (done == null || done.length != oldSize) return;
        boolean[] shifted = new boolean[oldSize + 1];
        System.arraycopy(done, 0, shifted, 0, index);
        System.arraycopy(done, index, shifted, index + 1, oldSize - index);
        done = shifted;
    }

    /** The marks with {@code index} taken out of a list now {@code newSize} long, or null when unknown. */
    boolean[] withoutIndex(int index, int newSize) {
        if (done == null || done.length != newSize + 1) return null;
        boolean[] kept = new boolean[newSize];
        System.arraycopy(done, 0, kept, 0, index);
        System.arraycopy(done, index + 1, kept, index, newSize - index);
        return kept;
    }

    boolean[] snapshot() {
        return done == null ? NONE.clone() : done.clone();
    }

    /** Restores a snapshot taken for a list of {@code size}; any other snapshot clears the marks. */
    void restore(boolean[] snapshot, int size) {
        done = snapshot == null || snapshot.length != size ? null : snapshot.clone();
    }

    void clearFrom(int index) {
        if (done == null) return;
        for (int i = Math.max(0, index); i < done.length; i++) done[i] = false;
    }

    void clear() {
        done = null;
    }
}
