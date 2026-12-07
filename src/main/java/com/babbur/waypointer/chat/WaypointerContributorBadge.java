package com.babbur.waypointer.chat;

import com.babbur.waypointer.config.WaypointerConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.PlainTextContents;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class WaypointerContributorBadge {
    private static final List<Contributor> CONTRIBUTORS = List.of(
            new Contributor("Babbur", UUID.fromString("d0d70e3d-2475-4001-b27e-16b5118e5534"),
                    0xAA0000),
            new Contributor("acidangels", UUID.fromString("83ccd327-6c5c-49df-a826-a59b4b2e384b"),
                    0x850C5A),
            new Contributor("aquakura", UUID.fromString("c886048f-a6a9-4b6d-a600-d5841a97d9c4"),
                    0xFF9EFC),
            new Contributor("rainebowbit", UUID.fromString("8e7ffc41-9479-4dc0-b4b2-d79ef7397b72"),
                    0xAA0000));
    private static final int TAB_NAME_CACHE_LIMIT = 512;
    private static final Map<Component, Component> TAB_NAMES = new IdentityHashMap<>();
    /** The id a profile known only by name carries. */
    private static final UUID NO_PROFILE_ID = new UUID(0L, 0L);

    private WaypointerContributorBadge() {
    }

    public static Component apply(Component component, WaypointerConfig config) {
        if (component == null || config == null || !config.showContributorBadges()) return component;
        String raw = component.getString();
        // No sender without a colon, and formatting codes never hold one.
        if (raw.indexOf(':') < 0) return component;
        PlainMessage message = plainMessage(raw);
        Contributor contributor = contributorChatSender(message.text());
        if (contributor == null) return component;
        int levelStart = contributorChatLevelStart(message.text());
        if (levelStart < 0) return component;

        int levelEnd = message.text().indexOf(']', levelStart) + 1;
        return replaceLevelSpan(component,
                message.sourceIndex(levelStart),
                message.sourceIndex(levelEnd - 1) + 1,
                contributor.color());
    }

    public static Component applyPlayerName(Component component, String profileName, UUID profileId,
                                             WaypointerConfig config) {
        Contributor contributor = contributor(profileName, profileId);
        if (component == null || config == null || !config.showContributorBadges()
                || contributor == null) {
            return component;
        }
        if (hasBadge(component)) return component;
        return contributorLevelStart(component.getString()) >= 0
                ? replace(component, contributor.color())
                : prependBadge(component, contributor.color());
    }

    public static Component applyTabName(Component component, WaypointerConfig config) {
        if (component == null || config == null || !config.showContributorBadges()) return component;
        Component cached = TAB_NAMES.get(component);
        if (cached != null) return cached;
        PlainMessage message = plainMessage(component.getString());
        TabMatch match = contributorTabName(message.text());
        Component result = match != null
                ? replaceLevelSpan(component, message.sourceIndex(match.levelStart()),
                        message.sourceIndex(match.levelEnd()) + 1, match.contributor().color())
                : component;
        if (TAB_NAMES.size() >= TAB_NAME_CACHE_LIMIT) TAB_NAMES.clear();
        TAB_NAMES.put(component, result);
        return result;
    }

    private static Component replace(Component component, int color) {
        String fullText = component.getString();
        int levelStart = contributorLevelStart(fullText);
        if (levelStart >= 0) {
            return replaceLevelSpan(component, levelStart,
                    fullText.indexOf(']', levelStart) + 1, color);
        }

        MutableComponent out = replaceOwnText(component, color);
        for (Component sibling : component.getSiblings()) {
            out.append(replace(sibling, color));
        }
        return out;
    }

    private static Contributor contributor(String username, UUID profileId) {
        // A name proves nothing once the account has an id: names change hands, ids do not.
        boolean hasProfileId = profileId != null && !NO_PROFILE_ID.equals(profileId);
        for (Contributor contributor : CONTRIBUTORS) {
            if (hasProfileId ? contributor.id().equals(profileId)
                    : contributor.name().equalsIgnoreCase(username)) {
                return contributor;
            }
        }
        return null;
    }

    private static boolean hasBadge(Component component) {
        return component.getString().contains("[WP]");
    }

    private static int contributorChatLevelStart(String raw) {
        int firstColon = raw.indexOf(':');
        if (firstColon < 0) return -1;
        for (Contributor contributor : CONTRIBUTORS) {
            if (sentBy(raw, firstColon, contributor)) {
                return numericLevelStart(raw, 0, firstColon - contributor.name().length());
            }
        }
        return -1;
    }

    private static Contributor contributorChatSender(String raw) {
        int firstColon = raw.indexOf(':');
        if (firstColon < 0) return null;
        for (Contributor contributor : CONTRIBUTORS) {
            if (sentBy(raw, firstColon, contributor)) {
                return contributor;
            }
        }
        return null;
    }

    private static TabMatch contributorTabName(String raw) {
        int searchStart = 0;
        while (searchStart < raw.length()) {
            int levelStart = numericLevelStart(raw, searchStart, raw.length());
            if (levelStart < 0) return null;
            int levelEnd = raw.indexOf(']', levelStart);
            int nameStart = levelEnd + 2;
            if (levelEnd + 1 < raw.length() && raw.charAt(levelEnd + 1) == ' ') {
                for (Contributor contributor : CONTRIBUTORS) {
                    int nameEnd = nameStart + contributor.name().length();
                    if (raw.regionMatches(true, nameStart, contributor.name(), 0, contributor.name().length())
                            && (nameEnd >= raw.length() || !isUsernameCharacter(raw.charAt(nameEnd)))) {
                        return new TabMatch(contributor, levelStart, levelEnd);
                    }
                }
            }
            searchStart = levelEnd + 1;
        }
        return null;
    }

    private static int numericLevelStart(String raw, int startInclusive, int endExclusive) {
        int cursor = raw.indexOf('[', startInclusive);
        while (cursor >= 0 && cursor < endExclusive) {
            int levelEnd = raw.indexOf(']', cursor + 1);
            if (levelEnd < 0 || levelEnd >= endExclusive) return -1;
            if (levelEnd > cursor + 1 && isDigits(raw, cursor + 1, levelEnd)) return cursor;
            cursor = raw.indexOf('[', cursor + 1);
        }
        return -1;
    }

    private static MutableComponent prependBadge(Component component, int color) {
        return Component.empty()
                .append(badge(color))
                .append(Component.literal(" "))
                .append(component.copy());
    }

    private static MutableComponent replaceOwnText(Component component, int color) {
        if (!(component.getContents() instanceof PlainTextContents text)) {
            return component.plainCopy().withStyle(component.getStyle());
        }

        String raw = text.text();
        int levelStart = contributorLevelStart(raw);
        if (levelStart < 0) {
            return Component.literal(raw).withStyle(component.getStyle());
        }

        int levelEnd = raw.indexOf(']', levelStart);
        MutableComponent out = Component.empty().withStyle(component.getStyle());
        out.append(Component.literal(raw.substring(0, levelStart)).withStyle(component.getStyle()));
        out.append(badge(color));
        out.append(Component.literal(raw.substring(levelEnd + 1)).withStyle(component.getStyle()));
        return out;
    }

    private static int contributorLevelStart(String raw) {
        for (Contributor contributor : CONTRIBUTORS) {
            int nameStart = indexOfName(raw, contributor.name(), 0);
            while (nameStart >= 0) {
                if (isUsernameToken(raw, nameStart, contributor.name().length())) {
                    int levelStart = levelPrefixStart(raw, nameStart);
                    if (levelStart >= 0) return levelStart;
                }
                nameStart = indexOfName(raw, contributor.name(), nameStart + contributor.name().length());
            }
        }
        return -1;
    }

    /** Minecraft names ignore case, so "babbur" and "Babbur" are one player. */
    private static int indexOfName(String raw, String name, int from) {
        for (int i = Math.max(0, from); i + name.length() <= raw.length(); i++) {
            if (raw.regionMatches(true, i, name, 0, name.length())) return i;
        }
        return -1;
    }

    /** Whether the text before the first colon ends in " <name>:", the name in any case. */
    private static boolean sentBy(String raw, int firstColon, Contributor contributor) {
        String name = contributor.name();
        int start = firstColon - name.length();
        return start >= 1 && raw.charAt(start - 1) == ' '
                && raw.regionMatches(true, start, name, 0, name.length());
    }

    private static boolean isUsernameToken(String raw, int start, int nameLength) {
        int before = start - 1;
        int after = start + nameLength;
        return (before < 0 || !isUsernameCharacter(raw.charAt(before)))
                && (after >= raw.length() || !isUsernameCharacter(raw.charAt(after)));
    }

    private static boolean isUsernameCharacter(char character) {
        return character >= 'a' && character <= 'z'
                || character >= 'A' && character <= 'Z'
                || character >= '0' && character <= '9'
                || character == '_';
    }

    private static int levelPrefixStart(String raw, int nameStart) {
        int cursor = 0;
        while (cursor < nameStart && Character.isWhitespace(raw.charAt(cursor))) cursor++;
        if (cursor >= nameStart || raw.charAt(cursor) != '[') return -1;

        int levelEnd = raw.indexOf(']', cursor + 1);
        if (levelEnd < 0 || levelEnd >= nameStart
                || !isDigits(raw, cursor + 1, levelEnd)) return -1;
        return hasOnlyDisplayDecorations(raw, levelEnd + 1, nameStart) ? cursor : -1;
    }

    private static boolean hasOnlyDisplayDecorations(String raw, int start, int end) {
        int cursor = start;
        while (cursor < end) {
            char character = raw.charAt(cursor);
            if (Character.isWhitespace(character)) {
                cursor++;
            } else if (character == '[') {
                int bracketEnd = raw.indexOf(']', cursor + 1);
                if (bracketEnd < 0 || bracketEnd >= end) return false;
                cursor = bracketEnd + 1;
            } else {
                if (isUsernameCharacter(character) || character == ':') return false;
                cursor++;
            }
        }
        return true;
    }

    private static MutableComponent replaceLevelSpan(Component component, int levelStart,
                                                     int levelEnd, int color) {
        List<Segment> segments = new ArrayList<>();
        collectSegments(component, segments);

        MutableComponent out = Component.empty().withStyle(component.getStyle());
        int cursor = 0;
        boolean badgeAdded = false;
        for (Segment segment : segments) {
            int segmentStart = cursor;
            int segmentEnd = cursor + segment.text.length();
            appendRange(out, segment, segmentStart, Math.min(levelStart, segmentEnd), segmentStart);
            if (!badgeAdded && segmentEnd >= levelStart) {
                out.append(badge(color));
                badgeAdded = true;
            }
            appendRange(out, segment, Math.max(levelEnd, segmentStart), segmentEnd, segmentStart);
            cursor = segmentEnd;
        }
        return out;
    }

    private static void collectSegments(Component component, List<Segment> segments) {
        for (Component flat : component.toFlatList()) {
            String text = flat.getString();
            if (!text.isEmpty()) segments.add(new Segment(text, flat.getStyle()));
        }
    }

    private static void appendRange(MutableComponent out, Segment segment, int start, int end, int segmentStart) {
        if (end > start) {
            out.append(Component.literal(segment.text.substring(start - segmentStart, end - segmentStart))
                    .withStyle(segment.style));
        }
    }

    private static boolean isDigits(String raw, int startInclusive, int endExclusive) {
        if (startInclusive >= endExclusive) return false;
        for (int i = startInclusive; i < endExclusive; i++) {
            if (!Character.isDigit(raw.charAt(i))) return false;
        }
        return true;
    }

    private static PlainMessage plainMessage(String raw) {
        StringBuilder plain = new StringBuilder(raw.length());
        int[] sourceIndexes = new int[raw.length() + 1];
        int plainLength = 0;
        for (int sourceIndex = 0; sourceIndex < raw.length(); sourceIndex++) {
            if (isLegacyFormattingCode(raw, sourceIndex)) {
                sourceIndex++;
                continue;
            }
            sourceIndexes[plainLength] = sourceIndex;
            plain.append(raw.charAt(sourceIndex));
            plainLength++;
        }
        sourceIndexes[plainLength] = raw.length();
        int[] trimmedIndexes = new int[plainLength + 1];
        System.arraycopy(sourceIndexes, 0, trimmedIndexes, 0, plainLength + 1);
        return new PlainMessage(plain.toString(), trimmedIndexes);
    }

    private static boolean isLegacyFormattingCode(String raw, int index) {
        if (index + 1 >= raw.length()) return false;
        char prefix = raw.charAt(index);
        if (prefix != '\u00a7' && prefix != '&') return false;
        char code = Character.toLowerCase(raw.charAt(index + 1));
        return code >= '0' && code <= '9'
                || code >= 'a' && code <= 'f'
                || code >= 'k' && code <= 'o'
                || code == 'r'
                || code == 'x';
    }

    private static MutableComponent badge(int color) {
        return Component.literal("[")
                .withStyle(ChatFormatting.DARK_GRAY)
                .withStyle(style -> style.withHoverEvent(hover()))
                .append(Component.literal("WP")
                        .withStyle(style -> style.withColor(color).withHoverEvent(hover())))
                .append(Component.literal("]")
                        .withStyle(ChatFormatting.DARK_GRAY)
                        .withStyle(style -> style.withHoverEvent(hover())));
    }

    private static HoverEvent hover() {
        return new HoverEvent.ShowText(Component.translatable("waypointer.contributor.hover"));
    }

    private record Segment(String text, Style style) {
    }

    private record Contributor(String name, UUID id, int color) {
    }

    private record TabMatch(Contributor contributor, int levelStart, int levelEnd) {
    }

    private record PlainMessage(String text, int[] sourceIndexes) {
        private int sourceIndex(int plainIndex) {
            return sourceIndexes[plainIndex];
        }
    }
}
