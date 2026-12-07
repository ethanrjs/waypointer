package com.babbur.waypointer.codec;


import com.babbur.waypointer.util.AsciiStreamCodec;
import java.io.IOException;
import java.util.Arrays;

final class V10Transport {

    static final int MODE_DIRECT = 0;
    static final int MODE_DEFLATE = 1;

    static final int MAX_FRAME_BYTES = 2 * 1024 * 1024;
    static final int MAX_TRANSPORT_CHARS = 3 * 1024 * 1024;
    static final int CHECKSUM_BYTES = 2;

    static final int MAX_SEMANTIC_BYTES = MAX_FRAME_BYTES - CHECKSUM_BYTES;

    static final int HEADER_MODE_BIT = 0x80;
    private static final int HEADER_VERSION_MASK = 0x0F;

    private static final int CRC16_POLYNOMIAL = 0x1021;
    static final int CRC16_INITIAL = 0xFFFF;
    private static final int[] CRC16_TABLE = crc16Table();

    private V10Transport() {}

    static boolean looksLikeV10(String transport) {
        return looksLikeWireVersion(transport, V9Wire.V10);
    }

    static boolean looksLikeWireVersion(String transport, int version) {
        if (transport == null || transport.length() < 2) return false;
        if (standardHeaderMatches(transport, version)) return true;
        return bracketFreeCandidate(transport) && bracketFreeHeaderMatches(transport, version);
    }

    private static boolean standardHeaderMatches(String transport, int version) {
        String raw = HypixelEmoteEscape.unescapeContextual(transport.substring(0, Math.min(transport.length(), 4)));
        if (raw.length() < 2) return false;
        int first = AsciiStreamCodec.alphabetIndex(raw.charAt(0));
        int second = AsciiStreamCodec.alphabetIndex(raw.charAt(1));
        if (first < 0 || second < 0) return false;
        int pair = first + second * AsciiStreamCodec.alphabetSize();
        return (pair & HEADER_VERSION_MASK) == version;
    }

    private static boolean bracketFreeHeaderMatches(String transport, int version) {
        String prefix = HypixelEmoteEscape.unescapeContextual(transport.substring(0,
                Math.min(transport.length(), Base89BlockCodec.blockDigits() * 2)));
        int digits = Math.min(prefix.length(), Base89BlockCodec.blockDigits());
        try {
            byte[] block = Base89BlockCodec.decode(prefix.substring(0, digits));
            return block.length > 0 && (block[0] & HEADER_VERSION_MASK) == version;
        } catch (IllegalArgumentException notBase89) {
            return false;
        }
    }

    static boolean hasAngleBracket(String text) {
        return text.indexOf('<') >= 0 || text.indexOf('>') >= 0;
    }

    /** Only text without angle brackets can be the bracket-free spelling. */
    private static boolean bracketFreeCandidate(String transport) {
        return !hasAngleBracket(transport);
    }

    /**
     * The spelling for codes people paste into places that refuse {@code <} and {@code >}: the
     * standard base-91 text when it has no angle bracket, otherwise the base-89 block spelling.
     */
    static String bracketFree(String transport) throws IOException {
        if (!hasAngleBracket(transport)) return transport;
        return encodeBracketFree(decode(transport).payload());
    }

    static String encodeBracketFree(byte[] payload) {
        if (payload == null || payload.length == 0) {
            throw new IllegalArgumentException("empty v10 payload");
        }
        String transport = HypixelEmoteEscape.escapeContextual(Base89BlockCodec.encode(payload));
        if (transport.length() > MAX_TRANSPORT_CHARS) {
            throw new IllegalArgumentException("v10 transport exceeds text limit");
        }
        return transport;
    }

    static String encode(byte[] payload) {
        if (payload == null || payload.length == 0) {
            throw new IllegalArgumentException("empty v10 payload");
        }
        if (payload.length > MAX_FRAME_BYTES) {
            throw new IllegalArgumentException("v10 payload exceeds frame limit");
        }
        String transport = HypixelEmoteEscape.escapeContextual(AsciiStreamCodec.encode(payload));
        if (transport.length() > MAX_TRANSPORT_CHARS) {
            throw new IllegalArgumentException("v10 transport exceeds text limit");
        }
        return transport;
    }

    static String encode(int mode, byte[] payload) {
        validateMode(mode);
        if (payload == null || payload.length == 0) {
            throw new IllegalArgumentException("empty v10 payload");
        }
        if (modeOf(payload[0]) != mode) {
            throw new IllegalArgumentException("v10 payload header does not carry mode " + mode);
        }
        return encode(payload);
    }

    /** Reads the bracket-free spelling; canonical only when the standard spelling has an angle bracket. */
    static Frame decodeBracketFree(String transport) throws IOException {
        if (transport == null || transport.isEmpty()
                || transport.length() > MAX_TRANSPORT_CHARS) {
            throw new IOException("v10 transport length is outside limit");
        }
        if (hasAngleBracket(transport)) {
            throw new IOException("bracket-free v10 transport contains an angle bracket");
        }
        byte[] payload;
        try {
            payload = Base89BlockCodec.decode(HypixelEmoteEscape.unescapeContextual(transport));
        } catch (IllegalArgumentException failure) {
            throw new IOException("invalid v10 base-89 payload: " + failure.getMessage(), failure);
        }
        if (payload.length == 0 || payload.length > MAX_FRAME_BYTES) {
            throw new IOException("decoded v10 payload length is outside limit");
        }
        if (!encodeBracketFree(payload).equals(transport) || !hasAngleBracket(encode(payload))) {
            throw new IOException("non-canonical v10 bracket-free transport");
        }
        return new Frame(modeOf(payload[0]), payload);
    }

    /** The frame of whichever spelling verifies as wire {@code version}. */
    static Frame decode(String transport, int version) throws IOException {
        try {
            Frame frame = decode(transport);
            verify(frame, version);
            return frame;
        } catch (IOException standardFailure) {
            if (!bracketFreeCandidate(transport)) throw standardFailure;
            try {
                Frame frame = decodeBracketFree(transport);
                verify(frame, version);
                return frame;
            } catch (IOException bracketFreeFailure) {
                standardFailure.addSuppressed(bracketFreeFailure);
                throw standardFailure;
            }
        }
    }

    /** Header bytes for a quick peek: no checksum, just the spelling whose version nibble matches. */
    static byte[] peekPayload(String transport, int version) {
        if (standardHeaderMatches(transport, version)) {
            return AsciiStreamCodec.decode(HypixelEmoteEscape.unescapeContextual(transport));
        }
        if (bracketFreeCandidate(transport) && bracketFreeHeaderMatches(transport, version)) {
            return Base89BlockCodec.decode(HypixelEmoteEscape.unescapeContextual(transport));
        }
        throw new IllegalArgumentException("not a v" + version + " transport");
    }

    static Frame decode(String transport) throws IOException {
        if (transport == null || transport.isEmpty()
                || transport.length() > MAX_TRANSPORT_CHARS) {
            throw new IOException("v10 transport length is outside limit");
        }
        byte[] payload;
        try {
            payload = AsciiStreamCodec.decode(HypixelEmoteEscape.unescapeContextual(transport));
        } catch (IllegalArgumentException failure) {
            throw new IOException("invalid v10 base-91 payload: " + failure.getMessage(), failure);
        }
        if (payload.length == 0 || payload.length > MAX_FRAME_BYTES) {
            throw new IOException("decoded v10 payload length is outside limit");
        }
        if (!encode(payload).equals(transport)) {
            throw new IOException("non-canonical v10 text transport");
        }
        return new Frame(modeOf(payload[0]), payload);
    }

    static CheckedFrame probe(String transport) throws IOException {
        return probe(transport, V9Wire.V10);
    }

    static CheckedFrame probe(String transport, int version) throws IOException {
        try {
            return verify(decode(transport), version);
        } catch (IOException standardFailure) {
            if (!bracketFreeCandidate(transport)) throw standardFailure;
            try {
                return verify(decodeBracketFree(transport), version);
            } catch (IOException bracketFreeFailure) {
                standardFailure.addSuppressed(bracketFreeFailure);
                throw standardFailure;
            }
        }
    }

    private static CheckedFrame verify(Frame frame, int version) throws IOException {
        byte[] payload = frame.payload();
        if ((payload[0] & HEADER_VERSION_MASK) != version) {
            throw new IOException("v" + version + " version nibble did not match");
        }
        byte[] semantic = frame.mode() == MODE_DIRECT
                ? unseal(MODE_DIRECT, payload)
                : inflateAndVerify(payload);
        return new CheckedFrame(frame.mode(), semantic);
    }

    static byte[] seal(int mode, byte[] semanticBody) {
        validateMode(mode);
        if (mode != MODE_DIRECT) {
            throw new IllegalArgumentException("seal builds direct payloads; use deflateAndSeal");
        }
        validateSemantic(semanticBody);
        byte[] sealed = Arrays.copyOf(semanticBody, semanticBody.length + CHECKSUM_BYTES);
        sealed[0] = (byte) transmittedHeader(semanticBody[0], MODE_DIRECT);
        writeChecksum(sealed, semanticBody.length, checksum(sealed, 0, semanticBody.length));
        return sealed;
    }

    static byte[] unseal(int mode, byte[] sealed) throws IOException {
        validateMode(mode);
        if (sealed == null || sealed.length < CHECKSUM_BYTES + 1
                || sealed.length > MAX_FRAME_BYTES) {
            throw new IOException("v10 inner frame length is outside limit");
        }
        if (modeOf(sealed[0]) != mode) {
            throw new IOException("v10 header mode bit does not match transport mode");
        }
        int bodyLength = sealed.length - CHECKSUM_BYTES;
        if (checksum(sealed, 0, bodyLength) != readChecksum(sealed, bodyLength)) {
            throw new IOException("v10 CRC-16 mismatch");
        }
        byte[] semantic = Arrays.copyOf(sealed, bodyLength);
        semantic[0] = (byte) (semantic[0] & ~HEADER_MODE_BIT);
        return semantic;
    }

    static byte[] deflateAndSeal(byte[] semanticBody, int strategy) throws IOException {
        validateSemantic(semanticBody);
        byte[] compressed = deflate(
                Arrays.copyOfRange(semanticBody, 1, semanticBody.length), strategy);
        return sealCompressed(semanticBody, compressed);
    }

    static byte[] sealCompressed(byte[] semanticBody, byte[] compressed) throws IOException {
        validateSemantic(semanticBody);
        if (compressed == null || compressed.length == 0) {
            throw new IllegalArgumentException("empty v10 compressed body");
        }
        if ((long) compressed.length + 1 + CHECKSUM_BYTES > MAX_FRAME_BYTES) {
            throw new V10ProfileLimitException("v10 compressed payload exceeds frame limit");
        }
        byte[] payload = new byte[1 + compressed.length + CHECKSUM_BYTES];
        payload[0] = (byte) transmittedHeader(semanticBody[0], MODE_DEFLATE);
        System.arraycopy(compressed, 0, payload, 1, compressed.length);
        int crc = checksum(payload[0], semanticBody, 1, semanticBody.length - 1);
        writeChecksum(payload, 1 + compressed.length, crc);
        return payload;
    }

    static byte[] inflateAndVerify(byte[] payload) throws IOException {
        if (payload == null || payload.length < CHECKSUM_BYTES + 2
                || payload.length > MAX_FRAME_BYTES) {
            throw new IOException("v10 deflate frame length is outside limit");
        }
        if (modeOf(payload[0]) != MODE_DEFLATE) {
            throw new IOException("v10 header mode bit does not match transport mode");
        }
        int compressedLength = payload.length - 1 - CHECKSUM_BYTES;
        byte[] body = inflate(Arrays.copyOfRange(payload, 1, 1 + compressedLength));
        if ((long) body.length + 1 + CHECKSUM_BYTES > MAX_FRAME_BYTES) {
            throw new IOException("v10 semantic body exceeds frame limit");
        }
        int expected = readChecksum(payload, 1 + compressedLength);
        if (checksum(payload[0], body, 0, body.length) != expected) {
            throw new IOException("v10 CRC-16 mismatch");
        }
        byte[] semantic = new byte[body.length + 1];
        semantic[0] = (byte) (payload[0] & ~HEADER_MODE_BIT);
        System.arraycopy(body, 0, semantic, 1, body.length);
        return semantic;
    }

    static byte[] deflate(byte[] input, int strategy) throws IOException {
        if (input == null || input.length > MAX_FRAME_BYTES) {
            throw new IllegalArgumentException("v10 deflate input length is outside limit");
        }
        byte[] compressed = Compression.deflate(input, strategy, null);
        if (compressed.length > MAX_FRAME_BYTES) {
            throw new V10ProfileLimitException("v10 compressed payload exceeds frame limit");
        }
        return compressed;
    }

    static byte[] inflate(byte[] compressed) throws IOException {
        requireCompressedLength(compressed);
        return Compression.inflate(compressed, MAX_FRAME_BYTES, true, null);
    }

    static byte[] inflatePrefix(byte[] compressed, int maximumOutputBytes) throws IOException {
        if (maximumOutputBytes <= 0 || maximumOutputBytes > MAX_FRAME_BYTES) {
            throw new IllegalArgumentException("v10 prefix output limit is outside frame bounds");
        }
        requireCompressedLength(compressed);
        return Compression.inflate(compressed, maximumOutputBytes, false, null);
    }

    private static void requireCompressedLength(byte[] compressed) throws IOException {
        if (compressed == null || compressed.length == 0 || compressed.length > MAX_FRAME_BYTES) {
            throw new IOException("v10 compressed payload length is outside limit");
        }
    }

    static Outbound direct(byte[] semantic) {
        return new Outbound(MODE_DIRECT, seal(MODE_DIRECT, semantic));
    }

    static Outbound deflated(byte[] semantic, int strategy) throws IOException {
        return new Outbound(MODE_DEFLATE, deflateAndSeal(semantic, strategy));
    }

    static int checksum(byte header, byte[] body, int offset, int length) {
        return crc16(crc16Update(CRC16_INITIAL, header), body, offset, length);
    }

    private static int checksum(byte[] bytes, int offset, int length) {
        return crc16(CRC16_INITIAL, bytes, offset, length);
    }

    /** The CRC-16 checksum {@code crc} continued over {@code bytes[offset, offset + length)}. */
    static int crc16(int crc, byte[] bytes, int offset, int length) {
        for (int index = offset; index < offset + length; index++) {
            crc = crc16Update(crc, bytes[index]);
        }
        return crc;
    }

    static int crc16Update(int crc, byte value) {
        return ((crc << 8) ^ CRC16_TABLE[((crc >>> 8) ^ value) & 0xFF]) & 0xFFFF;
    }

    /** The bit-at-a-time CCITT update of each byte value fed into a zero register. */
    private static int[] crc16Table() {
        int[] table = new int[256];
        for (int value = 0; value < table.length; value++) {
            int crc = value << 8;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 0x8000) != 0 ? ((crc << 1) ^ CRC16_POLYNOMIAL) : (crc << 1);
            }
            table[value] = crc & 0xFFFF;
        }
        return table;
    }

    private static void writeChecksum(byte[] target, int offset, int crc) {
        target[offset] = (byte) (crc >>> 8);
        target[offset + 1] = (byte) crc;
    }

    private static int readChecksum(byte[] source, int offset) {
        return ((source[offset] & 0xFF) << 8) | (source[offset + 1] & 0xFF);
    }

    static int modeOf(byte transmittedHeader) {
        return (transmittedHeader & HEADER_MODE_BIT) != 0 ? MODE_DEFLATE : MODE_DIRECT;
    }

    private static int transmittedHeader(byte semanticHeader, int mode) {
        return (semanticHeader & ~HEADER_MODE_BIT) | (mode == MODE_DEFLATE ? HEADER_MODE_BIT : 0);
    }

    private static void validateSemantic(byte[] semantic) {
        if (semantic == null || semantic.length == 0) {
            throw new IllegalArgumentException("empty v10 semantic body");
        }
        if ((semantic[0] & HEADER_MODE_BIT) != 0) {
            throw new IllegalArgumentException("v10 semantic header bit 7 is reserved for the transport mode");
        }
        if ((long) semantic.length + CHECKSUM_BYTES > MAX_FRAME_BYTES) {
            throw new IllegalArgumentException("v10 semantic body exceeds frame limit");
        }
    }

    private static void validateMode(int mode) {
        if (mode != MODE_DIRECT && mode != MODE_DEFLATE) {
            throw new IllegalArgumentException("unknown v10 compression mode: " + mode);
        }
    }

    static final class Outbound implements Comparable<Outbound> {
        private final int mode;
        private final byte[] payload;
        private final String transport;

        Outbound(int mode, byte[] payload) {
            validateMode(mode);
            if (payload == null) throw new IllegalArgumentException("null v10 outbound payload");
            this.mode = mode;
            this.payload = payload.clone();
            this.transport = encode(mode, this.payload);
        }

        int mode() {
            return mode;
        }

        byte[] payload() {
            return payload.clone();
        }

        String transport() {
            return transport;
        }

        @Override
        public int compareTo(Outbound other) {
            int compared = Integer.compare(transport.length(), other.transport.length());
            if (compared != 0) return compared;
            compared = Integer.compare(mode, other.mode);
            if (compared != 0) return compared;
            compared = Integer.compare(payload.length, other.payload.length);
            if (compared != 0) return compared;
            for (int index = 0; index < payload.length; index++) {
                compared = Integer.compare(payload[index] & 0xFF, other.payload[index] & 0xFF);
                if (compared != 0) return compared;
            }
            return 0;
        }
    }

    record Frame(int mode, byte[] payload) {
        Frame {
            validateMode(mode);
            payload = payload.clone();
        }

        @Override
        public byte[] payload() {
            return payload.clone();
        }
    }

    record CheckedFrame(int mode, byte[] semantic) {
        CheckedFrame {
            validateMode(mode);
            semantic = semantic.clone();
        }

        int header() {
            return semantic[0] & 0xFF;
        }

        int contentKind() {
            return (header() >>> 4) & 0b111;
        }

        @Override
        public byte[] semantic() {
            return semantic.clone();
        }
    }
}
