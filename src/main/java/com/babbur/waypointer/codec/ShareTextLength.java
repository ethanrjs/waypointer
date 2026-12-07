package com.babbur.waypointer.codec;

import com.babbur.waypointer.util.AsciiStreamCodec;

/**
 * The length of {@link AsciiStreamCodec#encode} text after a {@link HypixelEmoteEscape} scheme,
 * counted without building either string. Bytes can be fed in pieces and a counter copied, so a
 * shared prefix is counted once.
 */
final class ShareTextLength {

    private static final int THIRTEEN_BITS = 1 << 13;
    private static final int FOURTEEN_BITS = 1 << 14;
    private static final int BASE = AsciiStreamCodec.alphabetSize();
    private static final int FOURTEEN_BIT_THRESHOLD = BASE * BASE - THIRTEEN_BITS - 1;
    private static final char[] DIGITS = digits();
    private static final char ESCAPE = '~';

    private final boolean legacy;
    private long bitBuffer;
    private int bitCount;
    private long chars;
    private long escapes;
    private char last;

    private ShareTextLength(boolean legacy) {
        this.legacy = legacy;
    }

    /** Counts text escaped with {@link HypixelEmoteEscape#escapeLegacy} (wire v4-v9). */
    static ShareTextLength legacy() {
        return new ShareTextLength(true);
    }

    /** Counts text escaped with {@link HypixelEmoteEscape#escapeContextual} (V10/V11 frames). */
    static ShareTextLength contextual() {
        return new ShareTextLength(false);
    }

    /** The legacy-escaped text length of {@code bytes}. */
    static long legacyLength(byte[] bytes) {
        ShareTextLength counter = legacy();
        counter.update(bytes, 0, bytes.length);
        return counter.length();
    }

    ShareTextLength copy() {
        ShareTextLength copy = new ShareTextLength(legacy);
        copy.bitBuffer = bitBuffer;
        copy.bitCount = bitCount;
        copy.chars = chars;
        copy.escapes = escapes;
        copy.last = last;
        return copy;
    }

    void update(byte[] bytes, int offset, int length) {
        for (int index = offset; index < offset + length; index++) update(bytes[index]);
    }

    void update(int value) {
        bitBuffer |= (long) (value & 0xFF) << bitCount;
        bitCount += 8;
        if (bitCount > 13) {
            int encoded = (int) (bitBuffer & (THIRTEEN_BITS - 1));
            if (encoded > FOURTEEN_BIT_THRESHOLD) {
                bitBuffer >>>= 13;
                bitCount -= 13;
            } else {
                encoded = (int) (bitBuffer & (FOURTEEN_BITS - 1));
                bitBuffer >>>= 14;
                bitCount -= 14;
            }
            emit(DIGITS[encoded % BASE]);
            emit(DIGITS[encoded / BASE]);
        }
    }

    /** The escaped text length of everything fed so far; the counter can keep going afterwards. */
    long length() {
        if (bitCount == 0) return chars + escapes;
        ShareTextLength tail = copy();
        tail.emit(DIGITS[(int) (bitBuffer % BASE)]);
        if (bitCount > 7 || bitBuffer >= BASE) tail.emit(DIGITS[(int) (bitBuffer / BASE)]);
        return tail.chars + tail.escapes;
    }

    private void emit(char c) {
        if (chars > 0 && escapesPair(last, c)) escapes++;
        if (legacy && c == ESCAPE) escapes++;
        last = c;
        chars++;
    }

    private boolean escapesPair(char current, char following) {
        if (current == '<') return following == '3' || !legacy && following == ESCAPE;
        if (current == 'o') return following == '/' || !legacy && following == ESCAPE;
        return false;
    }

    private static char[] digits() {
        char[] digits = new char[BASE];
        for (char c = 0; c < 128; c++) {
            int digit = AsciiStreamCodec.alphabetIndex(c);
            if (digit >= 0) digits[digit] = c;
        }
        return digits;
    }
}
