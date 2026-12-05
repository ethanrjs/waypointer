package com.babbur.waypointer.core;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bounded checks of the route-state invariants WaypointGroup relies on but does not state.
 *
 * <p>Domain (small-scope hypothesis): every route of 0..3 waypoints over the alphabet
 * {main, plain subwaypoint, disabled main, disabled subwaypoint, completable subwaypoint
 * (FLAG_SKIP_ON_INTERACT)}, as REGULAR and DUNGEON routes; every start state from
 * {@link #starts}; then every operation of {@link #ops} with each index argument in
 * [-2, size+2] (insert/remove/move over their own legal ranges). On top of that, 50,000 seeded
 * random sequences of 1..6 operations over routes of 0..6 waypoints. One pass records the first
 * violation of each invariant; each test below asserts that its invariant had none.
 */
class WaypointGroupInvariantTest {

    private static final int M = 0, S = 1, DM = 2, DS = 3, C = 4;
    private static final String[] KIND = {"M", "S", "dM", "dS", "C"};

    private enum K { ADVANCE, SKIP, RETREAT, SET_CURRENT, SET_TARGET, RESET, RESTART, FOCUS_NEW,
        SUPPRESS, DISABLE, ENABLE, TOGGLE_SUB, MARK_DONE, MARK_REACHED, HOLD, FOCUS_ONLY, MOVE_BY,
        MOVE, INSERT, ADD, REMOVE, SKIP_UNSKIP, UNSKIP_SKIP }

    private record Op(String label, K kind, int arg, Consumer<WaypointGroup> act) {}

    private static final Field ACTIVE_PARENT = field("activeSubwaypointParentIndex");
    private static final Field STATIC_REACHED = field("staticReached");
    private static final Map<String, String> VIOLATIONS = new LinkedHashMap<>();
    private static int counter;
    private static boolean lastRetreatReportedHonestly;

    static {
        runAllChecks();
    }

    // ------------------------------------------------------------------ the invariants

    /** Every operation either keeps progress inside the route or marks it complete: 0 <= cur <= size. */
    @Test
    void cursorStaysBetweenZeroAndSize() { assertHolds("cursor in [0,size]"); }

    /**
     * The cursor never rests on a disabled waypoint: each writer of currentIndex ends in
     * normalizedMainIndexFor / normalizeCurrentIndexToEnabledTarget, or picks an enabled target.
     */
    @Test
    void cursorNeverRestsOnADisabledWaypoint() { assertHolds("cursor on an enabled waypoint"); }

    /** No operation throws for any index argument in [-2, size+2]; they clamp or ignore instead. */
    @Test
    void noOperationThrowsForIndicesFromMinusTwoToSizePlusTwo() { assertHolds("no throw"); }

    /**
     * The cursor reaches a plain (non-completable) subwaypoint only by an explicit
     * setCurrentTargetIndex. Checked for DUNGEON routes and for REGULAR routes without
     * completable subwaypoints (a REGULAR route with one is a counterexample, see report).
     */
    @Test
    void cursorReachesAPlainSubwaypointOnlyWhenTargetedExplicitly() { assertHolds("no plain-sub cursor"); }

    /** The public active parent is -1 or a main with children; the raw field stays in [-1, size). */
    @Test
    void activeSubwaypointParentIsAMainWithChildren() { assertHolds("active parent shape"); }

    /** Focus, stand-skip hold and the static reach array always fit the current route size. */
    @Test
    void focusHoldAndStaticReachFitTheRouteSize() { assertHolds("transient indices in range"); }

    /**
     * forEachVisibleIndex emits only valid, enabled indices, and for REGULAR routes each at most
     * once (DUNGEON routes can repeat one, see report).
     */
    @Test
    void visibleIndicesAreValidEnabledAndDistinctOnRegularRoutes() { assertHolds("visible indices"); }

    /**
     * insert/add/remove shift the suppressed and focused indices with their waypoint (or clear
     * them), and keep the cursor on the same main waypoint unless that waypoint was removed.
     * Suppression is only tracked from a valid start (see report for suppression past the end).
     */
    @Test
    void insertAddRemoveKeepSuppressionFocusAndCurrentMainOnTheirWaypoints() { assertHolds("shift tracking"); }

    /** Static reach marks follow their waypoints across insert and add (resizeStaticReach*). */
    @Test
    void staticReachMarksFollowTheirWaypointsAcrossInsertAndAdd() { assertHolds("reach marks follow"); }

    /**
     * move/moveBy keep the cursor on the same main waypoint (restoreCurrentIndex by identity), and
     * a complete route stays complete. Checked when the cursor is on a main or on a child of an
     * enabled main (a child of a disabled main is a counterexample, see report).
     */
    @Test
    void moveKeepsTheCurrentMainWaypoint() { assertHolds("move keeps current"); }

    /**
     * Enabling or disabling a waypoint never moves progress backward, and keeps (or clears)
     * suppression and the active parent; a new active parent is only the cursor's own parent.
     * The parent clause is checked when the raw field is not stale (a stale one can be revived by
     * the completion-wrap clause of isActiveSubwaypointParent, see report).
     */
    @Test
    void enablingOrDisablingNeverMovesProgressBackward() { assertHolds("disable monotone"); }

    /**
     * advancePast(r) for r >= cur never moves the cursor backward, and advancePast(cur) on an
     * unfinished route strictly advances (skip always makes progress).
     */
    @Test
    void advancePastFromTheCursorOrAheadIsMonotoneAndSkipAlwaysAdvances() { assertHolds("advance monotone"); }

    /**
     * retreatToPreviousTarget never moves the cursor forward and reports whether it moved.
     * Checked outside the completion-wrap hold (raw active parent beyond the cursor), which is a
     * counterexample (see report).
     */
    @Test
    void retreatNeverMovesForward() { assertHolds("retreat monotone"); }

    /**
     * From a main waypoint, skip then unskip returns to it. Checked for DUNGEON routes and for
     * REGULAR routes without completable subwaypoints, with no step members done.
     */
    @Test
    void skipThenUnskipReturnsToTheSameMain() { assertHolds("skip;unskip"); }

    /**
     * From a main waypoint or a complete route, unskip then skip returns to it, on routes without
     * completable subwaypoints (with them it is a counterexample, see report).
     */
    @Test
    void unskipThenSkipReturnsToTheSameTargetWithoutCompletableSubwaypoints() { assertHolds("unskip;skip"); }

    /** setCurrentIndex and setCurrentTargetIndex are idempotent for every index in [-2, size+2]. */
    @Test
    void settingTheCurrentIndexIsIdempotent() { assertHolds("set idempotent"); }

    /** resetProgress targets the first enabled main and clears parent, step, reach and suppression. */
    @Test
    void resetTargetsTheFirstEnabledMainAndClearsProgressState() { assertHolds("reset"); }

    /** restartIfRouteCompleted(true) reopens a complete route unless it has no enabled main. */
    @Test
    void restartReopensACompleteRoute() { assertHolds("restart"); }

    // ------------------------------------------------------------------ checking

    private static void assertHolds(String invariant) {
        assertNull(VIOLATIONS.get(invariant), () -> invariant + " violated:\n" + VIOLATIONS.get(invariant));
    }

    private static void record(String invariant, boolean ok, Ctx ctx) {
        if (!ok) VIOLATIONS.putIfAbsent(invariant, ctx.describe());
    }

    private record Ctx(String history, Snap pre, Op op, WaypointGroup after) {
        String describe() {
            return "  " + history + "\n  pre=" + pre.describe() + "\n  op=" + (op == null ? "-" : op.label())
                    + (after == null ? "" : "\n  post=" + snap(after).describe());
        }
    }

    private static void checkTransition(WaypointGroup g, Snap pre, Op op, String history) {
        Ctx ctx = new Ctx(history, pre, op, g);
        Snap post = snap(g);
        int n = g.size();
        int cur = g.currentIndex();
        boolean regularWithC = g.routeKind() == WaypointGroup.RouteKind.REGULAR && hasCompletable(g);

        record("cursor in [0,size]", cur >= 0 && cur <= n, ctx);
        record("cursor on an enabled waypoint", cur >= n || g.isWaypointEnabled(cur), ctx);
        if (op.kind() != K.SET_TARGET && !regularWithC && !pre.onPlainSub(pre.cur)) {
            record("no plain-sub cursor", !(cur < n && g.isSubwaypoint(cur) && !completable(g, cur)), ctx);
        }
        int ap = g.activeSubwaypointParentIndex();
        int rawAp = rawActiveParent(g);
        record("active parent shape",
                (ap == -1 || ap >= 0 && ap < n && !g.isSubwaypoint(ap) && g.childEndExclusive(ap) > ap + 1)
                        && rawAp >= -1 && rawAp < n, ctx);
        int foc = g.focusedVisibleIndex(), hold = g.standSkipHoldIndex();
        boolean[] reached = staticReached(g);
        record("transient indices in range", foc >= -1 && foc < n && hold >= -1 && hold < n
                && (reached == null || reached.length == n), ctx);
        boolean[] seen = new boolean[n];
        boolean[] ok = {true, true};
        g.forEachVisibleIndex(SequenceVisibility.DEFAULT, i -> {
            if (i < 0 || i >= n || !g.isWaypointEnabled(i)) { ok[0] = false; return; }
            if (seen[i]) ok[1] = false;
            seen[i] = true;
        });
        record("visible indices", ok[0] && (ok[1] || g.routeKind() == WaypointGroup.RouteKind.DUNGEON), ctx);

        switch (op.kind()) {
            case INSERT, ADD, REMOVE -> {
                String removed = op.kind() == K.REMOVE ? pre.nameAt(op.arg()) : null;
                if (pre.sup >= -1 && pre.sup < pre.size()) {
                    record("shift tracking", follows(pre.nameAt(pre.sup), post.nameAt(post.sup), removed), ctx);
                }
                record("shift tracking", follows(pre.nameAt(pre.foc), post.nameAt(post.foc), removed), ctx);
                if (pre.onMain(pre.cur) && !pre.nameAt(pre.cur).equals(removed)) {
                    record("shift tracking", pre.nameAt(pre.cur).equals(post.nameAt(post.cur)), ctx);
                }
                if (op.kind() != K.REMOVE) {
                    record("reach marks follow", post.reached().isEmpty() || post.reached().equals(pre.reached()), ctx);
                }
            }
            case MOVE, MOVE_BY -> {
                if (pre.cur >= pre.size()) {
                    record("move keeps current", post.cur == n, ctx);
                } else {
                    int main = pre.mainOf(pre.cur);
                    boolean parentEnabled = main >= 0 && pre.kinds[main] == M;
                    if (parentEnabled) {
                        boolean unchanged = Arrays.equals(pre.names, post.names) && pre.cur == post.cur;
                        record("move keeps current", unchanged || pre.nameAt(main).equals(post.nameAt(post.cur)), ctx);
                    }
                }
            }
            case DISABLE, ENABLE -> record("disable monotone", post.cur >= pre.cur
                    && (post.sup == pre.sup || post.sup == -1)
                    && (pre.rawAp != pre.ap // a stale raw parent can be revived: see report
                    || post.ap == pre.ap || post.ap == -1 || post.ap == g.parentMainIndex(post.cur)), ctx);
            case ADVANCE -> {
                if (op.arg() >= pre.cur) record("advance monotone", post.cur >= pre.cur, ctx);
                if (op.arg() == pre.cur && pre.cur < pre.size()) record("advance monotone", post.cur > pre.cur, ctx);
            }
            case SKIP -> {
                if (pre.cur < pre.size()) record("advance monotone", post.cur > pre.cur, ctx);
            }
            case RETREAT -> {
                record("retreat monotone", lastRetreatReportedHonestly, ctx);
                if (pre.rawAp <= pre.cur) record("retreat monotone", post.cur <= pre.cur, ctx);
            }
            case SKIP_UNSKIP -> {
                if (pre.onMain(pre.cur) && !pre.anyDone() && !regularWithC) {
                    record("skip;unskip", post.cur == pre.cur, ctx);
                }
            }
            case UNSKIP_SKIP -> {
                if ((pre.onMain(pre.cur) || pre.cur == pre.size()) && !pre.anyDone() && !hasCompletable(g)) {
                    record("unskip;skip", post.cur == pre.cur, ctx);
                }
            }
            case RESET -> {
                int first = -1;
                for (int i = 0; i < n && first < 0; i++) if (!g.isSubwaypoint(i) && g.isWaypointEnabled(i)) first = i;
                record("reset", post.cur == (first < 0 ? n : first) && post.ap == -1 && !post.anyDone()
                        && post.reached().isEmpty() && post.sup == -1, ctx);
            }
            case RESTART -> {
                if (pre.cur >= pre.size()) record("restart", post.cur < n || g.enabledMainWaypointCount() == 0, ctx);
            }
            default -> { }
        }
    }

    private static boolean follows(String before, String after, String removed) {
        if (after == null) return true;
        return before != null && !before.equals(removed) && before.equals(after);
    }

    private static void checkIdempotent(int[] kinds, WaypointGroup.RouteKind rk, Map.Entry<String, Consumer<WaypointGroup>> start) {
        for (int i = -2; i <= kinds.length + 2; i++) {
            for (boolean target : new boolean[] {false, true}) {
                WaypointGroup g = build(kinds, rk);
                start.getValue().accept(g);
                int index = i;
                Op op = new Op((target ? "setCurrentTargetIndex(" : "setCurrentIndex(") + i + ") twice", K.SET_CURRENT, i,
                        x -> { if (target) x.setCurrentTargetIndex(index); else x.setCurrentIndex(index); });
                op.act().accept(g);
                Snap once = snap(g);
                op.act().accept(g);
                record("set idempotent", once.describe().equals(snap(g).describe()),
                        new Ctx("start=" + start.getKey(), once, op, g));
            }
        }
    }

    // ------------------------------------------------------------------ the bounded domain

    private static void runAllChecks() {
        for (WaypointGroup.RouteKind rk : WaypointGroup.RouteKind.values()) {
            for (int n = 0; n <= 3; n++) {
                int total = (int) Math.pow(5, n);
                for (int code = 0; code < total; code++) {
                    int[] kinds = new int[n];
                    for (int i = 0, c = code; i < n; i++, c /= 5) kinds[i] = c % 5;
                    for (Map.Entry<String, Consumer<WaypointGroup>> start : starts(n)) {
                        checkIdempotent(kinds, rk, start);
                        WaypointGroup probe = build(kinds, rk);
                        start.getValue().accept(probe);
                        for (Op op : ops(probe)) {
                            WaypointGroup g = build(kinds, rk);
                            start.getValue().accept(g);
                            apply(g, op, rk + " " + Arrays.toString(kinds) + " start=" + start.getKey());
                        }
                    }
                }
            }
        }
        Random rnd = new Random(20261204L);
        for (int trial = 0; trial < 50_000; trial++) {
            int n = rnd.nextInt(7);
            int[] kinds = new int[n];
            for (int i = 0; i < n; i++) kinds[i] = rnd.nextInt(5);
            WaypointGroup.RouteKind rk = rnd.nextBoolean()
                    ? WaypointGroup.RouteKind.REGULAR : WaypointGroup.RouteKind.DUNGEON;
            WaypointGroup g = build(kinds, rk);
            List<Map.Entry<String, Consumer<WaypointGroup>>> starts = starts(n);
            Map.Entry<String, Consumer<WaypointGroup>> start = starts.get(rnd.nextInt(starts.size()));
            start.getValue().accept(g);
            StringBuilder history = new StringBuilder(rk + " " + Arrays.toString(kinds) + " start=" + start.getKey() + " ops=");
            int length = 1 + rnd.nextInt(6);
            for (int step = 0; step < length; step++) {
                List<Op> ops = ops(g);
                Op op = ops.get(rnd.nextInt(ops.size()));
                if (!apply(g, op, history.toString())) break;
                history.append(op.label()).append("; ");
            }
        }
    }

    private static boolean apply(WaypointGroup g, Op op, String history) {
        Snap pre = snap(g);
        try {
            op.act().accept(g);
        } catch (RuntimeException e) {
            VIOLATIONS.putIfAbsent("no throw", new Ctx(history + " threw " + e, pre, op, null).describe());
            return false;
        }
        checkTransition(g, pre, op, history);
        return true;
    }

    private static Waypoint wp(String name, int kind, int x) {
        int flags = switch (kind) {
            case S -> Waypoint.FLAG_SUBWAYPOINT;
            case DM -> Waypoint.FLAG_DISABLED;
            case DS -> Waypoint.FLAG_SUBWAYPOINT | Waypoint.FLAG_DISABLED;
            case C -> Waypoint.FLAG_SUBWAYPOINT | Waypoint.FLAG_SKIP_ON_INTERACT;
            default -> 0;
        };
        return new Waypoint(x, 64, 0, name, Waypoint.DEFAULT_COLOR, flags, 0.0);
    }

    private static WaypointGroup build(int[] kinds, WaypointGroup.RouteKind rk) {
        WaypointGroup g = new WaypointGroup("g", "g", "test_zone");
        g.setGradientMode(WaypointGroup.GradientMode.STATIC);
        g.setRouteKind(rk);
        g.setDefaultRadius(2.0);
        for (int i = 0; i < kinds.length; i++) g.add(wp("w" + i, kinds[i], 10 * i));
        return g;
    }

    /** Start states: a jump to each index, then optionally a skip, a loop wrap, or decorations. */
    private static List<Map.Entry<String, Consumer<WaypointGroup>>> starts(int n) {
        List<Map.Entry<String, Consumer<WaypointGroup>>> out = new ArrayList<>();
        for (int c = 0; c <= n; c++) {
            int at = c;
            out.add(Map.entry("target(" + c + ")", g -> g.setCurrentTargetIndex(at)));
            out.add(Map.entry("target(" + c + ");advance(" + c + ")", g -> {
                g.setCurrentTargetIndex(at);
                g.advancePast(at);
            }));
            out.add(Map.entry("target(" + c + ");advance(" + c + ");restart", g -> {
                g.setCurrentTargetIndex(at);
                g.advancePast(at);
                g.restartIfRouteCompleted(true);
            }));
            out.add(Map.entry("target(" + c + ");decorate", g -> {
                g.setCurrentTargetIndex(at);
                int size = g.size();
                if (size > 0) {
                    g.markStepMemberDone((at + 1) % size);
                    g.markStaticWaypointReached(at % size);
                    g.suppressProximityUntilExit((at + 2) % size);
                    g.standSkipHeldLongEnough((at + 1) % size, 0L, 500L);
                    g.focusOnlyVisibleIndex(at % size);
                }
            }));
        }
        return out;
    }

    private static List<Op> ops(WaypointGroup g) {
        int n = g.size();
        List<Op> out = new ArrayList<>();
        for (int i = -2; i <= n + 2; i++) {
            int a = i;
            out.add(new Op("advancePast(" + a + ")", K.ADVANCE, a, x -> x.advancePast(a)));
            out.add(new Op("setCurrentIndex(" + a + ")", K.SET_CURRENT, a, x -> x.setCurrentIndex(a)));
            out.add(new Op("setCurrentTargetIndex(" + a + ")", K.SET_TARGET, a, x -> x.setCurrentTargetIndex(a)));
            out.add(new Op("focusNewWaypoint(" + a + ")", K.FOCUS_NEW, a, x -> x.focusNewWaypoint(a)));
            out.add(new Op("suppressProximityUntilExit(" + a + ")", K.SUPPRESS, a, x -> x.suppressProximityUntilExit(a)));
            out.add(new Op("setWaypointDisabled(" + a + ",true)", K.DISABLE, a, x -> x.setWaypointDisabled(a, true)));
            out.add(new Op("setWaypointDisabled(" + a + ",false)", K.ENABLE, a, x -> x.setWaypointDisabled(a, false)));
            out.add(new Op("toggleSubwaypoint(" + a + ")", K.TOGGLE_SUB, a, x -> x.toggleSubwaypoint(a)));
            out.add(new Op("markStepMemberDone(" + a + ")", K.MARK_DONE, a, x -> x.markStepMemberDone(a)));
            out.add(new Op("markStaticWaypointReached(" + a + ")", K.MARK_REACHED, a, x -> x.markStaticWaypointReached(a)));
            out.add(new Op("standSkipHeldLongEnough(" + a + ")", K.HOLD, a, x -> x.standSkipHeldLongEnough(a, 0L, 500L)));
            out.add(new Op("focusOnlyVisibleIndex(" + a + ")", K.FOCUS_ONLY, a, x -> x.focusOnlyVisibleIndex(a)));
            out.add(new Op("moveBy(" + a + ",-1)", K.MOVE_BY, a, x -> x.moveBy(a, -1)));
            out.add(new Op("moveBy(" + a + ",+1)", K.MOVE_BY, a, x -> x.moveBy(a, 1)));
        }
        out.add(new Op("skip", K.SKIP, -1, x -> x.advancePast(x.currentIndex())));
        out.add(new Op("retreat", K.RETREAT, -1, x -> {
            int before = x.currentIndex();
            lastRetreatReportedHonestly = x.retreatToPreviousTarget() == (x.currentIndex() != before);
        }));
        out.add(new Op("resetProgress", K.RESET, -1, WaypointGroup::resetProgress));
        out.add(new Op("restartIfRouteCompleted(true)", K.RESTART, -1, x -> x.restartIfRouteCompleted(true)));
        out.add(new Op("skip;unskip", K.SKIP_UNSKIP, -1, x -> {
            x.advancePast(x.currentIndex());
            x.retreatToPreviousTarget();
        }));
        out.add(new Op("unskip;skip", K.UNSKIP_SKIP, -1, x -> {
            if (x.retreatToPreviousTarget()) x.advancePast(x.currentIndex());
        }));
        for (int i = 0; i <= n; i++) {
            for (int kind : new int[] {M, S, C, DM}) {
                int a = i, k = kind;
                out.add(new Op("insert(" + a + "," + KIND[k] + ")", K.INSERT, a,
                        x -> x.insert(a, wp("n" + (++counter), k, 1000 + counter))));
            }
        }
        for (int kind : new int[] {M, S, C}) {
            int k = kind;
            out.add(new Op("add(" + KIND[k] + ")", K.ADD, n, x -> x.add(wp("n" + (++counter), k, 1000 + counter))));
        }
        for (int i = 0; i < n; i++) {
            int a = i;
            out.add(new Op("remove(" + a + ")", K.REMOVE, a, x -> x.remove(a)));
        }
        for (int from = -1; from <= n; from++) {
            for (int to = -1; to <= n; to++) {
                int f = from, t = to;
                out.add(new Op("move(" + f + "," + t + ")", K.MOVE, f, x -> x.move(f, t)));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ snapshots

    private record Snap(String[] names, int[] kinds, boolean[] done, boolean[] reachedFlags, int cur, int sup,
                        int foc, int hold, int ap, int rawAp) {
        int size() { return names.length; }
        String nameAt(int i) { return i >= 0 && i < names.length ? names[i] : null; }
        boolean onMain(int i) { return i >= 0 && i < kinds.length && kinds[i] == M; }
        boolean onPlainSub(int i) { return i >= 0 && i < kinds.length && kinds[i] == S; }
        int mainOf(int i) {
            for (int j = i; j >= 0; j--) if (kinds[j] == M || kinds[j] == DM) return j;
            return -1;
        }
        boolean anyDone() {
            for (boolean d : done) if (d) return true;
            return false;
        }
        List<String> reached() {
            List<String> out = new ArrayList<>();
            for (int i = 0; i < names.length; i++) if (reachedFlags[i]) out.add(names[i]);
            return out;
        }
        String describe() {
            StringBuilder b = new StringBuilder("[");
            for (int i = 0; i < names.length; i++) {
                if (i > 0) b.append(' ');
                b.append(names[i]).append(':').append(KIND[kinds[i]]);
                if (done[i]) b.append("*done");
                if (reachedFlags[i]) b.append("*reached");
            }
            return b.append("] cur=").append(cur).append(" activeParent=").append(ap).append(" raw=").append(rawAp)
                    .append(" suppressed=").append(sup).append(" focused=").append(foc).append(" hold=").append(hold)
                    .toString();
        }
    }

    private static Snap snap(WaypointGroup g) {
        int n = g.size();
        String[] names = new String[n];
        int[] kinds = new int[n];
        boolean[] done = new boolean[n], reached = new boolean[n];
        for (int i = 0; i < n; i++) {
            Waypoint w = g.get(i);
            names[i] = w.name();
            int kind = !w.isSubwaypoint() ? M : (w.flags() & Waypoint.DUNGEON_COMPLETION_FLAGS) != 0 ? C : S;
            if (w.isDisabled()) kind = kind == M ? DM : DS;
            kinds[i] = kind;
            done[i] = g.isStepMemberDone(i);
            reached[i] = g.isStaticWaypointReached(i);
        }
        return new Snap(names, kinds, done, reached, g.currentIndex(), g.proximitySuppressedIndex(),
                g.focusedVisibleIndex(), g.standSkipHoldIndex(), g.activeSubwaypointParentIndex(), rawActiveParent(g));
    }

    private static boolean completable(WaypointGroup g, int i) {
        return (g.get(i).flags() & Waypoint.DUNGEON_COMPLETION_FLAGS) != 0;
    }

    private static boolean hasCompletable(WaypointGroup g) {
        for (int i = 0; i < g.size(); i++) if (g.isSubwaypoint(i) && completable(g, i)) return true;
        return false;
    }

    private static Field field(String name) {
        try {
            Field f = WaypointGroup.class.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int rawActiveParent(WaypointGroup g) {
        try {
            return ACTIVE_PARENT.getInt(g);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean[] staticReached(WaypointGroup g) {
        try {
            return (boolean[]) STATIC_REACHED.get(g);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void theBoundedDomainWasActuallyExplored() {
        // Guards against the enumeration silently shrinking: fresh names were minted by insert/add.
        assertTrue(counter > 100_000, "enumeration ran " + counter + " insert/add operations");
    }

    // Counterexamples found by this suite, now fixed.
    @org.junit.jupiter.api.Test
    void insertKeepsStepDoneMarksOnTheirWaypoints() {
        WaypointGroup g = WaypointGroup.create("d", "dungeon_f7");
        g.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        for (int i = 0; i < 4; i++) g.add(Waypoint.at(i * 10, 0, 0));
        g.markStepMemberDone(2);
        g.insert(1, Waypoint.at(5, 0, 0));
        org.junit.jupiter.api.Assertions.assertTrue(g.isStepMemberDone(3));
        org.junit.jupiter.api.Assertions.assertFalse(g.isStepMemberDone(2));
        g.markStepMemberDone(1);
        g.add(Waypoint.at(90, 0, 0));
        g.markStepMemberDone(4);
        org.junit.jupiter.api.Assertions.assertTrue(g.isStepMemberDone(1));
    }
}
