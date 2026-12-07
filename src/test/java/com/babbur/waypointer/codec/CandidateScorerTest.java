package com.babbur.waypointer.codec;

import com.babbur.waypointer.util.AsciiStreamCodec;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.Deflater;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The scorer picks every coordinate mode, so it must agree with scoring each candidate the long
 * way: build {@code prefix + record}, frame it as the wire version would, and measure the text.
 */
class CandidateScorerTest {

    private static final int[] HEADERS = {
            V9Wire.header(V9Wire.CONTENT_KIND_GENERAL_ROUTE, false),
            V9Wire.header(V9Wire.CONTENT_KIND_GENERAL_ROUTE, true),
            V10GeneralRouteCodec.SEMANTIC_HEADER,
            V10GeneralRouteCodec.LABELED_SEMANTIC_HEADER,
            V10GeneralRouteCodec.SEMANTIC_HEADER | V10Transport.HEADER_MODE_BIT,
    };

    @Test
    void matchesFramingEachCandidateWhole() {
        Random random = new Random(0xC0DEC);
        for (int trial = 0; trial < 120; trial++) {
            int prefixLength = 1 + switch (trial % 4) {
                case 0 -> random.nextInt(16);
                case 1 -> random.nextInt(600);
                case 2 -> random.nextInt(6_000);
                default -> 30_000 + random.nextInt(3_000);
            };
            byte[] prefix = bytes(random, prefixLength);
            prefix[0] = (byte) HEADERS[random.nextInt(HEADERS.length)];
            CandidateScorer scorer = new CandidateScorer(prefix);
            for (int candidate = 0; candidate < 4; candidate++) {
                byte[] record = bytes(random, random.nextInt(4) == 0 ? random.nextInt(4) : random.nextInt(900));
                assertEquals(wholeScore(prefix, record), scorer.score(record), "trial " + trial);
            }
        }
    }

    @Test
    void refusesWhatTheV10FrameRefuses() {
        byte[] prefix = {(byte) V10GeneralRouteCodec.SEMANTIC_HEADER, 1, 2, 3};
        CandidateScorer scorer = new CandidateScorer(prefix);
        int fits = V10Transport.MAX_FRAME_BYTES - V10Transport.CHECKSUM_BYTES - prefix.length;
        byte[] largest = bytes(new Random(7), fits);
        assertEquals(wholeScore(prefix, largest), scorer.score(largest));
        byte[] tooLarge = new byte[fits + 1];
        assertEquals(wholeScore(prefix, tooLarge), scorer.score(tooLarge));
    }

    @Test
    void checksumMatchesBitwiseCcitt() {
        Random random = new Random(0xC12C);
        for (int trial = 0; trial < 200; trial++) {
            byte[] body = new byte[random.nextInt(300)];
            random.nextBytes(body);
            byte header = (byte) random.nextInt(256);
            int offset = body.length == 0 ? 0 : random.nextInt(body.length);
            int length = body.length - offset;
            int expected = bitwiseCrc16(bitwiseCrc16(0xFFFF, new byte[]{header}, 0, 1), body, offset, length);
            assertEquals(expected, V10Transport.checksum(header, body, offset, length));
        }
    }

    /** Scoring a candidate by building and framing the whole body, the way the encoder used to. */
    private static int wholeScore(byte[] prefix, byte[] record) {
        byte[] raw = Arrays.copyOf(prefix, prefix.length + record.length);
        System.arraycopy(record, 0, raw, prefix.length, record.length);
        try {
            if ((raw[0] & V9Wire.HEADER_VERSION_MASK) == V9Wire.V10) {
                // Framed as the encoder frames the winner: a deflated frame over the limit is skipped.
                return V10GeneralRouteCodec.selectCandidate(raw).transport().length();
            }
            byte[] framed = Compression.appendCrc32(raw);
            int defaultLength = legacyText(Compression.deflate(framed, Deflater.DEFAULT_STRATEGY, V9CodecDictionary.BYTES));
            int filteredLength = legacyText(Compression.deflate(framed, Deflater.FILTERED, V9CodecDictionary.BYTES));
            return Math.min(defaultLength, filteredLength);
        } catch (IOException | IllegalArgumentException unencodable) {
            return Integer.MAX_VALUE;
        }
    }

    private static int legacyText(byte[] compressed) {
        return HypixelEmoteEscape.escapeLegacy(AsciiStreamCodec.encode(compressed)).length();
    }

    /** Random bytes, or runs of a small alphabet that compress the way real bodies do. */
    private static byte[] bytes(Random random, int length) {
        byte[] out = new byte[length];
        if (random.nextBoolean()) {
            random.nextBytes(out);
            return out;
        }
        int alphabet = 2 + random.nextInt(30);
        for (int i = 0; i < length; i++) {
            out[i] = i > 8 && random.nextInt(3) == 0 ? out[i - 1 - random.nextInt(8)] : (byte) random.nextInt(alphabet);
        }
        return out;
    }

    private static int bitwiseCrc16(int crc, byte[] bytes, int offset, int length) {
        for (int index = offset; index < offset + length; index++) {
            crc ^= (bytes[index] & 0xFF) << 8;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 0x8000) != 0 ? ((crc << 1) ^ 0x1021) : (crc << 1);
            }
            crc &= 0xFFFF;
        }
        return crc;
    }
}
