package com.babbur.waypointer.codec;


import com.babbur.waypointer.util.AsciiStreamCodec;
import java.io.IOException;

/**
 * Reads {@code WP:} codes from wire v1 to v8. Their text alphabets overlap, so a payload is tried
 * newest first; v5-v8 share one text form and DEFLATE stream, which is unpacked once and handed
 * only to the version its header byte names.
 */
final class LegacyShareDecoder {

    private LegacyShareDecoder() {}

    /** Reads an unpacked legacy body; {@code raw} has its v8 CRC already removed. */
    @FunctionalInterface
    interface BodyReader<T> {
        T read(int version, byte[] compressed, byte[] raw) throws IOException;
    }

    static String textEncoding(int version) {
        return switch (version) {
            case V9Wire.V9 -> "ASCII base-91 stream + v9 dictionary + CRC-32";
            case V9Wire.V8 -> "ASCII base-91 stream + CRC-32";
            case V9Wire.V7 -> "ASCII base-91 stream + subwaypoint precision";
            case V9Wire.V6 -> "ASCII base-91 stream + range-delta coord mode";
            case V9Wire.V5 -> "ASCII base-91 stream + extended coord modes";
            case V9Wire.V4 -> "ASCII base-92 stream + Hypixel emote escape";
            case V9Wire.V3 -> "ASCII base-93 stream";
            case V9Wire.V2 -> "ASCII base-85";
            case V9Wire.V1 -> "CJK base-16384";
            default -> "unknown";
        };
    }

    /**
     * Reads {@code payload} as the newest legacy version that accepts it. Each refusal is appended
     * to {@code failures}; a payload that unpacks past the size limit is refused outright.
     */
    static <T> T read(String payload, BodyReader<T> reader, StringBuilder failures)
            throws InflatedPayloadLimitException {
        byte[] streamCompressed = null;
        byte[] streamRaw = null;
        Exception streamFailure = null;
        try {
            streamCompressed = AsciiStreamCodec.decode(HypixelEmoteEscape.unescapeLegacy(payload));
            streamRaw = inflate(streamCompressed);
        } catch (InflatedPayloadLimitException limit) {
            throw limit;
        } catch (IOException | IllegalArgumentException unreadable) {
            streamFailure = unreadable;
        }
        int streamVersion = streamRaw == null || streamRaw.length == 0
                ? -1 : streamRaw[0] & V9Wire.HEADER_VERSION_MASK;
        if (streamVersion >= V9Wire.V5 && streamVersion <= V9Wire.V8) {
            try {
                byte[] raw = streamVersion == V9Wire.V8 ? Compression.verifyAndStripCrc32(streamRaw) : streamRaw;
                return reader.read(streamVersion, streamCompressed, raw);
            } catch (InflatedPayloadLimitException limit) {
                throw limit;
            } catch (IOException | IllegalArgumentException failure) {
                appendFailure(failures, streamVersion, failure);
            }
        } else {
            appendFailure(failures, V9Wire.V8, streamFailure != null ? streamFailure
                    : new IOException("unsupported wire version " + streamVersion));
        }
        for (int version = V9Wire.V4; version >= V9Wire.V1; version--) {
            try {
                byte[] compressed = decodeText(payload, version);
                return reader.read(version, compressed, inflate(compressed));
            } catch (InflatedPayloadLimitException limit) {
                throw limit;
            } catch (IOException | IllegalArgumentException failure) {
                appendFailure(failures, version, failure);
            }
        }
        return null;
    }

    /** The compressed bytes of a v1-v4 text, or of the shared v5-v8 text. */
    static byte[] decodeText(String payload, int version) throws IOException {
        return switch (version) {
            case V9Wire.V1 -> CjkBase16384.decode(payload);
            case V9Wire.V2 -> AsciiPackCodec.decode(payload);
            case V9Wire.V3 -> AsciiStreamCodec.decodeLegacyV3(payload);
            case V9Wire.V4 -> AsciiStreamCodec.decodeLegacyV4(HypixelEmoteEscape.unescapeLegacy(payload));
            default -> AsciiStreamCodec.decode(HypixelEmoteEscape.unescapeLegacy(payload));
        };
    }

    static byte[] inflate(byte[] compressed) throws IOException {
        return Compression.inflate(compressed, V9Wire.MAX_INFLATED_BYTES, true, CodecDictionary.bytes());
    }

    static byte[] inflatePrefix(byte[] compressed, int maxOutputBytes) throws IOException {
        return Compression.inflate(compressed, maxOutputBytes, false, CodecDictionary.bytes());
    }

    private static void appendFailure(StringBuilder failures, int version, Exception failure) {
        if (failures != null) failures.append("; v").append(version).append('=').append(failure.getMessage());
    }
}
