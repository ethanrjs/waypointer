package com.babbur.waypointer.crystal;

import com.babbur.waypointer.util.PreciseCoords;

/**
 * Where a structure-relative route sits in the world: the world block its stored origin maps to,
 * and how many quarter turns (clockwise seen from above) the structure is rotated. Points turn about
 * the centre of the pivot block like whole blocks do ({@link PreciseCoords#mirror}), so block
 * centres stay block centres and every point stays in the block {@link #blockToWorld} names.
 */
public record StructurePlacement(CrystalHollowsPosition pivot, int quarterTurns) {

    private static final int S = PreciseCoords.SCALE;

    public StructurePlacement {
        quarterTurns = Math.floorMod(quarterTurns, 4);
    }

    public static StructurePlacement at(CrystalHollowsPosition pivot) {
        return pivot == null ? null : new StructurePlacement(pivot, 0);
    }

    public int[] toWorldPrecise(int x, int y, int z) {
        int[] turned = turnPoint(x, z, quarterTurns);
        return new int[] { turned[0] + pivot.x() * S, y + pivot.y() * S, turned[1] + pivot.z() * S };
    }

    public int[] toLocalPrecise(int x, int y, int z) {
        int[] turned = turnPoint(x - pivot.x() * S, z - pivot.z() * S, 4 - quarterTurns);
        return new int[] { turned[0], y - pivot.y() * S, turned[1] };
    }

    /** World block for a block offset from the pivot. */
    public CrystalHollowsPosition blockToWorld(int dx, int dy, int dz) {
        int[] turned = turnBlock(dx, dz, quarterTurns);
        return new CrystalHollowsPosition(pivot.x() + turned[0], pivot.y() + dy, pivot.z() + turned[1]);
    }

    static int[] turnPoint(int x, int z, int turns) {
        return switch (Math.floorMod(turns, 4)) {
            case 1 -> new int[] { PreciseCoords.mirror(z), x };
            case 2 -> new int[] { PreciseCoords.mirror(x), PreciseCoords.mirror(z) };
            case 3 -> new int[] { z, PreciseCoords.mirror(x) };
            default -> new int[] { x, z };
        };
    }

    static int[] turnBlock(int dx, int dz, int turns) {
        return switch (Math.floorMod(turns, 4)) {
            case 1 -> new int[] { -dz, dx };
            case 2 -> new int[] { -dx, -dz };
            case 3 -> new int[] { dz, -dx };
            default -> new int[] { dx, dz };
        };
    }
}
