package com.babbur.waypointer.chat;


import com.babbur.waypointer.util.MathUtil;
import com.babbur.waypointer.text.CoordScanner;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.nio.charset.StandardCharsets;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ChatCoordDetector {

    private static final Pattern BRACKETED_PREFIX = Pattern.compile("\\[[^\\]]*\\]");
    private static final Pattern USERNAME_TOKEN = Pattern.compile("\\b[A-Za-z0-9_]{3,16}\\b");
    private static final char FORMAT_PREFIX = '\u00A7';
    private static final long AUTO_ADD_DEDUPE_MS = 15_000L;
    /** Auto-added waypoints per {@link #AUTO_ADD_WINDOW_MS}: a flood of coordinates in chat adds a few, not hundreds. */
    static final int AUTO_ADD_LIMIT = 5;
    static final long AUTO_ADD_WINDOW_MS = 30_000L;

    private final WaypointerConfig config;
    private final ActiveGroupManager manager;
    private final Map<String, Long> recentAutoAddedChatTemps = new HashMap<>();
    private final ArrayDeque<Long> autoAddTimes = new ArrayDeque<>();

    public ChatCoordDetector(WaypointerConfig config, ActiveGroupManager manager) {
        this.config = config;
        this.manager = manager;
    }

    public void install() {
        ClientReceiveMessageEvents.MODIFY_GAME.register(this::onMessage);
    }

    Component onMessage(Component msg, boolean overlay) {
        if (overlay) return msg;
        if (WaypointerChatFeedback.isSuppressed(msg)) return msg;
        if (!config.chatCoordDetection()) return msg;

        String flat = msg.getString();
        List<CoordScanner.Match> matches = CoordScanner.scanWithPositions(flat);
        if (matches.isEmpty()) return msg;

        List<CoordScanner.Match> visibleMatches = new ArrayList<>(matches.size());
        List<String> tempLabels = new ArrayList<>(matches.size());
        List<String> senderNames = new ArrayList<>(matches.size());
        for (CoordScanner.Match match : matches) {
            String senderName = senderNameForChatTemp(flat, match.start());
            if (!senderName.isBlank() && config.isChatCoordSenderBlacklisted(senderName)) {
                continue;
            }
            visibleMatches.add(match);
            senderNames.add(senderName);
            tempLabels.add(senderLabelForChatTemp(msg, flat, match.start()));
        }
        if (visibleMatches.isEmpty()) return msg;

        if (config.autoAddChatTempWaypoints()) {
            autoAdd(visibleMatches, tempLabels, senderNames, System.currentTimeMillis());
        }

        return rebuildWithHighlights(msg, visibleMatches, flat,
                config.autoAddChatTempWaypoints(), tempLabels, senderNames, config.showChatCoordBlockButton());
    }

    /**
     * Adds a temporary waypoint for each match, skipping a place the same sender posted in the
     * last 15 seconds however the line was worded, and at most {@link #AUTO_ADD_LIMIT} in
     * {@link #AUTO_ADD_WINDOW_MS}. A skipped match keeps its clickable chip.
     */
    private void autoAdd(List<CoordScanner.Match> matches, List<String> tempLabels,
                         List<String> senderNames, long now) {
        recentAutoAddedChatTemps.entrySet().removeIf(entry -> entry.getValue() + AUTO_ADD_DEDUPE_MS < now);
        while (!autoAddTimes.isEmpty() && autoAddTimes.peekFirst() + AUTO_ADD_WINDOW_MS <= now) {
            autoAddTimes.removeFirst();
        }
        for (int i = 0; i < matches.size(); i++) {
            CoordScanner.Match match = matches.get(i);
            String dedupeKey = autoAddDedupeKey(senderNames.get(i), match);
            if (recentAutoAddedChatTemps.containsKey(dedupeKey)) continue;
            if (autoAddTimes.size() >= AUTO_ADD_LIMIT) return;
            recentAutoAddedChatTemps.put(dedupeKey, now);
            autoAddTimes.addLast(now);
            var group = manager.addTempWaypoint(match.x(), match.y(), match.z(),
                    tempLabels.get(i), senderNames.get(i),
                    config.defaultTempMode(),
                    config.defaultTempExpiresAtMillis(now),
                    config.defaultWaypointColor());
            if (config.focusTempWaypoints()) {
                manager.focusTempWaypoint(group, group.size() - 1);
            }
        }
    }

    /** The same place from the same sender, whatever else the line said. */
    static String autoAddDedupeKey(String senderName, CoordScanner.Match match) {
        String sender = senderName == null ? "" : senderName.toLowerCase(Locale.ROOT);
        return sender + "@" + match.x() + "," + match.y() + "," + match.z();
    }

    private static Component rebuildWithHighlights(Component msg, List<CoordScanner.Match> matches,
                                                   String flatText,
                                                   boolean chatTempAlreadyAutoAdded,
                                                   List<String> tempLabels,
                                                   List<String> senderNames, boolean showBlockButton) {
        Builder builder = new Builder(matches, flatText, chatTempAlreadyAutoAdded, tempLabels, senderNames, showBlockButton);

        for (Component part : msg.toFlatList()) builder.append(part.getStyle(), part.getString());
        return builder.build();
    }

    private static final class Builder {
        private final List<CoordScanner.Match> matches;
        private final String flatText;
        private int cursor;
        private int matchIdx;
        private final MutableComponent out = Component.empty();
        private final boolean chatTempAlreadyAutoAdded;
        private final List<String> tempLabels;
        private final List<String> senderNames;
        private final boolean showBlockButton;

        Builder(List<CoordScanner.Match> matches, String flatText,
                boolean chatTempAlreadyAutoAdded, List<String> tempLabels, List<String> senderNames, boolean showBlockButton) {
            this.matches = matches;
            this.flatText = flatText;
            this.chatTempAlreadyAutoAdded = chatTempAlreadyAutoAdded;
            this.tempLabels = tempLabels;
            this.senderNames = senderNames;
            this.showBlockButton = showBlockButton;
        }

        void append(Style style, String content) {
            if (content.isEmpty()) return;

            int segmentStart = cursor;
            int segmentEnd = cursor + content.length();

            int localStart = 0;
            while (matchIdx < matches.size()) {
                CoordScanner.Match m = matches.get(matchIdx);
                if (m.end() <= segmentStart) {
                    matchIdx++;
                    continue;
                }
                if (m.start() >= segmentEnd) break;

                int preStartLocal = Math.max(0, m.start() - segmentStart);
                if (preStartLocal > localStart) {
                    out.append(Component.literal(content.substring(localStart, preStartLocal)).setStyle(style));
                }

                int matchEndLocal = Math.min(content.length(), m.end() - segmentStart);
                int sliceStart = Math.max(localStart, preStartLocal);
                if (matchEndLocal > sliceStart) {
                    String slice = content.substring(sliceStart, matchEndLocal);
                    out.append(Component.literal(slice).setStyle(chipStyle(style, m, flatText,
                            chatTempAlreadyAutoAdded, tempLabels.get(matchIdx),
                            senderNames.get(matchIdx))));
                    localStart = matchEndLocal;
                }

                if (m.end() > segmentEnd) {
                    break;
                }
                if (showBlockButton) out.append(blockSenderAction(senderNames.get(matchIdx)));
                matchIdx++;
            }

            if (localStart < content.length()) {
                out.append(Component.literal(content.substring(localStart)).setStyle(style));
            }

            cursor = segmentEnd;
        }

        Component build() { return out; }
    }

    private static Style chipStyle(Style base, CoordScanner.Match m, String flatText,
            boolean chatTempAlreadyAutoAdded, String tempLabel, String senderName) {
        Style styled = base
                .withColor(ChatFormatting.AQUA)
                .withUnderlined(true);

        String cmd = CommandLinks.PREFIX + "chattemp " + m.x() + " " + m.y() + " " + m.z()
                + " " + (senderName == null || senderName.isBlank() ? "-" : senderName)
                + " " + encodeChatTempSource(tempLabel);
        return styled
                .withClickEvent(new ClickEvent.RunCommand(cmd))
                .withHoverEvent(new HoverEvent.ShowText(tempWaypointHover(m,
                        chatTempAlreadyAutoAdded, senderName)));
    }

    private static Component blockSenderAction(String senderName) {
        if (senderName == null || senderName.isBlank()) return Component.empty();
        // The leading space is part of the button, so the line reads the same without it.
        return Component.literal(" ").append(Component.translatable("waypointer.chat.block"))
                .withStyle(Style.EMPTY
                        .withColor(ChatFormatting.RED)
                        .withClickEvent(new ClickEvent.RunCommand(
                                CommandLinks.PREFIX + "blacklist add " + senderName))
                        .withHoverEvent(new HoverEvent.ShowText(Component.translatable(
                                "waypointer.chat.block.hover", senderName)
                                .withStyle(ChatFormatting.RED))));
    }

    private static Component tempWaypointHover(CoordScanner.Match m, boolean alreadyAdded,
                                               String senderName) {
        MutableComponent out = Component.translatable("waypointer.chat.temp.hover",
                Component.literal("(" + Waypoint.coordinatesText(m.x(), m.y(), m.z()) + ")")
                        .withStyle(ChatFormatting.YELLOW)).withStyle(ChatFormatting.GRAY);

        out.append(Component.literal("\n"));
        out.append(Component.translatable(alreadyAdded
                ? "waypointer.chat.temp.hover.use" : "waypointer.chat.temp.hover.add").withStyle(ChatFormatting.AQUA));

        return out;
    }

    private static String encodeChatTempSource(String source) {
        if (source == null || source.isBlank()) return "-";
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(source.getBytes(StandardCharsets.UTF_8));
    }

    static String senderLabelForChatTemp(Component message, String flatText, int coordStart) {
        SenderSpan span = senderSpanForChatTemp(flatText, coordStart);
        if (span == null) return "";

        return legacyFormattedSlice(message, span.start(), span.end()).trim();
    }

    static String senderNameForChatTemp(String flatText, int coordStart) {
        if (flatText == null || flatText.isBlank()) return "";
        int end = MathUtil.clampLowWins(coordStart, 0, flatText.length());
        int colon = indexOfSenderColon(flatText, end);
        if (colon < 0) return "";

        String prefix = BRACKETED_PREFIX.matcher(flatText.substring(0, colon)).replaceAll(" ");
        Matcher matcher = USERNAME_TOKEN.matcher(prefix);
        String last = "";
        while (matcher.find()) last = matcher.group();
        return last;
    }

    private static SenderSpan senderSpanForChatTemp(String flatText, int coordStart) {
        if (flatText == null || flatText.isBlank()) return null;
        int endLimit = MathUtil.clampLowWins(coordStart, 0, flatText.length());
        int colon = indexOfSenderColon(flatText, endLimit);
        if (colon < 0) return null;

        int end = trimWhitespaceBackward(flatText, colon);
        if (end <= 0) return null;

        Matcher matcher = USERNAME_TOKEN.matcher(flatText.substring(0, end));
        int userStart = -1;
        while (matcher.find()) userStart = matcher.start();
        if (userStart < 0) return null;

        int start = userStart;
        int rankClose = flatText.lastIndexOf(']', userStart);
        if (rankClose >= 0) {
            int rankOpen = flatText.lastIndexOf('[', rankClose);
            if (rankOpen >= 0
                    && rankClose < userStart
                    && isRankLikeBracket(flatText, rankOpen, rankClose)
                    && flatText.substring(rankClose + 1, userStart).trim().isEmpty()) {
                start = rankOpen;
            }
        }
        start = includeAdjacentLegacyFormattingPrefix(flatText, start);
        return new SenderSpan(start, end);
    }

    private static boolean isRankLikeBracket(String text, int open, int close) {
        String inside = text.substring(open + 1, close).trim();
        if (inside.equalsIgnoreCase("chat")) return false;
        boolean hasLetter = false;
        for (int i = 0; i < inside.length(); i++) {
            if (Character.isLetter(inside.charAt(i))) {
                hasLetter = true;
                break;
            }
        }
        return hasLetter;
    }

    private static int trimWhitespaceBackward(String text, int endExclusive) {
        int end = endExclusive;
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) end--;
        return end;
    }

    private static int includeAdjacentLegacyFormattingPrefix(String text, int start) {
        int out = start;
        while (out >= 2
                && text.charAt(out - 2) == FORMAT_PREFIX
                && isLegacyFormattingCode(text.charAt(out - 1))) {
            out -= 2;
        }
        return out;
    }

    private static String legacyFormattedSlice(Component message, int start, int end) {
        LegacySliceBuilder builder = new LegacySliceBuilder(start, end);
        for (Component part : message.toFlatList()) builder.append(part.getStyle(), part.getString());
        return builder.out.toString();
    }

    private static final class LegacySliceBuilder {
        private final int start;
        private final int end;
        private int cursor;
        private final StringBuilder out = new StringBuilder();

        LegacySliceBuilder(int start, int end) {
            this.start = start;
            this.end = end;
        }

        void append(Style style, String content) {
            if (content.isEmpty()) return;

            int segmentStart = cursor;
            int segmentEnd = cursor + content.length();
            int sliceStart = Math.max(start, segmentStart);
            int sliceEnd = Math.min(end, segmentEnd);
            if (sliceStart < sliceEnd) {
                int localStart = sliceStart - segmentStart;
                int localEnd = sliceEnd - segmentStart;
                if (!startsWithLegacyFormattingCode(content, localStart, localEnd)) {
                    appendLegacyStyle(out, style);
                }
                out.append(content, localStart, localEnd);
            }
            cursor = segmentEnd;
        }
    }

    private static void appendLegacyStyle(StringBuilder out, Style style) {
        appendLegacyColor(out, style.getColor());
        if (style.isBold()) out.append(ChatFormatting.BOLD);
        if (style.isItalic()) out.append(ChatFormatting.ITALIC);
        if (style.isUnderlined()) out.append(ChatFormatting.UNDERLINE);
        if (style.isStrikethrough()) out.append(ChatFormatting.STRIKETHROUGH);
        if (style.isObfuscated()) out.append(ChatFormatting.OBFUSCATED);
    }

    private static void appendLegacyColor(StringBuilder out, TextColor color) {
        if (color == null) {
            out.append(ChatFormatting.WHITE);
            return;
        }
        for (ChatFormatting formatting : ChatFormatting.values()) {
            Integer rgb = MinecraftCompat.legacyColor(formatting);
            if (rgb != null && (rgb & 0xFFFFFF) == (color.getValue() & 0xFFFFFF)) {
                out.append(formatting);
                return;
            }
        }
        String hex = String.format(Locale.ROOT, "%06X", color.getValue() & 0xFFFFFF);
        out.append('\u00A7').append('x');
        for (int i = 0; i < hex.length(); i++) {
            out.append('\u00A7').append(hex.charAt(i));
        }
    }

    private static boolean isLegacyFormattingCode(char c) {
        if (c >= '0' && c <= '9') return true;
        c = Character.toLowerCase(c);
        return c >= 'a' && c <= 'f'
                || c >= 'k' && c <= 'o'
                || c == 'r';
    }

    private static boolean startsWithLegacyFormattingCode(String text, int start, int end) {
        return start + 1 < end
                && text.charAt(start) == FORMAT_PREFIX
                && isLegacyFormattingCode(text.charAt(start + 1));
    }

    private record SenderSpan(int start, int end) {}

    private static int indexOfSenderColon(String flatText, int beforeIndex) {
        int bracketDepth = 0;
        for (int i = 0; i < beforeIndex; i++) {
            char c = flatText.charAt(i);
            if (c == '[') bracketDepth++;
            else if (c == ']') bracketDepth = Math.max(0, bracketDepth - 1);
            else if (c == ':' && bracketDepth == 0 && !isLabeledAxisColon(flatText, i)) return i;
        }
        return -1;
    }

    private static boolean isLabeledAxisColon(String s, int colonIdx) {
        int j = colonIdx - 1;
        while (j >= 0 && Character.isWhitespace(s.charAt(j))) j--;
        if (j < 0) return false;
        char c = s.charAt(j);
        if (c != 'x' && c != 'X' && c != 'y' && c != 'Y' && c != 'z' && c != 'Z') return false;
        return j == 0 || !Character.isLetterOrDigit(s.charAt(j - 1));
    }
}
