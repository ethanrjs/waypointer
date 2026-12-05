package com.babbur.waypointer.location;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TabListTexts {

    private static final Pattern AREA = Pattern.compile("^\\s*Area:\\s*(.+?)\\s*$");
    private static final Pattern FORMATTING = Pattern.compile("§.");
    /** A Frozen Corpses widget line, such as {@code  Lapis: NOT LOOTED}. */
    private static final Pattern CORPSE = Pattern.compile(
            "^\\s*(Lapis|Tungsten|Umber|Vanguard):\\s*(NOT LOOTED|LOOTED)\\s*$",
            Pattern.CASE_INSENSITIVE);

    private TabListTexts() {}

    public static String areaName(Minecraft mc) {
        ClientPacketListener connection = mc == null ? null : mc.getConnection();
        if (connection == null) return null;
        for (PlayerInfo info : connection.getListedOnlinePlayers()) {
            Component display = info.getTabListDisplayName();
            if (display == null) continue;
            String area = areaName(display.getString());
            if (area != null) return area;
        }
        return null;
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
