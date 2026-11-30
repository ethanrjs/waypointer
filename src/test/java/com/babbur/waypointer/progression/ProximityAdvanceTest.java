package com.babbur.waypointer.progression;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.SequenceVisibility;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;


class ProximityAdvanceTest {

    private static final String DUNGEON_TRIGGER_ROOM_ID = "progress-trigger-room";

    private static WaypointGroup line() {
        WaypointGroup g = WaypointGroup.create("route", "test_zone");
        g.setDefaultRadius(2.0);
        g.add(Waypoint.at(0, 0, 0));
        g.add(Waypoint.at(10, 0, 0));
        g.add(Waypoint.at(20, 0, 0));
        g.add(Waypoint.at(30, 0, 0));
        return g;
    }

    private static WaypointGroup dungeonTriggerGroup() {
        WaypointGroup group = WaypointGroup.create("trigger", DUNGEON_TRIGGER_ROOM_ID);
        group.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        group.setDefaultRadius(0.5);
        return group;
    }

    @Test
    void backwardProgressionIsOptInAndStableUntilTheReachedWaypointIsExited() {
        WaypointGroup forwardOnly = line();
        forwardOnly.setCurrentTargetIndex(2);
        assertFalse(ProximityTracker.updateGroupProgress(
                forwardOnly, 10.5, 0.5, 0.5,
                false, false, false, false,
                SequenceVisibility.DEFAULT));
        assertEquals(2, forwardOnly.currentIndex());

        WaypointGroup reversible = line();
        reversible.setCurrentTargetIndex(3);
        assertTrue(stepBack(reversible, 0.5));
        assertEquals(1, reversible.currentIndex());
        assertFalse(stepBack(reversible, 0.5));
        assertFalse(stepBack(reversible, 100.0));
        assertEquals(-1, reversible.proximitySuppressedIndex());
        assertTrue(stepBack(reversible, 10.5));
        assertEquals(2, reversible.currentIndex());
    }

    @Test
    void reenteringTheWaypointJustReachedChangesNothing() {
        WaypointGroup group = WaypointGroup.create("two", "test_zone");
        group.setDefaultRadius(2.0);
        group.add(Waypoint.at(0, 0, 0));
        group.add(Waypoint.at(10, 0, 0));

        assertTrue(stepBack(group, 0.5));
        assertEquals(1, group.currentIndex());
        for (int visit = 0; visit < 3; visit++) {
            assertFalse(stepBack(group, 5.0));
            assertFalse(stepBack(group, 0.5));
            assertEquals(1, group.currentIndex());
        }
        assertFalse(stepBack(group, 5.0));
        assertTrue(stepBack(group, 10.5));
        assertTrue(group.isComplete());
        assertFalse(stepBack(group, 5.0));
        assertTrue(stepBack(group, 0.5));
        assertEquals(1, group.currentIndex());
    }

    private static boolean stepBack(WaypointGroup group, double x) {
        return ProximityTracker.updateGroupProgress(group, x, 0.5, 0.5,
                false, false, false, false, SequenceVisibility.DEFAULT, true);
    }

    @Test
    void standSkipFlagRequiresHalfSecondOnDungeonWaypointBlock() {
        WaypointGroup group = dungeonTriggerGroup();
        group.add(Waypoint.at(0, 0, 0).withFlags(Waypoint.FLAG_SKIP_ON_STAND));

        assertFalse(ProximityTracker.advanceIfReached(group, 0.1, 1.0, 0.1,
                false, true, false, 1_000L));
        assertFalse(ProximityTracker.advanceIfReached(group, 0.1, 1.0, 0.1,
                false, true, false, 1_499L));
        assertTrue(ProximityTracker.advanceIfReached(group, 0.1, 1.0, 0.1,
                false, true, false, 1_500L));

        assertTrue(group.isComplete());
    }

    @Test
    void itemAndBatSecretsAreNotFoundByStandingOnThem() {
        for (int kind : new int[] { Waypoint.FLAG_DUNGEON_ITEM, Waypoint.FLAG_DUNGEON_BAT }) {
            WaypointGroup group = dungeonTriggerGroup();
            group.add(Waypoint.at(0, 0, 0).withFlags(
                    Waypoint.FLAG_SKIP_ON_STAND | Waypoint.FLAG_DUNGEON_SECRET | kind));
            group.add(Waypoint.at(20, 0, 0));

            assertFalse(ProximityTracker.advanceIfReached(group, 0.1, 1.0, 0.1,
                    false, true, false, 1_000L));
            assertFalse(ProximityTracker.advanceIfReached(group, 0.1, 1.0, 0.1,
                    false, true, false, 3_000L));
            assertFalse(ProximityTracker.advanceIfReached(group, 0.1, 1.0, 0.1,
                    false, false, false, 5_000L));

            assertEquals(0, group.currentIndex());
        }
    }

    @Test
    void standSkipFlagIgnoresDungeonWaypointRadius() {
        WaypointGroup group = dungeonTriggerGroup();
        group.setDefaultRadius(10.0);
        group.add(Waypoint.at(0, 0, 0).withFlags(Waypoint.FLAG_SKIP_ON_STAND));

        assertFalse(ProximityTracker.advanceIfReached(group, 5.0, 0.5, 0.5,
                false, true, false, 1_000L));

        assertEquals(0, group.currentIndex());
    }

    @Test
    void standSkipInPassableSpaceFallsBackToRadius() {
        WaypointGroup group = dungeonTriggerGroup();
        group.setDefaultRadius(2.0);
        Waypoint waypoint = Waypoint.at(0, 2, 0).withFlags(Waypoint.FLAG_SKIP_ON_STAND);
        group.add(waypoint);

        assertTrue(ProximityTracker.isStandSkipReached(group, 0, waypoint,
                0.5, 1.0, 0.5, 1_000L, false));

        assertEquals(-1, group.standSkipHoldIndex());
    }

    @Test
    void standSkipHoldResetsAfterLeavingDungeonWaypointBlock() {
        WaypointGroup group = dungeonTriggerGroup();
        group.add(Waypoint.at(0, 0, 0).withFlags(Waypoint.FLAG_SKIP_ON_STAND));

        assertFalse(ProximityTracker.advanceIfReached(group, 0.1, 1.0, 0.1,
                false, true, false, 1_000L));
        assertFalse(ProximityTracker.advanceIfReached(group, 4.0, 1.0, 4.0,
                false, true, false, 1_600L));
        assertFalse(ProximityTracker.advanceIfReached(group, 0.1, 1.0, 0.1,
                false, true, false, 1_700L));
        assertTrue(ProximityTracker.advanceIfReached(group, 0.1, 1.0, 0.1,
                false, true, false, 2_200L));
    }

    @Test
    void standSkipFlagDoesNotAffectNormalRoutes() {
        WaypointGroup group = WaypointGroup.create("normal", "hub");
        group.setDefaultRadius(0.5);
        group.add(Waypoint.at(0, 0, 0).withFlags(Waypoint.FLAG_SKIP_ON_STAND));

        assertFalse(ProximityTracker.advanceIfReached(group, 0.1, 1.0, 0.1,
                false, true, false));

        assertEquals(0, group.currentIndex());
    }

    @Test
    void interactSkipFlagAdvancesDungeonWaypointForClickedBlock() {
        WaypointGroup group = dungeonTriggerGroup();
        group.add(Waypoint.at(4, 2, 6).withFlags(Waypoint.FLAG_SKIP_ON_INTERACT));

        assertTrue(ProximityTracker.advanceIfInteractedWithBlock(group, 4, 2, 6, false));

        assertTrue(group.isComplete());
    }

    @Test
    void interactSkipFlagIgnoresDungeonWaypointRadius() {
        WaypointGroup group = dungeonTriggerGroup();
        group.setDefaultRadius(10.0);
        group.add(Waypoint.at(0, 0, 0).withFlags(Waypoint.FLAG_SKIP_ON_INTERACT));

        assertFalse(ProximityTracker.advanceIfReached(group, 0.5, 0.5, 0.5,
                false, true, false, 1_000L));

        assertEquals(0, group.currentIndex());
    }

    @Test
    void interactSkipFlagIgnoresDifferentBlocks() {
        WaypointGroup group = dungeonTriggerGroup();
        group.add(Waypoint.at(4, 2, 6).withFlags(Waypoint.FLAG_SKIP_ON_INTERACT));

        assertFalse(ProximityTracker.advanceIfInteractedWithBlock(group, 5, 2, 6, false));

        assertEquals(0, group.currentIndex());
    }

    @Test
    void mineSkipAdvancesOnlyAfterObservedDungeonBlockBecomesAir() {
        WaypointGroup group = dungeonTriggerGroup();
        group.setDefaultRadius(10.0);
        group.add(Waypoint.at(4, 2, 6).withFlags(Waypoint.FLAG_SKIP_ON_MINE));
        Set<ProximityTracker.MineTarget> observed = new HashSet<>();

        assertFalse(ProximityTracker.updateMinedWaypointProgress(
                group, (x, y, z) -> ProximityTracker.MINE_BLOCK_AIR,
                observed, new HashSet<>(), false, false));
        assertFalse(ProximityTracker.advanceIfReached(group, 4.5, 2.5, 6.5,
                false, true, false, 1_000L));
        assertFalse(ProximityTracker.updateMinedWaypointProgress(
                group, (x, y, z) -> ProximityTracker.MINE_BLOCK_PRESENT,
                observed, new HashSet<>(), false, false));
        assertTrue(ProximityTracker.updateMinedWaypointProgress(
                group, (x, y, z) -> ProximityTracker.MINE_BLOCK_AIR,
                observed, new HashSet<>(), false, false));

        assertTrue(group.isComplete());
    }

    @Test
    void deferredInteractionAdvancesARebuiltRuntimeGroup() {
        WaypointGroup original = dungeonTriggerGroup();
        original.add(Waypoint.at(4, 2, 6).withFlags(Waypoint.FLAG_SKIP_ON_INTERACT));
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.add(original);

        WaypointGroup rebuilt = new WaypointGroup(
                original.id(), original.name(), original.zoneId());
        rebuilt.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        rebuilt.add(Waypoint.at(4, 2, 6).withFlags(Waypoint.FLAG_SKIP_ON_INTERACT));
        manager.add(rebuilt);

        assertTrue(ProximityTracker.advanceDeferredInteraction(
                manager, original.id(), 0, 4, 2, 6, false));
        assertTrue(rebuilt.isComplete());
        assertFalse(original.isComplete());
    }

    @Test
    void out_of_range_does_not_advance() {
        WaypointGroup g = line();
        assertFalse(advanceIfReached(g, 5.0, 0.0, 0.0));
        assertEquals(0, g.currentIndex());
    }

    @Test
    void reaching_current_advances_one() {
        WaypointGroup g = line();
        assertTrue(advanceIfReached(g, 0.5, 0.5, 0.5));
        assertEquals(1, g.currentIndex());
    }

    @Test
    void reaching_a_future_waypoint_skips_ahead() {
        WaypointGroup g = line();
        assertTrue(advanceIfReached(g, 20.5, 0.5, 0.5));
        assertEquals(3, g.currentIndex());
    }

    @Test
    void reaching_last_marks_complete() {
        WaypointGroup g = line();
        assertTrue(advanceIfReached(g, 30.5, 0.5, 0.5));
        assertTrue(g.isComplete());
    }

    @Test
    void reaching_last_loops_to_start_when_restart_enabled() {
        WaypointGroup g = line();
        assertTrue(ProximityTracker.advanceIfReached(g, 30.5, 0.5, 0.5, true));
        assertEquals(0, g.currentIndex());
        assertFalse(g.isComplete());
    }

    @Test
    void oneWaypointLoopRearmsOnlyAfterLeavingItsReachRadius() {
        WaypointGroup group = WaypointGroup.create("single", "test_zone");
        group.setDefaultRadius(2.0);
        group.add(Waypoint.at(0, 0, 0));

        assertTrue(ProximityTracker.advanceIfReached(group, 0.5, 0.5, 0.5, true));
        assertEquals(0, group.currentIndex());
        assertTrue(group.isProximitySuppressed(0));

        assertFalse(ProximityTracker.advanceIfReached(group, 0.5, 0.5, 0.5, true));
        assertFalse(ProximityTracker.advanceIfReached(group, 5.0, 0.5, 0.5, true));
        assertTrue(ProximityTracker.advanceIfReached(group, 0.5, 0.5, 0.5, true));
    }

    @Test
    void oneEnabledWaypointLoopRearmsWhenOtherWaypointsAreDisabled() {
        WaypointGroup group = WaypointGroup.create("single-enabled", "test_zone");
        group.setDefaultRadius(2.0);
        group.add(Waypoint.at(0, 0, 0));
        group.add(Waypoint.at(10, 0, 0));
        group.setWaypointDisabled(1, true);

        assertTrue(ProximityTracker.advanceIfReached(group, 0.5, 0.5, 0.5, true));
        assertEquals(0, group.currentIndex());
        assertTrue(group.isProximitySuppressed(0));
        assertFalse(ProximityTracker.advanceIfReached(group, 0.5, 0.5, 0.5, true));
    }

    @Test
    void dungeonRoomRouteDoesNotLoopWhenRestartEnabled() {
        WaypointGroup group = dungeonTriggerGroup();
        group.add(Waypoint.at(0, 0, 0));

        assertTrue(ProximityTracker.advanceIfReached(group, 0.5, 0.5, 0.5, true));

        assertTrue(group.isComplete());
        assertEquals(group.size(), group.currentIndex());
    }

    @Test
    void reaching_last_parentWithSubwaypoints_loopsTracerButKeepsVisualHold() {
        WaypointGroup g = line();
        g.toggleSubwaypoint(3);

        assertTrue(ProximityTracker.advanceIfReached(g, 20.5, 0.5, 0.5, true));

        assertEquals(0, g.currentIndex(), "tracer target should wrap back to waypoint 1");
        assertEquals(2, g.activeSubwaypointParentIndex(),
                "last waypoint and its subwaypoints should stay visible after the wrap");
    }

    @Test
    void oneWaypointHideAfterParentSubwaypointReappearsAfterLeavingParentRange() {
        WaypointGroup group = WaypointGroup.create("single", "test_zone");
        group.setLoadMode(WaypointGroup.LoadMode.SEQUENCE);
        group.setDefaultRadius(2.0);
        group.add(Waypoint.at(0, 0, 0));
        group.add(Waypoint.at(1, 0, 0)
                .withFlags(Waypoint.FLAG_HIDE_SUBWAYPOINT_WHEN_PARENT_REACHED));
        group.toggleSubwaypoint(1);

        assertArrayEquals(new int[] { 0, 1 }, visibleIndices(group));

        assertTrue(ProximityTracker.updateGroupProgress(group, 0.5, 0.5, 0.5,
                true, true, false, false));
        assertEquals(0, group.currentIndex());
        assertEquals(0, group.activeSubwaypointParentIndex());
        assertArrayEquals(new int[] { 0 }, visibleIndices(group));

        assertTrue(ProximityTracker.updateGroupProgress(group, 8.0, 0.5, 0.5,
                true, true, false, false));
        assertEquals(0, group.currentIndex());
        assertEquals(-1, group.activeSubwaypointParentIndex());
        assertArrayEquals(new int[] { 0, 1 }, visibleIndices(group));
    }

    @Test
    void ignores_waypoints_before_current() {
        WaypointGroup g = line();
        g.setCurrentIndex(2);
        assertFalse(advanceIfReached(g, 0.5, 0.5, 0.5));
        assertEquals(2, g.currentIndex());
    }

    @Test
    void respects_custom_radius_on_waypoint() {
        WaypointGroup g = WaypointGroup.create("route", "test_zone");
        g.setDefaultRadius(1.0);
        g.add(Waypoint.at(0, 0, 0).withRadius(10.0));
        assertTrue(advanceIfReached(g, 7.0, 0.0, 0.0));
        assertTrue(g.isComplete());
    }

    @Test
    void skip_ahead_disabled_only_advances_current() {
        WaypointGroup g = line();
        assertFalse(ProximityTracker.advanceIfReached(g, 20.5, 0.5, 0.5, false, false));
        assertEquals(0, g.currentIndex());

        assertTrue(ProximityTracker.advanceIfReached(g, 0.5, 0.5, 0.5, false, false));
        assertEquals(1, g.currentIndex());
    }

    @Test
    void routeSkipAheadOffOverridesGlobalSkipAheadOn() {
        WaypointGroup g = line();
        g.setSkipAheadEnabled(false);

        assertFalse(ProximityTracker.updateGroupProgress(g, 20.5, 0.5, 0.5,
                false, true, false, false));
        assertEquals(0, g.currentIndex());

        assertTrue(ProximityTracker.updateGroupProgress(g, 0.5, 0.5, 0.5,
                false, true, false, false));
        assertEquals(1, g.currentIndex());
    }

    @Test
    void skipAheadUsesRadiusForFutureInteractTriggerWaypoint() {
        WaypointGroup group = dungeonTriggerGroup();
        group.setDefaultRadius(2.0);
        group.add(Waypoint.at(0, 0, 0));
        group.add(Waypoint.at(10, 0, 0).withFlags(Waypoint.FLAG_SKIP_ON_INTERACT));

        assertTrue(ProximityTracker.advanceIfReached(group, 10.5, 0.5, 0.5,
                false, true, false));
        assertTrue(group.isComplete());
    }

    @Test
    void mineSkipWalksEachDungeonbreakerSubwaypointInOrder() {
        WaypointGroup group = dungeonTriggerGroup();
        int mineFlags = Waypoint.FLAG_SKIP_ON_MINE | Waypoint.FLAG_HIDE_BEACON;
        group.add(Waypoint.at(1, 2, 3).withFlags(mineFlags));
        group.add(Waypoint.at(2, 2, 3)
                .withFlags(mineFlags | Waypoint.FLAG_SUBWAYPOINT));
        group.add(Waypoint.at(3, 2, 3)
                .withFlags(mineFlags | Waypoint.FLAG_SUBWAYPOINT));
        group.add(Waypoint.at(4, 2, 3));
        Set<ProximityTracker.MineTarget> observed = new HashSet<>();

        observeThenMine(group, observed, 1, 2, 3, 1_000L);
        assertEquals(1, group.currentIndex());
        assertEquals(2, group.current().x(), "the tracer target follows the first mined block");
        assertEquals(0, group.activeSubwaypointParentIndex());

        observeThenMine(group, observed, 2, 2, 3, 2_000L);
        assertEquals(2, group.currentIndex());
        assertEquals(3, group.current().x(), "the tracer target follows the next mined child");
        assertEquals(0, group.activeSubwaypointParentIndex());

        observeThenMine(group, observed, 3, 2, 3, 3_000L);
        assertEquals(3, group.currentIndex());
        assertEquals(4, group.current().x(), "the tracer targets the next main waypoint");
        assertEquals(-1, group.activeSubwaypointParentIndex());
        assertFalse(group.isComplete());
    }

    @Test
    void skipAheadUsesRadiusForFutureStandTriggerWaypoint() {
        WaypointGroup group = dungeonTriggerGroup();
        group.setDefaultRadius(2.0);
        group.add(Waypoint.at(0, 0, 0));
        group.add(Waypoint.at(10, 0, 0).withFlags(Waypoint.FLAG_SKIP_ON_STAND));

        assertTrue(ProximityTracker.advanceIfReached(group, 10.5, 0.5, 0.5,
                false, true, false));
        assertTrue(group.isComplete());
    }

    @Test
    void skipAheadVisibleOnlyDoesNotJumpToHiddenFutureWaypoint() {
        WaypointGroup g = line();

        assertFalse(ProximityTracker.updateGroupProgress(
                g, 20.5, 0.5, 0.5,
                false, true, true, false,
                new SequenceVisibility(SequenceVisibility.ALL, true, 1)));

        assertEquals(0, g.currentIndex());
    }

    @Test
    void skipAheadVisibleOnlyCanAdvanceToVisibleNextWaypoint() {
        WaypointGroup g = line();

        assertTrue(ProximityTracker.advanceIfReached(g, 10.5, 0.5, 0.5,
                false, true, true));

        assertEquals(2, g.currentIndex());
    }

    @Test
    void explicitSubwaypointTargetAdvancesWhenReached() {
        WaypointGroup g = line();
        g.toggleSubwaypoint(1);
        g.setCurrentTargetIndex(1);

        assertEquals(1, g.currentIndex());
        assertTrue(ProximityTracker.advanceIfReached(g, 10.5, 0.5, 0.5,
                false, true, true));

        assertEquals(2, g.currentIndex());
    }

    @Test
    void subwaypoints_doNotAdvanceRouteProgress() {
        WaypointGroup g = line();
        g.toggleSubwaypoint(1);

        assertFalse(advanceIfReached(g, 10.5, 0.5, 0.5));

        assertEquals(0, g.currentIndex());
    }

    @Test
    void reaching_parentWithSubwaypoints_advancesTracerTargetButLeavesVisualHold() {
        WaypointGroup g = line();
        g.toggleSubwaypoint(1);

        assertTrue(advanceIfReached(g, 0.5, 0.5, 0.5));
        assertEquals(2, g.currentIndex());
        assertEquals(0, g.activeSubwaypointParentIndex());

        assertTrue(advanceIfReached(g, 20.5, 0.5, 0.5));
        assertEquals(3, g.currentIndex());
        assertEquals(-1, g.activeSubwaypointParentIndex());
    }

    @Test
    void strictProgression_parentWithSubwaypoints_advancesTracerTarget() {
        WaypointGroup g = line();
        g.toggleSubwaypoint(1);

        assertTrue(ProximityTracker.advanceIfReached(g, 0.5, 0.5, 0.5, false, false));
        assertEquals(2, g.currentIndex());
        assertEquals(0, g.activeSubwaypointParentIndex());

        assertTrue(ProximityTracker.advanceIfReached(g, 20.5, 0.5, 0.5, false, false));
        assertEquals(3, g.currentIndex());
        assertEquals(-1, g.activeSubwaypointParentIndex());
    }

    @Test
    void skipAhead_ignoresSubwaypointsButStillFindsFutureMainWaypoints() {
        WaypointGroup g = line();
        g.toggleSubwaypoint(1);

        assertTrue(advanceIfReached(g, 20.5, 0.5, 0.5));

        assertEquals(3, g.currentIndex());
    }

    @Test
    void staticReachTracking_ignoresSubwaypoints() {
        WaypointGroup g = line();
        g.setLoadMode(WaypointGroup.LoadMode.STATIC);
        g.toggleSubwaypoint(1);

        assertFalse(ProximityTracker.markReachedStaticWaypoints(g, 10.5, 0.5, 0.5));

        assertFalse(g.isStaticWaypointReached(1));
        assertEquals(0, g.currentIndex());
    }

    @Test
    void reach_mode_temp_is_removed_on_advance() {
        WaypointGroup g = WaypointGroup.create("route", "test_zone");
        g.setDefaultRadius(2.0);
        g.add(Waypoint.at(0, 0, 0).withTemp(Waypoint.TEMP_UNTIL_REACHED, 0L));
        g.add(Waypoint.at(10, 0, 0));

        assertTrue(advanceIfReached(g, 0.5, 0.5, 0.5));
        assertEquals(1, g.size());
        assertEquals(Waypoint.TEMP_NONE, g.get(0).tempMode());
    }

    @Test
    void freshly_focused_waypoint_is_not_immediately_advanced() {
        WaypointGroup g = line();
        g.focusNewWaypoint(2);

        assertFalse(ProximityTracker.advanceIfReached(g, 20.5, 0.5, 0.5, false, false));
        assertEquals(2, g.currentIndex());

        assertFalse(ProximityTracker.advanceIfReached(g, 25.0, 0.5, 0.5, false, false));
        assertEquals(2, g.currentIndex());

        assertTrue(ProximityTracker.advanceIfReached(g, 20.5, 0.5, 0.5, false, false));
        assertEquals(3, g.currentIndex());
    }

    @Test
    void static_reach_tracking_hides_visited_waypoints_without_advancing_route() {
        WaypointGroup g = line();
        g.setLoadMode(WaypointGroup.LoadMode.STATIC);

        assertTrue(ProximityTracker.markReachedStaticWaypoints(g, 20.5, 0.5, 0.5));

        assertEquals(0, g.currentIndex());
        assertFalse(g.isStaticWaypointReached(0));
        assertTrue(g.isStaticWaypointReached(2));
    }

    @Test
    void disabledWaypointsCannotAdvanceSequenceOrStaticProgress() {
        WaypointGroup sequence = line();
        sequence.setWaypointDisabled(1, true);

        assertFalse(ProximityTracker.advanceIfReached(
                sequence, 10.5, 0.5, 0.5, false, true));
        assertEquals(0, sequence.currentIndex());
        assertTrue(ProximityTracker.advanceIfReached(
                sequence, 0.5, 0.5, 0.5, false, false));
        assertEquals(2, sequence.currentIndex());

        WaypointGroup staticRoute = line();
        staticRoute.setLoadMode(WaypointGroup.LoadMode.STATIC);
        staticRoute.setWaypointDisabled(1, true);
        assertFalse(ProximityTracker.markReachedStaticWaypoints(
                staticRoute, 10.5, 0.5, 0.5));
        assertFalse(staticRoute.isStaticWaypointReached(1));
    }

    @Test
    void static_progress_update_does_not_run_sequence_advancement() {
        WaypointGroup g = line();
        g.setLoadMode(WaypointGroup.LoadMode.STATIC);

        ProximityTracker.updateGroupProgress(g, 20.5, 0.5, 0.5,
                false, true, true);

        assertEquals(0, g.currentIndex());
        assertTrue(g.isStaticWaypointReached(2));
    }

    @Test
    void freshly_focused_static_waypoint_is_not_hidden_until_player_leaves_and_returns() {
        WaypointGroup g = line();
        g.setLoadMode(WaypointGroup.LoadMode.STATIC);
        g.focusNewWaypoint(2);

        assertFalse(ProximityTracker.markReachedStaticWaypoints(g, 20.5, 0.5, 0.5));
        assertFalse(g.isStaticWaypointReached(2));

        assertFalse(ProximityTracker.markReachedStaticWaypoints(g, 25.0, 0.5, 0.5));
        assertTrue(ProximityTracker.markReachedStaticWaypoints(g, 20.5, 0.5, 0.5));
        assertTrue(g.isStaticWaypointReached(2));
    }

    @Test
    void static_reach_tracking_resets_after_every_waypoint_is_reached() {
        WaypointGroup g = line();
        g.setLoadMode(WaypointGroup.LoadMode.STATIC);

        assertTrue(ProximityTracker.markReachedStaticWaypoints(g, 0.5, 0.5, 0.5));
        assertTrue(ProximityTracker.markReachedStaticWaypoints(g, 10.5, 0.5, 0.5));
        assertTrue(ProximityTracker.markReachedStaticWaypoints(g, 20.5, 0.5, 0.5));
        assertTrue(ProximityTracker.markReachedStaticWaypoints(g, 30.5, 0.5, 0.5));

        for (int i = 0; i < g.size(); i++) {
            assertFalse(g.isStaticWaypointReached(i));
        }
    }

    @Test
    void static_cycle_reset_does_not_remark_later_indices_same_tick() {
        WaypointGroup g = WaypointGroup.create("route", "test_zone");
        g.setLoadMode(WaypointGroup.LoadMode.STATIC);
        g.setDefaultRadius(6.0);
        g.add(Waypoint.at(0, 0, 0));
        g.add(Waypoint.at(10, 0, 0));
        g.add(Waypoint.at(20, 0, 0));
        g.add(Waypoint.at(30, 0, 0));
        g.add(Waypoint.at(40, 0, 0));

        g.markStaticWaypointReached(0);
        g.markStaticWaypointReached(1);
        g.markStaticWaypointReached(2);

        assertTrue(ProximityTracker.markReachedStaticWaypoints(g, 35.5, 0.5, 0.5));

        for (int i = 0; i < g.size(); i++) {
            assertFalse(g.isStaticWaypointReached(i), "index " + i);
        }
    }

    @Test
    void hiddenCurrentWaypointCanStillAdvanceWhileFutureSkipUsesVisibilityPolicy() {
        WaypointGroup group = line();
        SequenceVisibility onlyNext = new SequenceVisibility(0, false, 1);

        assertTrue(ProximityTracker.updateGroupProgress(group, 0.5, 0.5, 0.5,
                false, true, true, false, onlyNext));
        assertEquals(1, group.currentIndex());

        SequenceVisibility noFuture = new SequenceVisibility(0, false, 0);
        assertFalse(ProximityTracker.updateGroupProgress(group, 20.5, 0.5, 0.5,
                false, true, true, false, noFuture));
        assertEquals(1, group.currentIndex());
    }

    @Test
    void upcomingVisibilityNeverAllowsSkipPastThirtyTwoSteps() {
        WaypointGroup normalized = longLine(80);
        WaypointGroup finite = longLine(80);

        assertFalse(ProximityTracker.updateGroupProgress(
                normalized, 700.5D, 0.5D, 0.5D,
                false, true, true, false,
                new SequenceVisibility(0, true, SequenceVisibility.ALL)));
        assertEquals(0, normalized.currentIndex());

        assertFalse(ProximityTracker.updateGroupProgress(
                finite, 700.5D, 0.5D, 0.5D,
                false, true, true, false,
                new SequenceVisibility(0, true, 32)));
        assertEquals(0, finite.currentIndex());
    }

    private static int[] visibleIndices(WaypointGroup group) {
        List<Integer> indices = new ArrayList<>();
        group.forEachVisibleIndex(indices::add);
        return indices.stream().mapToInt(Integer::intValue).toArray();
    }

    private static WaypointGroup longLine(int size) {
        WaypointGroup group = WaypointGroup.create("long", "test_zone");
        for (int index = 0; index < size; index++) {
            group.add(Waypoint.at(index * 10, 0, 0));
        }
        return group;
    }

    private static boolean advanceIfReached(WaypointGroup g, double px, double py, double pz) {
        return ProximityTracker.advanceIfReached(g, px, py, pz);
    }

    private static void observeThenMine(WaypointGroup group,
                                        Set<ProximityTracker.MineTarget> observed,
                                        int x, int y, int z, long nowMillis) {
        assertFalse(ProximityTracker.updateMinedWaypointProgress(
                group,
                (blockX, blockY, blockZ) -> blockX == x && blockY == y && blockZ == z
                        ? ProximityTracker.MINE_BLOCK_PRESENT
                        : ProximityTracker.MINE_BLOCK_AIR,
                observed, new HashSet<>(), false, false));
        assertTrue(ProximityTracker.updateMinedWaypointProgress(
                group, (blockX, blockY, blockZ) -> ProximityTracker.MINE_BLOCK_AIR,
                observed, new HashSet<>(), false, false));
    }
}
