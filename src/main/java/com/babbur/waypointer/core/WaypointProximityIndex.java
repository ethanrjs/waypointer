package com.babbur.waypointer.core;

import java.util.Arrays;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.function.ToDoubleFunction;

/** A route's main waypoints bucketed by 16-block cell, so reach checks only look at nearby ones. */
final class WaypointProximityIndex {
    private static final int PROXIMITY_CELL_SIZE = 16;
    private static final int MAX_PROXIMITY_CELL_VISITS = 4096;

    private final CellBuckets buckets;
    private final double maxEffectiveRadius;

    private WaypointProximityIndex(double maxEffectiveRadius, CellBuckets buckets) {
        this.maxEffectiveRadius = maxEffectiveRadius;
        this.buckets = buckets;
    }

    /** Indexes the enabled main waypoints; the largest reach radius is kept for range checks. */
    static WaypointProximityIndex build(List<Waypoint> waypoints, double defaultRadius,
                                        ToDoubleFunction<Waypoint> effectiveRadius) {
        double maxRadius = defaultRadius;
        CellBuckets buckets = new CellBuckets();
        for (int i = 0; i < waypoints.size(); i++) {
            Waypoint waypoint = waypoints.get(i);
            if (waypoint.isSubwaypoint() || waypoint.isDisabled()) continue;
            double radius = effectiveRadius.applyAsDouble(waypoint);
            if (radius > maxRadius) maxRadius = radius;
            buckets.add(cellKey(cell(waypoint.x()), cell(waypoint.y()), cell(waypoint.z())), i);
        }
        return new WaypointProximityIndex(maxRadius, buckets);
    }

    double maxEffectiveRadius() {
        return maxEffectiveRadius;
    }

    /** Calls {@code action} with each indexed waypoint near the point until it returns false. */
    boolean forEachNearby(double x, double y, double z,
                          double radius, IntPredicate action) {
        int minX = cell(x - radius);
        int minY = cell(y - radius);
        int minZ = cell(z - radius);
        int maxX = cell(x + radius);
        int maxY = cell(y + radius);
        int maxZ = cell(z + radius);

        long cellsX = (long) maxX - minX + 1;
        long cellsY = (long) maxY - minY + 1;
        long cellsZ = (long) maxZ - minZ + 1;
        if (cellsX <= 0 || cellsY <= 0 || cellsZ <= 0
                || cellsX > MAX_PROXIMITY_CELL_VISITS
                || cellsY > MAX_PROXIMITY_CELL_VISITS / cellsX
                || cellsZ > MAX_PROXIMITY_CELL_VISITS / (cellsX * cellsY)) {
            return buckets.forEachValue(action);
        }

        for (int cx = minX; cx <= maxX; cx++) {
            for (int cy = minY; cy <= maxY; cy++) {
                for (int cz = minZ; cz <= maxZ; cz++) {
                    if (!buckets.forEachIn(cellKey(cx, cy, cz), action)) return false;
                }
            }
        }
        return true;
    }

    private static int cell(double value) {
        return Math.floorDiv((int) Math.floor(value), PROXIMITY_CELL_SIZE);
    }

    /**
     * Packs a cell into a long: 24 bits each for x and z cover every representable block
     * coordinate exactly, and 16 bits of y cover +-524,288 blocks. Cells further out on y share
     * keys, which only adds candidates: callers check the real distance.
     */
    private static long cellKey(int x, int y, int z) {
        return ((long) (x & 0xFFFFFF) << 40)
                | ((long) (z & 0xFFFFFF) << 16)
                | (y & 0xFFFFL);
    }

    /** Waypoint indices per cell key, in an open-addressing table so a lookup boxes nothing. */
    private static final class CellBuckets {
        private long[] keys = new long[16];
        private int[][] values = new int[16][];
        private int[] sizes = new int[16];
        private boolean[] used = new boolean[16];
        private int count;

        void add(long key, int value) {
            if ((count + 1) * 4 > keys.length * 3) grow();
            int slot = slotFor(key);
            if (!used[slot]) {
                used[slot] = true;
                keys[slot] = key;
                values[slot] = new int[4];
                count++;
            } else if (sizes[slot] == values[slot].length) {
                values[slot] = Arrays.copyOf(values[slot], sizes[slot] * 2);
            }
            values[slot][sizes[slot]++] = value;
        }

        boolean forEachIn(long key, IntPredicate action) {
            int slot = slotFor(key);
            if (!used[slot]) return true;
            int[] bucket = values[slot];
            for (int i = 0; i < sizes[slot]; i++) {
                if (!action.test(bucket[i])) return false;
            }
            return true;
        }

        boolean forEachValue(IntPredicate action) {
            for (int slot = 0; slot < keys.length; slot++) {
                if (!used[slot]) continue;
                for (int i = 0; i < sizes[slot]; i++) {
                    if (!action.test(values[slot][i])) return false;
                }
            }
            return true;
        }

        private int slotFor(long key) {
            int mask = keys.length - 1;
            int slot = (int) mix(key) & mask;
            while (used[slot] && keys[slot] != key) slot = (slot + 1) & mask;
            return slot;
        }

        private static long mix(long key) {
            long h = key * 0x9E3779B97F4A7C15L;
            return h ^ (h >>> 32);
        }

        private void grow() {
            long[] oldKeys = keys;
            int[][] oldValues = values;
            int[] oldSizes = sizes;
            boolean[] oldUsed = used;
            int capacity = oldKeys.length * 2;
            keys = new long[capacity];
            values = new int[capacity][];
            sizes = new int[capacity];
            used = new boolean[capacity];
            for (int slot = 0; slot < oldKeys.length; slot++) {
                if (!oldUsed[slot]) continue;
                int target = slotFor(oldKeys[slot]);
                used[target] = true;
                keys[target] = oldKeys[slot];
                values[target] = oldValues[slot];
                sizes[target] = oldSizes[slot];
            }
        }
    }
}
