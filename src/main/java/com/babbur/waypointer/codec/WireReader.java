package com.babbur.waypointer.codec;

import java.io.IOException;
import java.util.Arrays;

/** A cursor over a V10 semantic body, shared by the V10 kinds that read without a stream. */
final class WireReader {
    private final byte[] data;
    private final String label;
    private final String bodyName;
    private int position;

    /**
     * @param label    names the format in varint and trailing-byte errors, e.g. {@code "v10 kind-5"}
     * @param bodyName names the body in truncation errors, e.g. {@code "v10 kind-5 body"}
     */
    WireReader(byte[] data, String label, String bodyName) {
        if (data == null) throw new IllegalArgumentException("null " + bodyName);
        this.data = data;
        this.label = label;
        this.bodyName = bodyName;
    }

    int readUnsignedByte() throws IOException {
        if (position >= data.length) throw new IOException("truncated " + bodyName);
        return data[position++] & 0xFF;
    }

    /** A canonical LEB128 varint of at most {@code maximumBytes} bytes and value {@code maximum}. */
    long readUVarint(long maximum, int maximumBytes) throws IOException {
        long result = 0;
        for (int index = 0; index < maximumBytes; index++) {
            int next = readUnsignedByte();
            result |= (long) (next & 0x7F) << (7 * index);
            if ((next & 0x80) == 0) {
                if (index > 0 && (next & 0x7F) == 0) throw new IOException("non-canonical " + label + " uvarint");
                if (result > maximum) throw new IOException(label + " uvarint exceeds field limit");
                return result;
            }
        }
        throw new IOException(label + " uvarint is too long");
    }

    byte[] read(int count, String what) throws IOException {
        if (count < 0 || count > data.length - position) throw new IOException("truncated " + what);
        byte[] value = Arrays.copyOfRange(data, position, position + count);
        position += count;
        return value;
    }

    byte[] remainingBytes() {
        byte[] remaining = Arrays.copyOfRange(data, position, data.length);
        position = data.length;
        return remaining;
    }

    void requireEnd() throws IOException {
        if (position != data.length) throw new IOException("trailing " + label + " bytes");
    }

    int position() {
        return position;
    }

    void seek(int newPosition) {
        position = newPosition;
    }

    int length() {
        return data.length;
    }

    int byteAt(int index) {
        return data[index] & 0xFF;
    }
}
