package com.babbur.waypointer.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Invariants of {@link RelativePlacement} and of {@link Waypoint}'s sixteenth-of-a-block
 * positions (block centre, snapping, translation).
 */
class RelativePlacementInvariantTest {

    private static final int S = Waypoint.PRECISE_SCALE;

    // The first waypoint of the first non-empty route lands exactly on the target block (keeping
    // its sub-block offset); every pairwise sixteenth offset, across and within routes, is kept;
    // nothing but positions changes. Seeded: 2000 imports of 0..4 routes x 0..6 waypoints, sources
    // and targets within +/-30,000,000 (so no sum leaves the int range).
    @Test
    void firstWaypointLandsOnTargetAndShapeIsKept() {
        Random random = new Random(0x2E1);
        for (int round = 0; round < 2000; round++) {
            List<WaypointGroup> groups = new ArrayList<>();
            int routeCount = random.nextInt(5);
            for (int g = 0; g < routeCount; g++) {
                WaypointGroup group = new WaypointGroup("g" + g, "route " + g, "hub");
                int n = random.nextInt(7);
                List<Waypoint> waypoints = new ArrayList<>();
                for (int i = 0; i < n; i++) waypoints.add(randomWaypoint(random));
                group.replaceWaypoints(waypoints);
                groups.add(group);
            }
            List<Waypoint> before = flatten(groups);
            int x = random.nextInt(60_000_001) - 30_000_000;
            int y = random.nextInt(640) - 64;
            int z = random.nextInt(60_000_001) - 30_000_000;

            boolean placed = RelativePlacement.placeFirstWaypointAt(groups, x, y, z);
            assertEquals(!before.isEmpty(), placed);
            List<Waypoint> after = flatten(groups);
            assertEquals(before.size(), after.size());
            if (before.isEmpty()) continue;

            Waypoint first = after.get(0);
            assertEquals(x, first.x());
            assertEquals(y, first.y());
            assertEquals(z, first.z());
            assertEquals(Math.floorMod(before.get(0).preciseX(), S), Math.floorMod(first.preciseX(), S));
            int dx = after.get(0).preciseX() - before.get(0).preciseX();
            int dy = after.get(0).preciseY() - before.get(0).preciseY();
            int dz = after.get(0).preciseZ() - before.get(0).preciseZ();
            assertEquals(0, dx % S);
            for (int i = 0; i < before.size(); i++) {
                Waypoint b = before.get(i), a = after.get(i);
                assertEquals(b.preciseX() + dx, a.preciseX());
                assertEquals(b.preciseY() + dy, a.preciseY());
                assertEquals(b.preciseZ() + dz, a.preciseZ());
                assertEquals(b.name(), a.name());
                assertEquals(b.flags(), a.flags());
                assertEquals(b.customRadius(), a.customRadius());
                assertEquals(b.styleOverride(), a.styleOverride());
                assertEquals(b.hasCustomPrecisePosition(), a.hasCustomPrecisePosition());
            }
        }
    }

    // Placing twice at the same target is a no-op the second time (idempotent), and placing at
    // the first waypoint's own block changes nothing.
    @Test
    void placementIsIdempotent() {
        Random random = new Random(3);
        for (int round = 0; round < 500; round++) {
            WaypointGroup group = new WaypointGroup("g", "r", "hub");
            List<Waypoint> waypoints = new ArrayList<>();
            for (int i = 0; i < 1 + random.nextInt(5); i++) waypoints.add(randomWaypoint(random));
            group.replaceWaypoints(waypoints);
            List<WaypointGroup> groups = List.of(group);
            Waypoint first = group.get(0);
            List<Waypoint> original = new ArrayList<>(group.waypoints());
            assertTrue(RelativePlacement.placeFirstWaypointAt(groups, first.x(), first.y(), first.z()));
            assertEquals(original, group.waypoints());
            RelativePlacement.placeFirstWaypointAt(groups, 10, 70, -10);
            List<Waypoint> once = new ArrayList<>(group.waypoints());
            RelativePlacement.placeFirstWaypointAt(groups, 10, 70, -10);
            assertEquals(once, group.waypoints());
        }
        assertFalse(RelativePlacement.placeFirstWaypointAt(List.of(), 0, 0, 0));
    }

    // preciseBlockCenter / blockCoordinateFromPrecise: the centre of block b lies in block b, for
    // every representable b at the edges and 1,000,000 seeded ones; one past the range throws.
    @Test
    void blockCentreLiesInItsBlockOverTheWholeRange() {
        Random random = new Random(0xB10C);
        int[] edges = { Waypoint.MIN_BLOCK_COORDINATE, Waypoint.MIN_BLOCK_COORDINATE + 1, -1, 0, 1,
                Waypoint.MAX_BLOCK_COORDINATE - 1, Waypoint.MAX_BLOCK_COORDINATE };
        for (int b : edges) checkCentre(b);
        for (int i = 0; i < 1_000_000; i++) {
            checkCentre(Waypoint.MIN_BLOCK_COORDINATE
                    + random.nextInt(Waypoint.MAX_BLOCK_COORDINATE - Waypoint.MIN_BLOCK_COORDINATE + 1));
        }
        assertThrows(IllegalArgumentException.class, () -> Waypoint.preciseBlockCenter(Waypoint.MAX_BLOCK_COORDINATE + 1));
        assertThrows(IllegalArgumentException.class, () -> Waypoint.preciseBlockCenter(Waypoint.MIN_BLOCK_COORDINATE - 1));
    }

    private static void checkCentre(int b) {
        int p = Waypoint.preciseBlockCenter(b);
        assertEquals(b, Waypoint.blockCoordinateFromPrecise(p));
        assertEquals(S / 2, Math.floorMod(p, S));
        Waypoint w = Waypoint.at(b, b, b);
        assertFalse(w.hasCustomPrecisePosition());
        assertEquals(b + 0.5, w.centerX());
    }

    // Every int is a valid sixteenth position and its block is floorDiv(p, 16): the derived x/y/z
    // never disagree with the precise fields. Edges plus 1,000,000 seeded ints.
    @Test
    void derivedBlockAlwaysHoldsThePrecisePoint() {
        Random random = new Random(0xF100);
        int[] edges = { Integer.MIN_VALUE, Integer.MIN_VALUE + 15, -17, -16, -1, 0, 15, 16, Integer.MAX_VALUE };
        for (int p : edges) checkDerived(p);
        for (int i = 0; i < 1_000_000; i++) checkDerived(random.nextInt());
    }

    private static void checkDerived(int p) {
        Waypoint w = Waypoint.at(0, 0, 0).withPreciseSixteenths(p, p, p);
        assertTrue((long) w.x() * S <= p && p < (long) w.x() * S + S, Integer.toString(p));
        assertEquals(w.x(), w.y());
        assertEquals(w.x(), w.z());
    }

    // snapToPreciseSixteenths is floor(16 c): the snapped point is within [0, 1/16) below c,
    // re-snapping is idempotent, and snapping is monotone. Seeded: 1,000,000 doubles within the
    // representable range (|c| < 2^27) incl. exact sixteenths, near-boundaries and -0.0.
    @Test
    void snappingIsFloorIdempotentAndMonotone() {
        Random random = new Random(0x5AA9);
        double previous = Double.NEGATIVE_INFINITY;
        int previousSnap = Integer.MIN_VALUE;
        double[] edges = { -0.0, 0.0, Double.MIN_VALUE, -Double.MIN_VALUE, 1.0 / 16, 1.0 / 16 - 1e-12,
                -1.0 / 16, Math.nextDown(0.5), 0.5, 134_217_727.9375, -134_217_728.0, 30_000_000.999 };
        for (double c : edges) checkSnap(c);
        double[] sorted = new double[1_000_000];
        for (int i = 0; i < sorted.length; i++) {
            double c = switch (i % 3) {
                case 0 -> (random.nextDouble() * 2 - 1) * 134_217_727.0;
                case 1 -> (random.nextInt(2_000_001) - 1_000_000) / 16.0;
                default -> (random.nextInt(2_000_001) - 1_000_000) / 16.0 + (random.nextBoolean() ? 1e-9 : -1e-9);
            };
            checkSnap(c);
            sorted[i] = c;
        }
        java.util.Arrays.sort(sorted);
        for (double c : sorted) {
            int snap = Waypoint.snapToPreciseSixteenths(c);
            assertTrue(c < previous || snap >= previousSnap);
            previous = c;
            previousSnap = snap;
        }
        assertThrows(IllegalArgumentException.class, () -> Waypoint.snapToPreciseSixteenths(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> Waypoint.snapToPreciseSixteenths(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> Waypoint.snapToPreciseSixteenths(1e12));
    }

    private static void checkSnap(double c) {
        int p = Waypoint.snapToPreciseSixteenths(c);
        double back = p / (double) S;
        double scaled = c * S; // exact: scaling by a power of two
        assertTrue(p <= scaled && scaled < p + 1.0, c + " -> " + p); // i.e. 0 <= c - p/16 < 1/16
        assertEquals(p, Waypoint.snapToPreciseSixteenths(back));
    }

    // translated(dx, dy, dz) moves the block by exactly (dx, dy, dz), keeps the sub-block offset,
    // and composes: translated(a).translated(b) == translated(a + b). Seeded: 200,000 cases kept
    // inside the representable range.
    @Test
    void translationMovesWholeBlocksAndComposes() {
        Random random = new Random(0x7A);
        for (int i = 0; i < 200_000; i++) {
            Waypoint w = randomWaypoint(random);
            int dx = random.nextInt(60_000_001) - 30_000_000, dy = random.nextInt(1001) - 500;
            int dz = random.nextInt(60_000_001) - 30_000_000;
            Waypoint moved = w.translated(dx, dy, dz);
            assertEquals(w.x() + dx, moved.x());
            assertEquals(w.y() + dy, moved.y());
            assertEquals(w.z() + dz, moved.z());
            assertEquals(Math.floorMod(w.preciseX(), S), Math.floorMod(moved.preciseX(), S));
            assertEquals(w.hasCustomPrecisePosition(), moved.hasCustomPrecisePosition());
            int ex = random.nextInt(1001) - 500;
            assertEquals(w.translated(dx + ex, dy, dz - ex), moved.translated(ex, 0, -ex));
            assertEquals(w, moved.translated(-dx, -dy, -dz));
        }
    }

    private static List<Waypoint> flatten(List<WaypointGroup> groups) {
        List<Waypoint> out = new ArrayList<>();
        for (WaypointGroup group : groups) out.addAll(group.waypoints());
        return out;
    }

    private static Waypoint randomWaypoint(Random random) {
        int px = random.nextInt(60_000_001 * S) - 30_000_000 * S;
        int py = random.nextInt(640 * S) - 64 * S;
        int pz = random.nextInt(60_000_001 * S) - 30_000_000 * S;
        return new Waypoint(0, 0, 0, "w" + random.nextInt(50), random.nextInt(0x1000000), 0,
                random.nextInt(3), Waypoint.TEMP_NONE, 0L, px, py, pz);
    }

    // Counterexample found by this suite: int arithmetic wrapped a far waypoint around the world.
    @Test
    void placementThatWouldLeaveTheCoordinateRangeMovesNothing() {
        WaypointGroup group = WaypointGroup.create("far", "hub");
        group.add(Waypoint.at(0, 0, 0));
        group.add(Waypoint.at(134_000_000, 0, 0));
        org.junit.jupiter.api.Assertions.assertFalse(
                RelativePlacement.placeFirstWaypointAt(java.util.List.of(group), 1_000_000, 0, 0));
        org.junit.jupiter.api.Assertions.assertEquals(134_000_000, group.get(1).x());
        org.junit.jupiter.api.Assertions.assertEquals(0, group.get(0).x());
    }
}
