package com.babbur.waypointer.render.gpu;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

final class DrawSchedule {
    static final int EXACT_NEAREST_PRIMITIVES = 96;

    private static final double BAND_RATIO = 2.0;
    private static final double MIN_BAND_FLOOR = 0.25;

    private static final Comparator<Cursor<?>> FAR_TO_NEAR =
            Comparator.comparingDouble((Cursor<?> cursor) -> cursor.distance()).reversed()
                    .thenComparingInt(cursor -> cursor.tieOrder);
    private static final Comparator<Cursor<?>> BAND_ORDER =
            Comparator.comparingInt((Cursor<?> cursor) -> cursor.stream.bandOrder())
                    .thenComparingInt(cursor -> cursor.tieOrder);

    interface Stream {
        int primitiveCount();

        double primitiveDistance(int index);

        int bandOrder();
    }

    @FunctionalInterface
    interface BatchConsumer<S extends Stream> {
        void draw(S stream, int start, int end);
    }

    private DrawSchedule() {}

    static <S extends Stream> void plan(List<S> streams, BatchConsumer<S> out) {
        new Planner<S>().plan(streams, out);
    }

    /** Plans a frame's draws; kept across frames, it reuses its queue, cursors and scratch array. */
    static final class Planner<S extends Stream> {
        private final PriorityQueue<Cursor<S>> queue = new PriorityQueue<Cursor<S>>(11, FAR_TO_NEAR);
        private final List<Cursor<S>> band = new ArrayList<>();
        private final List<Cursor<S>> cursors = new ArrayList<>();
        private double[] distances = new double[0];

        void plan(List<S> streams, BatchConsumer<S> out) {
            queue.clear();
            band.clear();
            int total = nearestTotal(streams, EXACT_NEAREST_PRIMITIVES);
            double exactLimit = Double.POSITIVE_INFINITY;
            if (total > EXACT_NEAREST_PRIMITIVES) {
                if (distances.length < total) distances = new double[total];
                exactLimit = exactLimit(streams, EXACT_NEAREST_PRIMITIVES, distances, total);
            }
            int used = 0;
            try {
                for (S stream : streams) {
                    if (stream.primitiveCount() <= 0) continue;
                    if (used == cursors.size()) cursors.add(new Cursor<>());
                    Cursor<S> cursor = cursors.get(used);
                    cursor.stream = stream;
                    cursor.tieOrder = used++;
                    cursor.index = 0;
                    queue.add(cursor);
                }
                drain(exactLimit, out);
            } finally {
                queue.clear();
                band.clear();
                for (int i = 0; i < used; i++) cursors.get(i).stream = null;
            }
        }

        private void drain(double exactLimit, BatchConsumer<S> out) {
            while (!queue.isEmpty()) {
                double head = queue.peek().distance();
                if (head > exactLimit) {
                    double floor = bandFloor(head, exactLimit);
                    while (!queue.isEmpty() && queue.peek().distance() >= floor) band.add(queue.remove());
                    band.sort(BAND_ORDER);
                    for (Cursor<S> cursor : band) {
                        int end = batchEnd(cursor.stream, cursor.index, floor);
                        out.draw(cursor.stream, cursor.index, end);
                        cursor.index = end;
                        if (end < cursor.stream.primitiveCount()) queue.add(cursor);
                    }
                    band.clear();
                    continue;
                }
                Cursor<S> cursor = queue.remove();
                double bound = queue.isEmpty() ? Double.NEGATIVE_INFINITY : queue.peek().distance();
                // At least its head, so a distance that compares with nothing (NaN) still drains.
                int end = Math.max(cursor.index + 1, batchEnd(cursor.stream, cursor.index, bound));
                out.draw(cursor.stream, cursor.index, end);
                cursor.index = end;
                if (end < cursor.stream.primitiveCount()) queue.add(cursor);
            }
        }
    }

    static double exactLimit(List<? extends Stream> streams, int nearest) {
        int total = nearestTotal(streams, nearest);
        if (total <= nearest) return Double.POSITIVE_INFINITY;
        return exactLimit(streams, nearest, new double[total], total);
    }

    private static int nearestTotal(List<? extends Stream> streams, int nearest) {
        int total = 0;
        for (Stream stream : streams) total += Math.min(nearest, stream.primitiveCount());
        return total;
    }

    /** {@code distances} holds at least {@code total} values; only that many are used. */
    private static double exactLimit(List<? extends Stream> streams, int nearest, double[] distances, int total) {
        int next = 0;
        for (Stream stream : streams) {
            int count = stream.primitiveCount();
            for (int index = Math.max(0, count - nearest); index < count; index++) {
                distances[next++] = stream.primitiveDistance(index);
            }
        }
        Arrays.sort(distances, 0, total);
        return distances[nearest - 1];
    }

    static double bandFloor(double distance, double exactLimit) {
        // Doubling never reaches an infinite distance (a vertex whose position overflowed).
        if (distance == Double.POSITIVE_INFINITY) return distance;
        double floor = Math.min(Math.max(exactLimit, MIN_BAND_FLOOR), distance);
        while (floor * BAND_RATIO <= distance) floor *= BAND_RATIO;
        return floor;
    }

    private static int batchEnd(Stream stream, int start, double bound) {
        int count = stream.primitiveCount();
        if (bound == Double.NEGATIVE_INFINITY) return count;
        int end = start;
        while (end < count && stream.primitiveDistance(end) >= bound) end++;
        return end;
    }

    private static final class Cursor<S extends Stream> {
        S stream;
        int tieOrder;
        int index;

        double distance() {
            return stream.primitiveDistance(index);
        }
    }
}
