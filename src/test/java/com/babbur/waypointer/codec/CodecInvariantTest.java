package com.babbur.waypointer.codec;


import com.babbur.waypointer.util.AsciiStreamCodec;
import com.babbur.waypointer.core.TempMode;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import com.babbur.waypointer.core.WaypointStyle;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.Deflater;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Invariants the share codecs rely on without stating them. Every check is exhaustive over a small
 * domain or seeded-random (fixed seeds), so a failure reproduces exactly.
 */
class CodecInvariantTest {

    /** Multiplies the seeded case counts; CODEC_INVARIANT_SCALE=20 runs a deep sweep (about a minute). */
    private static final int SCALE = Math.max(1, Integer.parseInt(
            System.getenv().getOrDefault("CODEC_INVARIANT_SCALE", "1")));

    // ---------------------------------------------------------------- text layers

    // CJK base-16384: decode(encode(b)) == b. Exhaustive over every 1- and 2-byte array, plus
    // 4000 seeded arrays of length 0..64 (covers every pad value 0..6 many times).
    @Test
    void cjkBase16384RoundTripsEveryByteArray() {
        for (int a = 0; a < 256; a++) {
            assertArrayEquals(new byte[]{(byte) a}, CjkBase16384.decode(LegacyTextEncoders.cjkBase16384(new byte[]{(byte) a})));
            for (int b = 0; b < 256; b++) {
                byte[] in = {(byte) a, (byte) b};
                assertArrayEquals(in, CjkBase16384.decode(LegacyTextEncoders.cjkBase16384(in)));
            }
        }
        Random random = new Random(16384);
        for (int round = 0; round < 4000; round++) {
            byte[] in = new byte[random.nextInt(65)];
            random.nextBytes(in);
            String text = LegacyTextEncoders.cjkBase16384(in);
            assertEquals((in.length + 6) / 7 * 4 + 1, text.length());
            for (int i = 0; i < text.length(); i++) assertTrue(CjkBase16384.isAlphabetChar(text.charAt(i)));
            assertArrayEquals(in, CjkBase16384.decode(text));
        }
    }

    // CJK base-16384 decode on arbitrary text: only IllegalArgumentException, and decode is stable
    // (decode(encode(decode(s))) == decode(s)). 20k seeded strings of length 0..12 drawn from the
    // alphabet edges, pad markers and foreign characters.
    @Test
    void cjkBase16384DecodeRejectsCleanlyAndIsStable() {
        Random random = new Random(7);
        char[] pool = {0x4E00, 0x4E01, 0x4E05, 0x4E06, 0x4E07, 0x8DFF, 0x8E00, 'A', 0x4DFF, 0xFFFF};
        for (int round = 0; round < 20_000; round++) {
            char[] chars = new char[random.nextInt(13)];
            for (int i = 0; i < chars.length; i++) {
                chars[i] = random.nextBoolean() ? pool[random.nextInt(pool.length)]
                        : (char) (0x4E00 + random.nextInt(16384));
            }
            String text = new String(chars);
            byte[] decoded;
            try {
                decoded = CjkBase16384.decode(text);
            } catch (IllegalArgumentException rejected) {
                continue;
            }
            assertArrayEquals(decoded, CjkBase16384.decode(LegacyTextEncoders.cjkBase16384(decoded)));
        }
    }

    // Base-91 stream: decode(encode(b)) == b, exhaustive over all 1- and 2-byte arrays and 3000
    // seeded arrays up to 300 bytes; output stays inside the alphabet.
    @Test
    void asciiStreamRoundTripsEveryByteArray() {
        assertEquals(0, AsciiStreamCodec.decode(AsciiStreamCodec.encode(new byte[0])).length);
        for (int a = 0; a < 256; a++) {
            for (int b = -1; b < 256; b++) {
                byte[] in = b < 0 ? new byte[]{(byte) a} : new byte[]{(byte) a, (byte) b};
                assertArrayEquals(in, AsciiStreamCodec.decode(AsciiStreamCodec.encode(in)));
            }
        }
        Random random = new Random(91);
        for (int round = 0; round < 3000; round++) {
            byte[] in = new byte[random.nextInt(301)];
            random.nextBytes(in);
            if (random.nextInt(4) == 0) Arrays.fill(in, (byte) (random.nextBoolean() ? 0 : 0xFF));
            String text = AsciiStreamCodec.encode(in);
            assertTrue(text.chars().allMatch(c -> AsciiStreamCodec.alphabetIndex((char) c) >= 0));
            assertArrayEquals(in, AsciiStreamCodec.decode(text));
        }
    }

    // Base-89 blocks: decode(encode(b)) == b with no '<' or '>' in the text. Exhaustive over 1- and
    // 2-byte arrays, every length 0..90 (all tail sizes) with all-0x00/all-0xFF/random contents.
    @Test
    void base89RoundTripsAndNeverWritesAngleBrackets() {
        for (int a = 0; a < 256; a++) {
            for (int b = -1; b < 256; b++) {
                byte[] in = b < 0 ? new byte[]{(byte) a} : new byte[]{(byte) a, (byte) b};
                assertArrayEquals(in, Base89BlockCodec.decode(Base89BlockCodec.encode(in)));
            }
        }
        Random random = new Random(89);
        for (int length = 0; length <= 90; length++) {
            for (int fill = 0; fill < 12; fill++) {
                byte[] in = new byte[length];
                if (fill == 1) Arrays.fill(in, (byte) 0xFF);
                else if (fill > 1) random.nextBytes(in);
                String text = Base89BlockCodec.encode(in);
                assertFalse(V10Transport.hasAngleBracket(text), text);
                assertArrayEquals(in, Base89BlockCodec.decode(text));
            }
        }
    }

    // Both Hypixel emote escapes (V9 '~' escape and V10/V11 contextual escape) are inverted by their
    // unescape and leave no "<3" or "o/" in the text. Exhaustive over every string of length <= 7
    // over {'<','3','o','/','~','x'} (335,923 strings).
    @Test
    void emoteEscapesAreInvertibleAndRemoveEveryEmote() {
        char[] alphabet = {'<', '3', 'o', '/', '~', 'x'};
        for (int length = 0; length <= 7; length++) {
            int total = (int) Math.pow(alphabet.length, length);
            char[] chars = new char[length];
            for (int n = 0; n < total; n++) {
                int rest = n;
                for (int i = 0; i < length; i++) {
                    chars[i] = alphabet[rest % alphabet.length];
                    rest /= alphabet.length;
                }
                String text = new String(chars);
                String v9 = HypixelEmoteEscape.escapeLegacy(text);
                assertEquals(text, HypixelEmoteEscape.unescapeLegacy(v9), text);
                assertFalse(v9.contains("<3") || v9.contains("o/"), v9);
                String v10 = HypixelEmoteEscape.escapeContextual(text);
                assertEquals(text, HypixelEmoteEscape.unescapeContextual(v10), text);
                assertFalse(v10.contains("<3") || v10.contains("o/"), v10);
            }
        }
    }

    // ---------------------------------------------------------------- V10/V11 framing

    // probe(frame(body)) returns body for both transport modes, both spellings (standard base-91
    // and bracket-free base-89), and both wire versions. 1500 seeded bodies of 1..400 bytes.
    @Test
    void framesRoundTripInEverySpelling() throws IOException {
        Random random = new Random(1011);
        for (int round = 0; round < 1500; round++) {
            int version = random.nextBoolean() ? V9Wire.V10 : V11Codec.WIRE_VERSION;
            byte[] body = new byte[1 + random.nextInt(400)];
            random.nextBytes(body);
            if (random.nextBoolean()) Arrays.fill(body, 1, body.length, (byte) random.nextInt(4));
            body[0] = (byte) (version | random.nextInt(8) << 4);
            List<V10Transport.Outbound> outbounds = List.of(V10Transport.direct(body),
                    V10Transport.deflated(body, Deflater.DEFAULT_STRATEGY),
                    V10Transport.deflated(body, Deflater.FILTERED));
            for (V10Transport.Outbound outbound : outbounds) {
                String standard = outbound.transport();
                assertTrue(V10Transport.looksLikeWireVersion(standard, version));
                assertArrayEquals(body, V10Transport.probe(standard, version).semantic());
                String bracketFree = V10Transport.bracketFree(standard);
                assertFalse(V10Transport.hasAngleBracket(bracketFree));
                assertTrue(V10Transport.looksLikeWireVersion(bracketFree, version));
                assertArrayEquals(body, V10Transport.probe(bracketFree, version).semantic());
            }
        }
    }

    // Catalog references: every valid route id survives the share code and the link, and the
    // packed form is only used when it reproduces the id. 3000 seeded ids of length 1..64, a third
    // of them exactly 22 characters (the packed length, including non-canonical last digits).
    @Test
    void catalogReferencesRoundTripEveryRouteId() throws IOException {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
        Random random = new Random(22);
        for (int round = 0; round < 3000; round++) {
            int length = round % 3 == 0 ? 22 : 1 + random.nextInt(64);
            StringBuilder id = new StringBuilder();
            for (int i = 0; i < length; i++) id.append(alphabet.charAt(random.nextInt(alphabet.length())));
            String routeId = id.toString();
            String code = UniversalShareCodec.encodeCatalogReference(routeId);
            UniversalShareCodec.Decoded decoded = UniversalShareCodec.decode(code);
            assertEquals(new UniversalShareCodec.CatalogReference(routeId), decoded, routeId);
            assertEquals(routeId, CatalogShareLink.routeIdFromLink(CatalogShareLink.forRouteId(routeId)).orElseThrow());
            assertEquals(new UniversalShareCodec.CatalogReference(routeId),
                    UniversalShareCodec.decode(UniversalShareCodec.withoutAngleBrackets(code)));
        }
    }

    // ---------------------------------------------------------------- route codecs

    // The universal share is lossless up to the documented projection:
    // decode(encode(x, o)) == project(x, o) (compared by V11 fingerprint), for seeded route
    // lists x (0..4 routes of 0..30 waypoints, unicode/quote/newline/formatting names, every flag
    // bit, alpha colours, extreme and precise coordinates, styles, paints, temporary points) and
    // seeded options o. 200 cases (x SCALE).
    @Test
    void universalShareDecodesToTheProjection() {
        Random random = new Random(2026);
        for (int round = 0; round < 200 * SCALE; round++) {
            List<WaypointGroup> routes = RouteGen.routes(random, 1 + random.nextInt(4), 30, false);
            WaypointCodec.Options options = RouteGen.options(random);
            if (EmptyShareException.isEmpty(routes)) {
                assertThrows(EmptyShareException.class, () -> UniversalShareCodec.encodeWaypoints(routes, options));
                continue;
            }
            String code = UniversalShareCodec.encodeWaypoints(routes, options);
            WaypointCodec.Decoded decoded = WaypointCodec.decodeFull(code);
            String expected = V11Codec.fingerprint(V11Codec.project(routes, options),
                    WaypointCodec.Options.sanitizeLabel(options.label), List.of());
            assertEquals(expected, V11Codec.fingerprint(decoded.groups(), decoded.label(),
                    decoded.metadata().folders()), "round " + round);
            String bracketFree = UniversalShareCodec.withoutAngleBrackets(code);
            assertFalse(V10Transport.hasAngleBracket(bracketFree.substring(WaypointCodec.MAGIC.length())));
            WaypointCodec.Decoded viaBracketFree = WaypointCodec.decodeFull(bracketFree);
            assertEquals(expected, V11Codec.fingerprint(viaBracketFree.groups(), viaBracketFree.label(),
                    viaBracketFree.metadata().folders()), "bracket-free round " + round);
        }
    }

    // Folder metadata travels too: same projection check with 1..3 random folders over the routes.
    // 80 seeded cases (x SCALE).
    @Test
    void universalShareKeepsFolders() {
        Random random = new Random(404);
        for (int round = 0; round < 80 * SCALE; round++) {
            List<WaypointGroup> routes = RouteGen.routes(random, 1 + random.nextInt(5), 8, false);
            List<RouteLibraryMetadata.FolderDefinition> folders = new ArrayList<>();
            int folderCount = 1 + random.nextInt(3);
            List<Integer> unassigned = new ArrayList<>();
            for (int i = 0; i < routes.size(); i++) unassigned.add(i);
            java.util.Collections.shuffle(unassigned, random);
            for (int f = 0; f < folderCount; f++) {
                List<Integer> members = new ArrayList<>();
                while (!unassigned.isEmpty() && random.nextBoolean()) members.add(unassigned.removeFirst());
                members.sort(null);
                if (members.isEmpty()) continue;
                folders.add(new RouteLibraryMetadata.FolderDefinition(
                        RouteGen.pick(random, new String[]{"Gems ✨", "f", "Folder \"q\""}) + f,
                        random.nextInt(1 << 24), random.nextBoolean(), members));
            }
            RouteLibraryMetadata metadata = new RouteLibraryMetadata(List.of(), folders);
            WaypointCodec.Options options = RouteGen.options(random);
            String code;
            try {
                code = UniversalShareCodec.encodeWaypoints(routes, options, metadata);
            } catch (IllegalArgumentException invalidFolders) {
                continue;
            }
            List<WaypointGroup> carried = new ArrayList<>();
            for (WaypointGroup route : routes) carried.add(V11Codec.shareCopy(route));
            metadata.applyTo(carried);
            String expected = V11Codec.fingerprint(V11Codec.project(carried, options),
                    WaypointCodec.Options.sanitizeLabel(options.label), metadata.folders());
            WaypointCodec.Decoded decoded = WaypointCodec.decodeFull(code);
            assertEquals(expected, V11Codec.fingerprint(decoded.groups(), decoded.label(),
                    decoded.metadata().folders()), "round " + round);
        }
    }

    // project is a normalisation: project(project(x)) == project(x). 400 seeded (x, options).
    @Test
    void projectionIsIdempotent() {
        Random random = new Random(77);
        for (int round = 0; round < 400 * SCALE; round++) {
            List<WaypointGroup> routes = RouteGen.routes(random, 1 + random.nextInt(3), 20, false);
            WaypointCodec.Options options = RouteGen.options(random);
            List<WaypointGroup> once = V11Codec.project(routes, options);
            List<WaypointGroup> twice = V11Codec.project(once, options);
            assertEquals(V11Codec.fingerprint(once, "", List.of()), V11Codec.fingerprint(twice, "", List.of()),
                    "round " + round);
        }
    }

    // Encoders are deterministic and canonical: encoding the same routes twice, or a deep copy, or
    // the decoded routes again, gives the very same text (within one JVM: style maps iterate in
    // Map.copyOf order, which is salted per launch, see V11StyleKeyOrderTest). 120 seeded cases.
    @Test
    void encodingIsDeterministicAndDecodedRoutesReencodeIdentically() {
        Random random = new Random(31337);
        for (int round = 0; round < 120 * SCALE; round++) {
            List<WaypointGroup> routes = RouteGen.routes(random, 1 + random.nextInt(3), 25, false);
            WaypointCodec.Options options = RouteGen.options(random);
            if (EmptyShareException.isEmpty(routes)) continue;
            String code = UniversalShareCodec.encodeWaypoints(routes, options);
            assertEquals(code, UniversalShareCodec.encodeWaypoints(routes, options), "round " + round);
            List<WaypointGroup> copies = new ArrayList<>();
            for (WaypointGroup route : routes) copies.add(V11Codec.shareCopy(route));
            assertEquals(code, UniversalShareCodec.encodeWaypoints(copies, options), "copy round " + round);
            if (V11Codec.isPayload(code)) {
                V11Codec.Decoded decoded = V11Codec.decode(code);
                assertEquals(code, V11Codec.encodeV11(decoded.groups(), decoded.label(),
                        decoded.metadata().folders()), "re-encode round " + round);
            }
        }
    }

    // The compact V11 body never mis-encodes: whenever V11CompactCodec.encode returns a body
    // (rather than throwing "cannot carry"), that body decodes to the same fingerprint. encodeV11
    // hides a violation by falling back to JSON, so it is checked directly. 120 seeded cases, of
    // which most must actually produce a compact body.
    @Test
    void compactBodiesThatEncodeAlwaysDecodeBack() throws IOException {
        Random random = new Random(1111);
        int compact = 0;
        for (int round = 0; round < 120 * SCALE; round++) {
            List<WaypointGroup> routes = V11Codec.project(
                    RouteGen.routes(random, 1 + random.nextInt(3), 25, false), WaypointCodec.Options.FULL_FIDELITY);
            byte[] body;
            try {
                body = V11CompactCodec.encode(routes, "", List.of());
            } catch (IOException | RuntimeException cannotCarry) {
                continue;
            }
            if (body == null) continue;
            compact++;
            assertEquals(V11Codec.fingerprint(routes, "", List.of()),
                    V11Codec.fingerprint(V11CompactCodec.decode(body)), "round " + round);
        }
        assertTrue(compact > 60 * SCALE, "compact bodies produced: " + compact);
    }

    // The V9 wire is still what the catalog stores: every encodeCatalog output is accepted by the
    // strict canonical decoder, and re-encoding what it decodes reproduces the same text. 100
    // seeded route lists with display-safe names.
    @Test
    void catalogV9IsCanonicalAndStable() {
        Random random = new Random(9);
        for (int round = 0; round < 100 * SCALE; round++) {
            List<WaypointGroup> routes = RouteGen.routes(random, 1 + random.nextInt(3), 25, true);
            String code = WaypointCodec.encodeCatalog(routes);
            WaypointCodec.Decoded decoded = WaypointCodec.decodeCanonicalV9(code);
            assertEquals(code, WaypointCodec.encodeCatalog(decoded.groups()), "round " + round);
            assertEquals(routes.size(), decoded.groups().size());
            for (int g = 0; g < routes.size(); g++) {
                assertEquals(RouteGen.coordinates(routes.get(g)), RouteGen.coordinates(decoded.groups().get(g)));
            }
        }
    }

    // The legacy WaypointCodec.encode path (V10 with V9 fallback) is stable under decode:
    // decode(encode(decode(encode(x)))) == decode(encode(x)), and block coordinates and order
    // survive, and peekLabel shows exactly the decoded label when there is one (codes without a
    // label are reported: peekLabel can invent one). 120 seeded route lists with
    // display-safe names and seeded options.
    @Test
    void legacyEncodeIsStableUnderDecode() {
        Random random = new Random(10);
        for (int round = 0; round < 120 * SCALE; round++) {
            List<WaypointGroup> routes = RouteGen.routes(random, 1 + random.nextInt(3), 25, true);
            WaypointCodec.Options options = RouteGen.options(random);
            String code = WaypointCodec.encode(routes, options);
            WaypointCodec.Decoded first = WaypointCodec.decodeFull(code);
            assertTrue(ShareCodes.decodesToWaypoints(code) || routes.stream().allMatch(WaypointGroup::isEmpty));
            if (!first.label().isEmpty()) {
                assertEquals(first.label(), WaypointCodec.peekLabel(code).orElse(""), "peek round " + round);
            }
            assertEquals(routes.size(), first.groups().size(), "round " + round);
            for (int g = 0; g < routes.size(); g++) {
                assertEquals(RouteGen.coordinates(routes.get(g)), RouteGen.coordinates(first.groups().get(g)),
                        "round " + round);
            }
            WaypointCodec.Options again = options.toBuilder().label(first.label()).build();
            WaypointCodec.Decoded second = WaypointCodec.decodeFull(WaypointCodec.encode(first.groups(), again));
            assertEquals(V11Codec.fingerprint(first.groups(), first.label(), List.of()),
                    V11Codec.fingerprint(second.groups(), second.label(), List.of()), "round " + round);
        }
    }

    // ---------------------------------------------------------------- hostile input

    // Decoders (UniversalShareCodec.decode, WaypointCodec.decodeFull/peekLabel/decodesToWaypoints) reject
    // damaged shares with IllegalArgumentException only. For 24 seeded valid codes of every
    // Waypointer wire (V11 compact/JSON, V10, V9 catalog, bracket-free, catalog reference, dungeon
    // room, config): up to
    // 25 truncations each plus 25 single-character edits, insertions and deletions.
    @Test
    void damagedShareTextFailsOnlyWithIllegalArgument() {
        Random random = new Random(4242);
        List<String> codes = validCodes(random, 24 * SCALE);
        String alphabet = "!\"#$%&'()*+-/0123456789:;<=>?@ABCXYZ[\\]^_abcxyz{|}~ ,.`一";
        for (String code : codes) {
            int step = Math.max(1, code.length() / 25);
            for (int cut = 0; cut < code.length(); cut += step) assertRejectsCleanly(code.substring(0, cut));
            for (int edit = 0; edit < 25; edit++) {
                StringBuilder damaged = new StringBuilder(code);
                int at = WaypointCodec.MAGIC.length() + random.nextInt(Math.max(1, code.length() - WaypointCodec.MAGIC.length()));
                if (at >= damaged.length()) at = damaged.length() - 1;
                switch (random.nextInt(3)) {
                    case 0 -> damaged.setCharAt(at, alphabet.charAt(random.nextInt(alphabet.length())));
                    case 1 -> damaged.insert(at, alphabet.charAt(random.nextInt(alphabet.length())));
                    default -> damaged.deleteCharAt(at);
                }
                assertRejectsCleanly(damaged.toString());
            }
        }
    }

    // Past the CRC: a correctly framed V11 body whose bytes are damaged (bit flips, byte edits,
    // truncation, extension) is rejected with IllegalArgumentException only, by every entry point.
    // 500 seeded damaged bodies from 40 seeded valid compact and JSON bodies.
    @Test
    void damagedV11BodiesInValidFramesFailOnlyWithIllegalArgument() {
        Random random = new Random(5151);
        List<byte[]> bodies = new ArrayList<>();
        for (String code : validCodes(random, 40)) {
            if (!V11Codec.isPayload(code)) continue;
            try {
                bodies.add(V10Transport.probe(code.substring(WaypointCodec.MAGIC.length()), V11Codec.WIRE_VERSION).semantic());
            } catch (IOException impossible) {
                fail(impossible);
            }
        }
        assertFalse(bodies.isEmpty());
        for (int round = 0; round < 500 * SCALE; round++) {
            byte[] body = mutate(random, bodies.get(random.nextInt(bodies.size())));
            if (body.length == 0) continue;
            body[0] = (byte) (body[0] & 0x7F);
            String code = WaypointCodec.MAGIC + V10Transport.direct(body).transport();
            assertRejectsCleanly(code);
        }
    }

    // Same for V10 bodies (bare, sparse, general, entropy and pack kinds produced by the legacy
    // encoder): 500 seeded damaged bodies in valid frames from 40 seeded valid bodies.
    @Test
    void damagedV10BodiesInValidFramesFailOnlyWithIllegalArgument() {
        Random random = new Random(6161);
        List<byte[]> bodies = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            List<WaypointGroup> routes = RouteGen.routes(random, 1 + random.nextInt(3), 20, true);
            String code = WaypointCodec.encode(routes, RouteGen.options(random));
            String transport = code.substring(WaypointCodec.MAGIC.length());
            if (!V10Transport.looksLikeV10(transport)) continue;
            try {
                bodies.add(V10Transport.probe(transport).semantic());
            } catch (IOException notV10) {
                // V9 fallback
            }
        }
        assertFalse(bodies.isEmpty());
        for (int round = 0; round < 500 * SCALE; round++) {
            byte[] body = mutate(random, bodies.get(random.nextInt(bodies.size())));
            if (body.length == 0) continue;
            body[0] = (byte) ((body[0] & 0x70) | V9Wire.V10);
            assertRejectsCleanly(WaypointCodec.MAGIC + V10Transport.direct(body).transport());
        }
    }

    // Third-party JSON and arbitrary text through the universal decoder: only
    // IllegalArgumentException. 600 seeded structural mutations of every exporter's output.
    @Test
    void damagedThirdPartyExportsFailOnlyWithIllegalArgument() {
        Random random = new Random(8181);
        List<String> payloads = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            List<WaypointGroup> routes = RouteGen.routes(random, 1, 6, true);
            for (WaypointGroup route : routes) {
                route.setZoneId("hub");
                route.setRouteKind(WaypointGroup.RouteKind.REGULAR);
                if (route.name().isBlank()) route.setName("Route");
                if (route.isEmpty()) route.add(Waypoint.at(1, 2, 3));
            }
            for (WaypointExportCodec.Target target : WaypointExportCodec.Target.values()) {
                try {
                    payloads.add(ThirdParty.plainText(WaypointExportCodec.encode(routes,
                            WaypointCodec.Options.FULL_FIDELITY, target)));
                } catch (IllegalArgumentException unsupported) {
                    // names a target refuses
                }
            }
        }
        String tokens = "{}[]\",:0-1e9 tnfx\\";
        for (int round = 0; round < 600 * SCALE; round++) {
            StringBuilder text = new StringBuilder(payloads.get(random.nextInt(payloads.size())));
            int edits = 1 + random.nextInt(3);
            for (int e = 0; e < edits && !text.isEmpty(); e++) {
                int at = random.nextInt(text.length());
                switch (random.nextInt(4)) {
                    case 0 -> text.setCharAt(at, tokens.charAt(random.nextInt(tokens.length())));
                    case 1 -> text.insert(at, tokens.charAt(random.nextInt(tokens.length())));
                    case 2 -> text.deleteCharAt(at);
                    default -> text.setLength(at);
                }
            }
            assertRejectsCleanly(text.toString());
        }
    }

    // ---------------------------------------------------------------- third-party round trips

    // Exporting to another mod and importing back keeps every block coordinate and the order, for
    // every target, 100 seeded single routes (coordinates up to +-30,000,000) in zones every
    // target accepts. Exporting is also deterministic for every target except Skytils, whose
    // format stamps each point with the export time ("addedAt").
    @Test
    void thirdPartyExportsKeepCoordinatesAndOrder() {
        Random random = new Random(3030);
        for (int round = 0; round < 100 * SCALE; round++) {
            WaypointGroup route = ThirdParty.route(random);
            for (WaypointExportCodec.Target target : WaypointExportCodec.Target.values()) {
                String exported = WaypointExportCodec.encode(List.of(route), WaypointCodec.Options.FULL_FIDELITY, target);
                if (target != WaypointExportCodec.Target.SKYTILS) {
                    assertEquals(exported, WaypointExportCodec.encode(List.of(route),
                            WaypointCodec.Options.FULL_FIDELITY, target), target + " determinism");
                }
                List<WaypointGroup> imported = WaypointImporter.importAny(exported).groups();
                List<List<Integer>> coordinates = new ArrayList<>();
                for (WaypointGroup group : imported) coordinates.addAll(RouteGen.coordinates(group));
                assertEquals(RouteGen.coordinates(route), coordinates, target + " round " + round);
            }
        }
    }

    // Targets that carry names and colours give them back unchanged for names that are already
    // in the importers' normal form (trimmed, <= 64 chars, no formatting characters), and the
    // zone comes back for the zones each target names. 100 seeded routes.
    @Test
    void thirdPartyExportsKeepNamesColoursAndZone() {
        Random random = new Random(3131);
        for (int round = 0; round < 100 * SCALE; round++) {
            WaypointGroup route = ThirdParty.route(random);
            for (WaypointExportCodec.Target target : WaypointExportCodec.Target.values()) {
                if (target == WaypointExportCodec.Target.WAYPOINTER || target == WaypointExportCodec.Target.SKYHANNI) continue;
                String exported = WaypointExportCodec.encode(List.of(route), WaypointCodec.Options.FULL_FIDELITY, target);
                List<WaypointGroup> imported = WaypointImporter.importAny(exported).groups();
                assertEquals(1, imported.size(), target.toString());
                WaypointGroup back = imported.getFirst();
                assertEquals(route.zoneId(), back.zoneId(), target + " zone");
                for (int i = 0; i < route.size(); i++) {
                    Waypoint before = route.get(i);
                    Waypoint after = back.get(i);
                    if (target != WaypointExportCodec.Target.SKYTILS || before.hasName()) {
                        String expectedName = target == WaypointExportCodec.Target.ODIN && !before.hasName()
                                && route.loadMode() == WaypointGroup.LoadMode.SEQUENCE
                                ? Integer.toString(i + 1) : before.name();
                        assertEquals(expectedName, after.name(), target + " name " + i + " round " + round);
                    }
                    assertEquals(before.color() & 0xFFFFFF, after.color() & 0xFFFFFF, target + " colour " + i);
                }
            }
        }
    }

    // Label sanitising is a normalisation: idempotent, at most 64 chars, never leaves a lone
    // surrogate or a hidden character, and never starts or ends with whitespace. Exhaustive over
    // a run of 58..64 'a's followed by every string of length <= 4 over
    // {' ', ZWSP, emoji pair, lone high, lone low, 'b'} (31,920 inputs).
    @Test
    void sanitizeLabelIsANormalisation() {
        String[] pieces = {" ", "\u200B", "\uD83D\uDE00", "\uD83D", "\uDE00", "b"};
        for (int prefix = 58; prefix <= 64; prefix++) {
            String head = "a".repeat(prefix);
            for (int length = 0; length <= 4; length++) {
                int total = (int) Math.pow(pieces.length, length);
                for (int n = 0; n < total; n++) {
                    StringBuilder text = new StringBuilder(n % 2 == 0 ? head : " " + head);
                    int rest = n;
                    for (int i = 0; i < length; i++) {
                        text.append(pieces[rest % pieces.length]);
                        rest /= pieces.length;
                    }
                    String once = WaypointCodec.Options.sanitizeLabel(text.toString());
                    assertEquals(once, WaypointCodec.Options.sanitizeLabel(once));
                    assertTrue(once.length() <= WaypointCodec.Options.MAX_LABEL_CHARS);
                    assertEquals(once.strip(), once);
                    for (int i = 0; i < once.length(); i++) {
                        char c = once.charAt(i);
                        assertFalse(c == '\u200B');
                        if (Character.isHighSurrogate(c)) assertTrue(Character.isLowSurrogate(once.charAt(++i)));
                        else assertFalse(Character.isLowSurrogate(c));
                    }
                }
            }
        }
    }

    // withoutAngleBrackets is a normalisation that keeps meaning: idempotent, removes every angle
    // bracket from V10/V11 codes, leaves every other kind of text unchanged. 150 seeded codes of
    // every kind plus third-party and junk text.
    @Test
    void bracketFreeRespellingIsIdempotent() {
        Random random = new Random(606);
        List<String> texts = new ArrayList<>(validCodes(random, 120));
        texts.addAll(List.of("", "WP:", "WP:<<>>", "hello <3", "[Skyblocker-Waypoint-Data-V1]abc", "WP:!!!<"));
        for (String text : texts) {
            String once = UniversalShareCodec.withoutAngleBrackets(text);
            assertEquals(once, UniversalShareCodec.withoutAngleBrackets(once));
            boolean frame = text.startsWith(WaypointCodec.MAGIC)
                    && (V11Codec.isPayload(text) || V10Transport.looksLikeV10(text.substring(3)) && ShareCodes.decodesToWaypoints(text));
            if (!frame) continue;
            assertFalse(V10Transport.hasAngleBracket(once.substring(WaypointCodec.MAGIC.length())), text);
            assertEquals(V11Codec.fingerprint(WaypointCodec.decodeFull(text).groups(), "", List.of()),
                    V11Codec.fingerprint(WaypointCodec.decodeFull(once).groups(), "", List.of()));
        }
    }

    // A share whose routes hold no waypoints is never written, and a crafted one is not a valid
    // code and fails to import as EMPTY, for 0..3 empty routes.
    @Test
    void emptySharesAreRefusedBothWays() {
        Random random = new Random(606);
        for (int count = 0; count <= 3; count++) {
            List<WaypointGroup> routes = new ArrayList<>();
            for (int i = 0; i < count; i++) routes.add(WaypointGroup.create(RouteGen.name(random, true), "hub"));
            assertThrows(EmptyShareException.class,
                    () -> UniversalShareCodec.encodeWaypoints(routes, WaypointCodec.Options.FULL_FIDELITY));
            for (WaypointExportCodec.Target target : WaypointExportCodec.Target.values()) {
                assertThrows(EmptyShareException.class, () -> WaypointExportCodec.encode(
                        routes, WaypointCodec.Options.FULL_FIDELITY, target), target.name());
            }
            if (count == 0) continue;
            String crafted = UniversalShareCodec.shared(V11Codec.encodeBest(
                    routes, WaypointCodec.Options.FULL_FIDELITY, RouteLibraryMetadata.empty()));
            assertFalse(ShareCodes.decodesToWaypoints(crafted), crafted);
            IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                    () -> UniversalShareCodec.decode(crafted));
            assertEquals(ImportFailures.Kind.EMPTY, ImportFailures.classify(crafted, failure), crafted);
        }
    }

    // ---------------------------------------------------------------- helpers

    private static List<String> validCodes(Random random, int count) {
        List<String> codes = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            List<WaypointGroup> routes = RouteGen.routes(random, 1 + random.nextInt(3), 12, i % 8 == 2 || i % 8 == 3);
            if (EmptyShareException.isEmpty(routes)) routes.get(0).add(Waypoint.at(1, 2, 3));
            WaypointCodec.Options options = RouteGen.options(random);
            switch (i % 8) {
                case 0 -> codes.add(UniversalShareCodec.encodeWaypoints(routes, options));
                case 1 -> codes.add(UniversalShareCodec.withoutAngleBrackets(
                        UniversalShareCodec.encodeWaypoints(routes, options)));
                case 2 -> codes.add(WaypointCodec.encode(routes, options));
                case 3 -> codes.add(WaypointCodec.encodeCatalog(routes));
                case 4 -> codes.add(WaypointCodec.MAGIC + V11Codec.frame(V11Codec.encodeJsonBody(
                        V11Codec.project(routes, options), "", List.of())));
                case 5 -> codes.add(UniversalShareCodec.encodeCatalogReference("abc_DEF-" + i));
                case 6 -> {
                    WaypointGroup room = RouteGen.route(random, 6, true);
                    room.setZoneId("atlas");
                    room.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
                    if (room.isEmpty()) room.add(Waypoint.at(1, 70, 1));
                    codes.add(UniversalShareCodec.encodeDungeon(List.of(room)));
                }
                default -> codes.add(UniversalShareCodec.encodeConfig(new com.babbur.waypointer.config.WaypointerConfig()));
            }
        }
        return codes;
    }

    private static byte[] mutate(Random random, byte[] original) {
        byte[] body = original.clone();
        switch (random.nextInt(5)) {
            case 0 -> body[random.nextInt(body.length)] ^= (byte) (1 << random.nextInt(8));
            case 1 -> {
                for (int i = 0; i < 1 + random.nextInt(4); i++) body[random.nextInt(body.length)] = (byte) random.nextInt(256);
            }
            case 2 -> body = Arrays.copyOf(body, 1 + random.nextInt(body.length));
            case 3 -> {
                body = Arrays.copyOf(body, body.length + 1 + random.nextInt(8));
                for (int i = original.length; i < body.length; i++) body[i] = (byte) random.nextInt(256);
            }
            default -> {
                int at = 1 + random.nextInt(Math.max(1, body.length - 1));
                if (at < body.length) {
                    byte[] shorter = new byte[body.length - 1];
                    System.arraycopy(body, 0, shorter, 0, at);
                    System.arraycopy(body, at + 1, shorter, at, body.length - at - 1);
                    body = shorter;
                }
            }
        }
        return body;
    }

    static void assertRejectsCleanly(String text) {
        try {
            UniversalShareCodec.decode(text);
        } catch (IllegalArgumentException rejected) {
            // the documented failure
        } catch (Throwable other) {
            fail("UniversalShareCodec.decode threw " + other + " for " + preview(text), other);
        }
        if (WaypointCodec.isCodecString(text)) {
            try {
                WaypointCodec.decodeFull(text);
            } catch (IllegalArgumentException rejected) {
                // the documented failure
            } catch (Throwable other) {
                fail("WaypointCodec.decodeFull threw " + other + " for " + preview(text), other);
            }
            try {
                WaypointCodec.peekLabel(text);
                ShareCodes.decodesToWaypoints(text);
            } catch (Throwable other) {
                fail("peekLabel/decodesToWaypoints threw " + other + " for " + preview(text), other);
            }
        }
    }

    static String preview(String text) {
        return text.length() > 400 ? text.substring(0, 400) + "...(" + text.length() + ")" : text;
    }

    /** Seeded route generator covering what a share can carry. */
    static final class RouteGen {
        static final String[] ZONES = {"hub", "crystal_hollows", "dwarven_mines", "the_park", "garden",
                "custom_island_name", "mineshaft_topaz_1", "mineshaft_crystal",
                "crystal_hollows_structure_fairy_grotto", "crystal_hollows_structure_mines_of_divan",
                "dungeon_f7", "dungeon_m3", "unknown", "lotus_atoll", "private_world", "rift", "dynamic"};
        static final String[] SAFE_NAMES = {"", "1", "42", "007", "Route", "ナビ ✨", "\"quoted\"",
                "back\\slash", "<3 o/ ~", "emoji 😀", "&aGreen", "  spaced  ", "x".repeat(70), "-5", "1.5"};
        static final String[] UNSAFE_NAMES = {"line\nbreak", "tab\tx", "§kmagic", "y".repeat(300), "\u0000nul",
                "half \uD83D", "\uDE00half", "a\uD83Db"};

        static String pick(Random random, String[] values) {
            return values[random.nextInt(values.length)];
        }

        static String name(Random random, boolean safe) {
            if (!safe && random.nextInt(10) == 0) return pick(random, UNSAFE_NAMES);
            return pick(random, SAFE_NAMES);
        }

        static List<WaypointGroup> routes(Random random, int count, int maxWaypoints, boolean safe) {
            List<WaypointGroup> out = new ArrayList<>();
            for (int i = 0; i < count; i++) out.add(route(random, maxWaypoints, safe));
            return out;
        }

        static WaypointGroup route(Random random, int maxWaypoints, boolean safe) {
            boolean room = random.nextInt(8) == 0;
            WaypointGroup group = WaypointGroup.create(name(random, safe), room ? "atlas" : pick(random, ZONES));
            if (room) group.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
            group.setLoadMode(random.nextBoolean() ? WaypointGroup.LoadMode.SEQUENCE : WaypointGroup.LoadMode.STATIC);
            group.setSkipAheadEnabled(random.nextBoolean());
            if (random.nextBoolean()) group.setDefaultRadius(pickRadius(random, true));
            if (random.nextInt(3) == 0) group.setStaticColor(random.nextInt(1 << 24));
            if (random.nextInt(3) == 0) group.setGradientStartColor(random.nextInt(1 << 24));
            if (random.nextInt(3) == 0) group.setGradientEndColor(random.nextInt(1 << 24));
            if (random.nextInt(4) == 0) group.setIcon(random.nextBoolean() ? "tag:diamond_pickaxe" : "minecraft:stone");
            if (random.nextInt(4) == 0) group.setStylePresetId("bright");
            if (random.nextInt(5) == 0) {
                group.setStyleOverride(new WaypointStyle(Map.of("showTracer", "false", "labelScale", "1.25",
                        "waypointOutlineThickness", "5.0")));
            }
            if (random.nextInt(12) == 0) {
                int[] palette = new int[WaypointPaint.PALETTE_SIZE];
                for (int i = 0; i < palette.length; i++) palette[i] = random.nextInt(1 << 24);
                byte[] pixels = new byte[6 * WaypointPaint.SIZE * WaypointPaint.SIZE];
                for (int i = 0; i < pixels.length; i++) pixels[i] = (byte) random.nextInt(WaypointPaint.PALETTE_SIZE);
                group.setPaint(new WaypointPaint(palette, pixels));
            }
            if (random.nextInt(6) == 0) group.setPaintEnabled(random.nextBoolean());
            int size = random.nextInt(8) == 0 ? 0 : 1 + random.nextInt(Math.max(1, maxWaypoints));
            int baseX = coordinate(random);
            int baseY = random.nextInt(320) - 64;
            int baseZ = coordinate(random);
            for (int i = 0; i < size; i++) group.add(waypoint(random, baseX, baseY, baseZ, safe));
            group.setGradientMode(WaypointGroup.GradientMode.values()[random.nextInt(WaypointGroup.GradientMode.values().length)]);
            if (random.nextInt(6) == 0 && size > 0) {
                List<Integer> colours = new ArrayList<>();
                for (int i = 0; i < size; i++) colours.add(random.nextInt(1 << 24));
                group.setManualColorSnapshot(colours);
            }
            return group;
        }

        static int coordinate(Random random) {
            return switch (random.nextInt(6)) {
                case 0 -> Waypoint.MIN_BLOCK_COORDINATE + random.nextInt(4);
                case 1 -> Waypoint.MAX_BLOCK_COORDINATE - random.nextInt(4);
                case 2 -> Waypoint.MIN_BLOCK_COORDINATE + random.nextInt(Waypoint.MAX_BLOCK_COORDINATE - Waypoint.MIN_BLOCK_COORDINATE);
                default -> random.nextInt(4000) - 2000;
            };
        }

        static int near(Random random, int base) {
            long value = random.nextInt(3) == 0 ? coordinate(random) : (long) base + random.nextInt(65) - 32;
            return (int) Math.max(Waypoint.MIN_BLOCK_COORDINATE, Math.min(Waypoint.MAX_BLOCK_COORDINATE, value));
        }

        static double pickRadius(Random random, boolean group) {
            double[] radii = {0.5, 2.25, 3.0, 4.5, 100.0, 0.0625, 7.3, 150.0, 1e-3};
            if (random.nextInt(4) == 0) return random.nextDouble() * 100;
            double radius = radii[random.nextInt(radii.length)];
            return group || radius != 0.5 ? radius : 0.0;
        }

        static Waypoint waypoint(Random random, int baseX, int baseY, int baseZ, boolean safe) {
            int x = near(random, baseX);
            int y = random.nextInt(5) == 0 ? near(random, baseY) : baseY + random.nextInt(40) - 20;
            int z = near(random, baseZ);
            int color = switch (random.nextInt(4)) {
                case 0 -> Waypoint.DEFAULT_COLOR;
                case 1 -> 0xFF000000 | random.nextInt(1 << 24);
                default -> random.nextInt(1 << 24);
            };
            int flags = switch (random.nextInt(5)) {
                case 0, 1 -> 0;
                case 2 -> -1;
                case 3 -> 1 << random.nextInt(22);
                default -> random.nextInt(1 << 22);
            };
            double radius = random.nextInt(3) == 0 ? pickRadius(random, false) : 0.0;
            Waypoint waypoint = random.nextInt(10) == 0
                    ? new Waypoint(x, y, z, name(random, safe), color, flags, radius, TempMode.TIME,
                    1_000_000L + random.nextInt(1000))
                    : new Waypoint(x, y, z, name(random, safe), color, flags, radius);
            if (random.nextInt(4) == 0) {
                waypoint = waypoint.withPreciseSixteenths(x * 16 + random.nextInt(16), y * 16 + random.nextInt(16),
                        z * 16 + random.nextInt(16));
            }
            if (random.nextInt(10) == 0) {
                waypoint = waypoint.withStyleOverride(new WaypointStyle(Map.of("labelScale", "1.5",
                        "showTracer", random.nextBoolean() ? "true" : "false")));
            }
            return waypoint;
        }

        static List<List<Integer>> coordinates(WaypointGroup group) {
            List<List<Integer>> out = new ArrayList<>();
            for (Waypoint waypoint : group.waypoints()) out.add(List.of(waypoint.x(), waypoint.y(), waypoint.z()));
            return out;
        }

        static WaypointCodec.Options options(Random random) {
            return switch (random.nextInt(6)) {
                case 0 -> WaypointCodec.Options.FULL_FIDELITY;
                case 1 -> WaypointCodec.Options.WITH_NAMES;
                case 2 -> WaypointCodec.Options.NO_NAMES;
                default -> WaypointCodec.Options.builder()
                        .includeNames(random.nextBoolean())
                        .includeColors(random.nextBoolean())
                        .includeRadii(random.nextBoolean())
                        .includeWaypointFlags(random.nextBoolean())
                        .includeGroupMeta(random.nextBoolean())
                        .includeZone(random.nextBoolean())
                        .label(random.nextInt(3) == 0 ? pick(random, SAFE_NAMES) : "")
                        .build();
            };
        }
    }

    /** Routes every third-party target can hold. */
    static final class ThirdParty {
        static final String[] ZONES = {"hub", "crystal_hollows", "dwarven_mines", "garden", "the_park",
                "spiders_den", "crimson_isle", "gold_mine"};
        static final String[] NAMES = {"", "A", "Gold 2", "ナビ", "quote \" mark", "x".repeat(64), "7"};

        static WaypointGroup route(Random random) {
            WaypointGroup group = WaypointGroup.create("Route " + random.nextInt(100), RouteGen.pick(random, ZONES));
            group.setLoadMode(random.nextBoolean() ? WaypointGroup.LoadMode.SEQUENCE : WaypointGroup.LoadMode.STATIC);
            int size = 1 + random.nextInt(25);
            for (int i = 0; i < size; i++) {
                int x = random.nextInt(3) == 0 ? random.nextInt(60_000_000) - 30_000_000 : random.nextInt(2000) - 1000;
                int y = random.nextInt(400) - 64;
                int z = random.nextInt(3) == 0 ? random.nextInt(60_000_000) - 30_000_000 : random.nextInt(2000) - 1000;
                double radius = random.nextInt(3) == 0 ? 1 + random.nextInt(9) : 0.0;
                group.add(new Waypoint(x, y, z, RouteGen.pick(random, NAMES), random.nextInt(1 << 24), 0, radius));
            }
            return group;
        }

        static String plainText(String exported) {
            return exported;
        }
    }

    @Test
    void generatorProducesWhatTheChecksNeed() {
        Random random = new Random(1);
        List<WaypointGroup> routes = RouteGen.routes(random, 50, 30, false);
        assertTrue(routes.stream().anyMatch(WaypointGroup::isEmpty));
        assertTrue(routes.stream().anyMatch(group -> group.routeKind() == WaypointGroup.RouteKind.DUNGEON));
        assertNotNull(UniversalShareCodec.encodeWaypoints(routes, WaypointCodec.Options.FULL_FIDELITY));
    }

    // Counterexamples found by this suite, now fixed.
    @Test
    void peekedLabelIsTheDecodedLabelForV11Shares() {
        WaypointGroup route = WaypointGroup.create("Route", "hub");
        route.add(Waypoint.at(0, 70, 0));
        String code = UniversalShareCodec.encodeWaypoints(List.of(route), WaypointCodec.Options.FULL_FIDELITY);
        String decoded = V11Codec.decode(code).label();
        assertEquals(decoded == null || decoded.isBlank() ? java.util.Optional.empty()
                : java.util.Optional.of(decoded), WaypointCodec.peekLabel(code));
    }

    @Test
    void v11SharesCannotCarryFormattingOrControlCharactersInNames() {
        WaypointGroup route = WaypointGroup.create((char) 0xA7 + "kObf" + (char) 10 + "New line", "hub");
        route.add(new Waypoint(1, 2, 3, (char) 0xA7 + "4red" + (char) 0x202E + "rtl" + (char) 0, 0x123456, 0, 0));
        String code = UniversalShareCodec.encodeWaypoints(List.of(route), WaypointCodec.Options.FULL_FIDELITY);
        WaypointGroup imported = V11Codec.decode(code).groups().get(0);
        assertFalse(imported.name().indexOf(0xA7) >= 0 || imported.name().indexOf(10) >= 0);
        assertEquals("4redrtl", imported.get(0).name());
    }
}
