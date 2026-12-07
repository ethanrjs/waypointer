package com.babbur.waypointer.debug;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DebugReportBuilderTest {

    @Test
    void debugMasksPublisherIdsAndHandlesMissingTimingWithoutNumericNaN() {
        assertEquals("publisher12345...", DebugReportBuilder.shortPublisherId("publisher12345abcdef"));
        assertEquals("(none)", DebugReportBuilder.shortPublisherId(null));
        assertEquals("Unavailable", DebugReportBuilder.timingNumber(Double.NaN, " TPS"));
        assertEquals("19.75 TPS", DebugReportBuilder.timingNumber(19.75, " TPS"));
    }

    @Test
    void routeActivationCountsDistinguishDisabledOtherZoneAndFocusedRoutesWithoutNames() {
        var manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("hub"));
        var visible = WaypointGroup.create("Private route title", "hub");
        var disabled = WaypointGroup.create("Disabled", "hub");
        disabled.setEnabled(false);
        manager.add(visible);
        manager.add(disabled);
        manager.add(WaypointGroup.create("Elsewhere", "crystal_hollows"));
        var target = manager.addTempWaypoint(4, 5, 6, "Private sender");
        manager.focusTempWaypoint(target, 0);

        var lines = DebugReportBuilder.routeActivationLines(manager);
        assertTrue(lines.contains("Current-zone routes: 3 total, 2 enabled, 1 active (includes previews)"));
        assertTrue(lines.contains("Temporary focus: true"));
        assertTrue(lines.stream().noneMatch(line -> line.contains("Private")));
        assertEquals(4, manager.allGroups().size());
    }

    @Test
    void inactiveRoutesSayWhyWithoutNames() {
        var manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("hub"));
        var active = WaypointGroup.create("Private active", "hub");
        var hidden = WaypointGroup.create("Private hidden", "hub");
        hidden.setEnabled(false);
        hidden.add(Waypoint.at(1, 2, 3).withName("Private point"));
        var elsewhere = WaypointGroup.create("Private elsewhere", "crystal_hollows");
        manager.add(active);
        manager.add(hidden);
        manager.add(elsewhere);

        assertTrue(manager.inactiveReasons(active).isEmpty());
        assertEquals(List.of("route hidden"), manager.inactiveReasons(hidden));
        assertEquals(List.of("belongs to another zone"), manager.inactiveReasons(elsewhere));
        assertEquals("Inactive routes: 2 (route hidden: 1, belongs to another zone: 1)",
                DebugReportBuilder.inactiveRouteSummary(manager));
        assertTrue(DebugReportBuilder.routeActivationLines(manager)
                .contains(DebugReportBuilder.inactiveRouteSummary(manager)));

        manager.setWaypointsHidden(true);
        assertEquals(List.of("all waypoints are toggled off"), manager.inactiveReasons(active));
    }

    @Test
    void savedRouteInventoryIsKeyedByRouteIdAndCarriesNoNames() {
        var manager = new ActiveGroupManager();
        var route = WaypointGroup.create("Private saved route", "hub");
        route.add(Waypoint.at(1, 2, 3).withName("Private point"));
        manager.add(route);
        manager.addTempWaypoint(4, 5, 6, "Private sender");

        var inventory = DebugReportBuilder.savedRouteInventory(manager);
        assertEquals(1, inventory.size());
        assertTrue(inventory.getFirst().detail().contains("waypoints=1"));
        assertTrue(inventory.getFirst().detail().contains("named=1"));
        assertTrue(inventory.stream().noneMatch(saved -> (saved.id() + saved.detail()).contains("Private")));
    }
}
