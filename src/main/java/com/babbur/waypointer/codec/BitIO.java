package com.babbur.waypointer.codec;

import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.IOException;

/**
 * Bit packing shared by the codecs. Two bit orders exist on the wire: wire v1-v9 and V10 kind 1
 * pack most-significant bit first, the V10 Rice and kind-5 streams least-significant bit first.
 */
final class BitIO {

    private BitIO() {}

    /** Packs values most-significant bit first and pads the last byte with zero bits. */
    static final class MsbWriter {
        private final ByteArrayOutputStream sink;
        private long buffer;
        private int bufferedBits;

        MsbWriter(ByteArrayOutputStream sink) {
            this.sink = sink;
        }

        void write(int value, int bits) {
            if (bits < 0 || bits > Integer.SIZE) throw new IllegalArgumentException("bad bit width: " + bits);
            long mask = (1L << bits) - 1L;
            buffer = (buffer << bits) | (value & mask);
            bufferedBits += bits;
            while (bufferedBits >= Byte.SIZE) {
                int shift = bufferedBits - Byte.SIZE;
                sink.write((int) ((buffer >>> shift) & 0xFF));
                bufferedBits -= Byte.SIZE;
                buffer &= (1L << bufferedBits) - 1L;
            }
        }

        void flush() {
            if (bufferedBits == 0) return;
            sink.write((int) ((buffer << (Byte.SIZE - bufferedBits)) & 0xFF));
            buffer = 0;
            bufferedBits = 0;
        }
    }

    /** Reads what {@link MsbWriter} wrote. */
    static final class MsbReader {
        private final DataInput in;
        private long buffer;
        private int bufferedBits;

        MsbReader(DataInput in) {
            this.in = in;
        }

        int read(int bits) throws IOException {
            if (bits < 0 || bits > Integer.SIZE) throw new IOException("bad bit width: " + bits);
            while (bufferedBits < bits) {
                buffer = (buffer << Byte.SIZE) | in.readUnsignedByte();
                bufferedBits += Byte.SIZE;
            }
            int shift = bufferedBits - bits;
            int value = (int) ((buffer >>> shift) & ((1L << bits) - 1L));
            bufferedBits -= bits;
            buffer &= (1L << bufferedBits) - 1L;
            return value;
        }

        /** Drops the rest of the current byte; with {@code requireZeroPadding} it must be zero. */
        void alignToByteBoundary(boolean requireZeroPadding) throws IOException {
            if (requireZeroPadding && buffer != 0) {
                throw new IOException("padding bits must be zero");
            }
            buffer = 0;
            bufferedBits = 0;
        }
    }

    /** Packs bits least-significant bit first into a fresh buffer. */
    static final class LsbWriter {
        private final ByteArrayOutputStream output = new ByteArrayOutputStream();
        private int current;
        private int used;

        void writeBit(int value) {
            if (value != 0) current |= 1 << used;
            used++;
            if (used == Byte.SIZE) flushByte();
        }

        void writeBits(int value, int count) {
            for (int bit = 0; bit < count; bit++) writeBit((value >>> bit) & 1);
        }

        /** Rice code: the quotient in unary (zeros, then a one), then {@code k} remainder bits. */
        void writeRice(int value, int k) {
            int quotient = value >>> k;
            for (int index = 0; index < quotient; index++) writeBit(0);
            writeBit(1);
            if (k > 0) writeBits(value & (int) ((1L << k) - 1), k);
        }

        byte[] finish() {
            if (used != 0) flushByte();
            return output.toByteArray();
        }

        private void flushByte() {
            output.write(current);
            current = 0;
            used = 0;
        }
    }
}
