package com.babbur.waypointer.codec;

import com.babbur.waypointer.codec.V9Wire.CoordMode;
import com.babbur.waypointer.codec.WaypointCodec.Options;
import com.babbur.waypointer.codec.WaypointCodec.PackingMode;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The native route body: written as wire v9 (and as the V10 general route kind, which shares its
 * layout), read in every version from v1 on.
 */
final class GeneralBody {

    /**
     * Coordinate modes are scored by compressing the body so far plus the candidate group. DEFLATE
     * only looks back 32 KiB, so only that much of a long prefix (plus its header byte) is used.
     */
    private static final int SCORE_WINDOW_BYTES = 32 * 1024;

    private GeneralBody() {}

    record Body(List<WaypointGroup> groups, String label) {}

    // ---------------------------------------------------------------- writing

    /** A wire v9 body: one anonymous coordinate group when that fits, otherwise the general kind. */
    static byte[] encodeV9(List<WaypointGroup> groups, Options opts, PackingMode mode) throws IOException {
        if (shouldUseAnonymousSingleGroup(groups, opts)) {
            return writeAnonymousBody(groups.get(0), opts, mode);
        }
        return writeGeneralBody(groups, opts, Collections.nCopies(groups.size(), mode),
                V9Wire.header(V9Wire.CONTENT_KIND_GENERAL_ROUTE, !opts.label.isEmpty()));
    }

    static byte[] encodeV10GeneralSemantic(List<WaypointGroup> groups, Options opts, PackingMode mode)
            throws IOException {
        int header = opts.label.isEmpty()
                ? V10GeneralRouteCodec.SEMANTIC_HEADER
                : V10GeneralRouteCodec.LABELED_SEMANTIC_HEADER;
        return writeGeneralBody(groups, opts, Collections.nCopies(groups.size(), mode), header);
    }

    static byte[] encodeCompactV9(WaypointGroup group, Options opts) throws IOException {
        return withHeader(V9Wire.CONTENT_KIND_COMPACT_ROUTE, opts, V9CompactCodec.encodePayload(group));
    }

    static byte[] encodeCoordinateV9(WaypointGroup group, Options opts) throws IOException {
        return withHeader(V9Wire.CONTENT_KIND_COORDINATE_ROUTE, opts,
                V9CompactCodec.encodeCoordinatePayload(group));
    }

    private static byte[] withHeader(int contentKind, Options opts, byte[] payload) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buf);
        out.writeByte(V9Wire.header(contentKind, !opts.label.isEmpty()));
        if (!opts.label.isEmpty()) writeLabel(out, opts.label);
        out.write(payload);
        out.flush();
        return buf.toByteArray();
    }

    /**
     * Whether the encoder could have written this body. Deflate output differs between zlib builds
     * (issue #199), and the encoder picks its body kind and coordinate packing by deflated size, so
     * those choices are taken from the body and everything else must match byte for byte.
     */
    static boolean isCanonicalV9Body(byte[] raw, List<WaypointGroup> groups,
                                     List<BodyDebugCapture.GroupBuilder> captured, Options options)
            throws IOException {
        int kind = V9Wire.contentKind(raw[0] & 0xFF);
        if (kind == V9Wire.CONTENT_KIND_COMPACT_ROUTE) {
            return V9CompactCodec.canEncode(groups.get(0), options)
                    && Arrays.equals(raw, encodeCompactV9(groups.get(0), options));
        }
        if (kind == V9Wire.CONTENT_KIND_COORDINATE_ROUTE) {
            return V9CompactCodec.canEncodeCoordinates(groups.get(0), options)
                    && Arrays.equals(raw, encodeCoordinateV9(groups.get(0), options));
        }
        if (kind != V9Wire.CONTENT_KIND_GENERAL_ROUTE) return false;
        List<PackingMode> modes = new ArrayList<>(groups.size());
        for (BodyDebugCapture.GroupBuilder group : captured) modes.add(packingModeFor(group.coordMode));
        return Arrays.equals(raw, writeGeneralBody(groups, options, modes,
                V9Wire.header(V9Wire.CONTENT_KIND_GENERAL_ROUTE, !options.label.isEmpty())));
    }

    private static PackingMode packingModeFor(CoordMode mode) {
        return switch (mode) {
            case VECTOR -> PackingMode.FORCE_VECTOR;
            case ABSOLUTE_VARINT -> PackingMode.FORCE_ABSOLUTE;
            case FIXED_COMPACT -> PackingMode.FORCE_FIXED;
            case FIT_COMPACT -> PackingMode.FORCE_FIT;
            case VECTOR_AXIS_SEPARATED -> PackingMode.FORCE_VECTOR_AXIS_SEPARATED;
            case DELTA_FIT_AXIS_SEPARATED -> PackingMode.FORCE_DELTA_FIT_AXIS_SEPARATED;
            case RANGE_DELTA -> PackingMode.FORCE_RANGE_DELTA;
            case ENTROPY -> throw new IllegalArgumentException("coord mode 7 is reserved before v10");
        };
    }

    private static byte[] writeGeneralBody(List<WaypointGroup> groups, Options opts, List<PackingMode> modes,
                                           int header) throws IOException {
        StringPool pool = buildStringPool(groups, opts);
        boolean allowEntropy = (header & V9Wire.HEADER_VERSION_MASK) == V9Wire.V10;
        BodyBuffer buf = new BodyBuffer();
        DataOutputStream out = new DataOutputStream(buf);
        out.writeByte(header);
        if (!opts.label.isEmpty()) writeLabel(out, opts.label);
        pool.writeTo(out);
        WireIO.writeVarint(out, groups.size());
        for (int i = 0; i < groups.size(); i++) {
            out.flush();
            writeGroup(out, buf, groups.get(i), pool, opts, modes.get(i), allowEntropy);
        }
        out.flush();
        return buf.toByteArray();
    }

    private static boolean shouldUseAnonymousSingleGroup(List<WaypointGroup> groups, Options opts) {
        if (groups.size() != 1) return false;
        if (opts.includeNames || opts.includeColors || opts.includeRadii || opts.includeWaypointFlags) {
            return false;
        }
        WaypointGroup group = groups.get(0);
        if (opts.includeGroupMeta && !group.skipAheadEnabled()) return false;
        for (Waypoint w : group.waypoints()) {
            if (exportedWaypointFlags(w, opts) != 0) return false;
        }
        return true;
    }

    private static byte[] writeAnonymousBody(WaypointGroup group, Options opts, PackingMode mode)
            throws IOException {
        BodyBuffer buf = new BodyBuffer();
        DataOutputStream out = new DataOutputStream(buf);
        out.writeByte(V9Wire.header(V9Wire.CONTENT_KIND_COORDINATE_ROUTE_WITH_META, !opts.label.isEmpty()));
        if (!opts.label.isEmpty()) writeLabel(out, opts.label);
        out.flush();

        // Without group metadata a route imports as a sequence with the default radius.
        boolean sequence = !opts.includeGroupMeta || group.loadMode() == WaypointGroup.LoadMode.SEQUENCE;
        boolean radius = opts.includeGroupMeta && hasCustomDefaultRadius(group);
        int flags = V9Wire.GROUP_FLAG_BODYLESS_WAYPOINTS
                | (sequence ? V9Wire.GROUP_FLAG_LOAD_SEQUENCE : 0)
                | (radius ? V9Wire.GROUP_FLAG_CUSTOM_RADIUS : 0);
        String zoneId = exportedZoneId(group, opts);
        Candidate picked = pick(group.waypoints(), new byte[0], mode, false, buf,
                candidate -> writeAnonymousRecord(zoneId, flags, radius, group, candidate));
        out.write(writeAnonymousRecord(zoneId, flags, radius, group, picked));
        out.flush();
        return buf.toByteArray();
    }

    private static byte[] writeAnonymousRecord(String zoneId, int baseGroupFlags, boolean customRadius,
                                               WaypointGroup group, Candidate picked) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buf);
        writeAnonymousZoneRef(out, zoneId);
        out.writeByte(baseGroupFlags | V9Wire.groupFlagsFor(picked.mode()));
        if (customRadius) out.writeDouble(group.defaultRadius());
        WireIO.writeVarint(out, group.size());
        out.write(picked.bytes());
        out.flush();
        return buf.toByteArray();
    }

    private static void writeGroup(DataOutputStream out, BodyBuffer bodySoFar, WaypointGroup g, StringPool pool,
                                   Options opts, PackingMode mode, boolean allowEntropy) throws IOException {
        byte[] waypointBodies = writeWaypointBodies(g.waypoints(), pool, opts);
        boolean bodyless = waypointBodies.length == 0;

        int baseGroupFlags = bodyless ? V9Wire.GROUP_FLAG_BODYLESS_WAYPOINTS : 0;
        boolean customRadius = false;
        if (opts.includeGroupMeta) {
            if (opts.includeColors && g.gradientMode() == WaypointGroup.GradientMode.AUTO) {
                baseGroupFlags |= V9Wire.GROUP_FLAG_GRAD_AUTO;
            }
            if (g.loadMode() == WaypointGroup.LoadMode.SEQUENCE) baseGroupFlags |= V9Wire.GROUP_FLAG_LOAD_SEQUENCE;
            customRadius = hasCustomDefaultRadius(g);
            if (customRadius) baseGroupFlags |= V9Wire.GROUP_FLAG_CUSTOM_RADIUS;
            if (needsPersistentGroupMetadata(g, opts.includeColors)) {
                baseGroupFlags |= V9Wire.GROUP_FLAG_PERSISTENT_META;
            }
        } else {
            baseGroupFlags |= V9Wire.GROUP_FLAG_LOAD_SEQUENCE;
        }
        int flags = baseGroupFlags;
        boolean radius = customRadius;
        Candidate picked = pick(g.waypoints(), waypointBodies, mode, allowEntropy, bodySoFar,
                candidate -> writeGroupRecord(g, pool, opts, flags, radius, candidate));
        out.write(writeGroupRecord(g, pool, opts, flags, radius, picked));
    }

    private static byte[] writeGroupRecord(WaypointGroup g, StringPool pool, Options opts, int baseGroupFlags,
                                           boolean customRadius, Candidate picked) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buf);
        WireIO.writeVarint(out, pool.index(g.name()));
        writeZoneRef(out, exportedZoneId(g, opts), pool);
        int groupFlags = baseGroupFlags | V9Wire.groupFlagsFor(picked.mode());
        out.writeByte(groupFlags);
        if ((groupFlags & V9Wire.GROUP_FLAG_PERSISTENT_META) != 0) {
            writePersistentGroupMetadata(out, g, opts.includeColors);
        }
        if (customRadius) out.writeDouble(g.defaultRadius());
        WireIO.writeVarint(out, g.size());
        out.write(picked.bytes());
        out.flush();
        return buf.toByteArray();
    }

    private static boolean hasCustomDefaultRadius(WaypointGroup group) {
        return Double.compare(group.defaultRadius(), Waypoint.DEFAULT_REACH_RADIUS) != 0;
    }

    private static boolean needsPersistentGroupMetadata(WaypointGroup group, boolean includeColors) {
        return !group.skipAheadEnabled()
                || includeColors && (group.gradientMode() == WaypointGroup.GradientMode.STATIC
                || group.staticColor() != WaypointCodec.DEFAULT_STATIC_COLOR
                || group.gradientStartColor() != WaypointCodec.DEFAULT_GRADIENT_START_COLOR
                || group.gradientEndColor() != WaypointCodec.DEFAULT_GRADIENT_END_COLOR);
    }

    private static void writePersistentGroupMetadata(DataOutputStream out, WaypointGroup group,
                                                     boolean includeColors) throws IOException {
        WaypointGroup.GradientMode projectedMode = includeColors
                ? group.gradientMode()
                : WaypointGroup.GradientMode.MANUAL;
        int gradientMode = switch (projectedMode) {
            case MANUAL -> 0;
            case AUTO -> 1;
            case STATIC -> 2;
        };
        out.writeByte(gradientMode | (group.skipAheadEnabled() ? V9Wire.GROUP_META_SKIP_AHEAD : 0));
        WireIO.writeRgb(out, includeColors ? group.staticColor() : WaypointCodec.DEFAULT_STATIC_COLOR);
        WireIO.writeRgb(out, includeColors ? group.gradientStartColor() : WaypointCodec.DEFAULT_GRADIENT_START_COLOR);
        WireIO.writeRgb(out, includeColors ? group.gradientEndColor() : WaypointCodec.DEFAULT_GRADIENT_END_COLOR);
    }

    // ---------------------------------------------------------------- coordinate mode choice

    /** One coordinate packing of a group: its mode and the coordinate block followed by the waypoint bodies. */
    private record Candidate(CoordMode mode, byte[] bytes) {}

    @FunctionalInterface
    private interface RecordWriter {
        byte[] write(Candidate candidate) throws IOException;
    }

    /**
     * The forced mode, or with {@link PackingMode#AUTO} the mode whose group record compresses
     * smallest after the body so far (the earliest mode wins a tie).
     */
    private static Candidate pick(List<Waypoint> pts, byte[] waypointBodies, PackingMode mode,
                                  boolean allowEntropy, BodyBuffer bodySoFar, RecordWriter record)
            throws IOException {
        if (mode != PackingMode.AUTO) return candidate(forcedMode(mode, pts), pts, waypointBodies);

        List<Candidate> candidates = new ArrayList<>(9);
        candidates.add(candidate(CoordMode.VECTOR, pts, waypointBodies));
        candidates.add(candidate(CoordMode.ABSOLUTE_VARINT, pts, waypointBodies));
        if (CoordinateBlocks.fitsFixedCompact(pts)) {
            candidates.add(candidate(CoordMode.FIXED_COMPACT, pts, waypointBodies));
        }
        candidates.add(candidate(CoordMode.FIT_COMPACT, pts, waypointBodies));
        candidates.add(candidate(CoordMode.VECTOR_AXIS_SEPARATED, pts, waypointBodies));
        if (CoordinateBlocks.deltaWidthsFit(pts)) {
            candidates.add(candidate(CoordMode.DELTA_FIT_AXIS_SEPARATED, pts, waypointBodies));
            candidates.add(candidate(CoordMode.RANGE_DELTA, pts, waypointBodies));
        }
        if (allowEntropy) {
            candidates.add(entropyCandidate(pts, waypointBodies, false));
            if (pts.size() > 1 && pts.size() <= V10BareEntropyCodec.MAX_QUOTIENT_WAYPOINTS) {
                try {
                    candidates.add(entropyCandidate(pts, waypointBodies, true));
                } catch (IOException overBudget) {
                    // The quotient form gave up on this route; the other modes stand.
                }
            }
        }

        CandidateScorer scorer = new CandidateScorer(bodySoFar.scoringPrefix());
        Candidate best = null;
        int bestScore = Integer.MAX_VALUE;
        for (Candidate candidate : candidates) {
            int score = scorer.score(record.write(candidate));
            if (best == null || score < bestScore) {
                best = candidate;
                bestScore = score;
            }
        }
        return best;
    }

    private static CoordMode forcedMode(PackingMode mode, List<Waypoint> pts) {
        return switch (mode) {
            case FORCE_VECTOR -> CoordMode.VECTOR;
            case FORCE_ABSOLUTE -> CoordMode.ABSOLUTE_VARINT;
            case FORCE_FIXED -> {
                if (!CoordinateBlocks.fitsFixedCompact(pts)) {
                    throw new IllegalArgumentException(
                            "FORCE_FIXED requested but group contains coords outside FIXED_COMPACT bounds");
                }
                yield CoordMode.FIXED_COMPACT;
            }
            case FORCE_FIT -> CoordMode.FIT_COMPACT;
            case FORCE_VECTOR_AXIS_SEPARATED -> CoordMode.VECTOR_AXIS_SEPARATED;
            case FORCE_DELTA_FIT_AXIS_SEPARATED, FORCE_RANGE_DELTA -> {
                if (!CoordinateBlocks.deltaWidthsFit(pts)) {
                    throw new IllegalArgumentException(
                            mode + " requested but a delta needs more than 31 bits");
                }
                yield mode == PackingMode.FORCE_RANGE_DELTA
                        ? CoordMode.RANGE_DELTA : CoordMode.DELTA_FIT_AXIS_SEPARATED;
            }
            case AUTO -> throw new IllegalArgumentException("AUTO is not a forced mode");
        };
    }

    private static Candidate candidate(CoordMode mode, List<Waypoint> pts, byte[] waypointBodies) {
        return new Candidate(mode, concat(CoordinateBlocks.encode(mode, pts), waypointBodies));
    }

    private static Candidate entropyCandidate(List<Waypoint> pts, byte[] waypointBodies, boolean quotient)
            throws IOException {
        return new Candidate(CoordMode.ENTROPY, concat(CoordinateBlocks.encodeEntropy(pts, quotient), waypointBodies));
    }

    private static byte[] concat(byte[] first, byte[] second) {
        if (second.length == 0) return first;
        byte[] out = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, out, first.length, second.length);
        return out;
    }

    /** A body being written, which can hand out its scoring prefix without copying all of itself. */
    private static final class BodyBuffer extends ByteArrayOutputStream {
        /** The header byte and at most the last {@code SCORE_WINDOW_BYTES} bytes after it. */
        byte[] scoringPrefix() {
            if (count <= SCORE_WINDOW_BYTES + 1) return Arrays.copyOf(buf, count);
            byte[] prefix = new byte[SCORE_WINDOW_BYTES + 1];
            prefix[0] = buf[0];
            System.arraycopy(buf, count - SCORE_WINDOW_BYTES, prefix, 1, SCORE_WINDOW_BYTES);
            return prefix;
        }
    }

    // ---------------------------------------------------------------- waypoint bodies

    /** The bodies of every waypoint in order, or no bytes when every body would be empty. */
    private static byte[] writeWaypointBodies(List<Waypoint> pts, StringPool pool, Options opts)
            throws IOException {
        boolean bodyless = true;
        for (Waypoint w : pts) {
            if (waypointFlags(w, pool, opts) != 0) {
                bodyless = false;
                break;
            }
        }
        if (bodyless) return new byte[0];
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buf);
        for (Waypoint w : pts) writeWaypointBody(out, w, pool, opts);
        out.flush();
        return buf.toByteArray();
    }

    private static void writeWaypointBody(DataOutputStream out, Waypoint w, StringPool pool, Options opts)
            throws IOException {
        int wpFlags = waypointFlags(w, pool, opts);
        out.writeByte(wpFlags);
        if ((wpFlags & V9Wire.WP_FLAG_HAS_NAME) != 0) {
            if ((wpFlags & V9Wire.WP_FLAG_NAME_INLINE) != 0) {
                writeUtf8String(out, w.name());
            } else {
                WireIO.writeVarint(out, pool.index(w.name()));
            }
        }
        if ((wpFlags & V9Wire.WP_FLAG_HAS_COLOR) != 0) WireIO.writeRgb(out, w.color() & 0xFFFFFF);
        if ((wpFlags & V9Wire.WP_FLAG_HAS_RADIUS) != 0) out.writeDouble(w.customRadius());
        if ((wpFlags & V9Wire.WP_FLAG_EXTENDED) != 0) WireIO.writeVarint(out, exportedWaypointFlags(w, opts));
        if ((wpFlags & V9Wire.WP_FLAG_HAS_PRECISE) != 0) WireIO.writeVarint(out, packedPreciseOffsets(w));
    }

    private static int waypointFlags(Waypoint w, StringPool pool, Options opts) {
        int wpFlags = 0;
        if (opts.includeNames && w.hasName()) {
            wpFlags |= V9Wire.WP_FLAG_HAS_NAME;
            if (!pool.shouldPoolWaypointName(w.name())) wpFlags |= V9Wire.WP_FLAG_NAME_INLINE;
        }
        if (opts.includeColors && (w.color() & 0xFFFFFF) != (Waypoint.DEFAULT_COLOR & 0xFFFFFF)) {
            wpFlags |= V9Wire.WP_FLAG_HAS_COLOR;
        }
        if (opts.includeRadii && w.customRadius() > 0) wpFlags |= V9Wire.WP_FLAG_HAS_RADIUS;
        if (exportedWaypointFlags(w, opts) != 0) wpFlags |= V9Wire.WP_FLAG_EXTENDED;
        if (shouldExportPrecisePosition(w, opts)) wpFlags |= V9Wire.WP_FLAG_HAS_PRECISE;
        return wpFlags;
    }

    /** The waypoint flag bits a share with these options carries. */
    static int exportedWaypointFlags(Waypoint w, Options opts) {
        int flags = w.flags();
        if (!opts.includeWaypointFlags) {
            int requiredFlags = Waypoint.PERSISTENT_BEHAVIOR_FLAGS;
            if (opts.includeColors) requiredFlags |= Waypoint.FLAG_LOCKED_COLOR;
            flags &= requiredFlags;
            if ((flags & Waypoint.FLAG_SUBWAYPOINT) != 0) {
                flags |= w.flags() & Waypoint.SUBWAYPOINT_STYLE_FLAGS;
            }
        }
        return flags;
    }

    static boolean shouldExportPrecisePosition(Waypoint w, Options opts) {
        if (!w.hasCustomPrecisePosition()) return false;
        if (w.isSubwaypoint()) return true;
        return opts.includeWaypointFlags;
    }

    private static int packedPreciseOffsets(Waypoint w) {
        int ox = Math.floorMod(w.preciseX(), Waypoint.PRECISE_SCALE);
        int oy = Math.floorMod(w.preciseY(), Waypoint.PRECISE_SCALE);
        int oz = Math.floorMod(w.preciseZ(), Waypoint.PRECISE_SCALE);
        return (ox << (V9Wire.PRECISE_OFFSET_BITS * 2)) | (oy << V9Wire.PRECISE_OFFSET_BITS) | oz;
    }

    // ---------------------------------------------------------------- strings, labels, zones

    static void writeLabel(DataOutputStream out, String label) throws IOException {
        byte[] bytes = WireIO.encodeUtf8Strict(label);
        if (bytes.length > V9Wire.MAX_LABEL_BYTES) {
            throw new IOException("label exceeds UTF-8 byte limit: " + bytes.length);
        }
        WireIO.writeVarint(out, bytes.length);
        out.write(bytes);
    }

    static String readLabel(DataInputStream in) throws IOException {
        int len = WireIO.readVarint(in);
        if (len > V9Wire.MAX_LABEL_BYTES) throw new IOException("label length out of range: " + len);
        return WireIO.decodeUtf8Strict(WireIO.readExactly(in, len, "label payload"));
    }

    static void writeUtf8String(DataOutputStream out, String value) throws IOException {
        byte[] bytes = WireIO.encodeUtf8Strict(value);
        if (bytes.length > V9Wire.MAX_WIRE_STRING_BYTES) throw new IOException("string too long: " + bytes.length);
        WireIO.writeVarint(out, bytes.length);
        out.write(bytes);
    }

    static String readUtf8String(DataInputStream in) throws IOException {
        int len = WireIO.readVarint(in);
        if (len > V9Wire.MAX_WIRE_STRING_BYTES) throw new IOException("string too long: " + len);
        return WireIO.decodeUtf8Strict(WireIO.readExactly(in, len, "string"));
    }

    static String exportedZoneId(WaypointGroup group, Options opts) {
        return opts.includeZone ? group.zoneId() : Zone.UNKNOWN.id();
    }

    private static boolean isUnrecordedZone(String zoneId) {
        return zoneId == null || zoneId.isBlank() || Zone.UNKNOWN.id().equals(zoneId);
    }

    private static String zoneOrUnknown(String zoneId) {
        return isUnrecordedZone(zoneId) ? Zone.UNKNOWN.id() : zoneId;
    }

    /** Zone refs: odd values index the zone dictionary, even values the string pool. */
    private static void writeZoneRef(DataOutputStream out, String zoneId, StringPool pool) throws IOException {
        int dictIndex = isUnrecordedZone(zoneId) ? -1 : CodecZoneDictionary.indexOf(zoneId);
        if (dictIndex >= 0) {
            WireIO.writeVarint(out, (dictIndex << 1) | 1);
        } else {
            WireIO.writeVarint(out, pool.index(isUnrecordedZone(zoneId) ? "" : zoneId) << 1);
        }
    }

    private static void writeAnonymousZoneRef(DataOutputStream out, String zoneId) throws IOException {
        int dictIndex = isUnrecordedZone(zoneId) ? -1 : CodecZoneDictionary.indexOf(zoneId);
        if (dictIndex >= 0) {
            WireIO.writeVarint(out, (dictIndex << 1) | 1);
            return;
        }
        WireIO.writeVarint(out, 0);
        writeUtf8String(out, isUnrecordedZone(zoneId) ? "" : zoneId);
    }

    static String resolveZoneRef(int ref, List<String> pool) throws IOException {
        if ((ref & 1) != 0) return dictionaryZone(ref >>> 1);
        return zoneOrUnknown(StringPool.get(pool, ref >>> 1));
    }

    private static String dictionaryZone(int dictIndex) {
        return CodecZoneDictionary.isKnownIndex(dictIndex) ? CodecZoneDictionary.idAt(dictIndex) : Zone.UNKNOWN.id();
    }

    private static String readAnonymousZoneRef(DataInputStream in) throws IOException {
        int ref = WireIO.readVarint(in);
        if ((ref & 1) != 0) return dictionaryZone(ref >>> 1);
        if (ref == 0) return zoneOrUnknown(readUtf8String(in));
        throw new IOException("anonymous zone ref cannot use string pool index: " + ref);
    }

    private static StringPool buildStringPool(List<WaypointGroup> groups, Options opts) {
        StringPool pool = new StringPool();
        Map<String, Integer> waypointNameCounts = new HashMap<>();
        if (opts.includeNames) {
            for (WaypointGroup g : groups) {
                for (Waypoint w : g.waypoints()) {
                    if (w.hasName()) waypointNameCounts.merge(w.name(), 1, Integer::sum);
                }
            }
        }
        pool.intern("");
        for (WaypointGroup g : groups) {
            pool.intern(g.name());
            String zoneId = exportedZoneId(g, opts);
            if (!isUnrecordedZone(zoneId) && CodecZoneDictionary.indexOf(zoneId) < 0) pool.intern(zoneId);
            if (opts.includeNames) {
                for (Waypoint w : g.waypoints()) {
                    if (w.hasName() && waypointNameCounts.getOrDefault(w.name(), 0) > 1) {
                        pool.internWaypointName(w.name());
                    }
                }
            }
        }
        return pool;
    }

    // ---------------------------------------------------------------- reading

    static Body read(byte[] bytes, BodyDebugCapture cap, int expectedVersion) throws IOException {
        return read(bytes, cap, expectedVersion, false);
    }

    /**
     * Reads a native body of {@code expectedVersion}. Wire v1 and v2 use the original group record
     * (string-pool zones, no bodyless flag); {@code allowV10Entropy} admits coord mode 7.
     */
    static Body read(byte[] bytes, BodyDebugCapture cap, int expectedVersion, boolean allowV10Entropy)
            throws IOException {
        TrackedByteStream bais = new TrackedByteStream(bytes);
        DataInputStream in = new DataInputStream(bais);

        int header = in.readUnsignedByte();
        int version = header & V9Wire.HEADER_VERSION_MASK;
        if (version != expectedVersion) {
            throw new IOException("unsupported wire version " + version + " (expected v" + expectedVersion + ")");
        }
        if (cap != null) cap.headerByte = header;
        boolean v9 = expectedVersion == V9Wire.V9;
        boolean originalGroupRecord = expectedVersion <= V9Wire.V2;

        int v9Kind = v9 ? V9Wire.contentKind(header) : -1;
        if (v9 && !V9Wire.isRouteContentKind(v9Kind)) throw new IOException("unsupported v9 content kind " + v9Kind);

        String label = V9Wire.hasLabel(header, expectedVersion)
                ? WaypointCodec.Options.sanitizeLabel(readLabel(in)) : "";
        if (cap != null) cap.label = label;

        if (v9 && (v9Kind == V9Wire.CONTENT_KIND_COMPACT_ROUTE || v9Kind == V9Wire.CONTENT_KIND_COORDINATE_ROUTE)) {
            boolean full = v9Kind == V9Wire.CONTENT_KIND_COMPACT_ROUTE;
            if (cap != null) cap.stringPool = List.of();
            int compactStart = bais.position();
            WaypointGroup group = full ? V9CompactCodec.decodePayload(in) : V9CompactCodec.decodeCoordinatePayload(in);
            requireFullyConsumed(bais);
            if (cap != null) captureCompactGroup(cap, group, bais.position() - compactStart, full);
            return new Body(List.of(group), label);
        }

        boolean anonymousSingleGroup = !originalGroupRecord && (v9
                ? v9Kind == V9Wire.CONTENT_KIND_COORDINATE_ROUTE_WITH_META
                : expectedVersion >= V9Wire.ANONYMOUS_SINGLE_GROUP_MIN_VERSION
                && (header & V9Wire.LEGACY_HEADER_FLAG_ANONYMOUS_SINGLE_GROUP) != 0);
        if (anonymousSingleGroup) {
            if (cap != null) cap.stringPool = List.of();
            WaypointGroup group = readAnonymousGroupRecord(in, bais, cap, expectedVersion);
            requireFullyConsumed(bais);
            return new Body(List.of(group), label);
        }

        List<String> pool = StringPool.readFrom(in);
        if (cap != null) cap.stringPool = pool;
        int groupCount = WireIO.readVarint(in);
        if (groupCount > ShareLimits.MAX_ROUTES) throw new IOException("group count out of range: " + groupCount);
        List<WaypointGroup> groups = new ArrayList<>(Math.min(groupCount, V9Wire.MAX_ARRAYLIST_PRESIZE));
        int totalWaypoints = 0;
        for (int gi = 0; gi < groupCount; gi++) {
            WaypointGroup group = readGroupRecord(in, bais, pool, cap, gi, originalGroupRecord,
                    expectedVersion, allowV10Entropy);
            totalWaypoints += group.size();
            if (totalWaypoints > ShareLimits.MAX_TOTAL_WAYPOINTS) {
                throw new IOException("total waypoint count out of range: " + totalWaypoints);
            }
            groups.add(group);
        }
        requireFullyConsumed(bais);
        return new Body(groups, label);
    }

    private static void captureCompactGroup(BodyDebugCapture cap, WaypointGroup group, int payloadBytes,
                                            boolean fullMetadata) {
        BodyDebugCapture.GroupBuilder gCap = cap.startGroup(0);
        gCap.name = group.name();
        gCap.zoneId = group.zoneId();
        gCap.groupFlagsByte = -1;
        gCap.enabled = true;
        gCap.loadSequence = true;
        gCap.defaultRadius = group.defaultRadius();
        gCap.pointCount = group.size();
        gCap.coordBlockBytes = -1;
        gCap.bodyBlockBytes = payloadBytes;
        for (int index = 0; index < group.size(); index++) {
            Waypoint waypoint = group.get(index);
            gCap.waypoints.add(new DecodeDebug.WaypointDebug(
                    index, waypoint.x(), waypoint.y(), waypoint.z(), 0,
                    fullMetadata && !waypoint.name().isEmpty(), fullMetadata, false, false,
                    waypoint.name(), waypoint.color(), 0.0, 0));
        }
    }

    private static void requireFullyConsumed(TrackedByteStream input) throws IOException {
        if (input.available() != 0) throw new IOException("trailing binary body bytes: " + input.available());
    }

    private static BodyDebugCapture.GroupBuilder captureGroup(BodyDebugCapture cap, int groupIndex, String name,
                                                              String zone, int groupFlags, boolean autoGrad,
                                                              boolean sequence, boolean customRadius,
                                                              CoordMode coordMode, double radius,
                                                              int pointCount) {
        if (cap == null) return null;
        BodyDebugCapture.GroupBuilder gCap = cap.startGroup(groupIndex);
        gCap.name = name;
        gCap.zoneId = zone;
        gCap.groupFlagsByte = groupFlags;
        gCap.enabled = true;
        gCap.gradientAuto = autoGrad;
        gCap.loadSequence = sequence;
        gCap.customRadius = customRadius;
        gCap.coordMode = coordMode;
        gCap.defaultRadius = radius;
        gCap.pointCount = pointCount;
        return gCap;
    }

    private static WaypointGroup readAnonymousGroupRecord(DataInputStream in, TrackedByteStream bais,
                                                          BodyDebugCapture cap, int expectedVersion)
            throws IOException {
        String zone = readAnonymousZoneRef(in);
        int groupFlags = in.readUnsignedByte();
        if (expectedVersion == V9Wire.V9 && (groupFlags & V9Wire.GROUP_FLAG_PERSISTENT_META) != 0) {
            throw new IOException("v9 kind 5 group metadata extension bit is reserved");
        }
        if ((groupFlags & V9Wire.GROUP_FLAG_BODYLESS_WAYPOINTS) == 0) {
            throw new IOException("anonymous coordinate group is missing bodyless flag");
        }
        boolean autoGrad = (groupFlags & V9Wire.GROUP_FLAG_GRAD_AUTO) != 0;
        boolean sequence = (groupFlags & V9Wire.GROUP_FLAG_LOAD_SEQUENCE) != 0;
        boolean customRadius = (groupFlags & V9Wire.GROUP_FLAG_CUSTOM_RADIUS) != 0;
        CoordMode coordMode = V9Wire.coordModeOf(groupFlags, expectedVersion, false);
        double radius = customRadius ? readDefaultRadius(in, expectedVersion) : Waypoint.DEFAULT_REACH_RADIUS;

        WaypointGroup group = WaypointGroup.create("", zone);
        group.setDefaultRadius(radius);
        group.setEnabled(true);
        group.setLoadMode(sequence ? WaypointGroup.LoadMode.SEQUENCE : WaypointGroup.LoadMode.STATIC);
        group.setGradientMode(autoGrad ? WaypointGroup.GradientMode.AUTO : WaypointGroup.GradientMode.MANUAL);

        int pointCount = WireIO.readVarint(in);
        BodyDebugCapture.GroupBuilder gCap = captureGroup(cap, 0, "", zone, groupFlags, autoGrad, sequence,
                customRadius, coordMode, radius, pointCount);
        int coordStart = bais.position();
        int[][] coords = CoordinateBlocks.read(in, pointCount, coordMode, expectedVersion, false);
        if (gCap != null) {
            gCap.coordBlockBytes = bais.position() - coordStart;
            gCap.bodyBlockBytes = 0;
        }
        List<Waypoint> waypoints = new ArrayList<>(pointCount);
        for (int i = 0; i < pointCount; i++) {
            int x = coords[i][0], y = coords[i][1], z = coords[i][2];
            if (gCap != null) {
                gCap.waypoints.add(new DecodeDebug.WaypointDebug(i, x, y, z, 0,
                        false, false, false, false, "", Waypoint.DEFAULT_COLOR, 0.0, 0));
            }
            waypoints.add(Waypoint.at(x, y, z));
        }
        group.addAll(waypoints);
        if (autoGrad) group.setGradientMode(WaypointGroup.GradientMode.AUTO);
        return group;
    }

    private static WaypointGroup readGroupRecord(DataInputStream in, TrackedByteStream bais, List<String> pool,
                                                 BodyDebugCapture cap, int groupIndex, boolean originalGroupRecord,
                                                 int expectedVersion, boolean allowV10Entropy) throws IOException {
        boolean v9 = expectedVersion == V9Wire.V9;
        String encodedName = StringPool.get(pool, WireIO.readVarint(in));
        String name = v9 ? encodedName : WaypointCodec.Options.sanitizeLabel(encodedName);
        if (v9 && !WaypointCodec.isValidRouteDisplayName(name)) {
            throw new IOException("v9 group name is unsafe or too long");
        }
        String zone = originalGroupRecord
                ? StringPool.get(pool, WireIO.readVarint(in))
                : resolveZoneRef(WireIO.readVarint(in), pool);
        int groupFlags = in.readUnsignedByte();
        boolean bodyless = !originalGroupRecord && (groupFlags & V9Wire.GROUP_FLAG_BODYLESS_WAYPOINTS) != 0;
        boolean autoGrad = (groupFlags & V9Wire.GROUP_FLAG_GRAD_AUTO) != 0;
        boolean sequence = (groupFlags & V9Wire.GROUP_FLAG_LOAD_SEQUENCE) != 0;
        boolean customRadius = (groupFlags & V9Wire.GROUP_FLAG_CUSTOM_RADIUS) != 0;
        boolean persistentMeta = v9 && (groupFlags & V9Wire.GROUP_FLAG_PERSISTENT_META) != 0;
        CoordMode coordMode = V9Wire.coordModeOf(groupFlags, expectedVersion, allowV10Entropy);

        WaypointGroup.GradientMode gradientMode = autoGrad
                ? WaypointGroup.GradientMode.AUTO
                : WaypointGroup.GradientMode.MANUAL;
        boolean skipAheadEnabled = true;
        int staticColor = WaypointCodec.DEFAULT_STATIC_COLOR;
        int gradientStartColor = WaypointCodec.DEFAULT_GRADIENT_START_COLOR;
        int gradientEndColor = WaypointCodec.DEFAULT_GRADIENT_END_COLOR;
        if (persistentMeta) {
            int metadataFlags = in.readUnsignedByte();
            if ((metadataFlags & V9Wire.GROUP_META_RESERVED_MASK) != 0) {
                throw new IOException("v9 group metadata reserved bits are set");
            }
            gradientMode = switch (metadataFlags & V9Wire.GROUP_META_GRADIENT_MASK) {
                case 0 -> WaypointGroup.GradientMode.MANUAL;
                case 1 -> WaypointGroup.GradientMode.AUTO;
                case 2 -> WaypointGroup.GradientMode.STATIC;
                default -> throw new IOException("v9 group metadata gradient mode is invalid");
            };
            if (autoGrad != (gradientMode == WaypointGroup.GradientMode.AUTO)) {
                throw new IOException("v9 group metadata disagrees with gradient flag");
            }
            skipAheadEnabled = (metadataFlags & V9Wire.GROUP_META_SKIP_AHEAD) != 0;
            staticColor = WireIO.readRgb(in);
            gradientStartColor = WireIO.readRgb(in);
            gradientEndColor = WireIO.readRgb(in);
        }
        double radius = customRadius ? readDefaultRadius(in, expectedVersion) : Waypoint.DEFAULT_REACH_RADIUS;

        WaypointGroup g = WaypointGroup.create(name, zone);
        g.setDefaultRadius(radius);
        g.setEnabled(true);
        g.setLoadMode(sequence ? WaypointGroup.LoadMode.SEQUENCE : WaypointGroup.LoadMode.STATIC);
        g.setSkipAheadEnabled(skipAheadEnabled);
        g.setStaticColor(staticColor);
        g.setGradientStartColor(gradientStartColor);
        g.setGradientEndColor(gradientEndColor);
        g.setGradientMode(gradientMode);

        int pointCount = WireIO.readVarint(in);
        BodyDebugCapture.GroupBuilder gCap = captureGroup(cap, groupIndex, name, zone, groupFlags, autoGrad,
                sequence, customRadius, coordMode, radius, pointCount);
        int coordStart = bais.position();
        int[][] coords = CoordinateBlocks.read(in, pointCount, coordMode, expectedVersion, allowV10Entropy);
        int coordEnd = bais.position();
        if (gCap != null) gCap.coordBlockBytes = coordEnd - coordStart;

        List<Waypoint> waypoints = new ArrayList<>(pointCount);
        for (int i = 0; i < pointCount; i++) {
            int x = coords[i][0], y = coords[i][1], z = coords[i][2];
            int wpFlags = bodyless ? 0 : in.readUnsignedByte();
            String wname = "";
            if ((wpFlags & V9Wire.WP_FLAG_HAS_NAME) != 0) {
                wname = !originalGroupRecord && (wpFlags & V9Wire.WP_FLAG_NAME_INLINE) != 0
                        ? readUtf8String(in)
                        : StringPool.get(pool, WireIO.readVarint(in));
                if (!v9) {
                    wname = WaypointCodec.Options.sanitizeLabel(wname);
                } else if (!WaypointCodec.isValidRouteDisplayName(wname)) {
                    throw new IOException("v9 waypoint name is unsafe or too long");
                }
            }
            int color = (wpFlags & V9Wire.WP_FLAG_HAS_COLOR) != 0 ? WireIO.readRgb(in) : Waypoint.DEFAULT_COLOR;
            double radiusW = (wpFlags & V9Wire.WP_FLAG_HAS_RADIUS) != 0 ? readCustomRadius(in, expectedVersion) : 0.0;
            int wFlags = (wpFlags & V9Wire.WP_FLAG_EXTENDED) != 0 ? WireIO.readUnsignedVarint32(in) : 0;
            boolean hasPrecise = expectedVersion >= V9Wire.PRECISE_WAYPOINT_MIN_VERSION
                    && (wpFlags & V9Wire.WP_FLAG_HAS_PRECISE) != 0;
            int preciseOffsets = hasPrecise ? WireIO.readVarint(in) : 0;
            Waypoint waypoint = new Waypoint(x, y, z, wname, color, wFlags, radiusW);
            if (hasPrecise) waypoint = applyPreciseOffsets(waypoint, preciseOffsets);
            if (gCap != null) {
                gCap.waypoints.add(new DecodeDebug.WaypointDebug(
                        i, x, y, z, wpFlags,
                        (wpFlags & V9Wire.WP_FLAG_HAS_NAME) != 0,
                        (wpFlags & V9Wire.WP_FLAG_HAS_COLOR) != 0,
                        (wpFlags & V9Wire.WP_FLAG_HAS_RADIUS) != 0,
                        (wpFlags & V9Wire.WP_FLAG_EXTENDED) != 0,
                        wname, color, radiusW, wFlags));
            }
            waypoints.add(waypoint);
        }
        g.addAll(waypoints);
        if (gCap != null) gCap.bodyBlockBytes = bais.position() - coordEnd;
        if (gradientMode != WaypointGroup.GradientMode.MANUAL) g.setGradientMode(gradientMode);
        return g;
    }

    private static double readDefaultRadius(DataInputStream in, int wireVersion) throws IOException {
        if (wireVersion != V9Wire.V9) {
            return Waypoint.normalizeDefaultRadius(WireIO.readVarint(in) / V9Wire.LEGACY_RADIUS_SCALE);
        }
        double radius = in.readDouble();
        if (Double.compare(radius, Waypoint.normalizeDefaultRadius(radius)) != 0) {
            throw new IOException("v9 default radius is non-finite or outside the supported range");
        }
        return radius;
    }

    private static double readCustomRadius(DataInputStream in, int wireVersion) throws IOException {
        if (wireVersion != V9Wire.V9) {
            return Waypoint.normalizeCustomRadius(WireIO.readVarint(in) / V9Wire.LEGACY_RADIUS_SCALE);
        }
        double radius = in.readDouble();
        if (Double.compare(radius, Waypoint.normalizeCustomRadius(radius)) != 0 || radius == 0.0) {
            throw new IOException("v9 custom radius is non-finite or outside the supported range");
        }
        return radius;
    }

    private static Waypoint applyPreciseOffsets(Waypoint base, int packedOffsets) throws IOException {
        if ((packedOffsets & ~V9Wire.PRECISE_OFFSET_PACKED_MASK) != 0) {
            throw new IOException("precise waypoint offsets out of range: " + packedOffsets);
        }
        int ox = (packedOffsets >> (V9Wire.PRECISE_OFFSET_BITS * 2)) & V9Wire.PRECISE_OFFSET_MASK;
        int oy = (packedOffsets >> V9Wire.PRECISE_OFFSET_BITS) & V9Wire.PRECISE_OFFSET_MASK;
        int oz = packedOffsets & V9Wire.PRECISE_OFFSET_MASK;
        return base.withPreciseSixteenths(
                base.x() * Waypoint.PRECISE_SCALE + ox,
                base.y() * Waypoint.PRECISE_SCALE + oy,
                base.z() * Waypoint.PRECISE_SCALE + oz);
    }

    // ---------------------------------------------------------------- V10 general kind

    static boolean isV10GeneralHeader(int header) {
        return (header & V9Wire.HEADER_VERSION_MASK) == V9Wire.V10
                && V10GeneralRouteCodec.isGeneralKind(V9Wire.contentKind(header));
    }

    /** The V10 general kind is a v9 general body under another header; this is that v9 header. */
    static int v9ShapeHeaderForV10General(int header) {
        boolean labeled = V9Wire.contentKind(header) == V10GeneralRouteCodec.LABELED_CONTENT_KIND;
        return V9Wire.V9 | (labeled ? V9Wire.HEADER_FLAG_LABEL : 0);
    }

    static byte[] v9ShapeOfV10General(byte[] semantic) throws IOException {
        if (semantic == null || semantic.length == 0) throw new IOException("empty v10 general semantic body");
        int header = semantic[0] & 0xFF;
        if (!isV10GeneralHeader(header)) throw new IOException("v10 general semantic header mismatch");
        byte[] v9Shape = semantic.clone();
        v9Shape[0] = (byte) v9ShapeHeaderForV10General(header);
        return v9Shape;
    }

    static WaypointCodec.Decoded decodeV10GeneralSemantic(byte[] semantic) throws IOException {
        Body body = read(v9ShapeOfV10General(semantic), null, V9Wire.V9, true);
        return new WaypointCodec.Decoded(body.groups(), body.label());
    }

    private static final class TrackedByteStream extends ByteArrayInputStream {
        TrackedByteStream(byte[] buf) { super(buf); }
        int position() { return pos; }
    }
}
