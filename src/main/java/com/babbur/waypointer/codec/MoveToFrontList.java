package com.babbur.waypointer.codec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A move-to-front list with logarithmic rank lookups. Every element carries the time it was last
 * moved to the front; its rank is the number of elements moved later, counted in a Fenwick tree
 * over those times. Behaves exactly like an {@code ArrayList} with {@code indexOf},
 * {@code remove} and {@code addFirst}, which the V11 wire format was defined with.
 */
final class MoveToFrontList<T> {
    private final Map<T, Integer> stampOf = new HashMap<>();
    private final List<T> itemAt = new ArrayList<>();
    private int[] tree = new int[16];
    private int size;

    /** Starts with {@code front} in order, index 0 at the front. */
    MoveToFrontList(List<T> front) {
        for (int i = front.size() - 1; i >= 0; i--) pushFront(front.get(i));
    }

    int size() {
        return size;
    }

    boolean contains(T item) {
        return stampOf.containsKey(item);
    }

    /** The item's distance from the front, or -1 when it is not in the list. */
    int indexOf(T item) {
        Integer stamp = stampOf.get(item);
        return stamp == null ? -1 : size - prefixCount(stamp + 1);
    }

    /** Moves the item at {@code rank} to the front and returns it. */
    T moveToFront(int rank) {
        if (rank < 0 || rank >= size) throw new IndexOutOfBoundsException(rank);
        int stamp = stampWithCount(size - rank);
        T item = itemAt.get(stamp);
        remove(item, stamp);
        pushFront(item);
        return item;
    }

    /** Adds an item that is not in the list at the front. */
    void pushFront(T item) {
        if (stampOf.containsKey(item)) throw new IllegalArgumentException("already in the list");
        int stamp = itemAt.size();
        itemAt.add(item);
        stampOf.put(item, stamp);
        if (stamp + 1 >= tree.length) grow();
        add(stamp, 1);
        size++;
    }

    private void remove(T item, int stamp) {
        stampOf.remove(item);
        itemAt.set(stamp, null);
        add(stamp, -1);
        size--;
    }

    private void grow() {
        int[] counts = new int[tree.length * 2];
        for (int stamp = 0; stamp < itemAt.size() - 1; stamp++) {
            if (itemAt.get(stamp) != null) counts[stamp + 1] = 1;
        }
        // Linear Fenwick build over the occupied stamps.
        for (int i = 1; i < counts.length; i++) {
            int parent = i + (i & -i);
            if (parent < counts.length) counts[parent] += counts[i];
        }
        tree = counts;
    }

    private void add(int stamp, int delta) {
        for (int i = stamp + 1; i < tree.length; i += i & -i) tree[i] += delta;
    }

    /** Elements with a stamp below {@code end}. */
    private int prefixCount(int end) {
        int count = 0;
        for (int i = end; i > 0; i -= i & -i) count += tree[i];
        return count;
    }

    /** The stamp of the {@code count}-th element in stamp order (1-based). */
    private int stampWithCount(int count) {
        int position = 0;
        int remaining = count;
        for (int step = Integer.highestOneBit(tree.length - 1); step > 0; step >>= 1) {
            int next = position + step;
            if (next < tree.length && tree[next] < remaining) {
                position = next;
                remaining -= tree[next];
            }
        }
        return position;
    }

    @Override
    public String toString() {
        Object[] order = new Object[size];
        for (int rank = 0; rank < size; rank++) order[rank] = itemAt.get(stampWithCount(size - rank));
        return Arrays.toString(order);
    }
}
