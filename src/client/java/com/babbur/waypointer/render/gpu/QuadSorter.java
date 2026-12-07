package com.babbur.waypointer.render.gpu;

import java.util.Arrays;

final class QuadSorter {

    private static final int INSERTION_MOVES_PER_QUAD = 8;
    private static final int RADIX_MIN_QUADS = 1024;
    private static final int RADIX_BITS = 11;
    private static final int RADIX_SIZE = 1 << RADIX_BITS;
    private static final int RADIX_MASK = RADIX_SIZE - 1;

    /** Reused, since sorting only happens on the render thread. */
    private static final int[] RADIX_COUNTS = new int[3 * RADIX_SIZE];

    private QuadSorter() {}

    /** The length of {@code keys} that lets a mesh of this many quads use the faster sort. */
    static int keyCapacity(int quads) {
        return quads < RADIX_MIN_QUADS ? quads : quads * 2;
    }

    /** Orders quads farthest first, ties by index. {@code keys} is scratch space. */
    static boolean sortBackToFront(float[] centers, int[] order, float[] distances,
                                   long[] keys, int count, boolean reuseOrder,
                                   double cameraX, double cameraY, double cameraZ) {
        for (int i = 0; i < count; i++) {
            distances[i] = (float) squaredDistance(centers, i * 3, cameraX, cameraY, cameraZ);
        }
        if (reuseOrder) {
            if (isOrdered(order, distances, count)) return false;
        }
        if (count >= RADIX_MIN_QUADS && keys.length >= count * 2) {
            radixSort(order, distances, keys, count);
            return true;
        }
        if (reuseOrder) {
            for (int i = 0; i < count; i++) keys[i] = sortKey(distances[order[i]], order[i]);
            if (!insertionSort(keys, count, (long) count * INSERTION_MOVES_PER_QUAD)) {
                Arrays.sort(keys, 0, count);
            }
        } else {
            for (int i = 0; i < count; i++) keys[i] = sortKey(distances[i], i);
            Arrays.sort(keys, 0, count);
        }
        for (int i = 0; i < count; i++) order[i] = (int) keys[i];
        return true;
    }

    /**
     * Sorts by the same key as the other sorts, so the order is the same too: three stable passes
     * over the distance's bits, starting from index order, leave ties by index.
     */
    private static void radixSort(int[] order, float[] distances, long[] keys, int count) {
        int[] counts = RADIX_COUNTS;
        Arrays.fill(counts, 0);
        for (int i = 0; i < count; i++) {
            int bits = ~Float.floatToRawIntBits(distances[i]);
            counts[bits & RADIX_MASK]++;
            counts[RADIX_SIZE + (bits >>> RADIX_BITS & RADIX_MASK)]++;
            counts[2 * RADIX_SIZE + (bits >>> 2 * RADIX_BITS)]++;
        }
        for (int pass = 0; pass < 3; pass++) {
            int next = 0;
            for (int i = pass * RADIX_SIZE, end = i + RADIX_SIZE; i < end; i++) {
                int here = counts[i];
                counts[i] = next;
                next += here;
            }
        }
        for (int i = 0; i < count; i++) {
            long key = sortKey(distances[i], i);
            keys[counts[(int) (key >>> 32) & RADIX_MASK]++] = key;
        }
        for (int i = 0; i < count; i++) {
            long key = keys[i];
            keys[count + counts[RADIX_SIZE + ((int) (key >>> 32 + RADIX_BITS) & RADIX_MASK)]++] = key;
        }
        for (int i = count; i < count * 2; i++) {
            long key = keys[i];
            order[counts[2 * RADIX_SIZE + (int) (key >>> 32 + 2 * RADIX_BITS)]++] = (int) key;
        }
    }

    private static boolean insertionSort(long[] keys, int count, long budget) {
        for (int i = 1; i < count; i++) {
            long key = keys[i];
            int j = i - 1;
            while (j >= 0 && keys[j] > key) {
                keys[j + 1] = keys[j];
                j--;
                budget--;
            }
            keys[j + 1] = key;
            if (budget < 0) return false;
        }
        return true;
    }

    private static long sortKey(float distance, int index) {
        return ((long) ~Float.floatToRawIntBits(distance) << 32) | index;
    }

    private static boolean isOrdered(int[] order, float[] distances, int count) {
        for (int i = 1; i < count; i++) {
            if (sortKey(distances[order[i - 1]], order[i - 1]) > sortKey(distances[order[i]], order[i])) {
                return false;
            }
        }
        return true;
    }

    private static double squaredDistance(float[] centers, int offset,
                                          double cameraX, double cameraY, double cameraZ) {
        double x = centers[offset] - cameraX;
        double y = centers[offset + 1] - cameraY;
        double z = centers[offset + 2] - cameraZ;
        return x * x + y * y + z * z;
    }
}
