package com.babbur.waypointer.codec;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.Inflater;

/** Raw DEFLATE, gzip and the CRC-32 trailer, shared by every codec that compresses. */
final class Compression {

    static final int CRC32_BYTES = Integer.BYTES;
    private static final int INFLATE_CHUNK_BYTES = 512;
    private static final int MIN_INITIAL_BUFFER_BYTES = 32;

    private Compression() {}

    /** Raw (headerless) DEFLATE at best compression; {@code dictionary} may be null. */
    static byte[] deflate(byte[] raw, int strategy, byte[] dictionary) {
        return deflate(raw, 0, raw.length, strategy, dictionary);
    }

    /** {@link #deflate(byte[], int, byte[])} of {@code raw[offset, offset + length)}. */
    static byte[] deflate(byte[] raw, int offset, int length, int strategy, byte[] dictionary) {
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, true);
        deflater.setStrategy(strategy);
        if (dictionary != null) deflater.setDictionary(dictionary);
        ByteArrayOutputStream out = new ByteArrayOutputStream(length);
        try (DeflaterOutputStream stream = new DeflaterOutputStream(out, deflater)) {
            stream.write(raw, offset, length);
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        } finally {
            deflater.end();
        }
        return out.toByteArray();
    }

    /**
     * Inflates a raw DEFLATE stream into at most {@code maxOutputBytes}. With
     * {@code requireFinished} the stream must end within the limit and leave no trailing input,
     * otherwise this returns the prefix decoded so far.
     */
    static byte[] inflate(byte[] compressed, int maxOutputBytes, boolean requireFinished,
                          byte[] dictionary) throws IOException {
        Inflater inflater = new Inflater(true);
        try {
            inflater.setInput(compressed);
            if (dictionary != null) inflater.setDictionary(dictionary);
            int initialSize = (int) Math.min(maxOutputBytes,
                    Math.max(MIN_INITIAL_BUFFER_BYTES, (long) compressed.length * 2L));
            ByteArrayOutputStream out = new ByteArrayOutputStream(initialSize);
            byte[] buffer = new byte[INFLATE_CHUNK_BYTES];
            while (!inflater.finished()) {
                // One byte past the limit tells "exactly at the limit" from "over it".
                int remaining = maxOutputBytes + 1 - out.size();
                int count = inflater.inflate(buffer, 0, Math.min(buffer.length, remaining));
                if (count > 0) {
                    out.write(buffer, 0, count);
                    if (out.size() > maxOutputBytes) {
                        if (!requireFinished) return Arrays.copyOf(out.toByteArray(), maxOutputBytes);
                        throw new InflatedPayloadLimitException(maxOutputBytes);
                    }
                    continue;
                }
                if (inflater.finished()) break;
                if (inflater.needsInput()) {
                    if (!requireFinished) return out.toByteArray();
                    throw new IOException("truncated deflate stream");
                }
                if (inflater.needsDictionary()) throw new IOException("deflate dictionary mismatch");
                throw new IOException("deflate stream made no progress");
            }
            if (requireFinished && inflater.getRemaining() != 0) {
                throw new IOException("trailing compressed bytes: " + inflater.getRemaining());
            }
            return out.toByteArray();
        } catch (DataFormatException e) {
            throw new IOException("malformed deflate stream: " + e.getMessage(), e);
        } finally {
            inflater.end();
        }
    }

    static byte[] gzip(String text) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
        return out.toByteArray();
    }

    /** Gunzips {@code data} as UTF-8 text of at most {@code maxBytes} decompressed bytes. */
    static String gunzipUtf8(byte[] data, int maxBytes) throws IOException {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(data))) {
            return readUtf8(in, maxBytes);
        }
    }

    /** Reads {@code in} as UTF-8, refusing more than {@code maxBytes} bytes. */
    static String readUtf8(InputStream in, int maxBytes) throws IOException {
        byte[] bytes = in.readNBytes(maxBytes + 1);
        if (bytes.length > maxBytes) {
            throw new IllegalArgumentException("decoded waypoint JSON is too large (max " + maxBytes + " bytes)");
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    static byte[] appendCrc32(byte[] raw) {
        CRC32 checksum = new CRC32();
        checksum.update(raw);
        long value = checksum.getValue();
        byte[] framed = Arrays.copyOf(raw, raw.length + CRC32_BYTES);
        for (int i = 0; i < CRC32_BYTES; i++) {
            framed[raw.length + i] = (byte) (value >>> (8 * (CRC32_BYTES - 1 - i)));
        }
        return framed;
    }

    static byte[] verifyAndStripCrc32(byte[] framed) throws IOException {
        if (framed.length < CRC32_BYTES) throw new IOException("missing CRC-32 trailer");
        int bodyLength = framed.length - CRC32_BYTES;
        long expected = 0;
        for (int i = 0; i < CRC32_BYTES; i++) expected = (expected << 8) | (framed[bodyLength + i] & 0xFF);
        CRC32 checksum = new CRC32();
        checksum.update(framed, 0, bodyLength);
        if (checksum.getValue() != expected) throw new IOException("CRC-32 mismatch");
        return Arrays.copyOf(framed, bodyLength);
    }
}
