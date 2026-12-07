package com.babbur.waypointer.codec;

import com.babbur.waypointer.core.Waypoint;

/**
 * Layout constants of the native {@code WP:} body shared by wire v1-v9 and the V10 general route
 * kind: the header byte, group and waypoint flag bits, and the coordinate modes.
 */
final class V9Wire {

    static final int V1 = 1;
    static final int V2 = 2;
    static final int V3 = 3;
    static final int V4 = 4;
    static final int V5 = 5;
    static final int V6 = 6;
    static final int V7 = 7;
    static final int V8 = 8;
    /** The newest wire version this body layout is written in. */
    static final int V9 = 9;
    static final int V10 = 10;

    static final int HEADER_VERSION_MASK = 0x0F;

    /** v1-v8 header bit: the body carries waypoint names. */
    static final int LEGACY_HEADER_FLAG_NAMES = 1 << 4;
    /** v1-v8 header bit: a label follows the header. */
    static final int LEGACY_HEADER_FLAG_LABEL = 1 << 5;
    /** v6-v8 header bit: one anonymous, coordinate-only group follows. */
    static final int LEGACY_HEADER_FLAG_ANONYMOUS_SINGLE_GROUP = 1 << 6;

    static final int CONTENT_KIND_GENERAL_ROUTE = 0;
    static final int CONTENT_KIND_COMPACT_ROUTE = 1;
    static final int CONTENT_KIND_COORDINATE_ROUTE = 2;
    static final int CONTENT_KIND_CONFIG = 3;
    static final int CONTENT_KIND_DUNGEON_ROUTE = 4;
    static final int CONTENT_KIND_COORDINATE_ROUTE_WITH_META = 5;
    private static final int CONTENT_KIND_SHIFT = 4;
    private static final int CONTENT_KIND_MAX = 0b111;
    private static final int CONTENT_KIND_MASK = CONTENT_KIND_MAX << CONTENT_KIND_SHIFT;
    /** v9 header bit: a label follows the header. */
    static final int HEADER_FLAG_LABEL = 1 << 7;

    static final int ANONYMOUS_SINGLE_GROUP_MIN_VERSION = V6;
    static final int EXTENDED_COORD_MODES_MIN_VERSION = V5;
    static final int RANGE_DELTA_MIN_VERSION = V6;
    static final int PRECISE_WAYPOINT_MIN_VERSION = V7;

    static final int MAX_LABEL_BYTES = 256;

    static final int GROUP_FLAG_BODYLESS_WAYPOINTS = 1;
    static final int GROUP_FLAG_GRAD_AUTO = 1 << 1;
    static final int GROUP_FLAG_LOAD_SEQUENCE = 1 << 2;
    static final int GROUP_FLAG_CUSTOM_RADIUS = 1 << 3;
    static final int GROUP_FLAG_COORD_MODE_SHIFT = 4;
    static final int GROUP_FLAG_COORD_MODE_MASK = 0b11 << GROUP_FLAG_COORD_MODE_SHIFT;
    static final int GROUP_FLAG_COORD_MODE_EXTENDED = 1 << 6;
    static final int GROUP_FLAG_PERSISTENT_META = 1 << 7;
    static final int GROUP_META_GRADIENT_MASK = 0b11;
    static final int GROUP_META_SKIP_AHEAD = 1 << 2;
    static final int GROUP_META_RESERVED_MASK = 0xF8;

    static final int WP_FLAG_HAS_NAME = 1;
    static final int WP_FLAG_HAS_COLOR = 1 << 1;
    static final int WP_FLAG_HAS_RADIUS = 1 << 2;
    static final int WP_FLAG_EXTENDED = 1 << 3;
    static final int WP_FLAG_NAME_INLINE = 1 << 4;
    static final int WP_FLAG_HAS_PRECISE = 1 << 5;
    static final int PRECISE_OFFSET_BITS = 4;
    static final int PRECISE_OFFSET_MASK = (1 << PRECISE_OFFSET_BITS) - 1;
    static final int PRECISE_OFFSET_PACKED_MASK = (1 << (PRECISE_OFFSET_BITS * 3)) - 1;

    /** Wire v1-v8 store radii as tenths of a block in a varint; v9 stores the double. */
    static final double LEGACY_RADIUS_SCALE = 10.0;

    static final int MAX_WIRE_STRING_BYTES = 1 << 20;
    static final int MAX_STRING_POOL_ENTRIES = 1 << 16;
    static final int MAX_ARRAYLIST_PRESIZE = 1024;
    static final int MAX_INFLATED_BYTES = 16 << 20;

    static final int MIN_BLOCK_COORDINATE = Math.floorDiv(Integer.MIN_VALUE, Waypoint.PRECISE_SCALE);
    static final int MAX_BLOCK_COORDINATE = Math.floorDiv(Integer.MAX_VALUE, Waypoint.PRECISE_SCALE);

    private V9Wire() {}

    enum CoordMode {
        VECTOR(0),
        ABSOLUTE_VARINT(1),
        FIXED_COMPACT(2),
        FIT_COMPACT(3),
        VECTOR_AXIS_SEPARATED(4),
        DELTA_FIT_AXIS_SEPARATED(5),
        RANGE_DELTA(6),
        /** V10 general routes only: the coordinates are a V10 Rice or quotient body. */
        ENTROPY(7);

        final int wireValue;

        CoordMode(int wireValue) { this.wireValue = wireValue; }

        static CoordMode fromWire(int v) {
            for (CoordMode m : values()) if (m.wireValue == v) return m;
            throw new IllegalArgumentException("unknown coord mode wire value: " + v);
        }
    }

    static int contentKind(int header) {
        return (header & CONTENT_KIND_MASK) >>> CONTENT_KIND_SHIFT;
    }

    static boolean isRouteContentKind(int contentKind) {
        return contentKind == CONTENT_KIND_GENERAL_ROUTE
                || contentKind == CONTENT_KIND_COMPACT_ROUTE
                || contentKind == CONTENT_KIND_COORDINATE_ROUTE
                || contentKind == CONTENT_KIND_COORDINATE_ROUTE_WITH_META;
    }

    static int header(int contentKind, boolean labeled) {
        if (contentKind < 0 || contentKind > CONTENT_KIND_MAX) {
            throw new IllegalArgumentException("v9 content kind out of range: " + contentKind);
        }
        return V9 | (contentKind << CONTENT_KIND_SHIFT) | (labeled ? HEADER_FLAG_LABEL : 0);
    }

    static boolean hasLabel(int header, int version) {
        return version == V9
                ? (header & HEADER_FLAG_LABEL) != 0
                : (header & LEGACY_HEADER_FLAG_LABEL) != 0;
    }

    static int groupFlagsFor(CoordMode mode) {
        int wire = mode.wireValue;
        return ((wire & 0b11) << GROUP_FLAG_COORD_MODE_SHIFT)
                | ((wire & 0b100) != 0 ? GROUP_FLAG_COORD_MODE_EXTENDED : 0);
    }

    static CoordMode coordModeOf(int groupFlags, int version, boolean allowV10Entropy) {
        int wire = (groupFlags & GROUP_FLAG_COORD_MODE_MASK) >>> GROUP_FLAG_COORD_MODE_SHIFT;
        if (version >= EXTENDED_COORD_MODES_MIN_VERSION && (groupFlags & GROUP_FLAG_COORD_MODE_EXTENDED) != 0) {
            wire |= 0b100;
        }
        if (version <= V1 && wire > CoordMode.FIXED_COMPACT.wireValue) {
            throw new IllegalArgumentException("coord mode " + wire + " is not available in v1");
        }
        if (version < RANGE_DELTA_MIN_VERSION && wire > CoordMode.DELTA_FIT_AXIS_SEPARATED.wireValue) {
            throw new IllegalArgumentException("coord mode " + wire + " is not available before v6");
        }
        if (wire == CoordMode.ENTROPY.wireValue && !allowV10Entropy) {
            throw new IllegalArgumentException("coord mode 7 is reserved before v10");
        }
        return CoordMode.fromWire(wire);
    }
}
