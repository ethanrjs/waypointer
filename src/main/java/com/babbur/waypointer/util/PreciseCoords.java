package com.babbur.waypointer.util;

/** Sixteenth-of-a-block coordinates, the unit waypoint positions are stored in. */
public final class PreciseCoords {
    public static final int SCALE = 16;

    private PreciseCoords() {}

    /**
     * Mirrors a sixteenths coordinate on one axis the way whole blocks mirror: block {@code b}
     * goes to block {@code -b}, and the offset inside the block is reflected with the exact block
     * centre kept in place. So block centres stay centres, every point stays inside its mirrored
     * block (faces included), and mirroring twice gives the input back. Rotations of dungeon rooms
     * and Crystal Hollows structures are built from this.
     */
    public static int mirror(int precise) {
        int block = Math.floorDiv(precise, SCALE);
        int offset = Math.floorMod(precise, SCALE);
        int centre = SCALE / 2;
        int mirrored = offset == centre || offset == centre - 1 ? offset : SCALE - 1 - offset;
        return -block * SCALE + mirrored;
    }
}
