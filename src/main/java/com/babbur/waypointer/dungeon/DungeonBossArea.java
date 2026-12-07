package com.babbur.waypointer.dungeon;

/** Where each Catacombs floor's boss room starts, east and south of the room grid. */
public final class DungeonBossArea {

    private DungeonBossArea() {}

    /**
     * Whether a position on {@code floor} is in its boss room. An unknown floor (0) uses the
     * area every floor's boss room covers, so it never mistakes the room grid for a boss.
     */
    public static boolean contains(int floor, double x, double z) {
        return switch (floor) {
            case 1 -> x > -71 && z > -39;
            case 2, 3, 4 -> x > -39 && z > -39;
            case 5, 6 -> x > -39 && z > -7;
            // F7, and a floor not known yet: the corner every floor's boss room covers.
            default -> x > -7 && z > -7;
        };
    }
}
