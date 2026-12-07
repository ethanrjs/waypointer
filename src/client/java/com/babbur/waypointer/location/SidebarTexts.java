package com.babbur.waypointer.location;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.List;

public final class SidebarTexts {

    private static final char FORMATTING_PREFIX = '§';

    private static Scoreboard cachedScoreboard;
    private static Objective cachedObjective;
    private static List<LineSource> cachedSources;
    private static String cachedText;

    private SidebarTexts() {}

    /**
     * One sidebar line as the server set it: the entry name and its team's prefix and suffix. Servers change a line by sending a new prefix or suffix, so the same objects mean
     * the same text and nothing needs formatting.
     */
    private record LineSource(String owner, PlayerTeam team, Component prefix, Component suffix) {
        static LineSource of(Scoreboard scoreboard, String owner) {
            PlayerTeam team = scoreboard.getPlayersTeam(owner);
            return team == null
                    ? new LineSource(owner, null, null, null)
                    : new LineSource(owner, team, team.getPlayerPrefix(), team.getPlayerSuffix());
        }

        boolean sameAs(LineSource other) {
            return owner.equals(other.owner) && team == other.team && prefix == other.prefix
                    && suffix == other.suffix;
        }

        String render() {
            Component name = Component.literal(owner);
            return (team == null ? name : PlayerTeam.formatNameForTeam(team, name)).getString();
        }
    }

    public static String collectColorStripped(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null) {
            clearCache();
            return null;
        }

        Scoreboard scoreboard = level.getScoreboard();
        Objective sidebar = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (sidebar == null) {
            clearCache();
            return null;
        }

        List<LineSource> sources = new ArrayList<>();
        for (PlayerScoreEntry entry : scoreboard.listPlayerScores(sidebar)) {
            sources.add(LineSource.of(scoreboard, entry.owner()));
        }
        if (matchesCache(scoreboard, sidebar, sources)) return cachedText;

        List<String> renderedLines = new ArrayList<>(sources.size());
        for (LineSource source : sources) renderedLines.add(source.render());
        String text = buildStrippedText(renderedLines);
        cachedScoreboard = scoreboard;
        cachedObjective = sidebar;
        cachedSources = sources;
        cachedText = text;
        return text;
    }

    private static boolean matchesCache(Scoreboard scoreboard, Objective sidebar, List<LineSource> sources) {
        if (cachedScoreboard != scoreboard || cachedObjective != sidebar || cachedSources == null
                || cachedSources.size() != sources.size()) {
            return false;
        }
        for (int i = 0; i < sources.size(); i++) {
            if (!sources.get(i).sameAs(cachedSources.get(i))) return false;
        }
        return true;
    }

    /** Drops the cached lines, and with them the scoreboard and teams of a world that is gone. */
    static void clearCache() {
        cachedScoreboard = null;
        cachedObjective = null;
        cachedSources = null;
        cachedText = null;
    }

    static String buildStrippedText(List<String> renderedLines) {
        StringBuilder out = new StringBuilder();
        for (String line : renderedLines) {
            if (!out.isEmpty()) out.append('\n');
            appendStripped(out, line);
        }
        return out.isEmpty() ? null : out.toString();
    }

    private static void appendStripped(StringBuilder out, String line) {
        int n = line.length();
        for (int i = 0; i < n; i++) {
            char c = line.charAt(i);
            if (c == FORMATTING_PREFIX) {
                if (i + 1 < n) i++;
                continue;
            }
            out.append(c);
        }
    }
}
