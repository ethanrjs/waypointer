package com.babbur.waypointer.util;

import java.util.Locale;
import java.util.OptionalInt;

/** The one way to read and write an RGB colour typed or stored as hex. */
public final class HexColor {

    private static final int MAX_DIGITS = 8;

    private HexColor() {}

    /**
     * Reads {@code RRGGBB} or {@code AARRGGBB}, optionally after {@code #} or {@code 0x}, and
     * returns the 24-bit RGB part. Signs, spaces inside the digits and other lengths are rejected
     * (unlike {@link Integer#parseInt(String, int)}, which takes {@code +1234A} and overflows on
     * alpha {@code >= 0x80}).
     */
    public static OptionalInt parseRgb(String text) {
        if (text == null) return OptionalInt.empty();
        String digits = text.strip();
        if (digits.startsWith("#")) {
            digits = digits.substring(1);
        } else if (digits.startsWith("0x") || digits.startsWith("0X")) {
            digits = digits.substring(2);
        }
        if (digits.length() != 6 && digits.length() != 8) return OptionalInt.empty();
        OptionalInt value = parseDigits(digits);
        return value.isPresent() ? OptionalInt.of(value.getAsInt() & 0xFFFFFF) : value;
    }

    /**
     * Reads 1 to 8 bare hex digits, with no sign, prefix or spaces, as an unsigned 32-bit value
     * (so {@code FF000000} is not an overflow). Stored formats that write colours as plain digits
     * use this.
     */
    public static OptionalInt parseDigits(String hex) {
        if (hex == null || hex.isEmpty() || hex.length() > MAX_DIGITS) return OptionalInt.empty();
        int value = 0;
        for (int i = 0; i < hex.length(); i++) {
            int digit = asciiHexDigit(hex.charAt(i));
            if (digit < 0) return OptionalInt.empty();
            value = (value << 4) | digit;
        }
        return OptionalInt.of(value);
    }

    /** The low 24 bits of {@code hex}, or {@code fallback} when it is not 1-8 bare hex digits. */
    public static int parseRgbDigits(String hex, int fallback) {
        OptionalInt value = parseDigits(hex);
        return value.isPresent() ? value.getAsInt() & 0xFFFFFF : fallback;
    }

    /** {@code #RRGGBB} in upper case, the form the mod prints and accepts back. */
    public static String format(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF);
    }

    private static int asciiHexDigit(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }
}
