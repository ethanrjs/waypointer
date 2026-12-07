package com.babbur.waypointer.chat;

import com.babbur.waypointer.text.CoordScanner;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class CoordScannerTest {

    @Test
    void parsesBasicSpaceSeparatedTriple() {
        List<CoordScanner.Coord> coords = CoordScanner.scan("Meet me at 100 64 -200 by the spawn");
        assertEquals(1, coords.size());
        assertEquals(new CoordScanner.Coord(100, 64, -200), coords.get(0));
    }

    @Test
    void parsesCommaSeparatedTriple() {
        List<CoordScanner.Coord> coords = CoordScanner.scan("[Coords] -42, 80, 17");
        assertEquals(1, coords.size());
        assertEquals(new CoordScanner.Coord(-42, 80, 17), coords.get(0));
    }

    @Test
    void parsesMixedSeparators() {
        List<CoordScanner.Coord> coords = CoordScanner.scan("Boss spawns at 250, 70 -310 every minute");
        assertEquals(1, coords.size());
        assertEquals(new CoordScanner.Coord(250, 70, -310), coords.get(0));
    }

    @Test
    void parsesExplicitSlashSeparatedTriple() {
        List<CoordScanner.Coord> coords = CoordScanner.scan("Boss spawns at 250/70/-310 every minute");
        assertEquals(1, coords.size());
        assertEquals(new CoordScanner.Coord(250, 70, -310), coords.get(0));
    }

    @Test
    void rejectsFractionLikeMixedSlashSeparator() {
        assertTrue(CoordScanner.scan("3 99/100").isEmpty(),
                "progress/fraction text must not be detected as a coordinate");
        assertTrue(CoordScanner.scan("3, 99/100").isEmpty());
        assertTrue(CoordScanner.scan("3/99 100").isEmpty());
    }

    @Test
    void rejectsYOutOfMinecraftRange() {
        assertTrue(CoordScanner.scan("Score: 5000 9999 250").isEmpty(),
                "y=9999 must be rejected as out of Minecraft Y range");
        assertTrue(CoordScanner.scan("Players online: 50 500 75").isEmpty(),
                "y=500 must be rejected as out of Minecraft Y range");
    }

    @Test
    void rejectsHorizontalMagnitudesTooLarge() {
        assertTrue(CoordScanner.scan("Top players: 50000 50 60000").isEmpty());
    }

    @Test
    void doesNotMatchInsideDecimalsOrVersions() {
        assertTrue(CoordScanner.scan("Server v26.1.2 running").isEmpty());
        assertTrue(CoordScanner.scan("Latency 12.5 14.3 11.1 ms").isEmpty());
    }

    @Test
    void capsMatchesPerMessage() {
        StringBuilder spam = new StringBuilder();
        for (int i = 0; i < 20; i++) spam.append("at ").append(i).append(" 70 ").append(i + 1).append(" ");

        List<CoordScanner.Coord> coords = CoordScanner.scan(spam.toString());

        assertEquals(CoordScanner.MAX_MATCHES_PER_MESSAGE, coords.size(),
                "Scanner must cap chips per message to keep chat readable");
    }

    @Test
    void emptyOrNullInputIsSafe() {
        assertTrue(CoordScanner.scan("").isEmpty());
        assertTrue(CoordScanner.scan(null).isEmpty());
    }

    @Test
    void allowsMultipleCoordsWhenLegitimate() {
        List<CoordScanner.Coord> coords = CoordScanner.scan(
                "Route: 10 70 20 -> 30 70 40 -> 50 70 60");
        assertEquals(3, coords.size());
        assertEquals(new CoordScanner.Coord(10, 70, 20),  coords.get(0));
        assertEquals(new CoordScanner.Coord(30, 70, 40),  coords.get(1));
        assertEquals(new CoordScanner.Coord(50, 70, 60),  coords.get(2));
    }

    @Test
    void supportsNegativeWorldCoordinates() {
        List<CoordScanner.Coord> coords = CoordScanner.scan("Found at -1234, 12, -5678");
        assertEquals(1, coords.size());
        assertEquals(new CoordScanner.Coord(-1234, 12, -5678), coords.get(0));
    }

    @Test
    void rejectsThousandsSeparatedCoinAmounts() {
        assertTrue(
                CoordScanner.scan("You have just received 1,145,926 coins as interest in your co-op bank account!").isEmpty(),
                "bank-interest coin counts must not be decorated as coordinates");
        assertTrue(CoordScanner.scan("Sold items for 12,345,678 coins").isEmpty());
        assertTrue(CoordScanner.scan("Jackpot: 1,000,000 coins!").isEmpty());
    }

    @Test
    void stillAcceptsCommaSpaceCoordsNearThousandsShape() {
        List<CoordScanner.Coord> coords = CoordScanner.scan("Meet at 100, 145, 926");
        assertEquals(1, coords.size());
        assertEquals(new CoordScanner.Coord(100, 145, 926), coords.get(0));
    }

    @Test
    void rejectsThousandsSeparatedNumberMixedInSentence() {
        assertTrue(CoordScanner.scan("Cleared dungeon, earned 2,500,400 xp today").isEmpty());
    }

    @Test
    void parsesLabeledFormatWithSpaces() {
        List<CoordScanner.Coord> coords = CoordScanner.scan("Meet me at x: 100, y: 64, z: -200 by spawn");
        assertEquals(1, coords.size());
        assertEquals(new CoordScanner.Coord(100, 64, -200), coords.get(0));
    }

    @Test
    void parsesLabeledFormatUppercaseNoSpaces() {
        List<CoordScanner.Coord> coords = CoordScanner.scan("Boss at X:100,Y:64,Z:-200 right now");
        assertEquals(1, coords.size());
        assertEquals(new CoordScanner.Coord(100, 64, -200), coords.get(0));
    }

    @Test
    void parsesLabeledFormatNegativeValues() {
        List<CoordScanner.Coord> coords = CoordScanner.scan("warp here -- x: -1234, y: 12, z: -5678");
        assertEquals(1, coords.size());
        assertEquals(new CoordScanner.Coord(-1234, 12, -5678), coords.get(0));
    }

    @Test
    void parsesLabeledFormatWithExtraPaddingAroundPunctuation() {
        List<CoordScanner.Coord> coords = CoordScanner.scan("x : 100 , y : 64 , z : -200");
        assertEquals(1, coords.size());
        assertEquals(new CoordScanner.Coord(100, 64, -200), coords.get(0));
    }

    @Test
    void labeledFormatReturnsMatchSpanningFullCallout() {
        List<CoordScanner.Match> matches = CoordScanner.scanWithPositions("see x: 100, y: 64, z: -200 ok");
        assertEquals(1, matches.size());
        CoordScanner.Match match = matches.get(0);
        assertEquals(4, match.start(), "match should start at the leading 'x'");
        assertEquals(26, match.end(), "match should end after the final '0' of -200");
    }

    @Test
    void labeledFormatRejectsDecimals() {
        assertTrue(CoordScanner.scan("x: 100.5, y: 64, z: -200").isEmpty());
        assertTrue(CoordScanner.scan("x: 100, y: 64.0, z: -200").isEmpty());
        assertTrue(CoordScanner.scan("x: 100, y: 64, z: -200.5").isEmpty());
    }

    @Test
    void labeledFormatRejectsThousandsSeparatedXValue() {
        assertTrue(CoordScanner.scan("x: 1,000, y: 64, z: 0").isEmpty());
    }

    @Test
    void labeledFormatRejectsYOutOfMinecraftRange() {
        assertTrue(CoordScanner.scan("x: 100, y: 9999, z: -200").isEmpty());
        assertTrue(CoordScanner.scan("x: 100, y: -500, z: -200").isEmpty());
    }

    @Test
    void labeledFormatRejectsHorizontalMagnitudesTooLarge() {
        assertTrue(CoordScanner.scan("x: 50000, y: 64, z: 60000").isEmpty());
    }

    @Test
    void labeledFormatDoesNotMatchWhenAxisLetterIsInsideAWord() {
        assertTrue(CoordScanner.scan("Trax: 100, y: 64, z: -200").isEmpty());
        assertTrue(CoordScanner.scan("max: 100, y: 64, z: -200").isEmpty());
    }

    @Test
    void labeledFormatRequiresCorrectAxisOrder() {
        assertTrue(CoordScanner.scan("y: 64, x: 100, z: -200").isEmpty());
        assertTrue(CoordScanner.scan("x: 100, x: 64, x: -200").isEmpty());
    }

    @Test
    void datesAreNotCoordinates() {
        assertTrue(CoordScanner.scan("event ends 12/25/2024").isEmpty());
        assertTrue(CoordScanner.scan("since 2024/12/25").isEmpty());
        assertEquals(List.of(new CoordScanner.Coord(100, 64, 200)), CoordScanner.scan("at 100/64/200"));
    }

    @Test
    void labeledAndBareFormatsCoexistInOneMessage() {
        List<CoordScanner.Match> matches = CoordScanner.scanWithPositions(
                "x: 100, y: 64, z: -200 vs the older 250, 70, -310 callout");
        assertEquals(2, matches.size());
        assertEquals(new CoordScanner.Coord(100, 64, -200), matches.get(0).coord());
        assertEquals(new CoordScanner.Coord(250, 70, -310), matches.get(1).coord());
        assertTrue(matches.get(0).start() < matches.get(1).start(),
                "matches must be returned in left-to-right chat order");
    }

    @Test
    void chatTempSenderNameUsesLastUsernameBeforeColon() {
        String message = "[334] MVP++ Babbur: x: 1, y: 1, z: 1";
        int coordStart = message.indexOf("x:");

        assertEquals("Babbur", ChatCoordDetector.senderNameForChatTemp(message, coordStart));
    }

    @Test
    void chatTempSenderCannotBeSpoofedByTypingAnotherNameBeforeTheCoordinates() {
        String message = "[12:30] [MVP+] Attacker: Victim: 100 70 100";
        int coordStart = message.indexOf("100");

        assertEquals("Attacker", ChatCoordDetector.senderNameForChatTemp(message, coordStart));
        String label = ChatCoordDetector.senderLabelForChatTemp(Component.literal(message), message, coordStart);
        assertTrue(label.endsWith("[MVP+] Attacker"), label);
    }

    @Test
    void chatTempSenderSkipsGuildRankBrackets() {
        String message = "Guild > [VIP] Babbur [Officer]: meet here: 1 2 3";

        assertEquals("Babbur", ChatCoordDetector.senderNameForChatTemp(message, message.indexOf("1 2 3")));
    }

    @Test
    void chatTempSenderNameReturnsEmptyWithoutChatColon() {
        String message = "Warp to x: 1, y: 1, z: 1";
        int coordStart = message.indexOf("x:");

        assertEquals("", ChatCoordDetector.senderNameForChatTemp(message, coordStart));
    }

    @Test
    void chatTempSenderNameIgnoresAxisColonsWhenBareCoordsFollowLabeled() {
        String message = "Player: x: 100, y: 64, z: -200 also 50 70 100";
        List<CoordScanner.Match> matches = CoordScanner.scanWithPositions(message);
        assertEquals(2, matches.size());
        int bareStart = matches.get(1).start();

        assertEquals("Player", ChatCoordDetector.senderNameForChatTemp(message, bareStart));
    }

    @Test
    void chatTempSenderLabelUsesRankAndUsernameStylesWithoutDependingOnEmblem() {
        MutableComponent message = Component.empty()
                .append(Component.literal("[CHAT] [334] \u16DD ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal("[MVP++] ").withStyle(ChatFormatting.GOLD))
                .append(Component.literal("Babbur").withStyle(ChatFormatting.LIGHT_PURPLE))
                .append(Component.literal(": ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal("1 2 3"));
        String flat = message.getString();

        assertEquals(ChatFormatting.GOLD + "[MVP++] "
                        + ChatFormatting.LIGHT_PURPLE + "Babbur",
                ChatCoordDetector.senderLabelForChatTemp(message, flat, flat.indexOf("1 2 3")));
    }

    @Test
    void chatTempSenderLabelKeepsRawFormattingCodeBeforeRankPrefix() {
        Component message = Component.literal(
                "[CHAT] [313] \u2600 \u00A76[MVP\u00A7d++\u00A76] pushhsuq\u00A7f: x: -592, y: 113, z: 6");
        String flat = message.getString();

        assertEquals("\u00A76[MVP\u00A7d++\u00A76] pushhsuq\u00A7f",
                ChatCoordDetector.senderLabelForChatTemp(message, flat, flat.indexOf("x:")));
    }

    @Test
    void chatTempSenderLabelFallsBackToUsernameWhenNoRankIsPresent() {
        MutableComponent message = Component.empty()
                .append(Component.literal("[CHAT] [334] \u2736 ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal("Babbur").withStyle(ChatFormatting.LIGHT_PURPLE))
                .append(Component.literal(": ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal("1 2 3"));
        String flat = message.getString();

        assertEquals(ChatFormatting.LIGHT_PURPLE + "Babbur",
                ChatCoordDetector.senderLabelForChatTemp(message, flat, flat.indexOf("1 2 3")));
    }

    @Test
    void chatCoordBlockButtonIsOffByDefaultAndCanBeDisabled() throws Exception {
        WaypointerConfig config = new WaypointerConfig();
        ChatCoordDetector detector = new ChatCoordDetector(config, new ActiveGroupManager());
        Component message = Component.literal("Babbur: x: 1, y: 2, z: 3");
        assertFalse(config.showChatCoordBlockButton());
        Component out = invokeCoordDetector(detector, message);
        assertEquals(message.getString(), out.getString());
        assertTrue(runs(out).stream().anyMatch(run ->
                run.style().getClickEvent() instanceof ClickEvent.RunCommand command
                        && command.command().startsWith("/waypointer chattemp ")));
        config.setShowChatCoordBlockButton(true);
        assertNotNull(blockAction(invokeCoordDetector(detector, message)));
        config.setShowChatCoordBlockButton(false);
        assertEquals(message.getString(), invokeCoordDetector(detector, message).getString());
    }

    @Test
    void chatCoordHighlightAddsExplicitBlockActionAfterCoords() throws Exception {
        WaypointerConfig config = new WaypointerConfig();
        config.setShowChatCoordBlockButton(true);
        config.setAutoAddChatTempWaypoints(false);
        Component out = invokeCoordDetector(
                Component.literal("[CHAT] [334] [MVP++] Babbur: x: 1, y: 2, z: 3"),
                config);

        assertTrue(out.getString().startsWith("[CHAT] [334] [MVP++] Babbur: x: 1, y: 2, z: 3 "));
        StyledRun blockRun = blockAction(out);
        assertNotNull(blockRun, "missing block action run");
        assertNotNull(blockRun.style().getHoverEvent());
    }

    @Test
    void autoAddChatTempWaypointsSuppressesDuplicateMessageDelivery() throws Exception {
        WaypointerConfig config = new WaypointerConfig();
        config.setAutoAddChatTempWaypoints(true);
        ActiveGroupManager manager = new ActiveGroupManager();
        ChatCoordDetector detector = new ChatCoordDetector(config, manager);
        Component message = Component.literal("[CHAT] [334] [MVP++] Babbur: x: 1, y: 2, z: 3");

        invokeCoordDetector(detector, message);
        invokeCoordDetector(detector, message);

        assertEquals(1, manager.getOrCreateTempGroup().size(),
                "replayed identical chat delivery should not create duplicate temp waypoints");
    }

    @Test
    void autoAddKeepsOnePlacePerSenderHoweverTheLineIsWorded() throws Exception {
        WaypointerConfig config = new WaypointerConfig();
        config.setAutoAddChatTempWaypoints(true);
        ActiveGroupManager manager = new ActiveGroupManager();
        ChatCoordDetector detector = new ChatCoordDetector(config, manager);

        invokeCoordDetector(detector,
                Component.literal("[CHAT] [334] [MVP++] Babbur: x: 1, y: 2, z: 3"));
        invokeCoordDetector(detector,
                Component.literal("[CHAT] [334] [MVP++] Babbur: still x: 1, y: 2, z: 3"));
        assertEquals(1, manager.getOrCreateTempGroup().size(), "the same place from the same sender");

        invokeCoordDetector(detector,
                Component.literal("[CHAT] [12] [VIP] Other: x: 1, y: 2, z: 3"));
        assertEquals(2, manager.getOrCreateTempGroup().size(), "another sender posting it counts");
    }

    @Test
    void autoAddStopsAtTheLimitWhileChatKeepsTheClickableCoordinates() throws Exception {
        WaypointerConfig config = new WaypointerConfig();
        config.setAutoAddChatTempWaypoints(true);
        ActiveGroupManager manager = new ActiveGroupManager();
        ChatCoordDetector detector = new ChatCoordDetector(config, manager);

        Component last = null;
        for (int i = 0; i < ChatCoordDetector.AUTO_ADD_LIMIT + 3; i++) {
            last = invokeCoordDetector(detector, Component.literal("Spammer: " + i + " 70 " + i));
        }

        assertEquals(ChatCoordDetector.AUTO_ADD_LIMIT, manager.getOrCreateTempGroup().size());
        assertTrue(runs(last).stream().anyMatch(run -> run.style().getClickEvent() != null
                && run.style().isUnderlined()), "a coordinate over the limit can still be clicked");
    }

    private static Component invokeCoordDetector(Component message, WaypointerConfig config) throws Exception {
        ChatCoordDetector detector = new ChatCoordDetector(config, new ActiveGroupManager());
        return invokeCoordDetector(detector, message);
    }

    private static Component invokeCoordDetector(ChatCoordDetector detector, Component message)
            throws Exception {
        return detector.onMessage(message, false);
    }

    /** The clickable, not underlined run that blocks a sender, or null. */
    private static StyledRun blockAction(Component component) {
        return runs(component).stream()
                .filter(run -> !run.text().isBlank()
                        && run.style().getClickEvent() instanceof ClickEvent.RunCommand command
                        && command.command().startsWith("/waypointer blacklist add ")
                        && !run.style().isUnderlined())
                .findFirst()
                .orElse(null);
    }

    private static List<StyledRun> runs(Component component) {
        List<StyledRun> runs = new ArrayList<>();
        component.visit((FormattedText.StyledContentConsumer<Void>) (style, text) -> {
            if (!text.isEmpty()) runs.add(new StyledRun(text, style));
            return Optional.empty();
        }, Style.EMPTY);
        return runs;
    }

    private record StyledRun(String text, Style style) {
    }
}
