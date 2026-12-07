package com.babbur.waypointer.codec;


import com.babbur.waypointer.util.AsciiStreamCodec;
import com.babbur.waypointer.core.SafeText;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.zip.Deflater;

/**
 * Entry point for native {@code WP:} route codes: encoding (V10, or v9 for the catalog), decoding
 * every version from v1 to V11, label peeking and the debug view. The body layout lives in
 * {@link GeneralBody}, older text forms in {@link LegacyShareDecoder}.
 */
public final class WaypointCodec {

    public static final String MAGIC = "WP:";

    static final int DEFAULT_STATIC_COLOR = Waypoint.DEFAULT_COLOR;
    static final int DEFAULT_GRADIENT_START_COLOR = WaypointGroup.DEFAULT_GRADIENT_START_COLOR;
    static final int DEFAULT_GRADIENT_END_COLOR = WaypointGroup.DEFAULT_GRADIENT_END_COLOR;
    static final int MAX_ROUTE_DISPLAY_NAME_BYTES = 256;

    private WaypointCodec() {}

    enum PackingMode {
        AUTO,
        FORCE_VECTOR,
        FORCE_ABSOLUTE,
        FORCE_FIXED,
        FORCE_FIT,
        FORCE_VECTOR_AXIS_SEPARATED,
        FORCE_DELTA_FIT_AXIS_SEPARATED,
        FORCE_RANGE_DELTA
    }

    public static final class Options {

        public static final int MAX_LABEL_CHARS = 64;

        public static final Options WITH_NAMES = builder()
                .includeNames(true)
                .includeColors(false)
                .includeRadii(false)
                .includeWaypointFlags(false)
                .includeGroupMeta(true)
                .build();

        public static final Options NO_NAMES = builder()
                .includeNames(false)
                .includeColors(false)
                .includeRadii(false)
                .includeWaypointFlags(false)
                .includeGroupMeta(true)
                .build();

        public static final Options BARE_COORDINATES = builder()
                .includeNames(false)
                .includeColors(false)
                .includeRadii(false)
                .includeWaypointFlags(false)
                .includeGroupMeta(false)
                .includeZone(false)
                .bareCoordinatesOnly(true)
                .build();

        public static final Options FULL_FIDELITY = builder().build();
        public final boolean includeNames;
        public final boolean includeColors;
        public final boolean includeRadii;
        public final boolean includeWaypointFlags;
        public final boolean includeGroupMeta;
        private final boolean bareCoordinatesOnly;

        public final boolean includeZone;

        public final String label;

        private Options(Builder builder) {
            this.includeNames = builder.includeNames;
            this.includeColors = builder.includeColors;
            this.includeRadii = builder.includeRadii;
            this.includeWaypointFlags = builder.includeWaypointFlags;
            this.includeGroupMeta = builder.includeGroupMeta;
            this.includeZone = builder.includeZone;
            this.bareCoordinatesOnly = builder.bareCoordinatesOnly;
            this.label = builder.label == null ? "" : builder.label;
        }

        public static Builder builder() { return new Builder(); }

        public Builder toBuilder() {
            return new Builder()
                    .includeNames(includeNames)
                    .includeColors(includeColors)
                    .includeRadii(includeRadii)
                    .includeWaypointFlags(includeWaypointFlags)
                    .includeGroupMeta(includeGroupMeta)
                    .includeZone(includeZone)
                    .bareCoordinatesOnly(bareCoordinatesOnly)
                    .label(label);
        }

        public boolean isBareCoordinateProjection() {
            return bareCoordinatesOnly && hasAllExportFieldsOff();
        }

        boolean hasAllExportFieldsOff() {
            return !includeNames && !includeColors && !includeRadii
                    && !includeWaypointFlags && !includeGroupMeta && !includeZone
                    && label.isEmpty();
        }

        /**
         * The one cleaning every share label and imported name gets: {@link SafeText#line}
         * (no formatting codes, control or bidi characters), cut to {@value #MAX_LABEL_CHARS}
         * characters without splitting a surrogate pair.
         */
        public static String sanitizeLabel(String raw) {
            String clean = SafeText.line(raw);
            if (clean.length() <= MAX_LABEL_CHARS) return clean;
            int end = MAX_LABEL_CHARS;
            if (Character.isHighSurrogate(clean.charAt(end - 1))) end--;
            return clean.substring(0, end).strip();
        }

        public static final class Builder {
            private boolean includeNames         = true;
            private boolean includeColors        = true;
            private boolean includeRadii         = true;
            private boolean includeWaypointFlags = true;
            private boolean includeGroupMeta     = true;
            private boolean includeZone          = true;
            private boolean bareCoordinatesOnly;
            private String  label                = "";

            public Builder includeNames(boolean v)         { this.includeNames = v; return this; }
            public Builder includeColors(boolean v)        { this.includeColors = v; return this; }
            public Builder includeRadii(boolean v)         { this.includeRadii = v; return this; }
            public Builder includeWaypointFlags(boolean v) { this.includeWaypointFlags = v; return this; }
            public Builder includeGroupMeta(boolean v)     { this.includeGroupMeta = v; return this; }
            public Builder includeZone(boolean v)          { this.includeZone = v; return this; }
            Builder bareCoordinatesOnly(boolean v)         { this.bareCoordinatesOnly = v; return this; }
            public Builder label(String v)                 { this.label = sanitizeLabel(v); return this; }

            public boolean includeNames()         { return includeNames; }
            public boolean includeColors()        { return includeColors; }
            public boolean includeRadii()         { return includeRadii; }
            public boolean includeWaypointFlags() { return includeWaypointFlags; }
            public boolean includeGroupMeta()     { return includeGroupMeta; }
            public boolean includeZone()          { return includeZone; }
            public String  label()                { return label; }

            public Options build() {
                return new Options(this);
            }
        }
    }

    public record Decoded(List<WaypointGroup> groups, String label, RouteLibraryMetadata metadata) {
        public Decoded {
            metadata = metadata == null ? RouteLibraryMetadata.empty() : metadata;
        }

        public Decoded(List<WaypointGroup> groups, String label) {
            this(groups, label, RouteLibraryMetadata.empty());
        }
    }

    // ---------------------------------------------------------------- encoding

    public static String encode(List<WaypointGroup> groups) {
        return encode(groups, Options.FULL_FIDELITY);
    }

    public static String encode(List<WaypointGroup> groups, Options opts) {
        return encode(groups, opts, PackingMode.AUTO);
    }

    /** Catalog routes stay wire v9 so every published client can install them. */
    public static String encodeCatalog(List<WaypointGroup> groups) {
        return encodeV9(groups, Options.FULL_FIDELITY);
    }

    /** A wire v9 code; {@link #encode} writes V10 and falls back to this. */
    static String encodeV9(List<WaypointGroup> groups, Options opts) {
        validateEncodeInput(groups, opts, PackingMode.AUTO);
        try {
            return encodeV9(groups, opts, PackingMode.AUTO);
        } catch (IOException failure) {
            throw new IllegalStateException("v9 encode failed", failure);
        }
    }

    static String encode(List<WaypointGroup> groups, Options opts, PackingMode mode) {
        Options effectiveOptions = mode == PackingMode.AUTO
                && V10RouteCodec.canEncodeBareSelection(groups, opts)
                ? Options.BARE_COORDINATES : opts;
        validateEncodeInput(groups, effectiveOptions, mode);
        try {
            if (mode == PackingMode.AUTO) {
                try {
                    return MAGIC + V10RouteCodec.encode(groups, effectiveOptions);
                } catch (V10ProfileLimitException profileLimit) {
                    // Over the V10 frame profile: v9 has no such limit.
                }
            }
            return encodeV9(groups, effectiveOptions, mode);
        } catch (IOException e) {
            throw new IllegalStateException("codec encode failed", e);
        }
    }

    private static String encodeV9(List<WaypointGroup> groups, Options opts, PackingMode mode)
            throws IOException {
        byte[] compressed = deflateV9Body(GeneralBody.encodeV9(groups, opts, mode));
        if (mode == PackingMode.AUTO && groups.size() == 1) {
            WaypointGroup group = groups.get(0);
            if (V9CompactCodec.canEncodeCoordinates(group, opts)) {
                compressed = smaller(compressed, deflateV9Body(GeneralBody.encodeCoordinateV9(group, opts)));
            }
            if (V9CompactCodec.canEncode(group, opts)) {
                compressed = smaller(compressed, deflateV9Body(GeneralBody.encodeCompactV9(group, opts)));
            }
        }
        return MAGIC + HypixelEmoteEscape.escapeLegacy(AsciiStreamCodec.encode(compressed));
    }

    private static byte[] smaller(byte[] current, byte[] candidate) {
        return textLength(candidate) < textLength(current) ? candidate : current;
    }

    private static byte[] deflateV9Body(byte[] body) {
        if ((long) body.length + Compression.CRC32_BYTES > V9Wire.MAX_INFLATED_BYTES) {
            throw new IllegalArgumentException("encoded v9 body exceeds inflated wire limit: "
                    + body.length + " bytes before checksum");
        }
        return deflateV9(Compression.appendCrc32(body));
    }

    /** The smaller of the two DEFLATE strategies over the v9 dictionary, measured as share text. */
    static byte[] deflateV9(byte[] raw) {
        byte[] defaultBytes = Compression.deflate(raw, Deflater.DEFAULT_STRATEGY, V9CodecDictionary.BYTES);
        byte[] filteredBytes = Compression.deflate(raw, Deflater.FILTERED, V9CodecDictionary.BYTES);
        return smaller(defaultBytes, filteredBytes);
    }

    static byte[] inflateV9(byte[] compressed) throws IOException {
        return Compression.inflate(compressed, V9Wire.MAX_INFLATED_BYTES, true, V9CodecDictionary.BYTES);
    }

    /** The share text length of a v9 compressed body. */
    static int textLength(byte[] compressed) {
        return (int) ShareTextLength.legacyLength(compressed);
    }

    /** The compressed bytes of v9 text, refusing any spelling the encoder would not produce. */
    static byte[] decodeCanonicalV9Text(String payload) throws IOException {
        String unescaped = HypixelEmoteEscape.unescapeLegacy(payload);
        if (!HypixelEmoteEscape.escapeLegacy(unescaped).equals(payload)) {
            throw new IOException("non-canonical Hypixel escape sequence");
        }
        byte[] compressed = AsciiStreamCodec.decode(unescaped);
        if (!AsciiStreamCodec.encode(compressed).equals(unescaped)) {
            throw new IOException("non-canonical base-91 payload");
        }
        return compressed;
    }

    static void validateEncodeInputForV10(List<WaypointGroup> groups, Options opts) {
        validateEncodeInput(groups, opts, PackingMode.AUTO);
    }

    private static void validateEncodeInput(List<WaypointGroup> groups, Options opts, PackingMode mode) {
        if (groups == null) throw new IllegalArgumentException("groups cannot be null");
        if (opts == null) throw new IllegalArgumentException("options cannot be null");
        if (mode == null) throw new IllegalArgumentException("packing mode cannot be null");
        if (groups.size() > ShareLimits.MAX_ROUTES) {
            throw new IllegalArgumentException("group count exceeds wire limit: " + groups.size());
        }
        boolean exactV10BarePackProjection = mode == PackingMode.AUTO
                && V10BareRoutePackCodec.canEncode(groups, opts);
        int totalWaypoints = 0;
        for (int index = 0; index < groups.size(); index++) {
            WaypointGroup group = groups.get(index);
            if (group == null) throw new IllegalArgumentException("group " + index + " is null");
            boolean exactV10BareProjection = mode == PackingMode.AUTO
                    && groups.size() == 1
                    && V10BareRouteCodec.canEncode(group, opts);
            if (!exactV10BareProjection && !exactV10BarePackProjection) {
                validateRouteDisplayName(group.name(), "group " + index + " name");
            }
            String zoneId = GeneralBody.exportedZoneId(group, opts);
            int zoneBytes = WireIO.strictUtf8Length(zoneId);
            if (zoneBytes < 0) throw new IllegalArgumentException("group " + index + " zone is not valid Unicode");
            if (zoneBytes > V9Wire.MAX_WIRE_STRING_BYTES) {
                throw new IllegalArgumentException("group " + index + " zone exceeds "
                        + V9Wire.MAX_WIRE_STRING_BYTES + " UTF-8 bytes");
            }
            if (group.size() > ShareLimits.MAX_WAYPOINTS_PER_ROUTE) {
                throw new IllegalArgumentException("group " + index + " exceeds waypoint limit: " + group.size());
            }
            totalWaypoints += group.size();
            if (totalWaypoints > ShareLimits.MAX_TOTAL_WAYPOINTS) {
                throw new IllegalArgumentException("total waypoint count exceeds wire limit: " + totalWaypoints);
            }
            if (opts.includeNames) {
                for (int waypointIndex = 0; waypointIndex < group.size(); waypointIndex++) {
                    validateRouteDisplayName(group.get(waypointIndex).name(),
                            "group " + index + " waypoint " + waypointIndex + " name");
                }
            }
        }
    }

    public static void validateRouteDisplayName(String value, String field) {
        if (!isValidRouteDisplayName(value)) {
            throw new IllegalArgumentException(field + " is unsafe or exceeds "
                    + MAX_ROUTE_DISPLAY_NAME_BYTES + " UTF-8 bytes");
        }
    }

    /**
     * Whether a route or waypoint name may travel in v9 and V10, which refuse rather than clean
     * names. Narrower than {@link Options#sanitizeLabel}: codes written before bidi characters were
     * cleaned must keep decoding, so only formatting codes and C0 controls are refused.
     */
    public static boolean isValidRouteDisplayName(String value) {
        String actual = value == null ? "" : value;
        int encodedLength = WireIO.strictUtf8Length(actual);
        if (encodedLength < 0 || encodedLength > MAX_ROUTE_DISPLAY_NAME_BYTES) return false;
        for (int index = 0; index < actual.length(); index++) {
            char character = actual.charAt(index);
            if (character == '\u00A7' || character < 0x20 || character == 0x7F) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- decoding

    public static boolean isCodecString(String s) {
        return s != null && s.trim().startsWith(MAGIC);
    }

    public static List<WaypointGroup> decode(String text) {
        return decodeFull(text).groups();
    }

    /**
     * Decodes any {@code WP:} route code. The version is read from the frame: V11 and V10 frames
     * are checksummed and committed to once they verify; anything else is v9 or older.
     */
    public static Decoded decodeFull(String text) {
        String payload = payloadOf(text);
        String trimmed = text.trim();
        V11Codec.Decoded v11 = V11Codec.decodeIfPayload(trimmed);
        if (v11 != null) return new Decoded(v11.groups(), v11.label(), v11.metadata());

        Exception v10Failure = null;
        boolean committedV10 = false;
        if (V10Transport.looksLikeV10(payload)) {
            try {
                V10Transport.CheckedFrame frame = V10Transport.probe(payload);
                try {
                    return V10RouteCodec.decode(frame);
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
            return decodeV9Payload(payload);
        } catch (InflatedPayloadLimitException limit) {
            throw new DamagedShareException("codec decode failed: " + limit.getMessage(), limit);
        } catch (IOException | IllegalArgumentException v9Failure) {
            failures.append("v9=").append(v9Failure.getMessage());
            lastFailure = v9Failure;
        }
        try {
            Decoded legacy = LegacyShareDecoder.read(payload, (version, compressed, raw) -> {
                GeneralBody.Body body = GeneralBody.read(raw, null, version);
                return new Decoded(body.groups(), body.label());
            }, failures);
            if (legacy != null) return legacy;
        } catch (InflatedPayloadLimitException limit) {
            throw new DamagedShareException("codec decode failed: " + limit.getMessage(), limit);
        }
        if (committedV10) {
            throw new DamagedShareException("codec decode failed: v10=" + v10Failure.getMessage(), v10Failure);
        }
        throw new DamagedShareException("codec decode failed: " + failures, lastFailure);
    }

    private static String payloadOf(String text) {
        if (text == null) throw new IllegalArgumentException("null payload");
        String trimmed = text.trim();
        if (!trimmed.startsWith(MAGIC)) {
            throw new UnrecognizedShareException("not a Waypointer export (expected " + MAGIC + " prefix)");
        }
        return trimmed.substring(MAGIC.length());
    }

    private static Decoded decodeV9Payload(String payload) throws IOException {
        byte[] raw = Compression.verifyAndStripCrc32(inflateV9(decodeCanonicalV9Text(payload)));
        GeneralBody.Body body = GeneralBody.read(raw, null, V9Wire.V9);
        return new Decoded(body.groups(), body.label());
    }

    /**
     * Decodes a catalog route, which must be exactly the v9 code this build would publish for the
     * routes it holds (body kind and coordinate packing aside, see {@link GeneralBody#isCanonicalV9Body}).
     */
    public static Decoded decodeCanonicalV9(String text) {
        if (text == null) throw new IllegalArgumentException("null payload");
        if (!text.equals(text.trim())) {
            throw new DamagedShareException("catalog route is not an exact canonical payload", null);
        }
        String payload = payloadOf(text);
        try {
            byte[] raw = Compression.verifyAndStripCrc32(inflateV9(decodeCanonicalV9Text(payload)));
            BodyDebugCapture capture = new BodyDebugCapture();
            GeneralBody.Body body = GeneralBody.read(raw, capture, V9Wire.V9);
            Options options = Options.FULL_FIDELITY.toBuilder().label(body.label()).build();
            if (!GeneralBody.isCanonicalV9Body(raw, body.groups(), capture.groups, options)) {
                throw new DamagedShareException("catalog route is not canonical wire-v9", null);
            }
            return new Decoded(body.groups(), body.label());
        } catch (IOException e) {
            throw new DamagedShareException("catalog v9 decode failed: " + e.getMessage(), e);
        }
    }

    public static Optional<String> peekLabel(String text) {
        return ShareLabelPeeker.peek(text);
    }

    public static DecodeDebug debugDecode(String text) {
        return ShareDebugDecoder.decode(text);
    }
}
