package com.babbur.waypointer.codec;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class AsciiPackCodecTest {

    @Test
    void roundTripsArbitraryBytePatterns() {
        Random r = new Random(0xCA7CAFE);

        for (int trial = 0; trial < 300; trial++) {
            int len = r.nextInt(400);
            byte[] input = new byte[len];
            r.nextBytes(input);

            String encoded = LegacyTextEncoders.asciiPack(input);
            byte[] decoded = AsciiPackCodec.decode(encoded);
            assertArrayEquals(input, decoded,
                    "mismatch at trial " + trial + " len=" + len);
        }
    }

    @Test
    void emptyInputRoundTrips() {
        String s = LegacyTextEncoders.asciiPack(new byte[0]);
        byte[] decoded = AsciiPackCodec.decode(s);
        assertArrayEquals(new byte[0], decoded);
    }

    @Test
    void outputContainsOnlyAlphabetChars() {
        Random r = new Random(0x70DA);
        byte[] input = new byte[512];
        r.nextBytes(input);
        String s = LegacyTextEncoders.asciiPack(input);
        for (int i = 0; i < s.length(); i++) {
            assertTrue(AsciiPackCodec.isAlphabetChar(s.charAt(i)),
                    "out-of-alphabet char at " + i + ": '" + s.charAt(i) + "'");
        }
    }

    @Test
    void outputNeverContainsPeriod() {

        Random r = new Random(0x4D4F4453);
        for (int trial = 0; trial < 200; trial++) {
            byte[] input = new byte[256 + r.nextInt(256)];
            r.nextBytes(input);
            String s = LegacyTextEncoders.asciiPack(input);
            assertFalse(s.contains("."),
                    "trial " + trial + ": output contains '.' which the ad filter flags: " + s);
        }
    }

    @Test
    void outputIsChatPasteSafe() {
        Random r = new Random(0xBEAF);
        byte[] input = new byte[256];
        r.nextBytes(input);
        String s = LegacyTextEncoders.asciiPack(input);
        assertFalse(s.contains(" "),    "must not contain spaces");
        assertFalse(s.contains("\t"),   "must not contain tabs");
        assertFalse(s.contains("\n"),   "must not contain newlines");
        assertFalse(s.contains("\u00A7"), "must not contain section sign");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            assertTrue(c >= 0x20 && c < 0x7F, "non-printable ASCII at " + i + ": 0x" + Integer.toHexString(c));
        }
    }

    @Test
    void rejectsOutOfAlphabetCharacter() {
        String valid = LegacyTextEncoders.asciiPack(new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
        String garbled = valid.charAt(0) + "~" + valid.substring(2);
        assertThrows(IllegalArgumentException.class, () -> AsciiPackCodec.decode(garbled));
    }

    @Test
    void rejectsPeriodAsAlphabetMember() {
        assertFalse(AsciiPackCodec.isAlphabetChar('.'),
                "'.' must not be in the alphabet -- it trips Hypixel's advertising filter");
        String dotted = "0000.0";
        assertThrows(IllegalArgumentException.class, () -> AsciiPackCodec.decode(dotted),
                "a '.' inside a body must be rejected as an invalid character");
    }

    @Test
    void rejectsMalformedPadMarker() {

        String s = LegacyTextEncoders.asciiPack(new byte[]{1});
        String bad = s.substring(0, s.length() - 1) + '4';
        assertThrows(IllegalArgumentException.class, () -> AsciiPackCodec.decode(bad));
    }

    @Test
    void rejectsBodyLengthNotMultipleOfFive() {
        String s = LegacyTextEncoders.asciiPack(new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
        String truncated = s.substring(0, s.length() - 2) + s.charAt(s.length() - 1);
        assertThrows(IllegalArgumentException.class, () -> AsciiPackCodec.decode(truncated));
    }

    @Test
    void rejectsOverflowingGroup() {

        String overflow = "#####" + LegacyTextEncoders.asciiPack(new byte[0]);
        assertThrows(IllegalArgumentException.class, () -> AsciiPackCodec.decode(overflow),
                "a 5-digit group whose integer value exceeds 2^32 must be rejected");
    }

    @Test
    void wireDensityBeatsCjkOnUtf8Bytes() {

        byte[] input = "The quick brown fox jumps over the lazy dog's back 0123456789"
                .getBytes(StandardCharsets.UTF_8);
        String packed = LegacyTextEncoders.asciiPack(input);

        int packWireBytes = packed.length();

        int cjkWireBytes = (((input.length + 6) / 7) * 4 + 1) * 3;
        assertTrue(packWireBytes < cjkWireBytes,
                "expected base-85 wire bytes (" + packWireBytes + ") < CJK wire bytes (" + cjkWireBytes + ")");
    }

    @Test
    void decodesAllResidueClasses() {
        for (int n = 0; n <= 12; n++) {
            byte[] input = new byte[n];
            for (int i = 0; i < n; i++) input[i] = (byte) (0x80 | i);
            byte[] decoded = AsciiPackCodec.decode(LegacyTextEncoders.asciiPack(input));
            assertArrayEquals(input, decoded, "residue " + (n % 4) + " (n=" + n + ")");
        }
    }

    @Test
    void alphabetExcludesHostileCharacters() {

        char[] hostile = { ' ', '\t', '\n', '\r', '\u00A7', '\\', '\'', '"', '|', ',', '`', '~', '.' };
        for (char c : hostile) {
            assertFalse(AsciiPackCodec.isAlphabetChar(c),
                    "base-85 alphabet must not contain hostile char 0x" + Integer.toHexString(c));
        }
        assertTrue(AsciiPackCodec.isAlphabetChar(';'),
                "';' must be in the alphabet -- it is the replacement for '.' that still fits the 85-digit packing math");
    }
}
