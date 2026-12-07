package com.babbur.waypointer.codec;

import com.babbur.waypointer.util.AsciiStreamCodec;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;


class AsciiStreamCodecTest {

    @Test
    void roundTripsArbitraryBytePatterns() {
        Random r = new Random(0xA511C0DE);
        for (int trial = 0; trial < 500; trial++) {
            byte[] input = new byte[r.nextInt(500)];
            r.nextBytes(input);

            byte[] decoded = AsciiStreamCodec.decode(AsciiStreamCodec.encode(input));
            assertArrayEquals(input, decoded, "trial " + trial + " len=" + input.length);
        }
    }

    @Test
    void emptyInputRoundTripsWithoutATrailer() {
        assertEquals("", AsciiStreamCodec.encode(new byte[0]));
        assertArrayEquals(new byte[0], AsciiStreamCodec.decode(""));
    }

    @Test
    void alphabetIsPrintableAsciiWithoutSpaceCommaPeriodOrBacktick() {
        byte[] input = new byte[512];
        new Random(0x5AFE).nextBytes(input);

        String encoded = AsciiStreamCodec.encode(input);
        assertFalse(encoded.contains(" "));
        assertFalse(encoded.contains(","));
        assertFalse(encoded.contains("."));
        assertFalse(encoded.contains("`"));
        assertFalse(encoded.contains("\u00A7"));
        for (int i = 0; i < encoded.length(); i++) {
            char c = encoded.charAt(i);
            assertTrue(c >= 0x21 && c <= 0x7E,
                    "non-printable output at " + i + ": 0x" + Integer.toHexString(c));
            assertTrue(AsciiStreamCodec.isAlphabetChar(c),
                    "output char missing from alphabet at " + i + ": '" + c + "'");
        }
    }

    @Test
    void usesAllPrintableAsciiExceptSpaceCommaPeriodAndBacktick() {
        assertEquals(91, AsciiStreamCodec.alphabetSize());
        assertFalse(AsciiStreamCodec.isAlphabetChar(' '));
        assertFalse(AsciiStreamCodec.isAlphabetChar('.'));
        assertTrue(AsciiStreamCodec.isAlphabetChar(','),
                "scanner still accepts legacy v4 payloads containing commas");
        assertTrue(AsciiStreamCodec.isAlphabetChar('`'),
                "scanner still accepts legacy v3 payloads containing backticks");
        assertTrue(AsciiStreamCodec.isAlphabetChar('~'));
        assertTrue(AsciiStreamCodec.isAlphabetChar('_'));
        assertTrue(AsciiStreamCodec.isAlphabetChar('"'));
    }

    @Test
    void rejectsOutOfAlphabetCharacters() {
        String valid = AsciiStreamCodec.encode("payload".getBytes(StandardCharsets.UTF_8));
        String bad = valid.substring(0, 1) + "." + valid.substring(2);

        assertThrows(IllegalArgumentException.class, () -> AsciiStreamCodec.decode(bad));
    }

    @Test
    void currentDecoderRejectsBackticksButLegacyV3DecoderAcceptsThem() {
        byte[] input = legacyInputThatEncodesBacktick();

        String legacy = LegacyTextEncoders.asciiStream(input, LegacyTextEncoders.V3_ALPHABET);
        assertTrue(legacy.contains("`"), "fixture should exercise the legacy-only backtick char");
        assertThrows(IllegalArgumentException.class, () -> AsciiStreamCodec.decode(legacy));
        assertArrayEquals(input, AsciiStreamCodec.decodeLegacyV3(legacy));
    }

    @Test
    void currentDecoderRejectsCommasButLegacyV4DecoderAcceptsThem() {
        byte[] input = legacyInputThatEncodesComma();

        String legacy = LegacyTextEncoders.asciiStream(input, LegacyTextEncoders.V4_ALPHABET);
        assertTrue(legacy.contains(","), "fixture should exercise the legacy-only comma char");
        assertThrows(IllegalArgumentException.class, () -> AsciiStreamCodec.decode(legacy));
        assertArrayEquals(input, AsciiStreamCodec.decodeLegacyV4(legacy));
    }

    @Test
    void beatsBase85OnRepresentativePayloads() {
        byte[] input = "The quick brown fox jumps over the lazy dog's back 0123456789"
                .getBytes(StandardCharsets.UTF_8);

        assertTrue(AsciiStreamCodec.encode(input).length() < LegacyTextEncoders.asciiPack(input).length());
    }

    private static byte[] legacyInputThatEncodesBacktick() {
        Random random = new Random(0xBACC71CC);
        for (int attempt = 0; attempt < 100; attempt++) {
            byte[] input = new byte[128];
            random.nextBytes(input);
            if (LegacyTextEncoders.asciiStream(input, LegacyTextEncoders.V3_ALPHABET).contains("`")) return input;
        }
        throw new AssertionError("failed to find legacy-v3 input containing backtick");
    }

    private static byte[] legacyInputThatEncodesComma() {
        Random random = new Random(0xC0A11A);
        for (int attempt = 0; attempt < 100; attempt++) {
            byte[] input = new byte[128];
            random.nextBytes(input);
            if (LegacyTextEncoders.asciiStream(input, LegacyTextEncoders.V4_ALPHABET).contains(",")) return input;
        }
        throw new AssertionError("failed to find legacy-v4 input containing comma");
    }
}
