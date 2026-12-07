package com.babbur.waypointer.codec;

import com.babbur.waypointer.codec.V9Wire.CoordMode;
import com.babbur.waypointer.core.WaypointGroup;

import java.util.ArrayList;
import java.util.List;

/** What the native body reader saw, field by field, for {@code /wp debug}. */
final class BodyDebugCapture {
    int headerByte;
    String label = "";
    List<String> stringPool;
    final List<GroupBuilder> groups = new ArrayList<>();

    GroupBuilder startGroup(int index) {
        GroupBuilder g = new GroupBuilder();
        g.index = index;
        groups.add(g);
        return g;
    }

    DecodeDebug build(String rawInput, String payload, String textEncoding, byte[] compressed,
                      byte[] raw, List<WaypointGroup> decoded, long nanos) {
        double ratio = raw.length == 0 ? 0.0 : (double) rawInput.length() / raw.length;
        List<DecodeDebug.GroupDebug> built = new ArrayList<>(groups.size());
        for (GroupBuilder b : groups) built.add(b.build());
        int version = headerByte & V9Wire.HEADER_VERSION_MASK;
        boolean v9 = version == V9Wire.V9;
        int contentKind = v9 ? V9Wire.contentKind(headerByte) : -1;
        boolean includesNames = v9
                ? contentKind == V9Wire.CONTENT_KIND_COMPACT_ROUTE || anyWaypointNamed()
                : (headerByte & V9Wire.LEGACY_HEADER_FLAG_NAMES) != 0;
        boolean coordinateOnly = v9
                ? contentKind == V9Wire.CONTENT_KIND_COORDINATE_ROUTE
                        || contentKind == V9Wire.CONTENT_KIND_COORDINATE_ROUTE_WITH_META
                : (headerByte & V9Wire.LEGACY_HEADER_FLAG_ANONYMOUS_SINGLE_GROUP) != 0;
        return new DecodeDebug(
                rawInput, rawInput.length(), WaypointCodec.MAGIC, payload.length(), textEncoding,
                compressed.length, raw.length, ratio, headerByte, version, includesNames,
                V9Wire.hasLabel(headerByte, version), coordinateOnly,
                (headerByte & DecodeDebug.HEADER_BIT_7) != 0,
                label, List.copyOf(stringPool == null ? List.of() : stringPool),
                List.copyOf(built), decoded, nanos);
    }

    private boolean anyWaypointNamed() {
        for (GroupBuilder group : groups) {
            for (DecodeDebug.WaypointDebug waypoint : group.waypoints) {
                if (waypoint.hasName()) return true;
            }
        }
        return false;
    }

    static final class GroupBuilder {
        int index;
        String name;
        String zoneId;
        int groupFlagsByte;
        boolean enabled;
        boolean gradientAuto;
        boolean loadSequence;
        boolean customRadius;
        CoordMode coordMode;
        double defaultRadius;
        int currentIndex;
        int pointCount;
        int coordBlockBytes;
        int bodyBlockBytes;
        final List<DecodeDebug.WaypointDebug> waypoints = new ArrayList<>();

        DecodeDebug.GroupDebug build() {
            return new DecodeDebug.GroupDebug(
                    index, name, zoneId, groupFlagsByte,
                    enabled, gradientAuto, loadSequence, customRadius,
                    coordMode == null ? "COMPACT_V9_RANGE" : coordMode.name(),
                    coordMode == null ? -1 : coordMode.wireValue,
                    defaultRadius, currentIndex, pointCount,
                    coordBlockBytes, bodyBlockBytes,
                    List.copyOf(waypoints));
        }
    }
}
