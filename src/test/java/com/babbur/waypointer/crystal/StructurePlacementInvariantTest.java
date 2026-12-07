package com.babbur.waypointer.crystal;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.dungeon.DungeonRoomWaypointPlacement;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Invariants of {@link StructurePlacement} and {@link FairyGrottoLayout}. */
class StructurePlacementInvariantTest {

    private static final int S = Waypoint.PRECISE_SCALE;
    private static final int R = 16;

    @AfterEach
    void restorePivotResolver() {
        CrystalHollowsStructureRoutes.overridePivotResolver(null);
    }

    // quarterTurns is normalised mod 4, so any int (including MIN/MAX_VALUE) names one of 4 turns.
    @Test
    void quarterTurnsAreNormalisedModFour() {
        CrystalHollowsPosition pivot = new CrystalHollowsPosition(1, 2, 3);
        int[] samples = { Integer.MIN_VALUE, Integer.MIN_VALUE + 1, -5, -4, -1, 0, 1, 3, 4, 7, Integer.MAX_VALUE };
        for (int turns : samples) {
            StructurePlacement placement = new StructurePlacement(pivot, turns);
            assertEquals(Math.floorMod(turns, 4), placement.quarterTurns());
            assertEquals(new StructurePlacement(pivot, Math.floorMod(turns, 4)), placement);
        }
    }

    // turnPoint and turnBlock are group actions of Z/4: turn(a) then turn(b) == turn(a+b), and
    // turn(0) is the identity. Exhaustive over 16 pairs x 33^2 blocks (x16 sub-steps for points).
    @Test
    void turnsComposeAndFourTurnsAreIdentity() {
        for (int a = -4; a < 8; a++) for (int b = 0; b < 4; b++) {
            for (int x = -R; x <= R; x++) for (int z = -R; z <= R; z++) {
                int[] once = StructurePlacement.turnBlock(x, z, a);
                assertArrayEquals(StructurePlacement.turnBlock(x, z, a + b),
                        StructurePlacement.turnBlock(once[0], once[1], b));
            }
            for (int px = -R * S; px <= R * S; px += 3) for (int pz = -R * S; pz <= R * S; pz += 7) {
                int[] once = StructurePlacement.turnPoint(px, pz, a);
                assertArrayEquals(StructurePlacement.turnPoint(px, pz, a + b),
                        StructurePlacement.turnPoint(once[0], once[1], b));
            }
        }
    }

    // toLocal(toWorld(p)) == p and toWorld(toLocal(p)) == p for all 4 turns, 33^2 blocks x 16^2
    // sub-positions, three pivots (origin, mid Hollows, +/-30,000,000); y is a pure translation.
    @Test
    void worldAndLocalAreInverseForEveryTurn() {
        CrystalHollowsPosition[] pivots = { new CrystalHollowsPosition(0, 0, 0),
                new CrystalHollowsPosition(512, 100, 512), new CrystalHollowsPosition(30_000_000, -64, -30_000_000) };
        for (CrystalHollowsPosition pivot : pivots) for (int t = 0; t < 4; t++) {
            StructurePlacement placement = new StructurePlacement(pivot, t);
            for (int px = -R * S; px < (R + 1) * S; px++) for (int pz = -R * S; pz < (R + 1) * S; pz++) {
                int[] world = placement.toWorldPrecise(px, 37, pz);
                assertEquals(37 + pivot.y() * S, world[1]);
                assertArrayEquals(new int[] { px, 37, pz }, placement.toLocalPrecise(world[0], world[1], world[2]));
                int wx = px + pivot.x() * S, wz = pz + pivot.z() * S;
                int[] local = placement.toLocalPrecise(wx, 37, wz);
                assertArrayEquals(new int[] { wx, 37, wz }, placement.toWorldPrecise(local[0], local[1], local[2]));
            }
        }
    }

    // Near-isometry: offsets inside a block mirror with the centre fixed (Waypoint.mirrorPrecise),
    // so every point lands within 2/16 of a block of its exact turned position per axis, and
    // block centres keep exact distances (checked in the block-centre test below).
    @Test
    void toWorldKeepsDistancesWithinTwoSixteenths() {
        for (int t = 0; t < 4; t++) {
            StructurePlacement placement = new StructurePlacement(new CrystalHollowsPosition(400, 80, 600), t);
            int[] o = placement.toWorldPrecise(0, 0, 0);
            for (int px = -R * S; px <= R * S; px++) for (int pz = -R * S; pz <= R * S; pz += 5) {
                int[] w = placement.toWorldPrecise(px, 0, pz);
                int[] linear = StructurePlacement.turnBlock(px, pz, t);
                assertTrue(Math.abs(linear[0] - (w[0] - o[0])) <= 2);
                assertTrue(Math.abs(linear[1] - (w[2] - o[2])) <= 2);
            }
        }
    }

    // Block centres stay block centres (both directions), and the block holding a turned centre is
    // blockToWorld of the local block. Exhaustive: 4 turns x 33^3 blocks.
    @Test
    void blockCentresStayBlockCentresAndMatchBlockToWorld() {
        StructurePlacement[] placements = new StructurePlacement[4];
        for (int t = 0; t < 4; t++) placements[t] = new StructurePlacement(new CrystalHollowsPosition(-37, 64, 911), t);
        for (StructurePlacement placement : placements) {
            for (int x = -R; x <= R; x++) for (int y = -R; y <= R; y++) for (int z = -R; z <= R; z++) {
                Waypoint local = Waypoint.at(x, y, z);
                Waypoint world = local.withPreciseTransform(placement::toWorldPrecise);
                assertFalse(world.hasCustomPrecisePosition());
                CrystalHollowsPosition block = placement.blockToWorld(x, y, z);
                assertEquals(block, new CrystalHollowsPosition(world.x(), world.y(), world.z()));
                assertEquals(local, world.withPreciseTransform(placement::toLocalPrecise));
                assertFalse(Waypoint.at(x, y, z).withPreciseTransform(placement::toLocalPrecise).hasCustomPrecisePosition());
            }
        }
    }

    // Away from block faces the sixteenth transform refines blockToWorld: whenever no turned axis
    // sits exactly on a block boundary (sub-offset 0), floorDiv(toWorld(p)) == blockToWorld(floorDiv(p)).
    // (At sub-offset 0 points turn about the block centre onto the next block's face; see report.)
    @Test
    void preciseRefinesBlockToWorldOffTheFaces() {
        for (int t = 0; t < 4; t++) {
            StructurePlacement placement = new StructurePlacement(new CrystalHollowsPosition(5, 6, 7), t);
            for (int px = -R * S; px < (R + 1) * S; px++) for (int pz = -R * S; pz < (R + 1) * S; pz++) {
                if (Math.floorMod(px, S) == 0 || Math.floorMod(pz, S) == 0) continue;
                int[] world = placement.toWorldPrecise(px, 0, pz);
                CrystalHollowsPosition block = placement.blockToWorld(Math.floorDiv(px, S), 0, Math.floorDiv(pz, S));
                assertEquals(block.x(), Math.floorDiv(world[0], S));
                assertEquals(block.z(), Math.floorDiv(world[2], S));
            }
        }
    }

    // blockToWorld is a bijection on the 33^3 cube for every turn (no two blocks collide).
    @Test
    void blockToWorldIsInjective() {
        for (int t = 0; t < 4; t++) {
            StructurePlacement placement = new StructurePlacement(new CrystalHollowsPosition(300, 70, 300), t);
            Set<CrystalHollowsPosition> seen = new HashSet<>();
            for (int x = -R; x <= R; x++) for (int y = -R; y <= R; y++) for (int z = -R; z <= R; z++) {
                assertTrue(seen.add(placement.blockToWorld(x, y, z)));
            }
        }
    }

    // A structure route edited through DungeonRoomWaypointPlacement round-trips: moving a waypoint
    // to world block b stores a local offset that projects back onto b's centre. Seeded: 500 moves.
    @Test
    void structureRouteMoveProjectsBackOntoTheSameBlock() {
        CrystalHollowsPosition pivot = new CrystalHollowsPosition(450, 120, 610);
        CrystalHollowsStructureRoutes.overridePivotResolver(structure -> pivot);
        WaypointGroup route = new WaypointGroup("temple", "Temple",
                CrystalHollowsStructureZones.zoneId(CrystalHollowsStructure.JUNGLE_TEMPLE));
        route.add(Waypoint.at(0, 0, 0));
        Random random = new Random(91);
        for (int i = 0; i < 500; i++) {
            int x = random.nextInt(1024), y = random.nextInt(256), z = random.nextInt(1024);
            assertTrue(DungeonRoomWaypointPlacement.moveWaypointToStoredPosition(route, 0, x, y, z));
            Waypoint stored = route.get(0);
            assertEquals(new CrystalHollowsPosition(x - pivot.x(), y - pivot.y(), z - pivot.z()),
                    new CrystalHollowsPosition(stored.x(), stored.y(), stored.z()));
            Waypoint actual = DungeonRoomWaypointPlacement.toActualWaypoint(route, stored);
            Waypoint expected = Waypoint.at(x, y, z);
            assertArrayEquals(new int[] { expected.preciseX(), expected.preciseY(), expected.preciseZ() },
                    new int[] { actual.preciseX(), actual.preciseY(), actual.preciseZ() });
        }
    }

    // ---- FairyGrottoLayout ----

    // ofOffsets is canonical: order and duplicates never matter, and it is idempotent on its own
    // output. Seeded: 2000 random layouts of 12..96 cells within reach.
    @Test
    void ofOffsetsIsCanonicalAndIdempotent() {
        Random random = new Random(0x6A55);
        for (int round = 0; round < 2000; round++) {
            int[] offsets = randomOffsets(random, FairyGrottoLayout.MIN_CELLS + random.nextInt(85), 20);
            FairyGrottoLayout layout = FairyGrottoLayout.ofOffsets(offsets);
            if (layout == null) continue;
            int[] shuffled = shuffleTriples(offsets, random, true);
            FairyGrottoLayout again = FairyGrottoLayout.ofOffsets(shuffled);
            assertNotNull(again);
            assertArrayEquals(layout.offsets(), again.offsets());
            assertArrayEquals(layout.offsets(), FairyGrottoLayout.ofOffsets(layout.offsets()).offsets());
            assertEquals(cellSet(offsets), cellSet(layout.offsets()));
        }
    }

    // ofOffsets accepts exactly MIN_CELLS..MAX_CELLS distinct cells within reach (|dx|,|dz| <= 63,
    // |dy| <= 31), boundary values included, and rejects one step past any bound.
    @Test
    void ofOffsetsBoundsAreExact() {
        int[] base = new int[FairyGrottoLayout.MIN_CELLS * 3];
        for (int i = 0; i < FairyGrottoLayout.MIN_CELLS; i++) base[i * 3] = i;
        assertNotNull(FairyGrottoLayout.ofOffsets(base));
        assertNull(FairyGrottoLayout.ofOffsets(Arrays.copyOf(base, base.length - 3)));
        int[][] edges = { { 63, 31, 63 }, { -63, -31, -63 } };
        for (int[] e : edges) {
            int[] ok = base.clone();
            ok[0] = e[0]; ok[1] = e[1]; ok[2] = e[2];
            assertNotNull(FairyGrottoLayout.ofOffsets(ok));
            for (int axis = 0; axis < 3; axis++) {
                int[] bad = ok.clone();
                bad[axis] += Integer.signum(e[axis]);
                assertNull(FairyGrottoLayout.ofOffsets(bad));
            }
        }
        int[] max = new int[(FairyGrottoLayout.MAX_CELLS + 1) * 3];
        for (int i = 0; i <= FairyGrottoLayout.MAX_CELLS; i++) { max[i * 3] = i % 50; max[i * 3 + 1] = i / 50; }
        assertNull(FairyGrottoLayout.ofOffsets(max));
        assertNotNull(FairyGrottoLayout.ofOffsets(Arrays.copyOf(max, max.length - 3)));
    }

    // toText/fromText round-trips every layout, and normalizeText is idempotent on valid text.
    @Test
    void textRoundTripsAndNormalizeIsIdempotent() {
        Random random = new Random(0x7E47);
        for (int round = 0; round < 2000; round++) {
            FairyGrottoLayout layout = FairyGrottoLayout.ofOffsets(
                    randomOffsets(random, FairyGrottoLayout.MIN_CELLS + random.nextInt(85), 63));
            if (layout == null) continue;
            String text = layout.toText();
            FairyGrottoLayout parsed = FairyGrottoLayout.fromText(text);
            assertNotNull(parsed);
            assertArrayEquals(layout.offsets(), parsed.offsets());
            assertEquals(text, parsed.toText());
            assertEquals(text, FairyGrottoLayout.normalizeText(text));
            assertEquals(text, FairyGrottoLayout.normalizeText(FairyGrottoLayout.normalizeText(text)));
        }
    }

    // fromText never throws and normalizeText is idempotent for arbitrary text: random strings,
    // mutated valid texts (flip / drop / insert one char), long and odd-length base64. 20,000 cases.
    @Test
    void fromTextNeverThrowsAndNormalizeIsIdempotentOnGarbage() {
        Random random = new Random(0xBAD);
        String alphabet = "1.ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_=+/!~ é";
        FairyGrottoLayout seed = FairyGrottoLayout.ofOffsets(randomOffsets(random, 40, 30));
        String valid = seed.toText();
        for (int round = 0; round < 20_000; round++) {
            String text;
            switch (round % 4) {
                case 0 -> {
                    StringBuilder b = new StringBuilder(random.nextBoolean() ? "1." : "");
                    int length = random.nextInt(round % 97 == 0 ? 1100 : 40);
                    for (int i = 0; i < length; i++) b.append(alphabet.charAt(random.nextInt(alphabet.length())));
                    text = b.toString();
                }
                case 1 -> {
                    StringBuilder b = new StringBuilder(valid);
                    int at = 2 + random.nextInt(valid.length() - 2);
                    b.setCharAt(at, alphabet.charAt(random.nextInt(alphabet.length())));
                    text = b.toString();
                }
                case 2 -> {
                    int at = 2 + random.nextInt(valid.length() - 2);
                    text = valid.substring(0, at) + valid.substring(at + 1);
                }
                default -> {
                    StringBuilder b = new StringBuilder("1.");
                    int length = random.nextInt(30);
                    for (int i = 0; i < length; i++) b.append(i % 2 == 0 ? '_' : '/'); // high bytes, continuation bits
                    text = b.toString();
                }
            }
            String input = text;
            FairyGrottoLayout parsed = assertDoesNotThrow(() -> FairyGrottoLayout.fromText(input), input);
            String normal = FairyGrottoLayout.normalizeText(input);
            assertEquals(normal, FairyGrottoLayout.normalizeText(normal));
            if (parsed != null) assertEquals(input, parsed.toText());
        }
        assertNull(FairyGrottoLayout.fromText(null));
        assertEquals("", FairyGrottoLayout.normalizeText(null));
    }

    // capture is translation invariant: moving the pivot and every glass block by the same vector
    // records the same layout. Seeded: 300 glass clouds, translations up to +/-1,000,000.
    @Test
    void captureIsTranslationInvariant() {
        Random random = new Random(0xCA97);
        for (int round = 0; round < 300; round++) {
            CrystalHollowsPosition pivot = new CrystalHollowsPosition(200 + random.nextInt(600), 30 + random.nextInt(150),
                    200 + random.nextInt(600));
            int count = 5 + random.nextInt(200);
            List<Long> glass = new ArrayList<>();
            int[] offsets = randomOffsets(random, count, 70);
            for (int i = 0; i < count; i++) {
                glass.add(FairyGrottoLayout.pack(pivot.x() + offsets[i * 3], pivot.y() + offsets[i * 3 + 1] / 2,
                        pivot.z() + offsets[i * 3 + 2]));
            }
            int tx = random.nextInt(2_000_001) - 1_000_000, ty = random.nextInt(201) - 100, tz = random.nextInt(2_000_001) - 1_000_000;
            List<Long> moved = new ArrayList<>();
            for (long packed : glass) {
                moved.add(FairyGrottoLayout.pack(FairyGrottoLayout.unpackX(packed) + tx,
                        FairyGrottoLayout.unpackY(packed) + ty, FairyGrottoLayout.unpackZ(packed) + tz));
            }
            Collections.shuffle(moved, random);
            FairyGrottoLayout a = FairyGrottoLayout.capture(pivot, glass);
            FairyGrottoLayout b = FairyGrottoLayout.capture(
                    new CrystalHollowsPosition(pivot.x() + tx, pivot.y() + ty, pivot.z() + tz), moved);
            assertEquals(a == null, b == null);
            if (a != null) assertArrayEquals(a.offsets(), b.offsets());
        }
    }

    // pack/unpack round-trip on the full 21-bit signed range per axis.
    @Test
    void packRoundTripsOnItsRange() {
        int[] values = { -1_048_576, -1_048_575, -1, 0, 1, 1023, 1_048_574, 1_048_575 };
        for (int x : values) for (int y : values) for (int z : values) {
            long packed = FairyGrottoLayout.pack(x, y, z);
            assertEquals(x, FairyGrottoLayout.unpackX(packed));
            assertEquals(y, FairyGrottoLayout.unpackY(packed));
            assertEquals(z, FairyGrottoLayout.unpackZ(packed));
        }
    }

    // match finds a layout under each of its 4 turns and any translation: for random layouts
    // placed at a random pivot (anywhere in +/-1,000,000) and turn, with nothing else around, the
    // match places exactly the same glass as the truth, whether or not a "near" hint is given.
    // Seeded: 400 layouts x 4 turns.
    @Test
    void matchRecoversEveryTurnAndTranslation() {
        Random random = new Random(0x6207);
        for (int round = 0; round < 400; round++) {
            FairyGrottoLayout layout = FairyGrottoLayout.ofOffsets(
                    randomOffsets(random, FairyGrottoLayout.MIN_CELLS + random.nextInt(85), 25));
            if (layout == null) continue;
            CrystalHollowsPosition pivot = new CrystalHollowsPosition(random.nextInt(2_000_001) - 1_000_000,
                    random.nextInt(401) - 200, random.nextInt(2_000_001) - 1_000_000);
            for (int t = 0; t < 4; t++) {
                StructurePlacement truth = new StructurePlacement(pivot, t);
                Set<Long> world = place(layout, truth);
                for (CrystalHollowsPosition near : new CrystalHollowsPosition[] { null, pivot }) {
                    Optional<FairyGrottoLayout.Match> match = layout.match(world, near);
                    assertTrue(match.isPresent(), "round " + round + " turn " + t);
                    assertEquals(layout.size(), match.get().matched());
                    assertEquals(world, place(layout, match.get().placement()));
                    if (near != null) assertEquals(truth, match.get().placement());
                }
            }
        }
    }

    // Robustness bound: with up to 30% of the glass mined (so every sampled vote count stays
    // >= 35%) plus unrelated noise glass, the match nearest the true pivot is the truth.
    // Seeded: 300 layouts x 4 turns.
    @Test
    void matchSurvivesThirtyPercentMinedPlusNoise() {
        Random random = new Random(0x3171);
        for (int round = 0; round < 300; round++) {
            FairyGrottoLayout layout = FairyGrottoLayout.ofOffsets(
                    randomOffsets(random, FairyGrottoLayout.MIN_CELLS + random.nextInt(85), 25));
            if (layout == null) continue;
            CrystalHollowsPosition pivot = new CrystalHollowsPosition(200 + random.nextInt(600), 40 + random.nextInt(140),
                    200 + random.nextInt(600));
            for (int t = 0; t < 4; t++) {
                StructurePlacement truth = new StructurePlacement(pivot, t);
                List<Long> glass = new ArrayList<>(place(layout, truth));
                Collections.shuffle(glass, random);
                glass.subList(0, glass.size() * 3 / 10).clear();
                Set<Long> world = new HashSet<>(glass);
                for (int i = 0; i < 30; i++) {
                    world.add(FairyGrottoLayout.pack(pivot.x() + random.nextInt(81) - 40,
                            pivot.y() + random.nextInt(49) - 24, pivot.z() + random.nextInt(81) - 40));
                }
                Optional<FairyGrottoLayout.Match> match = layout.match(world, pivot);
                assertTrue(match.isPresent(), "round " + round + " turn " + t);
                assertEquals(truth, match.get().placement(), "round " + round + " turn " + t);
            }
        }
    }

    // matches(placement) counts exactly the layout cells present, so it never exceeds size() and
    // equals size() on the layout's own placement.
    @Test
    void matchesCountsPresentCellsOnly() {
        Random random = new Random(5);
        for (int round = 0; round < 500; round++) {
            FairyGrottoLayout layout = FairyGrottoLayout.ofOffsets(randomOffsets(random, 30, 20));
            if (layout == null) continue;
            StructurePlacement placement = new StructurePlacement(new CrystalHollowsPosition(
                    random.nextInt(1000), random.nextInt(200), random.nextInt(1000)), random.nextInt(4));
            List<Long> glass = new ArrayList<>(place(layout, placement));
            int keep = random.nextInt(glass.size() + 1);
            Set<Long> world = new HashSet<>(glass.subList(0, keep));
            assertEquals(keep, layout.matches(placement, world));
        }
    }

    private static Set<Long> place(FairyGrottoLayout layout, StructurePlacement placement) {
        Set<Long> out = new HashSet<>();
        int[] cells = layout.offsets();
        for (int i = 0; i < cells.length; i += 3) {
            CrystalHollowsPosition p = placement.blockToWorld(cells[i], cells[i + 1], cells[i + 2]);
            out.add(FairyGrottoLayout.pack(p.x(), p.y(), p.z()));
        }
        return out;
    }

    private static int[] randomOffsets(Random random, int count, int reach) {
        int[] offsets = new int[count * 3];
        int reachY = Math.min(reach, 31);
        for (int i = 0; i < count; i++) {
            offsets[i * 3] = random.nextInt(2 * reach + 1) - reach;
            offsets[i * 3 + 1] = random.nextInt(2 * reachY + 1) - reachY;
            offsets[i * 3 + 2] = random.nextInt(2 * reach + 1) - reach;
        }
        return offsets;
    }

    private static int[] shuffleTriples(int[] offsets, Random random, boolean duplicate) {
        List<int[]> triples = new ArrayList<>();
        for (int i = 0; i < offsets.length; i += 3) triples.add(new int[] { offsets[i], offsets[i + 1], offsets[i + 2] });
        if (duplicate && !triples.isEmpty()) triples.add(triples.get(random.nextInt(triples.size())));
        Collections.shuffle(triples, random);
        int[] out = new int[triples.size() * 3];
        for (int i = 0; i < triples.size(); i++) System.arraycopy(triples.get(i), 0, out, i * 3, 3);
        return out;
    }

    private static Set<List<Integer>> cellSet(int[] offsets) {
        Set<List<Integer>> out = new HashSet<>();
        for (int i = 0; i < offsets.length; i += 3) out.add(List.of(offsets[i], offsets[i + 1], offsets[i + 2]));
        return out;
    }

    // Counterexample found by this suite, now fixed: a point on a block face changed block when
    // turned. Exhaustive: 4 turns x 9^2 blocks x every sixteenth offset including the faces.
    @Test
    void everyTurnedPointStaysInTheBlockBlockToWorldNames() {
        for (int t = 0; t < 4; t++) {
            StructurePlacement placement = new StructurePlacement(new CrystalHollowsPosition(0, 0, 0), t);
            for (int bx = -4; bx <= 4; bx++) for (int bz = -4; bz <= 4; bz++)
                for (int ox = 0; ox < S; ox++) for (int oz = 0; oz < S; oz++) {
                    int[] w = placement.toWorldPrecise(bx * S + ox, 0, bz * S + oz);
                    CrystalHollowsPosition block = placement.blockToWorld(bx, 0, bz);
                    assertEquals(block.x(), Math.floorDiv(w[0], S));
                    assertEquals(block.z(), Math.floorDiv(w[2], S));
                }
        }
    }
}
