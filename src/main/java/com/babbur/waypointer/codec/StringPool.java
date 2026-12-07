package com.babbur.waypointer.codec;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The string table at the start of a native general body: route names, zones, shared names. */
final class StringPool {
    private final Map<String, Integer> indexes = new HashMap<>();
    private final List<String> strings = new ArrayList<>();
    private final Set<String> pooledWaypointNames = new HashSet<>();

    int intern(String s) {
        String key = s == null ? "" : s;
        Integer existing = indexes.get(key);
        if (existing != null) return existing;
        int index = strings.size();
        indexes.put(key, index);
        strings.add(key);
        return index;
    }

    /** The index of a string added earlier; asking for any other string is a programming error. */
    int index(String s) {
        Integer index = indexes.get(s == null ? "" : s);
        if (index == null) throw new IllegalStateException("string was never added to the pool");
        return index;
    }

    void internWaypointName(String s) {
        String key = s == null ? "" : s;
        if (key.isEmpty()) return;
        pooledWaypointNames.add(key);
        intern(key);
    }

    boolean shouldPoolWaypointName(String s) {
        return pooledWaypointNames.contains(s == null ? "" : s);
    }

    void writeTo(DataOutputStream out) throws IOException {
        WireIO.writeVarint(out, strings.size());
        for (String s : strings) GeneralBody.writeUtf8String(out, s);
    }

    static List<String> readFrom(DataInputStream in) throws IOException {
        int count = WireIO.readVarint(in);
        if (count > V9Wire.MAX_STRING_POOL_ENTRIES) throw new IOException("string pool too large: " + count);
        List<String> out = new ArrayList<>(Math.min(count, V9Wire.MAX_ARRAYLIST_PRESIZE));
        for (int i = 0; i < count; i++) out.add(GeneralBody.readUtf8String(in));
        return out;
    }

    static String get(List<String> pool, int index) throws IOException {
        if (index < 0 || index >= pool.size()) throw new IOException("string pool OOB: " + index);
        return pool.get(index);
    }
}
