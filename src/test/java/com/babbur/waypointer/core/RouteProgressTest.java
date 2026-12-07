package com.babbur.waypointer.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RouteProgressTest {

    private static WaypointGroup route() {
        WaypointGroup group = WaypointGroup.create("route", "hub");
        for (int i = 0; i < 4; i++) {
            group.add(Waypoint.at(i * 10, 64, 0));
        }
        return group;
    }

    @Test
    void snapshotCountsCompletedMainWaypointsAndPercent() {
        WaypointGroup group = route();

        assertProgress(0, 4, group);

        group.advancePast(1);
        assertProgress(2, 4, group);

        group.advancePast(3);
        assertTrue(RouteProgress.snapshot(group).complete);
    }

    @Test
    void staticRouteProgressUsesSequenceAdvancementWithoutAReachChecklist() {
        WaypointGroup group = route();
        group.setLoadMode(WaypointGroup.LoadMode.STATIC);

        group.advancePast(1);

        assertProgress(2, 4, group);
    }

    @Test
    void staticRouteProgressUsesTheReachChecklistWhenItIsActive() {
        WaypointGroup group = route();
        group.setLoadMode(WaypointGroup.LoadMode.STATIC);

        group.markStaticWaypointReached(2);

        assertProgress(1, 4, group);
    }

    @Test
    void disabledWaypointsDoNotCountAsRouteSteps() {
        WaypointGroup group = route();

        assertTrue(group.setWaypointDisabled(1, true));
        assertProgress(0, 3, group);

        group.advancePast(0);
        assertEquals(2, group.currentIndex());
        assertProgress(1, 3, group);
    }

    private static void assertProgress(int completed, int total, WaypointGroup group) {
        RouteProgress.Snapshot snapshot = RouteProgress.snapshot(group);
        assertEquals(completed, snapshot.completed);
        assertEquals(total, snapshot.total);
        assertEquals(completed * 100.0 / total, snapshot.percentComplete, 1e-9);
    }
}
