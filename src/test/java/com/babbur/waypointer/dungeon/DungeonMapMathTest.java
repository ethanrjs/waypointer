package com.babbur.waypointer.dungeon;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class DungeonMapMathTest {

    @Test
    void physicalCornerUsesInnerFarCornerForRotatedRooms() {
        int minX = -8;
        int minZ = 24;
        int maxX = 56;
        int maxZ = 88;

        assertArrayEquals(new int[] { -8, 24 },
                DungeonMapMath.physicalCorner(Direction.NW, minX, minZ, maxX, maxZ));
        assertArrayEquals(new int[] { 86, 24 },
                DungeonMapMath.physicalCorner(Direction.NE, minX, minZ, maxX, maxZ));
        assertArrayEquals(new int[] { -8, 118 },
                DungeonMapMath.physicalCorner(Direction.SW, minX, minZ, maxX, maxZ));
        assertArrayEquals(new int[] { 86, 118 },
                DungeonMapMath.physicalCorner(Direction.SE, minX, minZ, maxX, maxZ));
    }

    @Test
    void relativeToActualAppliesExpectedRotationForEachDirection() {
        int cornerX = 100;
        int cornerZ = 200;
        int rx = 3;
        int ry = 70;
        int rz = 5;

        assertArrayEquals(new int[] { 103, 70, 205 },
                DungeonMapMath.relativeToActual(Direction.NW, cornerX, cornerZ, rx, ry, rz));
        assertArrayEquals(new int[] { 95, 70, 203 },
                DungeonMapMath.relativeToActual(Direction.NE, cornerX, cornerZ, rx, ry, rz));
        assertArrayEquals(new int[] { 105, 70, 197 },
                DungeonMapMath.relativeToActual(Direction.SW, cornerX, cornerZ, rx, ry, rz));
        assertArrayEquals(new int[] { 97, 70, 195 },
                DungeonMapMath.relativeToActual(Direction.SE, cornerX, cornerZ, rx, ry, rz));
    }
}
