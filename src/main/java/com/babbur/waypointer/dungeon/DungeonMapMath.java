package com.babbur.waypointer.dungeon;

import com.babbur.waypointer.core.Waypoint;

public final class DungeonMapMath {

    /** One room segment of the Catacombs grid, in blocks. */
    public static final int SEGMENT_BLOCKS = 32;

    private DungeonMapMath() {}

    public static int[] physicalCorner(Direction dir,
                                       int minSegmentX, int minSegmentZ,
                                       int maxSegmentX, int maxSegmentZ) {
        int farX = maxSegmentX + 30;
        int farZ = maxSegmentZ + 30;
        return switch (dir) {
            case NW -> new int[] { minSegmentX, minSegmentZ };
            case NE -> new int[] { farX,        minSegmentZ };
            case SW -> new int[] { minSegmentX, farZ        };
            case SE -> new int[] { farX,        farZ        };
        };
    }

    public static int[] relativeToActual(Direction dir,
                                         int physicalCornerX, int physicalCornerZ,
                                         int rx, int ry, int rz) {
        return switch (dir) {
            case NW -> new int[] {  rx + physicalCornerX, ry,  rz + physicalCornerZ };
            case NE -> new int[] { -rz + physicalCornerX, ry,  rx + physicalCornerZ };
            case SW -> new int[] {  rz + physicalCornerX, ry, -rx + physicalCornerZ };
            case SE -> new int[] { -rx + physicalCornerX, ry, -rz + physicalCornerZ };
        };
    }

    /**
     * Same turns as {@link #relativeToActual} on blocks; offsets inside a block mirror with
     * {@link Waypoint#mirrorPrecise}, so a block-centred waypoint stays block-centred in every room
     * direction and its block is the one the block transform gives.
     */
    public static int[] relativePreciseToActual(Direction dir,
                                                int physicalCornerX, int physicalCornerZ,
                                                int rx, int ry, int rz) {
        int cx = physicalCornerX * Waypoint.PRECISE_SCALE;
        int cz = physicalCornerZ * Waypoint.PRECISE_SCALE;
        return switch (dir) {
            case NW -> new int[] {  rx + cx,                        ry,  rz + cz                        };
            case NE -> new int[] {  cx + Waypoint.mirrorPrecise(rz), ry,  rx + cz                        };
            case SW -> new int[] {  rz + cx,                        ry,  cz + Waypoint.mirrorPrecise(rx) };
            case SE -> new int[] {  cx + Waypoint.mirrorPrecise(rx), ry,  cz + Waypoint.mirrorPrecise(rz) };
        };
    }

    public static int[] actualPreciseToRelative(Direction dir,
                                                int physicalCornerX, int physicalCornerZ,
                                                int px, int py, int pz) {
        int cx = physicalCornerX * Waypoint.PRECISE_SCALE;
        int cz = physicalCornerZ * Waypoint.PRECISE_SCALE;
        return switch (dir) {
            case NW -> new int[] {  px - cx,                         py,  pz - cz                         };
            case NE -> new int[] {  pz - cz,                         py,  Waypoint.mirrorPrecise(px - cx) };
            case SW -> new int[] {  Waypoint.mirrorPrecise(pz - cz), py,  px - cx                         };
            case SE -> new int[] {  Waypoint.mirrorPrecise(px - cx), py,  Waypoint.mirrorPrecise(pz - cz) };
        };
    }
}
