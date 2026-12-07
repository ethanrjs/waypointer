package com.babbur.waypointer.codec;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Decodes a {@code WP:} code field by field for the {@code /wp debug} inspector. */
final class ShareDebugDecoder {

    private ShareDebugDecoder() {}

    static DecodeDebug decode(String text) {
        if (text == null) throw new IllegalArgumentException("null payload");
        long t0 = System.nanoTime();
        String trimmed = text.trim();
        if (!trimmed.startsWith(WaypointCodec.MAGIC)) {
            throw new UnrecognizedShareException("not a Waypointer export (expected " + WaypointCodec.MAGIC + " prefix)");
        }
        String payload = trimmed.substring(WaypointCodec.MAGIC.length());
        if (V11Codec.isPayload(trimmed)) {
            try {
                return decodeV11(trimmed, payload, t0, V10Transport.probe(payload, V11Codec.WIRE_VERSION));
            } catch (IOException | IllegalArgumentException failure) {
                throw new DamagedShareException("codec debug decode failed: v11=" + failure.getMessage(), failure);
            }
        }
        Exception v10Failure = null;
        boolean committedV10 = false;
        if (V10Transport.looksLikeV10(payload)) {
            try {
                V10Transport.CheckedFrame frame = V10Transport.probe(payload);
                try {
                    return decodeV10(text, payload, t0, frame);
                } catch (IOException | IllegalArgumentException bodyFailure) {
                    committedV10 = true;
                    v10Failure = bodyFailure;
                }
            } catch (IOException | IllegalArgumentException failure) {
                v10Failure = failure;
            }
        }
        StringBuilder failures = new StringBuilder();
        if (v10Failure != null) failures.append("v10=").append(v10Failure.getMessage()).append("; ");
        Exception lastFailure;
        try {
            byte[] compressed = WaypointCodec.decodeCanonicalV9Text(payload);
            return build(text, payload, t0, V9Wire.V9, compressed,
                    Compression.verifyAndStripCrc32(WaypointCodec.inflateV9(compressed)));
        } catch (InflatedPayloadLimitException limit) {
            throw new DamagedShareException("codec debug decode failed: " + limit.getMessage(), limit);
        } catch (IOException | IllegalArgumentException v9Failure) {
            failures.append("v9=").append(v9Failure.getMessage());
            lastFailure = v9Failure;
        }
        try {
            DecodeDebug legacy = LegacyShareDecoder.read(payload,
                    (version, compressed, raw) -> build(text, payload, t0, version, compressed, raw), failures);
            if (legacy != null) return legacy;
        } catch (InflatedPayloadLimitException limit) {
            throw new DamagedShareException("codec debug decode failed: " + limit.getMessage(), limit);
        }
        if (committedV10) {
            throw new DamagedShareException("codec debug decode failed: v10=" + v10Failure.getMessage(), v10Failure);
        }
        throw new DamagedShareException("codec debug decode failed: " + failures, lastFailure);
    }

    private static DecodeDebug build(String input, String payload, long startNanos, int version,
                                     byte[] compressed, byte[] raw) throws IOException {
        BodyDebugCapture cap = new BodyDebugCapture();
        List<WaypointGroup> groups = GeneralBody.read(raw, cap, version).groups();
        return cap.build(input, payload, LegacyShareDecoder.textEncoding(version), compressed, raw, groups,
                System.nanoTime() - startNanos);
    }

    private static DecodeDebug decodeV10(String input, String payload, long startNanos,
                                         V10Transport.CheckedFrame frame) throws IOException {
        V10Transport.Frame transport = V10Transport.decode(payload, V9Wire.V10);
        byte[] semantic = frame.semantic();
        if (V10GeneralRouteCodec.isGeneralKind(frame.contentKind())) {
            BodyDebugCapture capture = new BodyDebugCapture();
            List<WaypointGroup> groups = GeneralBody.read(
                    GeneralBody.v9ShapeOfV10General(semantic), capture, V9Wire.V9, true).groups();
            DecodeDebug shape = capture.build(
                    input, payload,
                    frame.mode() == V10Transport.MODE_DIRECT
                            ? "ASCII contextual base-91 + V10 general direct + CRC-16"
                            : "ASCII contextual base-91 + V10 general raw DEFLATE + CRC-16",
                    transport.payload(), semantic, groups, System.nanoTime() - startNanos);
            return new DecodeDebug(
                    shape.rawInput(), shape.inputChars(), shape.magic(), shape.payloadChars(),
                    shape.textEncoding(), shape.compressedBytes(), shape.rawBodyBytes(),
                    shape.charsPerRawByte(), frame.header(), V9Wire.V10,
                    shape.includesNames(), shape.hasLabel(), false, false,
                    shape.label(), shape.stringPool(), shape.groups(), shape.decodedGroups(),
                    shape.decodeNanos());
        }
        WaypointCodec.Decoded decoded = frame.contentKind() == V10DungeonBodyCodec.CONTENT_KIND
                ? new WaypointCodec.Decoded(V10DungeonCodec.decode(frame).routes(), "")
                : V10RouteCodec.decode(frame);
        boolean direct = frame.mode() == V10Transport.MODE_DIRECT;
        String coordinateMode = switch (frame.contentKind()) {
            case V10CompactRouteCodec.CONTENT_KIND -> direct ? "V10_COMPACT_DIRECT" : "V10_COMPACT_DEFLATE";
            case V10BareRouteCodec.CONTENT_KIND -> direct
                    ? switch (V10BareEntropyCodec.descriptor(semantic)) {
                        case RICE -> "V10_RICE";
                        case QUOTIENT -> "V10_QUOTIENT";
                        case RESERVED_GOLOMB -> "V10_RESERVED_GOLOMB";
                    }
                    : "V10_DELTA_DEFLATE";
            case V10SparseRouteCodec.CONTENT_KIND -> direct ? "V10_SPARSE_RICE" : "V10_SPARSE_DELTA_DEFLATE";
            case V10BareRoutePackCodec.CONTENT_KIND -> V10RouteLibraryCodec.isLibrarySemantic(semantic)
                    ? (direct ? "V10_LIBRARY_DIRECT" : "V10_LIBRARY_DEFLATE")
                    : (direct ? "V10_BARE_PACK_DIRECT" : "V10_BARE_PACK_DELTA_DEFLATE");
            case V10DungeonBodyCodec.CONTENT_KIND -> direct ? "V10_DUNGEON_DIRECT" : "V10_DUNGEON_DEFLATE";
            default -> "V10_KIND_" + frame.contentKind();
        };
        return fromDecoded(input, payload, startNanos, frame, transport, decoded, semantic, coordinateMode,
                V9Wire.V10, false);
    }

    private static DecodeDebug decodeV11(String input, String payload, long startNanos,
                                         V10Transport.CheckedFrame frame) throws IOException {
        V10Transport.Frame transport = V10Transport.decode(payload, V11Codec.WIRE_VERSION);
        V11Codec.Decoded v11 = V11Codec.decode(frame);
        WaypointCodec.Decoded decoded = new WaypointCodec.Decoded(v11.groups(), v11.label(), v11.metadata());
        String coordinateMode = (frame.contentKind() == V11Codec.KIND_COMPACT ? "V11_COMPACT" : "V11_JSON")
                + (frame.mode() == V10Transport.MODE_DIRECT ? "_DIRECT" : "_DEFLATE");
        return fromDecoded(input, payload, startNanos, frame, transport, decoded, frame.semantic(),
                coordinateMode, V11Codec.WIRE_VERSION, !v11.label().isEmpty());
    }

    private static DecodeDebug fromDecoded(String input, String payload, long startNanos,
                                           V10Transport.CheckedFrame frame, V10Transport.Frame transport,
                                           WaypointCodec.Decoded decoded, byte[] semantic, String coordinateMode,
                                           int version, boolean labeled) {
        List<DecodeDebug.GroupDebug> groupDebug = new ArrayList<>(decoded.groups().size());
        boolean includesNames = false;
        for (int groupIndex = 0; groupIndex < decoded.groups().size(); groupIndex++) {
            WaypointGroup group = decoded.groups().get(groupIndex);
            List<DecodeDebug.WaypointDebug> waypoints = new ArrayList<>(group.size());
            for (int index = 0; index < group.size(); index++) {
                Waypoint waypoint = group.get(index);
                includesNames |= waypoint.hasName();
                waypoints.add(new DecodeDebug.WaypointDebug(
                        index, waypoint.x(), waypoint.y(), waypoint.z(), -1,
                        waypoint.hasName(),
                        (waypoint.color() & 0xFFFFFF) != (Waypoint.DEFAULT_COLOR & 0xFFFFFF),
                        waypoint.customRadius() > 0,
                        waypoint.flags() != 0,
                        waypoint.name(), waypoint.color(), waypoint.customRadius(), waypoint.flags()));
            }
            groupDebug.add(new DecodeDebug.GroupDebug(
                    groupIndex, group.name(), group.zoneId(), -1, group.enabled(),
                    group.gradientMode() == WaypointGroup.GradientMode.AUTO,
                    group.loadMode() == WaypointGroup.LoadMode.SEQUENCE,
                    Double.compare(group.defaultRadius(), Waypoint.DEFAULT_REACH_RADIUS) != 0,
                    coordinateMode, frame.mode(), group.defaultRadius(), group.currentIndex(),
                    group.size(), -1, -1, List.copyOf(waypoints)));
        }
        double ratio = semantic.length == 0 ? 0.0 : (double) input.length() / semantic.length;
        return new DecodeDebug(
                input, input.length(), WaypointCodec.MAGIC, payload.length(),
                frame.mode() == V10Transport.MODE_DIRECT
                        ? "ASCII contextual base-91 + " + coordinateMode + " + CRC-16"
                        : "ASCII contextual base-91 + V10 raw DEFLATE + CRC-16",
                transport.payload().length, semantic.length, ratio, frame.header(), version,
                includesNames, labeled, false, false, decoded.label(), List.of(),
                List.copyOf(groupDebug), decoded.groups(), System.nanoTime() - startNanos);
    }
}
