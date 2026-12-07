package com.babbur.waypointer.codec;

import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Scores candidate group records by the share text length that {@code prefix + record} would have
 * in the prefix's own wire version: a v9 body is CRC-32 framed and deflated over the v9 dictionary
 * with both strategies, a V10 body takes the shortest of its direct and two deflated frames (a
 * deflated frame over the frame limit is left out). A body that cannot be framed scores
 * {@link Integer#MAX_VALUE}.
 *
 * <p>Every candidate of a group shares the prefix, so its checksums and direct text are worked out
 * once and each record only continues them. The deflated sizes depend on every byte, so those are
 * still compressed whole.
 */
final class CandidateScorer {

    private static final int[] STRATEGIES = {Deflater.DEFAULT_STRATEGY, Deflater.FILTERED};

    private final int prefixLength;
    private final boolean v10;
    private byte[] scratch;

    /** V10: whether the header byte is a semantic header the transport can frame. */
    private final boolean framable;
    /** V10: CRC-16 and direct text after the prefix, and the deflated frame's CRC-16 after it. */
    private final int directCrc;
    private final ShareTextLength directText;
    private final int deflatedCrc;
    private final byte deflatedHeader;

    CandidateScorer(byte[] prefix) {
        if (prefix.length == 0) throw new IllegalArgumentException("empty scoring prefix");
        this.prefixLength = prefix.length;
        this.scratch = Arrays.copyOf(prefix, prefix.length + 256);
        this.v10 = (prefix[0] & V9Wire.HEADER_VERSION_MASK) == V9Wire.V10;
        if (!v10) {
            this.framable = false;
            this.directCrc = 0;
            this.directText = null;
            this.deflatedCrc = 0;
            this.deflatedHeader = 0;
            return;
        }
        this.framable = (prefix[0] & V10Transport.HEADER_MODE_BIT) == 0;
        this.directCrc = V10Transport.crc16(V10Transport.CRC16_INITIAL, prefix, 0, prefix.length);
        this.directText = ShareTextLength.contextual();
        directText.update(prefix, 0, prefix.length);
        this.deflatedHeader = (byte) (prefix[0] | V10Transport.HEADER_MODE_BIT);
        this.deflatedCrc = V10Transport.crc16(V10Transport.crc16Update(V10Transport.CRC16_INITIAL, deflatedHeader),
                prefix, 1, prefix.length - 1);
    }

    int score(byte[] record) {
        int rawLength = prefixLength + record.length;
        if (scratch.length < rawLength + Compression.CRC32_BYTES) {
            scratch = Arrays.copyOf(scratch, Math.max(scratch.length * 2, rawLength + Compression.CRC32_BYTES));
        }
        System.arraycopy(record, 0, scratch, prefixLength, record.length);
        return v10 ? scoreV10(record, rawLength) : scoreV9(rawLength);
    }

    /** {@code WaypointCodec.textLength(WaypointCodec.deflateV9(Compression.appendCrc32(raw)))}. */
    private int scoreV9(int rawLength) {
        CRC32 crc = new CRC32();
        crc.update(scratch, 0, rawLength);
        long value = crc.getValue();
        for (int i = 0; i < Compression.CRC32_BYTES; i++) {
            scratch[rawLength + i] = (byte) (value >>> (8 * (Compression.CRC32_BYTES - 1 - i)));
        }
        long best = Long.MAX_VALUE;
        for (int strategy : STRATEGIES) {
            byte[] compressed = Compression.deflate(scratch, 0, rawLength + Compression.CRC32_BYTES,
                    strategy, V9CodecDictionary.BYTES);
            best = Math.min(best, ShareTextLength.legacyLength(compressed));
        }
        return (int) best;
    }

    /**
     * {@code V10GeneralRouteCodec.selectCandidate(raw)}: the shortest of {@code V10Transport.direct(raw)}
     * and each {@code V10Transport.deflated(raw, s)} that fits a frame, with every case those refuse
     * scoring {@link Integer#MAX_VALUE}.
     */
    private int scoreV10(byte[] record, int rawLength) {
        if (!framable || (long) rawLength + V10Transport.CHECKSUM_BYTES > V10Transport.MAX_FRAME_BYTES) {
            return Integer.MAX_VALUE;
        }
        ShareTextLength direct = directText.copy();
        direct.update(record, 0, record.length);
        int crc = V10Transport.crc16(directCrc, record, 0, record.length);
        direct.update(crc >>> 8);
        direct.update(crc);
        long best = direct.length();
        if (best > V10Transport.MAX_TRANSPORT_CHARS) return Integer.MAX_VALUE;

        int sealCrc = V10Transport.crc16(deflatedCrc, record, 0, record.length);
        for (int strategy : STRATEGIES) {
            byte[] compressed = Compression.deflate(scratch, 1, rawLength - 1, strategy, null);
            if (compressed.length == 0) return Integer.MAX_VALUE;
            // As V10GeneralRouteCodec.selectCandidate: a deflated frame over the limit is only
            // not a candidate, the direct frame and the other strategy still stand.
            if ((long) compressed.length + 1 + V10Transport.CHECKSUM_BYTES > V10Transport.MAX_FRAME_BYTES) {
                continue;
            }
            ShareTextLength text = ShareTextLength.contextual();
            text.update(deflatedHeader);
            text.update(compressed, 0, compressed.length);
            text.update(sealCrc >>> 8);
            text.update(sealCrc);
            long length = text.length();
            if (length > V10Transport.MAX_TRANSPORT_CHARS) return Integer.MAX_VALUE;
            best = Math.min(best, length);
        }
        return (int) best;
    }
}
