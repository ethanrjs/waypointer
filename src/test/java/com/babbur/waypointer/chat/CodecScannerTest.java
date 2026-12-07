package com.babbur.waypointer.chat;

import com.babbur.waypointer.codec.ShareCodes;
import com.babbur.waypointer.codec.SharePreviewLimitException;
import com.babbur.waypointer.codec.WaypointCodec;
import com.babbur.waypointer.util.AsciiStreamCodec;
import com.babbur.waypointer.codec.UniversalShareCodec;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class CodecScannerTest {

    @Test
    void recognizesUniversalV10DungeonKindBeforeApply() {
        WaypointGroup dungeon = WaypointGroup.create("Crypt", "crypt-a");
        dungeon.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        dungeon.add(new Waypoint(1, 70, 2, "Chest", 0xAA5500,
                Waypoint.FLAG_DUNGEON_SECRET, 0.0));
        String kindFour = UniversalShareCodec.encodeDungeon(List.of(dungeon));

        CodecScanner.Match match = CodecScanner.scan("share " + kindFour).getFirst();

        assertTrue(match.valid());
        assertEquals(kindFour, match.text());
        assertEquals(UniversalShareCodec.Type.DUNGEON, match.type());
        assertInstanceOf(UniversalShareCodec.DungeonRoutes.class,
                UniversalShareCodec.decode(match.text()));
    }

    @Test
    void recognizesValidV10ConfigAndExistingV9RouteShares() {
        WaypointerConfig config = new WaypointerConfig();
        config.setShowTracer(false);
        String kindThree = UniversalShareCodec.encodeConfig(config);
        String v9 = sampleExport();

        CodecScanner.Match configMatch = CodecScanner.scan(kindThree).getFirst();
        assertTrue(configMatch.valid());
        assertEquals(UniversalShareCodec.Type.CONFIG, configMatch.type());
        assertInstanceOf(UniversalShareCodec.Configuration.class,
                UniversalShareCodec.decode(configMatch.text()));

        CodecScanner.Match routeMatch = CodecScanner.scan(v9).getFirst();
        assertTrue(routeMatch.valid());
        assertEquals(UniversalShareCodec.Type.WAYPOINTS, routeMatch.type());
        assertInstanceOf(UniversalShareCodec.Waypoints.class,
                UniversalShareCodec.decode(routeMatch.text()));
    }

    @Test
    void surfacesCommittedButSemanticallyInvalidKindThreeAsInvalid() {
        String malformed = committedInvalidBooleanConfig();
        assertThrows(IllegalArgumentException.class, () -> UniversalShareCodec.decode(malformed));

        List<CodecScanner.Match> matches = CodecScanner.scan(malformed);

        assertEquals(1, matches.size());
        assertEquals(malformed, matches.getFirst().text());
        assertFalse(matches.getFirst().valid());
        assertNull(matches.getFirst().type());
    }

    @Test
    void detectsExportEmbeddedInChatLine() {
        String export = sampleExport();
        String message = "Hey, try this route: " + export + " -- boss skip";
        List<CodecScanner.Match> matches = CodecScanner.scan(message);

        assertEquals(1, matches.size(), "should detect exactly one codec in a plain chat line");
        CodecScanner.Match m = matches.get(0);
        assertEquals(export, m.text(),
                "extracted text must match the codec exactly; surrounding chat must not leak in");
    }

    @Test
    void aRouteCodesLabelComesWithItsMatch() {
        WaypointGroup first = WaypointGroup.create("First", "hub");
        first.add(new Waypoint(10, 70, 20, "", Waypoint.DEFAULT_COLOR, 0, 0));
        WaypointGroup second = WaypointGroup.create("Second", "hub");
        second.add(new Waypoint(12, 71, 25, "", Waypoint.DEFAULT_COLOR, 0, 0));
        String labeled = UniversalShareCodec.encodeWaypoints(List.of(first, second),
                WaypointCodec.Options.FULL_FIDELITY.toBuilder().label("Mining pack").build());

        assertEquals("Mining pack", CodecScanner.scan("try " + labeled).getFirst().label());
        assertEquals("", CodecScanner.scan(sampleExport()).getFirst().label());
        assertEquals("", CodecScanner.scan("WP:definitely-not-a-code").getFirst().label());
    }

    @Test
    void aShortCodeForAHugeRouteIsOfferedWithoutBeingUnpacked() {
        WaypointGroup route = WaypointGroup.create("Stack", "hub");
        route.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        List<Waypoint> same = new ArrayList<>();
        for (int i = 0; i < CodecScanner.MAX_CHECKED_WAYPOINTS + 1; i++) same.add(Waypoint.at(1, 64, 1));
        route.addAll(same);
        String code = UniversalShareCodec.encodeWaypoints(List.of(route),
                WaypointCodec.Options.FULL_FIDELITY.toBuilder().label("Stack").build());
        assertTrue(code.length() <= 256, "fits a chat line: " + code.length());
        assertThrows(SharePreviewLimitException.class,
                () -> UniversalShareCodec.decodeForPreview(code, CodecScanner.MAX_CHECKED_WAYPOINTS));

        CodecScanner.Match match = CodecScanner.scan(code).getFirst();

        assertTrue(match.valid());
        assertEquals(UniversalShareCodec.Type.WAYPOINTS, match.type());
        assertEquals("Stack", match.label());
        assertInstanceOf(UniversalShareCodec.Waypoints.class, UniversalShareCodec.decode(match.text()),
                "the import still decodes it in full");
    }

    @Test
    void ignoresLegacyPrefixes() {

        assertTrue(CodecScanner.scan("route: WPTR1:AAAABBBBCCCCDDDD").isEmpty());
        assertTrue(CodecScanner.scan("route: WP2:AAAABBBBCCCCDDDD").isEmpty());
        assertTrue(CodecScanner.scan("route: WP3:AAAABBBBCCCCDDDD").isEmpty());
    }

    @Test
    void extractedMatchDecodesCleanly() {
        String export = sampleExport();
        String chat = "check this -> " + export + " GG";
        CodecScanner.Match m = CodecScanner.scan(chat).get(0);

        List<WaypointGroup> decoded = WaypointCodec.decode(m.text());
        assertFalse(decoded.isEmpty());
    }

    @Test
    void ignoresBareMagicWithoutBody() {
        assertTrue(CodecScanner.scan("just go to WP:").isEmpty());
        assertTrue(CodecScanner.scan("WP: ").isEmpty());
        assertTrue(CodecScanner.scan("WP:ab").isEmpty(), "body under MIN_BODY chars must be rejected");
    }

    @Test
    void handlesMultipleCodecsInOneMessage() {
        String a = sampleExport();
        String b = sampleExport();
        String chat = "two routes: " + a + " | " + b;

        List<CodecScanner.Match> matches = CodecScanner.scan(chat);
        assertEquals(2, matches.size(), "both codecs should be detected when separated by non-codec text");
    }

    @Test
    void capsMatchesPerMessageAtThree() {
        String export = sampleExport();
        String chat = String.join(" | ", export, export, export, export);

        List<CodecScanner.Match> matches = CodecScanner.scan(chat);

        assertEquals(3, matches.size(), "chat scanner should cap per-message work at three route payloads");
        assertTrue(matches.stream().allMatch(CodecScanner.Match::valid),
                "the cap should not mark accepted valid payloads as invalid");
    }

    @Test
    void extractsAtStartAndEndOfMessage() {
        String export = sampleExport();

        assertEquals(1, CodecScanner.scan(export).size(),
                "codec alone as the whole message must still match");
        assertEquals(1, CodecScanner.scan(export + " trailing").size(),
                "codec at start followed by text must still match");
        assertEquals(1, CodecScanner.scan("leading " + export).size(),
                "codec at end of message must still match");
    }

    @Test
    void emptyAndShortInputsReturnEmpty() {
        assertTrue(CodecScanner.scan(null).isEmpty());
        assertTrue(CodecScanner.scan("").isEmpty());
        assertTrue(CodecScanner.scan("hello world").isEmpty());
    }

    @Test
    void doesNotMatchUnrelatedTextContainingMagicSubstring() {
        assertTrue(CodecScanner.scan("WP isn't a codec without a colon").isEmpty());
        assertTrue(CodecScanner.scan("visit exampleWP").isEmpty());
        assertTrue(CodecScanner.scan("check /wp help for more").isEmpty(),
                "unrelated slash commands that happen to contain 'wp' must not match");
    }

    @Test
    void extractsExportBeforeClausePunctuationAfterGreedyBody() {
        String export = sampleExport();

        String afterComma = "Try " + export + ", then head north";
        List<CodecScanner.Match> a = CodecScanner.scan(afterComma);
        assertEquals(1, a.size());
        assertEquals(export, a.get(0).text(), "trailing clause punctuation must not be part of the payload");

        String paren = "(" + export + ") for you";
        List<CodecScanner.Match> b = CodecScanner.scan(paren);
        assertEquals(1, b.size());
        assertEquals(export, b.get(0).text(), "closing paren after export must not be absorbed");
    }

    @Test
    void truncatedChatExportIsReportedAsInvalidButCompleteExportImports() {
        String invalid = truncatedRealChatExport();
        String valid = invalid + "!";

        assertFalse(ShareCodes.decodesToWaypoints(invalid),
                "fixture without the final character should stay invalid");
        assertTrue(ShareCodes.decodesToWaypoints(valid),
                "fixture with the final character should be a valid route export");

        List<CodecScanner.Match> invalidMatches = CodecScanner.scan("Babbur: " + invalid);
        assertEquals(1, invalidMatches.size());
        assertEquals(invalid, invalidMatches.get(0).text());
        assertFalse(invalidMatches.get(0).valid(),
                "truncated WP: bodies should render an invalid marker, not disappear");

        List<CodecScanner.Match> validMatches = CodecScanner.scan("Babbur: " + valid);
        assertEquals(1, validMatches.size());
        assertEquals(valid, validMatches.get(0).text());
        assertTrue(validMatches.get(0).valid(),
                "the same payload with its final character should stay importable");
    }

    @Test
    void detectsCodecImmediatelyAfterClausePunctuation() {
        String export = sampleExport();
        String message = "As I said," + export + " works great";
        List<CodecScanner.Match> matches = CodecScanner.scan(message);
        assertEquals(1, matches.size());
        assertEquals(export, matches.get(0).text());
    }

    @Test
    void rejectsMagicMidWordWhenPrecedingCharIsAsciiAlphanumeric() {

        String export = sampleExport();
        assertTrue(CodecScanner.scan("file" + export).isEmpty(),
                "magic preceded by ASCII alphanumeric must not match");
        assertTrue(CodecScanner.scan("helloWP:" + export.substring(3)).isEmpty(),
                "magic glued to a preceding word must not match");
        assertEquals(1, CodecScanner.scan("hello " + export).size(),
                "magic with a whitespace boundary must still match");
    }

    @Test
    void boundsDecoderWorkForLargeInvalidCandidates() {
        AtomicInteger validations = new AtomicInteger();
        String message = "WP:" + "A".repeat(1_000_000);

        List<CodecScanner.Match> matches = CodecScanner.scan(message, candidate -> {
            validations.incrementAndGet();
            return false;
        });

        assertEquals(1, matches.size());
        assertEquals(256, matches.get(0).text().length(),
                "scanner should expose only a realistic chat-sized invalid payload");
        assertFalse(matches.get(0).valid());
        assertEquals(1, validations.get(),
                "an invalid alphabet run must not trigger a decoder call for every suffix");
    }

    @Test
    void limitsValidationToGreedyCandidateAndKnownSuffixes() {
        AtomicInteger validations = new AtomicInteger();
        String message = "WP:abcdef)))";

        List<CodecScanner.Match> matches = CodecScanner.scan(message, candidate -> {
            validations.incrementAndGet();
            return candidate.equals("WP:abcdef");
        });

        assertEquals(1, matches.size());
        assertEquals("WP:abcdef", matches.get(0).text());
        assertTrue(matches.get(0).valid());
        assertEquals(4, validations.get(),
                "validation should be capped at the greedy candidate plus three suffix trims");
    }

    @Test
    void classificationCacheReusesValidAndInvalidResultsForExactPayloads() {
        AtomicInteger loads = new AtomicInteger();
        CodecScanner.ClassificationCache cache = new CodecScanner.ClassificationCache(
                4, 256, payload -> {
                    loads.incrementAndGet();
                    return new CodecScanner.Classification(
                            payload.equals("valid") ? UniversalShareCodec.Type.CONFIG : null);
                });

        CodecScanner.Classification valid = cache.classify(new String("valid"));
        CodecScanner.Classification validAgain = cache.classify(new String("valid"));
        CodecScanner.Classification invalid = cache.classify("invalid");
        CodecScanner.Classification invalidAgain = cache.classify(new String("invalid"));

        assertTrue(valid.valid());
        assertEquals(UniversalShareCodec.Type.CONFIG, valid.type());
        assertSame(valid, validAgain);
        assertFalse(invalid.valid());
        assertNull(invalid.type());
        assertSame(invalid, invalidAgain);
        assertEquals(2, loads.get(), "valid and negative results should each load once");
    }

    @Test
    void classificationCacheIsLruBoundedAndSkipsOversizedPayloads() {
        AtomicInteger loads = new AtomicInteger();
        CodecScanner.ClassificationCache cache = new CodecScanner.ClassificationCache(
                2, 4, payload -> {
                    loads.incrementAndGet();
                    return new CodecScanner.Classification(UniversalShareCodec.Type.WAYPOINTS);
                });

        cache.classify("A");
        cache.classify("B");
        cache.classify("A");
        cache.classify("C");
        cache.classify("A");
        cache.classify("B");
        cache.classify("12345");
        cache.classify("12345");

        assertEquals(2, cache.size());
        assertEquals(6, loads.get(),
                "A survives the first eviction, B is reloaded, and oversized keys do not cache");
    }

    @Test
    void classificationCacheSerializesConcurrentMissesForOnePayload() throws Exception {
        AtomicInteger loads = new AtomicInteger();
        CountDownLatch loaderStarted = new CountDownLatch(1);
        CountDownLatch releaseLoader = new CountDownLatch(1);
        CodecScanner.ClassificationCache cache = new CodecScanner.ClassificationCache(
                8, 256, payload -> {
                    loads.incrementAndGet();
                    loaderStarted.countDown();
                    try {
                        assertTrue(releaseLoader.await(5, TimeUnit.SECONDS));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(interrupted);
                    }
                    return new CodecScanner.Classification(UniversalShareCodec.Type.DUNGEON);
                });

        ExecutorService workers = Executors.newFixedThreadPool(8);
        try {
            List<Future<CodecScanner.Classification>> futures = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                futures.add(workers.submit(() -> cache.classify("same")));
            }
            assertTrue(loaderStarted.await(5, TimeUnit.SECONDS));
            releaseLoader.countDown();
            for (Future<CodecScanner.Classification> future : futures) {
                CodecScanner.Classification result = future.get(5, TimeUnit.SECONDS);
                assertEquals(UniversalShareCodec.Type.DUNGEON, result.type());
            }
        } finally {
            releaseLoader.countDown();
            workers.shutdownNow();
        }
        assertEquals(1, loads.get(), "concurrent callers should share the in-flight classification");
    }

    private static String sampleExport() {
        WaypointGroup g = WaypointGroup.create("Sample", "hub");
        g.add(new Waypoint(10, 70, 20, "a", Waypoint.DEFAULT_COLOR, 0, 0));
        g.add(new Waypoint(12, 71, 25, "b", Waypoint.DEFAULT_COLOR, 0, 0));
        return WaypointCodec.encode(List.of(g));
    }

    private static String truncatedRealChatExport() {
        return "WP:12^)a&p|zWy@Ie3A~~MMKlKe'Zj]MZxf4}+H4U'P]yT%bJR:o{g_?i&4_&U>zNl6q%6$Ar=4=Juwb_=kgD!%'";
    }

    private static String committedInvalidBooleanConfig() {

        byte[] semantic = {0x3A, 0x08, 0x02};
        int crc = 0xFFFF;
        for (byte b : semantic) {
            crc ^= (b & 0xFF) << 8;
            for (int bit = 0; bit < 8; bit++) {
                crc = (crc & 0x8000) != 0 ? ((crc << 1) ^ 0x1021) : (crc << 1);
            }
            crc &= 0xFFFF;
        }
        byte[] sealed = Arrays.copyOf(semantic, semantic.length + 2);
        sealed[3] = (byte) (crc >>> 8);
        sealed[4] = (byte) crc;
        return "WP:" + escapeContextual(AsciiStreamCodec.encode(sealed));
    }

    private static String escapeContextual(String body) {
        StringBuilder escaped = new StringBuilder(body.length());
        for (int index = 0; index < body.length(); index++) {
            char current = body.charAt(index);
            char following = index + 1 < body.length() ? body.charAt(index + 1) : '\0';
            escaped.append(current);
            if ((current == '<' && (following == '3' || following == '~'))
                    || (current == 'o' && (following == '/' || following == '~'))) {
                escaped.append('~');
            }
        }
        return escaped.toString();
    }
}
