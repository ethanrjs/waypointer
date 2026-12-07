package com.babbur.waypointer.codec;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Optional;

/**
 * Reads the label of a {@code WP:} code from a bounded prefix, for the chat import button. Only
 * V10/V11 frames carry a checksum the label can be trusted by; older versions are read unchecked.
 */
final class ShareLabelPeeker {

    private static final int MAX_PEEK_PAYLOAD_CHARS = 1024;
    /** Header byte, label length varint, label. */
    private static final int LEGACY_PEEK_BYTES = 1 + WireIO.MAX_INT_VARINT_BYTES + V9Wire.MAX_LABEL_BYTES;
    /** Library subtype and route length varints, inner header, label length varint, label. */
    private static final int V10_PEEK_BYTES = 2 * WireIO.MAX_INT_VARINT_BYTES + 1
            + WireIO.MAX_INT_VARINT_BYTES + V9Wire.MAX_LABEL_BYTES;

    private ShareLabelPeeker() {}

    static Optional<String> peek(String text) {
        if (text == null) return Optional.empty();
        String trimmed = text.trim();
        if (!trimmed.startsWith(WaypointCodec.MAGIC)) return Optional.empty();
        try {
            V11Codec.Decoded v11 = V11Codec.decodeIfPayload(trimmed);
            if (v11 != null) return nonBlank(v11.label());
        } catch (IllegalArgumentException damagedV11) {
            return Optional.empty();
        }

        boolean cut = trimmed.length() > WaypointCodec.MAGIC.length() + MAX_PEEK_PAYLOAD_CHARS;
        String payload = trimmed.substring(WaypointCodec.MAGIC.length(),
                Math.min(trimmed.length(), WaypointCodec.MAGIC.length() + MAX_PEEK_PAYLOAD_CHARS));
        if (V10Transport.looksLikeV10(payload)) {
            Optional<String> v10 = peekV10(payload);
            if (v10.isPresent()) return v10;
            try {
                // A whole V10 frame decodes (and is CRC-checked); only an unlabeled one gets here.
                return nonBlank(WaypointCodec.decodeFull(trimmed).label());
            } catch (IllegalArgumentException notV10) {
                // Not really V10: fall through to the older versions.
            }
        }
        Optional<String> v9 = peekV9(payload, cut);
        if (v9.isPresent()) return v9;
        for (int version = V9Wire.V8; version >= V9Wire.V1; version--) {
            Optional<String> legacy = peekLegacy(payload, version);
            if (legacy.isPresent()) return legacy;
        }
        return Optional.empty();
    }

    private static Optional<String> nonBlank(String label) {
        return label == null || label.isBlank() ? Optional.empty() : Optional.of(label);
    }

    private static Optional<String> sanitized(DataInputStream in) throws IOException {
        String label = WaypointCodec.Options.sanitizeLabel(GeneralBody.readLabel(in));
        return label.isEmpty() ? Optional.empty() : Optional.of(label);
    }

    private static Optional<String> peekV9(String payload, boolean cut) {
        try {
            // Text cut mid-code does not spell back to itself, so only a whole code is held to that.
            byte[] compressed = cut
                    ? LegacyShareDecoder.decodeText(payload, V9Wire.V9)
                    : WaypointCodec.decodeCanonicalV9Text(payload);
            byte[] raw = Compression.inflate(compressed, LEGACY_PEEK_BYTES, false, V9CodecDictionary.BYTES);
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw));
            int header = in.readUnsignedByte();
            if ((header & V9Wire.HEADER_VERSION_MASK) != V9Wire.V9) return Optional.empty();
            if (!V9Wire.isRouteContentKind(V9Wire.contentKind(header))) return Optional.empty();
            if ((header & V9Wire.HEADER_FLAG_LABEL) == 0) return Optional.empty();
            return sanitized(in);
        } catch (IOException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    private static Optional<String> peekV10(String payload) {
        try {
            byte[] framed = V10Transport.peekPayload(payload, V9Wire.V10);
            if (framed.length == 0) return Optional.empty();
            int header = framed[0] & 0xFF;
            int mode = V10Transport.modeOf((byte) header);
            header &= ~V10Transport.HEADER_MODE_BIT;
            byte[] rest = Arrays.copyOfRange(framed, 1, framed.length);
            byte[] body = mode == V10Transport.MODE_DIRECT ? rest : V10Transport.inflatePrefix(rest, V10_PEEK_BYTES);
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
            int kind = V9Wire.contentKind(header);
            if (kind == V10RouteLibraryCodec.CONTENT_KIND) {
                if (WireIO.readVarint(in) != V10RouteLibraryCodec.SUBTYPE_ROUTE_LIBRARY) return Optional.empty();
                WireIO.readVarint(in);
                header = in.readUnsignedByte();
                if ((header & V9Wire.HEADER_VERSION_MASK) != V9Wire.V10) return Optional.empty();
                kind = V9Wire.contentKind(header);
            }
            if (kind != V10GeneralRouteCodec.LABELED_CONTENT_KIND) return Optional.empty();
            return sanitized(in);
        } catch (IOException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    private static Optional<String> peekLegacy(String payload, int version) {
        try {
            byte[] raw = LegacyShareDecoder.inflatePrefix(LegacyShareDecoder.decodeText(payload, version),
                    LEGACY_PEEK_BYTES);
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw));
            int header = in.readUnsignedByte();
            if ((header & V9Wire.HEADER_VERSION_MASK) != version) return Optional.empty();
            if ((header & V9Wire.LEGACY_HEADER_FLAG_LABEL) == 0) return Optional.empty();
            return sanitized(in);
        } catch (IOException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }
}
