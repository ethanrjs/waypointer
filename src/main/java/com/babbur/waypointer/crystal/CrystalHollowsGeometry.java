package com.babbur.waypointer.crystal;

import java.util.List;

public final class CrystalHollowsGeometry {

    /** Hollows bounds: minimums inclusive, maximums exclusive, for blocks and positions alike. */
    public static final int MIN_XZ = 201;
    public static final int MAX_XZ = 824;
    public static final int MIN_Y = 30;
    public static final int MAX_Y = 189;

    public static final int NUCLEUS_MIN_X = 462;
    public static final int NUCLEUS_MAX_X = 564;
    public static final int NUCLEUS_MIN_Z = 461;
    public static final int NUCLEUS_MAX_Z = 565;

    public static final double NUCLEUS_CENTRE_X = 513.5;
    public static final double NUCLEUS_CENTRE_Y = 107.0;
    public static final double NUCLEUS_CENTRE_Z = 513.5;
    public static final CrystalHollowsPosition NUCLEUS_CENTRE_BLOCK = new CrystalHollowsPosition(
            (int) Math.floor(NUCLEUS_CENTRE_X), (int) Math.floor(NUCLEUS_CENTRE_Y),
            (int) Math.floor(NUCLEUS_CENTRE_Z));

    /**
     * A compass aimed at the Jungle Temple points at its crystal; the temple's waypoint pivot
     * (the door the NPC guards) sits this far from it.
     */
    public static final int JUNGLE_TEMPLE_PIVOT_FROM_CRYSTAL_X = -57;
    public static final int JUNGLE_TEMPLE_PIVOT_FROM_CRYSTAL_Y = 36;
    public static final int JUNGLE_TEMPLE_PIVOT_FROM_CRYSTAL_Z = -21;

    public record Entrance(String id, CrystalHollowsPosition position) {}

    public static final List<Entrance> NUCLEUS_ENTRANCES = List.of(
            new Entrance("jungle", new CrystalHollowsPosition(461, 121, 461)),
            new Entrance("mithril_deposits", new CrystalHollowsPosition(565, 121, 462)),
            new Entrance("precursor_remnants", new CrystalHollowsPosition(566, 122, 564)),
            new Entrance("goblin_holdout", new CrystalHollowsPosition(462, 122, 564)),
            new Entrance("magma_ne", new CrystalHollowsPosition(557, 65, 474)),
            new Entrance("magma_se", new CrystalHollowsPosition(560, 57, 554)),
            new Entrance("magma_sw", new CrystalHollowsPosition(469, 63, 541)),
            new Entrance("magma_nw", new CrystalHollowsPosition(471, 61, 499)));

    private static final Box HOLLOWS = new Box(MIN_XZ, MIN_Y, MIN_XZ, MAX_XZ, MAX_Y, MAX_XZ);
    private static final Box NUCLEUS = new Box(
            NUCLEUS_MIN_X, 63, NUCLEUS_MIN_Z, NUCLEUS_MAX_X, 181, NUCLEUS_MAX_Z);
    private static final Box JUNGLE = new Box(MIN_XZ, 63, MIN_XZ, 513, MAX_Y, 513);
    private static final Box MITHRIL = new Box(512, 63, MIN_XZ, MAX_XZ, MAX_Y, 513);
    private static final Box GOBLIN = new Box(MIN_XZ, 63, 512, 513, MAX_Y, MAX_XZ);
    private static final Box PRECURSOR = new Box(512, 63, 512, MAX_XZ, MAX_Y, MAX_XZ);
    private static final Box MAGMA = new Box(MIN_XZ, MIN_Y, MIN_XZ, MAX_XZ, 64, MAX_XZ);

    private CrystalHollowsGeometry() {}

    public static boolean insideHollows(double x, double y, double z) {
        return HOLLOWS.contains(x, y, z);
    }

    public static boolean insideNucleus(double x, double y, double z) {
        return NUCLEUS.contains(x, y, z);
    }

    public static CrystalHollowsZone zoneAt(double x, double y, double z) {
        if (!insideHollows(x, y, z)) return null;
        if (NUCLEUS.contains(x, y, z)) return CrystalHollowsZone.CRYSTAL_NUCLEUS;
        if (JUNGLE.contains(x, y, z)) return CrystalHollowsZone.JUNGLE;
        if (MITHRIL.contains(x, y, z)) return CrystalHollowsZone.MITHRIL_DEPOSITS;
        if (GOBLIN.contains(x, y, z)) return CrystalHollowsZone.GOBLIN_HOLDOUT;
        if (PRECURSOR.contains(x, y, z)) return CrystalHollowsZone.PRECURSOR_REMNANTS;
        if (MAGMA.contains(x, y, z)) return CrystalHollowsZone.MAGMA_FIELDS;
        return null;
    }

    private record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        boolean contains(double x, double y, double z) {
            return x >= minX && x < maxX
                    && y >= minY && y < maxY
                    && z >= minZ && z < maxZ;
        }
    }
}
