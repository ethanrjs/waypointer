package com.babbur.waypointer.progression;

import com.babbur.waypointer.core.SequenceVisibility;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Seeded random checks of the progression invariants behind ProximityTracker.updateGroupProgress
 * and BackwardProgressionPolicy on REGULAR routes.
 *
 * <p>Domain: routes of 1..5 waypoints (main / plain subwaypoint / disabled main) on blocks x in
 * [0,9] of one line, so reach balls overlap and coincide; radius 2 or a custom 0.6 / 5.0. Player
 * positions x in [-2.5, 12] in half blocks. Configs: every combination the settings allow now that
 * step back and skip ahead are mutually exclusive (skip ahead, step back, loop, skip only visible).
 * 20,000 random 12-tick runs, 20,000 fixed-position runs and 6,000 in-order walks (seed 42).
 */
class ProgressionInvariantTest {

    private static final int M = 0, S = 1, DM = 2;
    private static final double Y = 64.5, Z = 0.5;
    /** {skipAhead, stepBack, loop, skipOnlyVisible}; skip ahead and step back never together. */
    private static final boolean[][] CONFIGS = {
            {false, false, false, false}, {true, false, false, false}, {false, true, false, false},
            {false, false, true, false}, {true, false, true, false}, {false, true, true, false},
            {true, false, false, true}, {true, false, true, true}};
    private static final Map<String, String> VIOLATIONS = new LinkedHashMap<>();

    static {
        Random rnd = new Random(42L);
        randomTicks(rnd);
        fixedPositions(rnd);
        inOrderWalks(rnd);
    }

    /** Every tick keeps the cursor in [0,size] on an enabled waypoint and suppression in [-1,size). */
    @Test
    void tickKeepsCursorAndSuppressionInRange() { assertHolds("ranges"); }

    /** updateGroupProgress returns false only when the cursor did not move. */
    @Test
    void anUnchangedResultMeansTheCursorDidNotMove() { assertHolds("changed flag"); }

    /**
     * With skip ahead off a forward tick passes at most one enabled main, and only one the player
     * stands in: progress never skips an enabled main without being within its reach.
     */
    @Test
    void withoutSkipAheadProgressNeverPassesAMainOutOfReach() { assertHolds("no skip"); }

    /**
     * With skip ahead on, the enabled main just before the new target is in reach and at or after
     * the old cursor; with "skip only visible" at most the next visible main is skipped.
     */
    @Test
    void withSkipAheadTheSkippedToMainWasInReach() { assertHolds("skip"); }

    /** With step back off, the cursor only moves backward when a looping route wraps. */
    @Test
    void withoutStepBackTheCursorOnlyMovesBackwardByLooping() { assertHolds("no back"); }

    /**
     * A step back lands right after an earlier main in reach, never on account of the main just
     * before the cursor (#201), suppresses that main, and never happens while step back is paused.
     */
    @Test
    void stepBackLandsAfterAnEarlierMainInReach() { assertHolds("back"); }

    /**
     * Standing still, ticks reach a fixed point within 2*size+6 ticks, looping routes included
     * (a wrap holds progress until the player leaves the waypoint it wrapped at).
     */
    @Test
    void standingStillReachesAFixedPoint() { assertHolds("fixed point"); }

    /**
     * Walking through the enabled mains in order (0.25-block steps) completes the route with step
     * back off. With it on, a route that revisits an earlier spot legitimately steps back.
     */
    @Test
    void walkingTheRouteInOrderCompletesItWithoutStepBack() { assertHolds("walk completes"); }

    // ------------------------------------------------------------------ runs

    private static void randomTicks(Random rnd) {
        for (int trial = 0; trial < 20_000; trial++) {
            int[][] spec = randomSpec(rnd);
            boolean[] cfg = CONFIGS[rnd.nextInt(CONFIGS.length)];
            boolean skip = cfg[0], back = cfg[1], loop = cfg[2], onlyVisible = cfg[3];
            WaypointGroup g = build(spec);
            int start = rnd.nextInt(g.size() + 1);
            g.setCurrentTargetIndex(start);
            if (rnd.nextInt(4) == 0) g.pauseStepBack();
            StringBuilder ticks = new StringBuilder();
            String head = describe(spec) + " skip=" + skip + " back=" + back + " loop=" + loop
                    + " onlyVisible=" + onlyVisible + " start=" + start + (g.stepBackPaused() ? " paused" : "");
            for (int tick = 0; tick < 12; tick++) {
                double px = -2.5 + rnd.nextInt(30) * 0.5;
                int c = g.currentIndex();
                boolean pausedBefore = g.stepBackPaused();
                String pre = head + "\n  ticks=" + ticks + "\n  pre cur=" + c + " suppressed="
                        + g.proximitySuppressedIndex() + " px=" + px;
                boolean changed = ProximityTracker.updateGroupProgress(g, px, Y, Z,
                new ProgressRules(loop, skip, onlyVisible, false, SequenceVisibility.DEFAULT, back));
                ticks.append(px).append(' ');
                int c2 = g.currentIndex();
                int n = g.size();
                String ctx = pre + "\n  post cur=" + c2 + " suppressed=" + g.proximitySuppressedIndex() + " changed=" + changed;
                record("ranges", c2 >= 0 && c2 <= n && (c2 == n || g.isWaypointEnabled(c2))
                        && g.proximitySuppressedIndex() >= -1 && g.proximitySuppressedIndex() < n, ctx);
                record("changed flag", changed || c2 == c, ctx);
                if (c2 > c) {
                    int passed = 0;
                    boolean allInReach = true;
                    for (int m = c; m < c2; m++) {
                        if (!enabledMain(g, m)) continue;
                        passed++;
                        allInReach &= inReach(g, m, px);
                    }
                    if (!skip) {
                        record("no skip", passed <= 1 && allInReach, ctx);
                    } else if (!g.isSubwaypoint(c)) {
                        int r = g.previousEnabledMainIndexBefore(c2);
                        record("skip", r >= c && inReach(g, r, px) && (!onlyVisible || passed <= 2), ctx);
                    }
                } else if (c2 < c) {
                    boolean wrapped = loop && c2 == firstEnabledMain(g);
                    if (!back) {
                        record("no back", wrapped, ctx);
                    } else if (!wrapped) {
                        int t = g.previousEnabledMainIndexBefore(c2);
                        int afterT = t < 0 ? -1 : g.nextMainIndexAfter(t);
                        record("back", t >= 0 && inReach(g, t, px)
                                && (afterT < 0 ? n : afterT) < c
                                && g.proximitySuppressedIndex() == t
                                && !pausedBefore, ctx);
                    }
                }
            }
        }
    }

    private static void fixedPositions(Random rnd) {
        for (int trial = 0; trial < 20_000; trial++) {
            int[][] spec = randomSpec(rnd);
            boolean[] cfg = CONFIGS[rnd.nextInt(CONFIGS.length)];
            WaypointGroup g = build(spec);
            int start = rnd.nextInt(g.size() + 1);
            g.setCurrentTargetIndex(start);
            double px = -2.5 + rnd.nextInt(30) * 0.5;
            StringBuilder trace = new StringBuilder();
            boolean stable = false;
            for (int t = 0; t < 2 * g.size() + 6 && !stable; t++) {
                int before = g.currentIndex();
                boolean changed = ProximityTracker.updateGroupProgress(g, px, Y, Z,
                new ProgressRules(cfg[2], cfg[0], cfg[3], false, SequenceVisibility.DEFAULT, cfg[1]));
                trace.append(g.currentIndex()).append(changed ? "* " : " ");
                stable = !changed && g.currentIndex() == before;
            }
            record("fixed point", stable, describe(spec) + " cfg=" + java.util.Arrays.toString(cfg)
                    + " start=" + start + " px=" + px + " trace=" + trace);
        }
    }

    private static void inOrderWalks(Random rnd) {
        for (int trial = 0; trial < 6_000; trial++) {
            int[][] spec = randomSpec(rnd);
            boolean[] cfg = CONFIGS[rnd.nextInt(CONFIGS.length)];
            if (cfg[1] || cfg[2]) continue;
            WaypointGroup g = build(spec);
            double prev = Double.NaN;
            StringBuilder trace = new StringBuilder();
            for (int i = 0; i < g.size(); i++) {
                if (!enabledMain(g, i)) continue;
                double target = g.get(i).centerX();
                if (Double.isNaN(prev)) prev = target;
                int steps = (int) Math.ceil(Math.abs(target - prev) / 0.25) + 1;
                for (int s = 0; s <= steps + 3; s++) {
                    double px = prev + (target - prev) * Math.min(s, steps) / steps;
                    int before = g.currentIndex();
                    ProximityTracker.updateGroupProgress(g, px, Y, Z,
                new ProgressRules(false, cfg[0], cfg[3], false, SequenceVisibility.DEFAULT, false));
                    if (g.currentIndex() != before) trace.append(px).append("->").append(g.currentIndex()).append(' ');
                }
                prev = target;
            }
            record("walk completes", Double.isNaN(prev) || g.isComplete(), describe(spec) + " cfg="
                    + java.util.Arrays.toString(cfg) + " end cur=" + g.currentIndex() + " trace=" + trace);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static void assertHolds(String invariant) {
        assertNull(VIOLATIONS.get(invariant), () -> invariant + " violated:\n" + VIOLATIONS.get(invariant));
    }

    private static void record(String invariant, boolean ok, String ctx) {
        if (!ok) VIOLATIONS.putIfAbsent(invariant, ctx);
    }

    /** spec[0] = kinds, spec[1] = block x, spec[2] = custom radius in tenths (0 = route default). */
    private static int[][] randomSpec(Random r) {
        int n = 1 + r.nextInt(5);
        int[][] spec = new int[3][n];
        for (int i = 0; i < n; i++) {
            int roll = r.nextInt(6);
            spec[0][i] = roll < 4 ? M : roll == 4 ? S : DM;
            spec[1][i] = r.nextInt(10);
            int radius = r.nextInt(6);
            spec[2][i] = radius == 0 ? 6 : radius == 1 ? 50 : 0;
        }
        return spec;
    }

    private static WaypointGroup build(int[][] spec) {
        WaypointGroup g = WaypointGroup.create("p", "test_zone");
        g.setDefaultRadius(2.0);
        for (int i = 0; i < spec[0].length; i++) {
            int flags = spec[0][i] == S ? Waypoint.FLAG_SUBWAYPOINT : spec[0][i] == DM ? Waypoint.FLAG_DISABLED : 0;
            g.add(new Waypoint(spec[1][i], 64, 0, "w" + i, Waypoint.DEFAULT_COLOR, flags, spec[2][i] / 10.0));
        }
        return g;
    }

    private static String describe(int[][] spec) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < spec[0].length; i++) {
            if (i > 0) b.append(' ');
            b.append(new String[] {"M", "S", "dM"}[spec[0][i]]).append('@').append(spec[1][i]);
            if (spec[2][i] > 0) b.append(" r").append(spec[2][i] / 10.0);
        }
        return b.append(']').toString();
    }

    private static boolean inReach(WaypointGroup g, int i, double px) {
        Waypoint w = g.get(i);
        double r = g.effectiveRadius(w);
        double dx = w.centerX() - px, dy = w.centerY() - Y, dz = w.centerZ() - Z;
        return dx * dx + dy * dy + dz * dz <= r * r;
    }

    private static boolean enabledMain(WaypointGroup g, int i) {
        return i >= 0 && i < g.size() && !g.isSubwaypoint(i) && g.isWaypointEnabled(i);
    }

    private static int firstEnabledMain(WaypointGroup g) {
        for (int i = 0; i < g.size(); i++) if (enabledMain(g, i)) return i;
        return g.size();
    }

    // Counterexample found by this suite, now fixed: with step back on, a main inside the
    // previous main's radius could never be reached without leaving that radius first.
    @Test
    void stepBackStillReachesAMainNestedInThePreviousOnesRadius() {
        WaypointGroup g = WaypointGroup.create("nested", "hub");
        g.setDefaultRadius(5.0);
        g.add(Waypoint.at(0, 64, 0));
        g.add(Waypoint.at(1, 64, 0).withRadius(0.6));
        ProximityTracker.updateGroupProgress(g, 0.5, Y, Z,
                new ProgressRules(false, false, false, false, SequenceVisibility.DEFAULT, true));
        org.junit.jupiter.api.Assertions.assertEquals(1, g.currentIndex());
        ProximityTracker.updateGroupProgress(g, 1.5, Y, Z,
                new ProgressRules(false, false, false, false, SequenceVisibility.DEFAULT, true));
        org.junit.jupiter.api.Assertions.assertTrue(g.isComplete());
    }
}
