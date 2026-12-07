package com.babbur.waypointer.dungeon;

import com.babbur.waypointer.core.Waypoint;

import java.util.Locale;

/** How a legacy dungeon secret is completed. Names are read from legacy route JSON: never rename. */
public enum DungeonWaypointTrigger {
    MANUAL,
    INTERACT_BLOCK,
    OPEN_CHEST,
    FLIP_LEVER,
    USE_SUPERBOOM,
    PICKUP_ITEM,
    KILL_BAT,
    BREAK_BLOCKS,
    DUNGEONBREAKER,
    CHAT_MESSAGE,
    ETHERWARP,
    THROW_PEARL,
    ANY_SECRET;

    /** The waypoint flags a step with this trigger gets: how it completes and what it shows. */
    public int waypointFlags() {
        return switch (this) {
            case DUNGEONBREAKER -> Waypoint.FLAG_SKIP_ON_MINE | Waypoint.FLAG_DUNGEON_DUNGEONBREAKER;
            case BREAK_BLOCKS -> Waypoint.FLAG_SKIP_ON_MINE;
            case USE_SUPERBOOM -> Waypoint.FLAG_SKIP_ON_INTERACT | Waypoint.FLAG_DUNGEON_SUPERBOOM;
            case ETHERWARP -> Waypoint.FLAG_SKIP_ON_STAND | Waypoint.FLAG_DUNGEON_ETHERWARP;
            case THROW_PEARL -> Waypoint.FLAG_SKIP_ON_STAND | Waypoint.FLAG_DUNGEON_PEARL;
            case PICKUP_ITEM -> Waypoint.FLAG_SKIP_ON_STAND | Waypoint.FLAG_DUNGEON_ITEM;
            case KILL_BAT -> Waypoint.FLAG_SKIP_ON_STAND | Waypoint.FLAG_DUNGEON_BAT;
            case INTERACT_BLOCK, FLIP_LEVER, OPEN_CHEST, ANY_SECRET -> Waypoint.FLAG_SKIP_ON_INTERACT;
            case CHAT_MESSAGE, MANUAL -> Waypoint.FLAG_SKIP_ON_STAND;
        };
    }

    public static DungeonWaypointTrigger fromId(String id) {
        if (id == null || id.isBlank()) return MANUAL;
        String norm = id.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        for (DungeonWaypointTrigger trigger : values()) {
            if (trigger.name().equals(norm)) return trigger;
        }
        return MANUAL;
    }
}
