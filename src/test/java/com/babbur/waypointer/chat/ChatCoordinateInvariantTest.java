package com.babbur.waypointer.chat;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Invariants of chat coordinate detection: what the share formatter writes the scanner reads back,
 * the scanner's output shape, and the chat rewrite never altering the visible message.
 */
class ChatCoordinateInvariantTest {

    private static final long SEED = 0xC0_0CD5L;
    private static final Pattern INT = Pattern.compile("-?\\d+");
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]{3,16}");

    private static final String[] FRAGMENTS = {
            " ", "  ", ",", ", ", ";", "/", " / ", "-", ".", ":", "x: ", "y: ", "z: ", "X:", "Y :", "Z: ",
            "[MVP++] ", "[CHAT] ", "Babbur", ": ", "at ", "coords", "§a", "§r", "é", "漢", "🎃",
            "\t", "1,000", "3/4", "v1.2.3", "#", "(", ")", "|", "_", "٣", "１", "abc"
    };

    private static String number(Random r) {
        return switch (r.nextInt(5)) {
            case 0 -> Integer.toString(r.nextInt(400) - 64);
            case 1 -> Integer.toString(r.nextInt(60_001) - 30_000);
            case 2 -> Integer.toString(r.nextInt(10));
            case 3 -> Integer.toString(r.nextInt(2_000_000) - 1_000_000);
            default -> "-" + r.nextInt(100);
        };
    }

    private static String numberHeavy(Random r) {
        StringBuilder sb = new StringBuilder();
        int parts = r.nextInt(30);
        for (int i = 0; i < parts; i++) {
            switch (r.nextInt(6)) {
                case 0, 1 -> sb.append(number(r));
                case 2 -> {
                    // A likely coordinate: three numbers joined by scanner separators.
                    String[] seps = {" ", ", ", ",", "; ", "/", " ,  "};
                    sb.append(number(r)).append(seps[r.nextInt(seps.length)])
                            .append(number(r)).append(seps[r.nextInt(seps.length)]).append(number(r));
                }
                default -> sb.append(FRAGMENTS[r.nextInt(FRAGMENTS.length)]);
            }
        }
        return sb.toString();
    }

    private static String noAsciiDigits(Random r) {
        StringBuilder sb = new StringBuilder();
        int len = r.nextInt(60);
        for (int i = 0; i < len; i++) {
            char c = r.nextBoolean() ? (char) (0x20 + r.nextInt(0x5F)) : (char) r.nextInt(0xFFFF);
            if (c >= '0' && c <= '9') continue;
            sb.append(c);
        }
        return sb.toString();
    }

    // ChatCoordShare.format(x,y,z,label) scans back to (x,y,z) as its first match for every in-world
    // coordinate: boundary grid (7^3 points) x labels, plus 20k seeded coordinates and labels
    // (labels may hold numbers, coordinates, formatting codes and unicode).
    @Test
    void formattedShareScansBackToItsCoordinate() {
        int[] edgesXZ = {-30_000, -29_999, -1, 0, 1, 29_999, 30_000};
        int[] edgesY = {CoordScanner.MIN_Y, CoordScanner.MIN_Y + 1, -1, 0, 1, CoordScanner.MAX_Y - 1,
                CoordScanner.MAX_Y};
        List<String> labels = List.of("", "Home", "1 2 3", "x: 9, y: 9, z: 9", "-5", ".5", "§cRed", "   ");
        for (int x : edgesXZ) for (int y : edgesY) for (int z : edgesXZ) for (String label : labels) {
            assertFirstMatch(x, y, z, label);
        }
        Random r = new Random(SEED);
        for (int i = 0; i < 20_000; i++) {
            int x = r.nextInt(60_001) - 30_000;
            int y = CoordScanner.MIN_Y + r.nextInt(CoordScanner.MAX_Y - CoordScanner.MIN_Y + 1);
            int z = r.nextInt(60_001) - 30_000;
            String label = r.nextInt(4) == 0 ? null : numberHeavy(r);
            assertFirstMatch(x, y, z, label);
        }
    }

    private static void assertFirstMatch(int x, int y, int z, String label) {
        String line = ChatCoordShare.format(x, y, z, label);
        List<CoordScanner.Match> matches = CoordScanner.scanWithPositions(line);
        assertFalse(matches.isEmpty(), line);
        CoordScanner.Match first = matches.getFirst();
        assertEquals(new CoordScanner.Coord(x, y, z), first.coord(), line);
        assertEquals(0, first.start(), line);
        assertTrue(line.length() <= ChatCoordShare.MAX_MESSAGE_LENGTH, line);
    }

    // Text without ASCII digits never yields a coordinate (Java's \d is ASCII-only; Arabic-Indic and
    // fullwidth digits stay plain text). 20k seeded strings over the BMP.
    @Test
    void textWithoutDigitsNeverMatches() {
        Random r = new Random(SEED + 1);
        for (int i = 0; i < 20_000; i++) {
            String s = noAsciiDigits(r);
            assertTrue(CoordScanner.scanWithPositions(s).isEmpty(), s);
        }
        assertTrue(CoordScanner.scan(null).isEmpty());
        assertTrue(CoordScanner.scan("").isEmpty());
        assertTrue(CoordScanner.scan("١٢٣ ٤٥ ٦٧٨ １２ ３４ ５６").isEmpty());
    }

    // scanWithPositions returns at most MAX_MATCHES_PER_MESSAGE matches, sorted, non-overlapping,
    // inside the text, in world bounds, and each slice's own integers start with x, y, z.
    // 50k seeded number-heavy strings.
    @Test
    void matchesAreSortedDisjointBoundedAndFaithful() {
        Random r = new Random(SEED + 2);
        int total = 0;
        for (int i = 0; i < 50_000; i++) {
            String s = numberHeavy(r);
            List<CoordScanner.Match> ms = CoordScanner.scanWithPositions(s);
            assertTrue(ms.size() <= CoordScanner.MAX_MATCHES_PER_MESSAGE, s);
            int lastEnd = -1;
            for (CoordScanner.Match m : ms) {
                total++;
                assertTrue(m.start() >= 0 && m.start() < m.end() && m.end() <= s.length(), s);
                assertTrue(m.start() >= lastEnd, "overlap in " + s);
                lastEnd = m.end();
                assertTrue(m.y() >= CoordScanner.MIN_Y && m.y() <= CoordScanner.MAX_Y, s);
                assertTrue(Math.abs(m.x()) <= CoordScanner.MAX_HORIZONTAL, s);
                assertTrue(Math.abs(m.z()) <= CoordScanner.MAX_HORIZONTAL, s);
                Matcher ints = INT.matcher(s.substring(m.start(), m.end()));
                List<Integer> found = new ArrayList<>();
                while (ints.find()) found.add(Integer.parseInt(ints.group()));
                assertTrue(found.size() >= 3, s);
                assertEquals(List.of(m.x(), m.y(), m.z()), found.subList(0, 3), s);
            }
            assertEquals(CoordScanner.scan(s), ms.stream().map(CoordScanner.Match::coord).toList());
        }
        assertTrue(total > 1_000, "generator produces matches: " + total);
    }

    // Scanning is compositional across a hard separator: scan(a + " | " + b) is the first five of
    // scan(a) followed by scan(b) shifted. This pins the per-message cap (applied before overlap
    // removal) to "the first five coordinates in reading order". 30k seeded pairs.
    @Test
    void scanningComposesAcrossASeparator() {
        Random r = new Random(SEED + 3);
        String sep = " | ";
        for (int i = 0; i < 30_000; i++) {
            String a = numberHeavy(r);
            String b = numberHeavy(r);
            if (r.nextInt(4) == 0) a = "x: 1, y: 2, z: 3 4 5 ".repeat(1 + r.nextInt(7)) + a;
            String joined = a + sep + b;
            List<CoordScanner.Match> expected = new ArrayList<>(CoordScanner.scanWithPositions(a));
            int shift = a.length() + sep.length();
            for (CoordScanner.Match m : CoordScanner.scanWithPositions(b)) {
                expected.add(new CoordScanner.Match(m.start() + shift, m.end() + shift, m.x(), m.y(), m.z()));
            }
            if (expected.size() > CoordScanner.MAX_MATCHES_PER_MESSAGE) {
                expected = expected.subList(0, CoordScanner.MAX_MATCHES_PER_MESSAGE);
            }
            assertEquals(expected, CoordScanner.scanWithPositions(joined), joined);
        }
    }

    // The sender heuristic is total: any text and any coordinate offset (even out of range) gives ""
    // or a 3-16 char username token that appears before the offset. 30k seeded cases.
    @Test
    void senderNameIsTotalAndComesFromBeforeTheCoordinate() {
        Random r = new Random(SEED + 4);
        for (int i = 0; i < 30_000; i++) {
            String s = numberHeavy(r);
            int offset = r.nextInt(s.length() + 20) - 10;
            String name = assertDoesNotThrowGet(s, offset);
            if (name.isEmpty()) continue;
            assertTrue(USERNAME.matcher(name).matches(), name);
            int limit = Math.max(0, Math.min(offset, s.length()));
            assertTrue(s.substring(0, limit).contains(name), s + " @" + offset + " -> " + name);
        }
        assertEquals("", ChatCoordDetector.senderNameForChatTemp(null, 3));
    }

    private static String assertDoesNotThrowGet(String s, int offset) {
        String[] out = new String[1];
        assertDoesNotThrow(() -> out[0] = ChatCoordDetector.senderNameForChatTemp(s, offset), s);
        return out[0];
    }

    // Highlighting never changes what the player reads: for random multi-segment styled messages,
    // the rewritten message minus its block buttons is the original text, there is one button per
    // match that has a sender (none with the option off), and the clickable chips spell exactly the
    // matched slices. 3k seeded messages, each checked with the button on and off.
    @Test
    void highlightingPreservesTheVisibleText() throws Exception {
        Random r = new Random(SEED + 5);
        Method onMessage = ChatCoordDetector.class.getDeclaredMethod("onMessage", Component.class, boolean.class);
        onMessage.setAccessible(true);
        int highlighted = 0;
        for (int i = 0; i < 3_000; i++) {
            MutableComponent msg = Component.empty();
            int segments = 1 + r.nextInt(6);
            String prefix = r.nextBoolean() ? "[MVP+] Name_" + r.nextInt(100) + ": " : "";
            if (!prefix.isEmpty()) msg.append(Component.literal(prefix).withStyle(ChatFormatting.AQUA));
            for (int k = 0; k < segments; k++) {
                String text = numberHeavy(r);
                ChatFormatting color = ChatFormatting.values()[r.nextInt(16)];
                msg.append(Component.literal(text).withStyle(color));
            }
            String flat = msg.getString();
            List<CoordScanner.Match> matches = CoordScanner.scanWithPositions(flat);
            StringBuilder expectedChips = new StringBuilder();
            int withSender = 0;
            for (CoordScanner.Match match : matches) {
                expectedChips.append(flat, match.start(), match.end());
                if (!ChatCoordDetector.senderNameForChatTemp(flat, match.start()).isBlank()) withSender++;
            }
            for (boolean button : new boolean[] {false, true}) {
                WaypointerConfig config = new WaypointerConfig();
                config.setChatCoordDetection(true);
                config.setAutoAddChatTempWaypoints(false);
                config.setShowChatCoordBlockButton(button);
                ChatCoordDetector detector = new ChatCoordDetector(config, new ActiveGroupManager());
                Component out = (Component) onMessage.invoke(detector, msg, false);
                Runs runs = runs(out);
                assertEquals(flat, runs.withoutButtons.toString(), flat);
                assertEquals(expectedChips.toString(), runs.chips.toString(), flat);
                assertEquals(button ? withSender : 0, runs.buttons, flat);
                if (!matches.isEmpty()) highlighted++;
            }
        }
        assertTrue(highlighted > 500, "generator produces highlighted messages: " + highlighted);
    }

    private static final class Runs {
        final StringBuilder withoutButtons = new StringBuilder();
        final StringBuilder chips = new StringBuilder();
        int buttons;
    }

    /** Chips are underlined clickable runs; buttons are clickable runs that are not underlined. */
    private static Runs runs(Component component) {
        Runs out = new Runs();
        component.visit((FormattedText.StyledContentConsumer<Void>) (style, text) -> {
            if (text.isEmpty()) return Optional.empty();
            boolean clickable = style.getClickEvent() != null;
            if (clickable && !style.isUnderlined()) {
                out.buttons++;
                return Optional.empty();
            }
            out.withoutButtons.append(text);
            if (clickable) out.chips.append(text);
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }
}
