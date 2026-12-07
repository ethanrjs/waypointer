package com.babbur.waypointer.codec;

/** The wire v1 text form (CJK base-16384), read only: nothing writes v1 any more. */
public final class CjkBase16384 {

    static final char ALPHABET_BASE = 0x4E00;
    static final char ALPHABET_END_EXCLUSIVE = (char) (ALPHABET_BASE + 16384);

    private static final int GROUP_BYTES = 7;
    private static final int GROUP_CHARS = 4;
    private static final int BITS_PER_DIGIT = 14;
    private static final int MAX_PAD = GROUP_BYTES - 1;

    private CjkBase16384() {}

    public static byte[] decode(String input) {
        if (input == null) throw new IllegalArgumentException("null input");
        if (input.isEmpty()) throw new IllegalArgumentException("empty CJK base-16384 string");

        char padChar = input.charAt(input.length() - 1);
        int pad = padChar - ALPHABET_BASE;
        if (pad < 0 || pad > MAX_PAD) {
            throw new IllegalArgumentException(
                    "invalid pad marker: U+" + Integer.toHexString(padChar).toUpperCase());
        }

        int bodyLen = input.length() - 1;
        if ((bodyLen % GROUP_CHARS) != 0) {
            throw new IllegalArgumentException(
                    "body length must be a multiple of " + GROUP_CHARS + ", got " + bodyLen);
        }

        int groups = bodyLen / GROUP_CHARS;
        byte[] out = new byte[groups * GROUP_BYTES];
        if (pad > out.length) throw new IllegalArgumentException("invalid padding");
        for (int group = 0; group < groups; group++) {
            long value = 0L;
            for (int i = 0; i < GROUP_CHARS; i++) {
                int charIndex = group * GROUP_CHARS + i;
                char c = input.charAt(charIndex);
                int digit = c - ALPHABET_BASE;
                if (digit < 0 || digit >= 16384) {
                    throw new IllegalArgumentException(
                            "invalid character at " + charIndex
                                    + ": U+" + Integer.toHexString(c).toUpperCase());
                }
                value = (value << BITS_PER_DIGIT) | digit;
            }

            int base = group * GROUP_BYTES;
            for (int i = 0; i < GROUP_BYTES; i++) {
                out[base + i] = (byte) ((value >>> ((GROUP_BYTES - 1 - i) * 8)) & 0xFF);
            }
        }
        if (pad == 0) return out;
        byte[] trimmed = new byte[out.length - pad];
        System.arraycopy(out, 0, trimmed, 0, trimmed.length);
        return trimmed;
    }

    public static boolean isAlphabetChar(char c) {
        return c >= ALPHABET_BASE && c < ALPHABET_END_EXCLUSIVE;
    }
}
