package com.babbur.waypointer.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

public record WaypointStyle(Map<String, String> values) {
    public static final WaypointStyle EMPTY = new WaypointStyle(Map.of());

    public static final String PAINT_KEY = "waypointPaint";
    private static final int MAX_KEY_LENGTH = 80;
    private static final int MAX_VALUE_LENGTH = 128;
    private static final int MAX_PAINT_LENGTH = 2048;
    private static final int MAX_PROPERTIES = 128;

    /**
     * Properties iterate in key order, so equal styles always serialise identically. V11 codes
     * carry styles in iteration order; decoders accept any order, and 1.15.0 receivers, which
     * compare against their own per-launch hash order, match a fixed order as often as they
     * matched the old per-launch one.
     */
    public WaypointStyle {
        Map<String, String> clean = new LinkedHashMap<>();
        if (values != null) values.forEach((key, value) -> {
            int limit = PAINT_KEY.equals(key) ? MAX_PAINT_LENGTH : MAX_VALUE_LENGTH;
            if (key != null && value != null && key.length() <= MAX_KEY_LENGTH && value.length() <= limit
                    && clean.size() < MAX_PROPERTIES) clean.put(key, value);
        });
        values = Collections.unmodifiableSortedMap(new TreeMap<>(clean));
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    public WaypointStyle with(String property, Object value) {
        if (value == null) return without(property);
        Map<String, String> next = new LinkedHashMap<>(values);
        next.put(property, String.valueOf(value));
        return new WaypointStyle(next);
    }

    public WaypointStyle without(String property) {
        if (!values.containsKey(property)) return this;
        Map<String, String> next = new LinkedHashMap<>(values);
        next.remove(property);
        return next.isEmpty() ? EMPTY : new WaypointStyle(next);
    }
}
