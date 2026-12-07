package com.babbur.waypointer.codec;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * The binary range coder (32-bit low/range, byte-wise carry-less renormalisation) behind the wire
 * v6+ range-delta coordinates, the v9 compact body and V11. Callers give the probability that the
 * next bit is zero, scaled to {@code 1 << precisionBits}.
 */
final class RangeCoder {

    private static final long MASK = 0xFFFF_FFFFL;
    private static final long TOP = 1L << 24;
    private static final long BOTTOM = 1L << 16;
    private static final int CODE_BYTES = 4;

    /** The 12-bit adaptive model of the v6+ range-delta and v9 compact coordinate streams. */
    static final int ADAPTIVE_PROBABILITY_BITS = 12;
    static final int ADAPTIVE_PROBABILITY_SCALE = 1 << ADAPTIVE_PROBABILITY_BITS;
    static final short ADAPTIVE_PROBABILITY_INITIAL = ADAPTIVE_PROBABILITY_SCALE >>> 1;
    private static final int ADAPTIVE_MOVE_BITS = 4;

    private RangeCoder() {}

    static short[] newAdaptiveProbabilities(int contexts) {
        short[] probabilities = new short[contexts];
        Arrays.fill(probabilities, ADAPTIVE_PROBABILITY_INITIAL);
        return probabilities;
    }

    private static short adapt(int probability, int bit) {
        return (short) (bit == 0
                ? probability + ((ADAPTIVE_PROBABILITY_SCALE - probability) >>> ADAPTIVE_MOVE_BITS)
                : probability - (probability >>> ADAPTIVE_MOVE_BITS));
    }

    static final class Encoder {
        private long low;
        private long range = MASK;
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        /** Codes {@code bit} given its zero-probability; returns the bit. */
        int encode(int probabilityOfZero, int precisionBits, int bit) {
            long bound = (range >>> precisionBits) * probabilityOfZero;
            if ((bit & 1) == 0) {
                range = bound;
            } else {
                low = (low + bound) & MASK;
                range = (range - bound) & MASK;
            }
            renormalize();
            return bit & 1;
        }

        /** Codes {@code bit} with the adaptive 12-bit model in {@code probabilities[context]}. */
        void writeBit(short[] probabilities, int context, int bit) {
            int probability = probabilities[context] & 0xFFFF;
            encode(probability, ADAPTIVE_PROBABILITY_BITS, bit);
            probabilities[context] = adapt(probability, bit & 1);
        }

        private void renormalize() {
            while (true) {
                if ((low ^ (low + range)) >= TOP) {
                    if (range >= BOTTOM) break;
                    range = (-low) & (BOTTOM - 1L);
                }
                out.write((int) ((low >>> 24) & 0xFF));
                low = (low << 8) & MASK;
                range = (range << 8) & MASK;
            }
        }

        /** Flushes the shortest byte tail that still selects the final interval. */
        byte[] finish() {
            for (int count = 0; count <= CODE_BYTES; count++) {
                int shift = 8 * (CODE_BYTES - count);
                long candidate = shift == 0 ? low : ((low + ((1L << shift) - 1L)) >>> shift) << shift;
                if (((candidate - low) & MASK) < range && candidate <= MASK) {
                    for (int i = 0; i < count; i++) out.write((int) ((candidate >>> (24 - 8 * i)) & 0xFF));
                    return out.toByteArray();
                }
            }
            for (int i = 0; i < CODE_BYTES; i++) out.write((int) ((low >>> (24 - 8 * i)) & 0xFF));
            return out.toByteArray();
        }
    }

    /** Reads past the end of its input as zero bytes, matching the encoder's short tail. */
    static final class Decoder {
        private final byte[] data;
        private int position;
        private long low;
        private long range = MASK;
        private long code;

        Decoder(byte[] data) {
            this.data = data;
            for (int i = 0; i < CODE_BYTES; i++) code = ((code << 8) | nextByte()) & MASK;
        }

        int decode(int probabilityOfZero, int precisionBits) {
            long bound = (range >>> precisionBits) * probabilityOfZero;
            int bit;
            if (((code - low) & MASK) < bound) {
                bit = 0;
                range = bound;
            } else {
                bit = 1;
                low = (low + bound) & MASK;
                range = (range - bound) & MASK;
            }
            renormalize();
            return bit;
        }

        int readBit(short[] probabilities, int context) {
            int probability = probabilities[context] & 0xFFFF;
            int bit = decode(probability, ADAPTIVE_PROBABILITY_BITS);
            probabilities[context] = adapt(probability, bit);
            return bit;
        }

        private int nextByte() {
            int value = position < data.length ? data[position] & 0xFF : 0;
            position++;
            return value;
        }

        private void renormalize() {
            while (true) {
                if ((low ^ (low + range)) >= TOP) {
                    if (range >= BOTTOM) break;
                    range = (-low) & (BOTTOM - 1L);
                }
                code = ((code << 8) | nextByte()) & MASK;
                low = (low << 8) & MASK;
                range = (range << 8) & MASK;
            }
        }
    }
}
