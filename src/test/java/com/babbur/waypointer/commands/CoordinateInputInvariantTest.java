package com.babbur.waypointer.commands;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Invariants of {@link CoordinateInput}, the /wp add|insert|move coordinate reader. */
class CoordinateInputInvariantTest {

    private static final int H = CoordinateInput.MAX_HORIZONTAL;
    private static final int V = CoordinateInput.MAX_VERTICAL;
    private static final String[] SEPARATORS = { " ", "  ", "\t", ", ", ",", " ,", " , " };

    // parse is total: no input throws, the result always has a kind, and only COORDINATES carries
    // axes with a non-null rest. Seeded: 50,000 strings over a coordinate-heavy alphabet incl.
    // unicode spaces, surrogate pairs and 2,000-char inputs; plus null.
    @Test
    void parseNeverThrows() {
        Random random = new Random(0xC0DE);
        String[] pieces = { "~", "-", "+", ".", ",", " ", "\t", "\n", "rel", "RELATIVE", "relative", "0", "1",
                "9", "999999999", "1234567890", "30000000", "20000", "e", "E5", "x", " ", " ", "　",
                "😀", "\ud800", "~~", "..", ",,", "NaN", "Infinity", "0x1F", "١" };
        for (int round = 0; round < 50_000; round++) {
            StringBuilder b = new StringBuilder();
            int n = round % 1000 == 0 ? 2000 : random.nextInt(12);
            for (int i = 0; i < n; i++) b.append(pieces[random.nextInt(pieces.length)]);
            String text = b.toString();
            CoordinateInput.Parsed parsed = assertDoesNotThrow(() -> CoordinateInput.parse(text), text);
            assertNotNull(parsed.kind());
            assertNotNull(parsed.rest());
            if (parsed.coordinates()) {
                assertNotNull(parsed.x());
                assertNotNull(parsed.y());
                assertNotNull(parsed.z());
                int[] base = { random.nextInt(2 * H + 1) - H, random.nextInt(2 * V + 1) - V, random.nextInt(2 * H + 1) - H };
                assertDoesNotThrow(() -> parsed.resolve(base), text);
            }
        }
        assertEquals(CoordinateInput.Kind.NONE, CoordinateInput.parse(null).kind());
    }

    // Absolute round-trip: every in-range integer triple formatted with any separator (and an
    // optional name) parses back to itself, needs no base and keeps the name. Seeded: 30,000
    // triples incl. the exact limits +/-30,000,000 and +/-20,000.
    @Test
    void absoluteTripleFormatsAndReparsesToItself() {
        Random random = new Random(0xAB5);
        int[] edgesH = { -H, -H + 1, -1, 0, 1, H - 1, H };
        int[] edgesV = { -V, -64, 0, 319, V };
        for (int round = 0; round < 30_000; round++) {
            int x = round < 245 ? edgesH[round % 7] : random.nextInt(2 * H + 1) - H;
            int y = round < 245 ? edgesV[(round / 7) % 5] : random.nextInt(2 * V + 1) - V;
            int z = round < 245 ? edgesH[(round / 35) % 7] : random.nextInt(2 * H + 1) - H;
            String sep = SEPARATORS[random.nextInt(SEPARATORS.length)];
            String name = random.nextBoolean() ? "" : "Lever #" + random.nextInt(100) + " (north)";
            String text = (random.nextBoolean() && x >= 0 ? "+" : "") + x + sep + y + sep + z
                    + (name.isEmpty() ? "" : " " + name);
            CoordinateInput.Parsed parsed = CoordinateInput.parse(text);
            assertEquals(CoordinateInput.Kind.COORDINATES, parsed.kind(), text);
            assertFalse(parsed.relative(), text);
            assertArrayEquals(new int[] { x, y, z }, parsed.resolve(null), text);
            assertEquals(name, parsed.rest(), text);
        }
    }

    // One past any limit is OUT_OF_RANGE, never COORDINATES (absolute and relative offsets).
    @Test
    void onePastTheLimitIsOutOfRange() {
        String[] texts = { (H + 1) + " 0 0", (-H - 1) + " 0 0", "0 " + (V + 1) + " 0", "0 " + (-V - 1) + " 0",
                "0 0 " + (H + 1), "0 0 " + (-H - 1), "~" + (H + 1) + " ~ ~", "rel 0 " + (V + 1) + " 0",
                H + ".5 0 0", "0 0 -" + H + ".0001" };
        for (String text : texts) assertEquals(CoordinateInput.Kind.OUT_OF_RANGE, CoordinateInput.parse(text).kind(), text);
    }

    // "~a ~b ~c" resolves to base + (a, b, c) for every base, and a bare "~" is the base itself.
    // Seeded: 30,000 (offset, base) pairs with offsets and bases across the whole allowed range.
    @Test
    void tildeOffsetsAddToEveryBase() {
        Random random = new Random(0x7117);
        for (int round = 0; round < 30_000; round++) {
            int a = random.nextInt(2 * H + 1) - H, b = random.nextInt(2 * V + 1) - V, c = random.nextInt(2 * H + 1) - H;
            int[] base = { random.nextInt(2 * H + 1) - H, random.nextInt(2 * V + 1) - V, random.nextInt(2 * H + 1) - H };
            String ta = random.nextInt(5) == 0 && a == 0 ? "~" : "~" + a;
            String text = ta + " ~" + b + SEPARATORS[random.nextInt(SEPARATORS.length)] + "~" + c;
            CoordinateInput.Parsed parsed = CoordinateInput.parse(text);
            assertEquals(CoordinateInput.Kind.COORDINATES, parsed.kind(), text);
            assertTrue(parsed.relative());
            assertArrayEquals(new int[] { base[0] + a, base[1] + b, base[2] + c }, parsed.resolve(base), text);
        }
        assertArrayEquals(new int[] { 5, 6, 7 }, CoordinateInput.parse("~ ~ ~").resolve(new int[] { 5, 6, 7 }));
    }

    // "rel a b c rest" and "~a ~b ~c rest" are the same thing for every numeric token form (signs,
    // decimals, ".5", "1.", already-tilde tokens): same kind, same resolution for any base, same
    // rest. Seeded: 30,000 cases.
    @Test
    void relIsTheSameAsTildes() {
        Random random = new Random(0x4E1);
        for (int round = 0; round < 30_000; round++) {
            String[] axes = new String[3];
            for (int i = 0; i < 3; i++) axes[i] = randomNumberToken(random, i == 1 ? V : H);
            String rest = random.nextBoolean() ? "" : " Chest " + random.nextInt(9);
            String rel = (random.nextBoolean() ? "rel " : "Relative ") + axes[0] + " " + axes[1] + " " + axes[2] + rest;
            String tildes = tilde(axes[0]) + " " + tilde(axes[1]) + " " + tilde(axes[2]) + rest;
            CoordinateInput.Parsed a = CoordinateInput.parse(rel);
            CoordinateInput.Parsed b = CoordinateInput.parse(tildes);
            assertEquals(b.kind(), a.kind(), rel + " vs " + tildes);
            assertEquals(b.rest(), a.rest());
            if (a.coordinates()) {
                assertTrue(a.relative());
                int[] base = { random.nextInt(2001) - 1000, random.nextInt(320), random.nextInt(2001) - 1000 };
                assertArrayEquals(b.resolve(base), a.resolve(base), rel);
            }
        }
    }

    // The rest is never rewritten: for any parse, rest is a suffix of the stripped input; after
    // coordinates followed by whitespace and a name not starting with a comma, rest is exactly the
    // stripped name. Seeded: 20,000 names from letters, digits, punctuation, unicode and spaces.
    @Test
    void restKeepsEveryCharacterOfTheName() {
        Random random = new Random(0x2E57);
        String chars = "abcXYZ019 _-~.,!?#()'\"éß中😀&§";
        for (int round = 0; round < 20_000; round++) {
            StringBuilder name = new StringBuilder();
            int n = 1 + random.nextInt(20);
            for (int i = 0; i < n; i++) {
                char c = chars.charAt(random.nextInt(chars.length()));
                if (Character.isHighSurrogate(c)) { name.append("😀"); continue; }
                if (Character.isLowSurrogate(c)) continue;
                name.append(c);
            }
            String coords = random.nextBoolean() ? "12 70 -4" : (random.nextBoolean() ? "~1 ~ ~-2" : "rel 1 2 3");
            String text = coords + " " + name;
            CoordinateInput.Parsed parsed = CoordinateInput.parse(text);
            String stripped = text.strip();
            assertTrue(stripped.endsWith(parsed.rest()), text);
            String expected = name.toString().strip();
            if (parsed.coordinates() && !expected.startsWith(",")) {
                assertEquals(expected, parsed.rest(), text);
            }
            if (parsed.kind() != CoordinateInput.Kind.COORDINATES) assertEquals(stripped, parsed.rest());
        }
    }

    // A single number (any form, with or without a following word) and ordinary words are never
    // coordinates: they stay names (Kind.NONE) and rest is the whole stripped text.
    // Seeded: 20,000 single numbers / number+word / word sequences.
    @Test
    void singleNumbersAndWordsStayNames() {
        Random random = new Random(0x51);
        String[] words = { "Lever", "chest", "2nd", "secret", "Bat", "tnt", "e5", "NaN", "Infinity", "x1", "re", "relic",
                "relatives", "-", "+", ".", "#3" };
        for (int round = 0; round < 20_000; round++) {
            String text;
            switch (round % 3) {
                case 0 -> text = plainNumberToken(random, 1_000_000_000);
                case 1 -> text = plainNumberToken(random, 1_000) + " " + words[random.nextInt(words.length)];
                default -> {
                    StringBuilder b = new StringBuilder(words[random.nextInt(words.length)]);
                    int n = random.nextInt(5);
                    for (int i = 0; i < n; i++) {
                        b.append(' ').append(random.nextBoolean() ? words[random.nextInt(words.length)]
                                : plainNumberToken(random, 1000));
                    }
                    text = b.toString();
                }
            }
            CoordinateInput.Parsed parsed = CoordinateInput.parse(text);
            assertEquals(CoordinateInput.Kind.NONE, parsed.kind(), text);
            assertEquals(text.strip(), parsed.rest());
        }
    }

    // Resolution floors fractional values: absolute "a.f" -> floor(a.f), and a relative offset adds
    // floor(offset) to the base block. Exhaustive over every quarter-block value in [-200, 200].
    @Test
    void fractionsFloor() {
        for (int q = -800; q <= 800; q++) {
            double v = q / 4.0;
            String token = Double.toString(v);
            int[] abs = CoordinateInput.parse(token + " 0 0").resolve(null);
            assertEquals((int) Math.floor(v), abs[0], token);
            int[] rel = CoordinateInput.parse("~" + token + " ~ ~").resolve(new int[] { 100, 64, -20 });
            assertEquals(100 + (int) Math.floor(v), rel[0], token);
        }
    }

    private static String tilde(String token) {
        return token.startsWith("~") ? token : "~" + token;
    }

    /** A token NUMBER or RELATIVE accepts, within |value| <= limit. */
    private static String randomNumberToken(Random random, int limit) {
        String token = plainNumberToken(random, limit);
        return random.nextInt(6) == 0 ? "~" + token : token;
    }

    /** A token NUMBER accepts (no tilde), within |value| <= limit. */
    private static String plainNumberToken(Random random, int limit) {
        int whole = random.nextInt(Math.min(limit, 999_999_999) + 1);
        String sign = switch (random.nextInt(3)) { case 0 -> "-"; case 1 -> "+"; default -> ""; };
        String body = switch (random.nextInt(5)) {
            case 0 -> whole + "." + random.nextInt(100);
            case 1 -> whole + ".";
            case 2 -> "." + random.nextInt(10);
            default -> Integer.toString(whole);
        };
        return sign + body;
    }
}
