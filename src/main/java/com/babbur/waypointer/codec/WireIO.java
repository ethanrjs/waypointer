package com.babbur.waypointer.codec;

import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * The byte-level primitives every wire generation shares: LEB128 varints (always canonical on
 * read), zigzag, 24-bit RGB and strict UTF-8. Each codec used to carry its own copy; the dungeon
 * share codecs outside this package use them too.
 */
public final class WireIO {

    private static final int VARINT_PAYLOAD_BITS = 7;
    private static final int VARINT_PAYLOAD_MASK = 0x7F;
    private static final int VARINT_CONTINUATION = 0x80;
    /** A 32-bit value needs at most five 7-bit groups. */
    static final int MAX_INT_VARINT_BYTES = 5;
    /** A 64-bit value needs at most ten 7-bit groups. */
    static final int MAX_LONG_VARINT_BYTES = 10;
    static final long MAX_UINT32 = 0xFFFF_FFFFL;

    private WireIO() {}

    /** Writes {@code value} as an unsigned 32-bit LEB128 varint. */
    static void writeVarint(DataOutput out, int value) throws IOException {
        int v = value;
        while ((v & ~VARINT_PAYLOAD_MASK) != 0) {
            out.writeByte((v & VARINT_PAYLOAD_MASK) | VARINT_CONTINUATION);
            v >>>= VARINT_PAYLOAD_BITS;
        }
        out.writeByte(v);
    }

    /** Reads a canonical varint in {@code 0..Integer.MAX_VALUE}; it can never be negative. */
    static int readVarint(DataInput in) throws IOException {
        return (int) readUVarint(in, Integer.MAX_VALUE, MAX_INT_VARINT_BYTES);
    }

    /** Reads a canonical varint holding all 32 bits of an unsigned value (waypoint flags). */
    static int readUnsignedVarint32(DataInput in) throws IOException {
        return (int) readUVarint(in, MAX_UINT32, MAX_INT_VARINT_BYTES);
    }

    public static void writeUVarint(ByteArrayOutputStream out, long value) {
        if (value < 0) throw new IllegalArgumentException("negative unsigned varint: " + value);
        long v = value;
        do {
            int next = (int) (v & VARINT_PAYLOAD_MASK);
            v >>>= VARINT_PAYLOAD_BITS;
            out.write(v == 0 ? next : next | VARINT_CONTINUATION);
        } while (v != 0);
    }

    public static void writeUVarint(DataOutput out, long value) throws IOException {
        long v = value;
        while ((v & ~(long) VARINT_PAYLOAD_MASK) != 0) {
            out.writeByte(((int) v & VARINT_PAYLOAD_MASK) | VARINT_CONTINUATION);
            v >>>= VARINT_PAYLOAD_BITS;
        }
        out.writeByte((int) v);
    }

    /**
     * Reads a canonical LEB128 varint of at most {@code maximumBytes} bytes whose value, read as
     * unsigned, is at most {@code maximum}.
     */
    static long readUVarint(DataInput in, long maximum, int maximumBytes) throws IOException {
        long result = 0;
        for (int index = 0; index < maximumBytes; index++) {
            int next = in.readUnsignedByte();
            int shift = VARINT_PAYLOAD_BITS * index;
            long payload = next & VARINT_PAYLOAD_MASK;
            if (shift > Long.SIZE - VARINT_PAYLOAD_BITS && (payload >>> (Long.SIZE - shift)) != 0) {
                throw new IOException("varint overflows 64 bits");
            }
            result |= payload << shift;
            if ((next & VARINT_CONTINUATION) == 0) {
                if (index > 0 && payload == 0) throw new IOException("non-canonical varint");
                if (Long.compareUnsigned(result, maximum) > 0) {
                    throw new IOException("varint exceeds field limit: " + Long.toUnsignedString(result));
                }
                return result;
            }
        }
        throw new IOException("varint is too long");
    }

    static void writeZigzag(DataOutput out, int value) throws IOException {
        writeVarint(out, zigzag(value));
    }

    /** Reads a zigzag varint whose encoded value fits {@link #readVarint}. */
    static int readZigzag(DataInput in) throws IOException {
        return unzigzag(readVarint(in));
    }

    public static int zigzag(int value) {
        return (value << 1) ^ (value >> 31);
    }

    public static int unzigzag(int value) {
        return (value >>> 1) ^ -(value & 1);
    }

    public static long zigzag(long value) {
        return (value << 1) ^ (value >> 63);
    }

    public static long unzigzag(long value) {
        return (value >>> 1) ^ -(value & 1L);
    }

    public static void writeRgb(DataOutput out, int color) throws IOException {
        out.writeByte(color >>> 16);
        out.writeByte(color >>> 8);
        out.writeByte(color);
    }

    static int readRgb(DataInput in) throws IOException {
        return (in.readUnsignedByte() << 16)
                | (in.readUnsignedByte() << 8)
                | in.readUnsignedByte();
    }

    /** Reads exactly {@code length} bytes or fails with {@code what} in the message. */
    static byte[] readExactly(InputStream in, int length, String what) throws IOException {
        if (length < 0) throw new IOException(what + " has a negative length");
        byte[] bytes = in.readNBytes(length);
        if (bytes.length != length) throw new EOFException("truncated " + what);
        return bytes;
    }

    public static byte[] encodeUtf8Strict(String value) throws IOException {
        String actual = value == null ? "" : value;
        try {
            ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(actual));
            byte[] bytes = new byte[encoded.remaining()];
            encoded.get(bytes);
            return bytes;
        } catch (CharacterCodingException exception) {
            throw new IOException("string is not valid Unicode", exception);
        }
    }

    public static String decodeUtf8Strict(byte[] bytes) throws IOException {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException exception) {
            throw new IOException("wire string is not valid UTF-8", exception);
        }
    }

    /** The UTF-8 length of {@code value}, or -1 when it holds an unpaired surrogate. */
    static int strictUtf8Length(String value) {
        try {
            return encodeUtf8Strict(value).length;
        } catch (IOException ignored) {
            return -1;
        }
    }
}
