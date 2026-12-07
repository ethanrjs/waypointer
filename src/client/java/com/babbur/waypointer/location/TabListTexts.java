package com.babbur.waypointer.location;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TabListTexts {

    private static final Pattern AREA = Pattern.compile("^\\s*Area:\\s*(.+?)\\s*$");
    private static final Pattern FORMATTING = Pattern.compile("§.");
    /** A Frozen Corpses widget line, such as {@code  Lapis: NOT LOOTED}. */
    private static final Pattern CORPSE = Pattern.compile(
            "^\\s*(Lapis|Tungsten|Umber|Vanguard):\\s*(NOT LOOTED|LOOTED)\\s*$",
            Pattern.CASE_INSENSITIVE);

    /** The entry the area was last read from, and its text then: rescanned only once it changes. */
    private static PlayerInfo areaEntry;
    private static Component areaDisplay;
    private static String area;

    private TabListTexts() {}

    public static String areaName(Minecraft mc) {
        ClientPacketListener connection = mc == null ? null : mc.getConnection();
        if (connection == null) return null;
        PlayerInfo cached = areaEntry;
        if (cached != null && cached.getTabListDisplayName() == areaDisplay
                && connection.getListedOnlinePlayers().contains(cached)) {
            return area;
        }
        areaEntry = null;
        areaDisplay = null;
        area = null;
        for (PlayerInfo info : connection.getListedOnlinePlayers()) {
            Component display = info.getTabListDisplayName();
            if (display == null) continue;
            String found = areaName(display.getString());
            if (found != null) {
                areaEntry = info;
                areaDisplay = display;
                area = found;
                return found;
            }
        }
        return null;
    }

    /** Drops the cached area entry, which belongs to the connection it was read from. */
    static void clearCache() {
        areaEntry = null;
        areaDisplay = null;
        area = null;
    }

    /** Corpse names from the tab list's Frozen Corpses widget, one per spawned corpse. */
    public static List<String> frozenCorpseNames(Minecraft mc) {
        ClientPacketListener connection = mc == null ? null : mc.getConnection();
        if (connection == null) return List.of();
        List<String> names = new ArrayList<>();
        for (PlayerInfo info : connection.getListedOnlinePlayers()) {
            Component display = info.getTabListDisplayName();
            if (display == null) continue;
            String name = frozenCorpseName(display.getString());
            if (name != null) names.add(name);
        }
        return names;
    }

    /**
     * The colour each Frozen Corpse type's name has in the tab list (lower-case name to RGB),
     * for the types listed with a colour.
     */
    public static Map<String, Integer> frozenCorpseColors(Minecraft mc) {
        ClientPacketListener connection = mc == null ? null : mc.getConnection();
        if (connection == null) return Map.of();
        Map<String, Integer> colors = new HashMap<>();
        for (PlayerInfo info : connection.getListedOnlinePlayers()) {
            Component display = info.getTabListDisplayName();
            if (display == null) continue;
            String name = frozenCorpseName(display.getString());
            if (name == null) continue;
            Integer color = colorOf(display, name);
            if (color != null) colors.put(name.toLowerCase(Locale.ROOT), color);
        }
        return colors;
    }

    /** The colour {@code word} is drawn in within a line, from styles or legacy § codes, or null. */
    static Integer colorOf(Component line, String word) {
        return line.visit((style, text) -> {
            TextColor color = style.getColor();
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '§' && i + 1 < text.length()) {
                    ChatFormatting format = ChatFormatting.getByCode(Character.toLowerCase(text.charAt(i + 1)));
                    if (format == ChatFormatting.RESET) color = null;
                    else if (format != null) {
                        TextColor legacy = TextColor.fromLegacyFormat(format);
                        if (legacy != null) color = legacy;
                    }
                    i++;
                    continue;
                }
                if (text.regionMatches(true, i, word, 0, word.length())) {
                    return color == null ? Optional.<Integer>empty() : Optional.of(color.getValue());
                }
            }
            return Optional.empty();
        }, Style.EMPTY).orElse(null);
    }

    static String frozenCorpseName(String line) {
        if (line == null || line.indexOf(':') < 0) return null;
        Matcher matcher = CORPSE.matcher(FORMATTING.matcher(line).replaceAll(""));
        return matcher.matches() ? matcher.group(1) : null;
    }

    static String areaName(String line) {
        if (line == null) return null;
        String plain = FORMATTING.matcher(line).replaceAll("");
        if (plain.indexOf("Area:") < 0) return null;
        Matcher matcher = AREA.matcher(plain);
        if (!matcher.matches()) return null;
        String area = matcher.group(1).trim();
        return area.isEmpty() ? null : area;
    }
}
