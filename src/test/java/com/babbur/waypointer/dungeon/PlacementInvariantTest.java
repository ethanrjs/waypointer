package com.babbur.waypointer.dungeon;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointStyle;
import com.babbur.waypointer.crystal.CrystalHollowsPosition;
import com.babbur.waypointer.crystal.StructurePlacement;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Invariants of the dungeon room frame: {@link DungeonMapMath} block and sixteenth transforms,
 * {@link DungeonRoomOrientation#physicalCornerForSegments} and the room-level
 * {@link DungeonRoomWaypointPlacement} conversions.
 */
class PlacementInvariantTest {

    private static final int S = Waypoint.PRECISE_SCALE;
    private static final int R = 16; // the cube [-R, R]^3 has 33^3 points
    /** Quarter turns (clockwise from above) of each direction's linear part. */
    private static final Direction[] BY_TURNS = { Direction.NW, Direction.NE, Direction.SE, Direction.SW };

    private static int turnsOf(Direction direction) {
        for (int t = 0; t < 4; t++) if (BY_TURNS[t] == direction) return t;
        throw new AssertionError(direction);
    }

    /** Clockwise quarter turns of (x, z) about the origin, east turning to south. */
    private static int[] rotate(int x, int z, int turns) {
        return switch (Math.floorMod(turns, 4)) {
            case 1 -> new int[] { -z, x };
            case 2 -> new int[] { -x, -z };
            case 3 -> new int[] { z, -x };
            default -> new int[] { x, z };
        };
    }

    // Exhaustive: 4 directions x 33^3 relative blocks x 3 corners (origin, a real dungeon corner,
    // a far one). Both compositions must be the identity, and y must pass through untouched.
    @Test
    void blockRelativeToActualAndBackIsIdentityForEveryDirection() {
        int[][] corners = { { 0, 0 }, { -74, -138 }, { 29_999_000, -29_999_000 } };
        for (Direction dir : Direction.values()) {
            for (int[] c : corners) {
                for (int x = -R; x <= R; x++) for (int y = -R; y <= R; y++) for (int z = -R; z <= R; z++) {
                    int[] world = DungeonMapMath.relativeToActual(dir, c[0], c[1], x, y, z);
                    assertEquals(y, world[1]);
                    assertArrayEquals(new int[] { x, y, z },
                            DungeonMapMath.actualToRelative(dir, c[0], c[1], world[0], world[1], world[2]));
                    int wx = x + c[0], wz = z + c[1];
                    int[] rel = DungeonMapMath.actualToRelative(dir, c[0], c[1], wx, y, wz);
                    assertArrayEquals(new int[] { wx, y, wz },
                            DungeonMapMath.relativeToActual(dir, c[0], c[1], rel[0], rel[1], rel[2]));
                }
            }
        }
    }

    // The out-parameter overload must agree with the allocating one (same 4 x 33^3 domain).
    @Test
    void outParameterOverloadAgreesWithAllocatingOverload() {
        int[] out = new int[3];
        for (Direction dir : Direction.values()) {
            for (int x = -R; x <= R; x++) for (int y = -R; y <= R; y++) for (int z = -R; z <= R; z++) {
                DungeonMapMath.relativeToActual(dir, -74, -138, x, y, z, out);
                assertArrayEquals(DungeonMapMath.relativeToActual(dir, -74, -138, x, y, z), out);
            }
        }
    }

    // The block transform is "rotate by turnsOf(dir), then add the corner": checking
    // f(r) - f(0) == rotate(r) over the 33^3 cube proves it is an isometry (and a bijection) there.
    @Test
    void blockTransformIsTheDirectionsQuarterTurnPlusCorner() {
        for (Direction dir : Direction.values()) {
            int[] origin = DungeonMapMath.relativeToActual(dir, -74, -138, 0, 0, 0);
            assertArrayEquals(new int[] { -74, 0, -138 }, origin, "relative origin sits on the corner");
            for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
                int[] world = DungeonMapMath.relativeToActual(dir, -74, -138, x, 5, z);
                int[] turned = rotate(x, z, turnsOf(dir));
                assertEquals(turned[0], world[0] - origin[0]);
                assertEquals(turned[1], world[2] - origin[2]);
            }
        }
    }

    // Rotations compose: with corner 0, applying direction a then b equals direction (a+b) mod 4,
    // and four NE turns are the identity. 16 pairs x 33^2 offsets.
    @Test
    void directionsComposeLikeQuarterTurns() {
        for (int a = 0; a < 4; a++) for (int b = 0; b < 4; b++) {
            for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
                int[] once = DungeonMapMath.relativeToActual(BY_TURNS[a], 0, 0, x, 7, z);
                int[] twice = DungeonMapMath.relativeToActual(BY_TURNS[b], 0, 0, once[0], once[1], once[2]);
                assertArrayEquals(DungeonMapMath.relativeToActual(BY_TURNS[(a + b) % 4], 0, 0, x, 7, z), twice);
            }
        }
        for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
            int[] p = { x, 3, z };
            for (int i = 0; i < 4; i++) p = DungeonMapMath.relativeToActual(Direction.NE, 0, 0, p[0], p[1], p[2]);
            assertArrayEquals(new int[] { x, 3, z }, p);
        }
    }

    // Dungeon directions and Crystal Hollows structure turns share one handedness: a dungeon
    // direction with k quarter turns maps blocks exactly like StructurePlacement with k turns.
    @Test
    void dungeonDirectionsTurnTheSameWayAsStructurePlacements() {
        for (Direction dir : Direction.values()) {
            StructurePlacement placement = new StructurePlacement(new CrystalHollowsPosition(-74, 0, -138), turnsOf(dir));
            for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
                int[] dungeon = DungeonMapMath.relativeToActual(dir, -74, -138, x, 9, z);
                CrystalHollowsPosition crystal = placement.blockToWorld(x, 9, z);
                assertArrayEquals(dungeon, new int[] { crystal.x(), crystal.y(), crystal.z() });
            }
        }
    }

    // Exhaustive on sixteenths: 4 directions x 33^2 blocks x 16^2 sub-positions (y rides along,
    // checked over 33 values separately). Both compositions are the identity.
    @Test
    void preciseRelativeToActualAndBackIsIdentityForEveryDirection() {
        int cx = -74, cz = -138;
        for (Direction dir : Direction.values()) {
            for (int px = -R * S; px < (R + 1) * S; px++) for (int pz = -R * S; pz < (R + 1) * S; pz++) {
                int[] world = DungeonMapMath.relativePreciseToActual(dir, cx, cz, px, 21, pz);
                assertArrayEquals(new int[] { px, 21, pz },
                        DungeonMapMath.actualPreciseToRelative(dir, cx, cz, world[0], world[1], world[2]));
                int[] rel = DungeonMapMath.actualPreciseToRelative(dir, cx, cz, px, 21, pz);
                assertArrayEquals(new int[] { px, 21, pz },
                        DungeonMapMath.relativePreciseToActual(dir, cx, cz, rel[0], rel[1], rel[2]));
            }
            for (int py = -R * S; py <= R * S; py += 31) {
                assertEquals(py, DungeonMapMath.relativePreciseToActual(dir, cx, cz, 5, py, 9)[1]);
            }
        }
    }

    // The sixteenth transform refines the block transform: the block holding the turned point is
    // the turned block, for every sub-position (sub-blocks are mirrored as cells, see mirror = 15).
    @Test
    void preciseTransformAgreesWithBlockTransformOnEverySubPosition() {
        for (Direction dir : Direction.values()) {
            for (int px = -R * S; px < (R + 1) * S; px++) for (int pz = -R * S; pz < (R + 1) * S; pz++) {
                int[] precise = DungeonMapMath.relativePreciseToActual(dir, -74, -138, px, 0, pz);
                int[] block = DungeonMapMath.relativeToActual(dir, -74, -138,
                        Math.floorDiv(px, S), 0, Math.floorDiv(pz, S));
                assertEquals(block[0], Math.floorDiv(precise[0], S));
                assertEquals(block[2], Math.floorDiv(precise[2], S));
            }
        }
    }

    // Near-isometry: offsets inside a block mirror with the centre fixed (Waypoint.mirrorPrecise),
    // so f(p) - f(0) is the quarter turn of p to within 2/16 of a block per axis.
    @Test
    void preciseTransformKeepsDistancesWithinTwoSixteenths() {
        for (Direction dir : Direction.values()) {
            int[] o = DungeonMapMath.relativePreciseToActual(dir, -74, -138, 0, 0, 0);
            for (int px = -R * S; px < (R + 1) * S; px += 3) for (int pz = -R * S; pz < (R + 1) * S; pz += 5) {
                int[] w = DungeonMapMath.relativePreciseToActual(dir, -74, -138, px, 0, pz);
                int[] turned = rotate(px, pz, turnsOf(dir));
                assertTrue(Math.abs(turned[0] - (w[0] - o[0])) <= 2);
                assertTrue(Math.abs(turned[1] - (w[2] - o[2])) <= 2);
            }
        }
    }

    // A room's relative box (31 blocks per segment, axes swapped for NE/SW) maps bijectively onto
    // its world bounding box, for every rectangle up to 4x4 segments and every direction.
    @Test
    void relativeRoomBoxMapsOntoTheWorldBoundingBox() {
        int seg = DungeonMapMath.SEGMENT_BLOCKS;
        for (int w = 1; w <= 4; w++) for (int d = 1; d <= 4; d++) {
            int minX = -200, minZ = -200 + seg;
            List<Long> segments = new ArrayList<>();
            for (int i = 0; i < w; i++) for (int j = 0; j < d; j++) {
                segments.add(DungeonRoom.packSegment(minX + i * seg, minZ + j * seg));
            }
            int maxX = minX + (w - 1) * seg + 30, maxZ = minZ + (d - 1) * seg + 30;
            int spanX = maxX - minX, spanZ = maxZ - minZ;
            for (Direction dir : Direction.values()) {
                int[] corner = DungeonRoomOrientation.physicalCornerForSegments(dir, segments, 0, 0);
                boolean swapped = dir == Direction.NE || dir == Direction.SW;
                int relSpanX = swapped ? spanZ : spanX, relSpanZ = swapped ? spanX : spanZ;
                Set<Long> hit = new HashSet<>();
                for (int rx = 0; rx <= relSpanX; rx++) for (int rz = 0; rz <= relSpanZ; rz++) {
                    int[] world = DungeonMapMath.relativeToActual(dir, corner[0], corner[1], rx, 70, rz);
                    assertTrue(world[0] >= minX && world[0] <= maxX && world[2] >= minZ && world[2] <= maxZ,
                            dir + " " + w + "x" + d);
                    hit.add(DungeonRoom.packSegment(world[0], world[2]));
                }
                assertEquals((long) (spanX + 1) * (spanZ + 1), hit.size(), dir + " " + w + "x" + d);
            }
        }
    }

    // The corner never depends on segment order, ignores null entries, and falls back only when
    // no segment is left. Seeded: 2000 shuffled segment sets.
    @Test
    void physicalCornerIgnoresOrderAndNulls() {
        Random random = new Random(0x51DE);
        for (int round = 0; round < 2000; round++) {
            List<Long> segments = new ArrayList<>();
            int n = 1 + random.nextInt(4);
            for (int i = 0; i < n; i++) {
                segments.add(DungeonRoom.packSegment(-200 + 32 * random.nextInt(6), -200 + 32 * random.nextInt(6)));
            }
            List<Long> shuffled = new ArrayList<>(segments);
            java.util.Collections.shuffle(shuffled, random);
            shuffled.add(random.nextInt(shuffled.size() + 1), null);
            for (Direction dir : Direction.values()) {
                assertArrayEquals(DungeonRoomOrientation.physicalCornerForSegments(dir, segments, 1, 2),
                        DungeonRoomOrientation.physicalCornerForSegments(dir, shuffled, 1, 2));
            }
        }
        List<Long> onlyNull = new ArrayList<>();
        onlyNull.add(null);
        assertArrayEquals(new int[] { 7, 8 }, DungeonRoomOrientation.physicalCornerForSegments(Direction.SE, onlyNull, 7, 8));
        assertArrayEquals(new int[] { 7, 8 }, DungeonRoomOrientation.physicalCornerForSegments(Direction.SE, null, 7, 8));
    }

    // Room-level conversion is lossless for every field: world -> stored -> world returns an equal
    // record (position, name, colour, flags, radius, temp state, expiry, style), and stored ->
    // world -> stored too. Seeded: 20,000 waypoints with sixteenths anywhere in +/-30,000,000.
    @Test
    void roomWaypointRoundTripsKeepEveryField() {
        Random random = new Random(0xD06E0);
        for (int i = 0; i < 20_000; i++) {
            Direction dir = Direction.values()[random.nextInt(4)];
            DungeonRoom room = room(dir, random.nextInt(60_000_001) - 30_000_000, random.nextInt(60_000_001) - 30_000_000);
            Waypoint world = randomWaypoint(random);
            Waypoint stored = DungeonRoomWaypointPlacement.toStoredWaypoint(room, world);
            assertEquals(world, DungeonRoomWaypointPlacement.toActualWaypoint(room, stored));
            Waypoint actual = DungeonRoomWaypointPlacement.toActualWaypoint(room, world);
            assertEquals(world, DungeonRoomWaypointPlacement.toStoredWaypoint(room, actual));
            assertEquals(world.name(), stored.name());
            assertEquals(world.flags(), stored.flags());
            assertEquals(world.styleOverride(), stored.styleOverride());
            assertEquals(world.y(), stored.y());
        }
    }

    // With no room the conversions are the identity (a waypoint passes through unchanged).
    @Test
    void noRoomMeansNoConversion() {
        Random random = new Random(7);
        for (int i = 0; i < 1000; i++) {
            Waypoint w = randomWaypoint(random);
            assertEquals(w, DungeonRoomWaypointPlacement.toStoredWaypoint((DungeonRoom) null, w));
            assertEquals(w, DungeonRoomWaypointPlacement.toActualWaypoint((DungeonRoom) null, w));
        }
    }

    // Moving a waypoint of a regular (non-dungeon, non-structure) route puts exactly that waypoint
    // on the block centre asked for, keeps every other field, and leaves its neighbours alone.
    // Seeded: 2000 moves, coordinates up to +/-30,000,000.
    @Test
    void moveOnRegularRouteSetsExactlyThatBlockCentre() {
        Random random = new Random(42);
        WaypointGroup group = new WaypointGroup("g", "route", "hub");
        for (int i = 0; i < 5; i++) group.add(randomWaypoint(random).withFlags(0).withTemp(Waypoint.TEMP_NONE, 0));
        for (int round = 0; round < 2000; round++) {
            List<Waypoint> before = new ArrayList<>(group.waypoints());
            int index = random.nextInt(group.size());
            int x = random.nextInt(60_000_001) - 30_000_000;
            int y = random.nextInt(40_001) - 20_000;
            int z = random.nextInt(60_000_001) - 30_000_000;
            assertTrue(DungeonRoomWaypointPlacement.moveWaypointToStoredPosition(group, index, x, y, z));
            Waypoint moved = group.get(index);
            assertEquals(before.get(index).withPos(x, y, z), moved);
            assertFalse(moved.hasCustomPrecisePosition());
            for (int i = 0; i < group.size(); i++) {
                if (i != index) assertEquals(before.get(i), group.get(i));
            }
        }
    }

    private static Waypoint randomWaypoint(Random random) {
        int px = random.nextInt(60_000_001 * 16) - 30_000_000 * 16;
        int py = random.nextInt(40_001 * 16) - 20_000 * 16;
        int pz = random.nextInt(60_000_001 * 16) - 30_000_000 * 16;
        return new Waypoint(0, 0, 0, "w" + random.nextInt(1000), random.nextInt(0x1000000),
                random.nextInt(1 << 22), random.nextDouble() * 10, random.nextInt(4), random.nextLong(),
                px, py, pz).withStyleOverride(random.nextBoolean() ? WaypointStyle.EMPTY
                : WaypointStyle.EMPTY.with("labelScale", 1.0 + random.nextInt(4)));
    }

    private static DungeonRoom room(Direction direction, int cornerX, int cornerZ) {
        return new DungeonRoom(DungeonRoomType.PUZZLE, DungeonRoomShape.ONE_BY_ONE, direction,
                cornerX, cornerZ, List.of(DungeonRoom.packSegment(cornerX, cornerZ)),
                "inv-room", "Invariant Room", DungeonDetectionConfidence.CORE_CONFIRMED);
    }

    // Counterexample found by this suite, now fixed: rotated rooms moved block centres by 1/16.
    @Test
    void blockCentredWaypointsStayBlockCentredInEveryRoomDirection() {
        for (Direction dir : Direction.values()) {
            for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
                int[] w = DungeonMapMath.relativePreciseToActual(dir, -74, -138,
                        Waypoint.preciseBlockCenter(x), Waypoint.preciseBlockCenter(70), Waypoint.preciseBlockCenter(z));
                assertFalse(new Waypoint(0, 0, 0, "", 0, 0, 0.0, Waypoint.TEMP_NONE, 0L, w[0], w[1], w[2])
                        .hasCustomPrecisePosition(), dir + " " + x + "," + z);
            }
        }
    }
}
