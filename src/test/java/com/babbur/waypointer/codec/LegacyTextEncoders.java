package com.babbur.waypointer.codec;


import com.babbur.waypointer.util.AsciiStreamCodec;
/**
 * The text encoders of wire v1-v4. Production only decodes those versions, so their writers live
 * here, for tests that prove decoding against freshly made text.
 */
final class LegacyTextEncoders {

    static final String V3_ALPHABET = "!\"#$%&'()*+,-/0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ"
            + "[\\]^_`abcdefghijklmnopqrstuvwxyz{|}~";
    static final String V4_ALPHABET = "!\"#$%&'()*+,-/0123456789:;<=>?@ABCDEFGHIJKLMNOPQRSTUVWXYZ"
            + "[\\]^_abcdefghijklmnopqrstuvwxyz{|}~";
    private static final String BASE85_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz"
            + "ABCDEFGHIJKLMNOPQRSTUVWXYZ;-:+=^!/*?&<>()[]{}@%$#";
    private static final char CJK_BASE = 0x4E00;
    private static final int THIRTEEN_BITS = 1 << 13;

    private LegacyTextEncoders() {}

    /** Wire v1: seven bytes as four 14-bit CJK characters, then a pad-count character. */
    static String cjkBase16384(byte[] input) {
        int pad = (7 - input.length % 7) % 7;
        StringBuilder out = new StringBuilder();
        for (int off = 0; off < input.length + pad; off += 7) {
            long value = 0;
            for (int i = 0; i < 7; i++) {
                int index = off + i;
                value = (value << 8) | (index < input.length ? input[index] & 0xFF : 0);
            }
            for (int digit = 3; digit >= 0; digit--) {
                out.append((char) (CJK_BASE + ((value >>> (14 * digit)) & 0x3FFF)));
            }
        }
        return out.append((char) (CJK_BASE + pad)).toString();
    }

    /** Wire v2: four bytes as five base-85 digits, then a pad-count digit. */
    static String asciiPack(byte[] input) {
        if (input.length == 0) return String.valueOf(BASE85_ALPHABET.charAt(0));
        int pad = (4 - input.length % 4) % 4;
        StringBuilder out = new StringBuilder();
        for (int off = 0; off < input.length + pad; off += 4) {
            long value = 0;
            for (int i = 0; i < 4; i++) {
                int index = off + i;
                value = (value << 8) | (index < input.length ? input[index] & 0xFF : 0);
            }
            char[] digits = new char[5];
            for (int i = 4; i >= 0; i--) {
                digits[i] = BASE85_ALPHABET.charAt((int) (value % 85));
                value /= 85;
            }
            out.append(digits);
        }
        return out.append(BASE85_ALPHABET.charAt(pad)).toString();
    }

    /** Wire v3 and v4: the base-9x stream of {@link AsciiStreamCodec} over an older alphabet. */
    static String asciiStream(byte[] input, String alphabet) {
        int base = alphabet.length();
        int fourteenBitThreshold = base * base - THIRTEEN_BITS - 1;
        StringBuilder out = new StringBuilder(input.length);
        long bitBuffer = 0L;
        int bitCount = 0;
        for (byte value : input) {
            bitBuffer |= (long) (value & 0xFF) << bitCount;
            bitCount += 8;
            if (bitCount > 13) {
                int encoded = (int) (bitBuffer & (THIRTEEN_BITS - 1));
                if (encoded > fourteenBitThreshold) {
                    bitBuffer >>>= 13;
                    bitCount -= 13;
                } else {
                    encoded = (int) (bitBuffer & ((1 << 14) - 1));
                    bitBuffer >>>= 14;
                    bitCount -= 14;
                }
                out.append(alphabet.charAt(encoded % base)).append(alphabet.charAt(encoded / base));
            }
        }
        if (bitCount > 0) {
            out.append(alphabet.charAt((int) (bitBuffer % base)));
            if (bitCount > 7 || bitBuffer >= base) out.append(alphabet.charAt((int) (bitBuffer / base)));
        }
        return out.toString();
    }
}
