package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.debug.DebugReportClipboard;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DebugInspectScreenTest {

    @Test
    void debugMasksPublisherIdsAndHandlesMissingTimingWithoutNumericNaN() {
        assertEquals("publisher12345...", DebugInspectScreen.shortPublisherId("publisher12345abcdef"));
        assertEquals("(none)", DebugInspectScreen.shortPublisherId(null));
        assertEquals("Unavailable", DebugInspectScreen.timingNumber(Double.NaN, " TPS"));
        assertEquals("19.75 TPS", DebugInspectScreen.timingNumber(19.75, " TPS"));
        assertEquals(0xFFCA7A7A, DebugInspectScreen.timingQualityColor("Stale"));
        assertEquals(0xFF8BD49C, DebugInspectScreen.timingQualityColor("Stable"));
        assertEquals(0xFFE6C07B, DebugInspectScreen.timingQualityColor("Uncertain"));
        assertEquals(0xFF8BD49C, DebugInspectScreen.socketStatusColor("subscribed"));
        assertEquals(0xFFCA7A7A, DebugInspectScreen.socketStatusColor("denied"));
        assertEquals(0xFFE6C07B, DebugInspectScreen.socketStatusColor("backoff"));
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

        var lines = DebugInspectScreen.routeActivationLines(manager);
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
        hidden.add(com.babbur.waypointer.core.Waypoint.at(1, 2, 3).withName("Private point"));
        var elsewhere = WaypointGroup.create("Private elsewhere", "crystal_hollows");
        manager.add(active);
        manager.add(hidden);
        manager.add(elsewhere);

        assertTrue(manager.inactiveReasons(active).isEmpty());
        assertEquals(java.util.List.of("route hidden"), manager.inactiveReasons(hidden));
        assertEquals(java.util.List.of("belongs to another zone"), manager.inactiveReasons(elsewhere));
        assertEquals("Inactive routes: 2 (route hidden: 1, belongs to another zone: 1)",
                DebugInspectScreen.inactiveRouteSummary(manager));
        assertTrue(DebugInspectScreen.routeActivationLines(manager)
                .contains(DebugInspectScreen.inactiveRouteSummary(manager)));

        manager.setWaypointsHidden(true);
        assertEquals(java.util.List.of("all waypoints are toggled off"), manager.inactiveReasons(active));
    }

    @Test
    void debugSidebarWidensWhenSpaceAllowsAndKeepsMainPaneUsable() {
        assertEquals(208, DebugInspectScreen.debugSidebarWidth(854));
        assertEquals(172, DebugInspectScreen.debugSidebarWidth(320));
        assertEquals(80, DebugInspectScreen.debugSidebarWidth(160));
        assertEquals(0, DebugInspectScreen.debugSidebarWidth(40));
    }

    @Test
    void debugSidebarUsesConciseSectionLabels() {
        assertEquals("Summary",
                DebugInspectScreen.sidebarSectionLabel("Troubleshooting Report"));
        assertEquals("Server & location",
                DebugInspectScreen.sidebarSectionLabel("Server, Player, and Location"));
        assertEquals("Tracers & paths",
                DebugInspectScreen.sidebarSectionLabel("Tracer and Dungeon Path Settings"));
        assertEquals("Active routes",
                DebugInspectScreen.sidebarSectionLabel("Active Routes and Waypoints"));
        assertEquals("Secret progress",
                DebugInspectScreen.sidebarSectionLabel("Built-in Dungeon Secret Progress"));
        assertEquals("Server & location unavailable",
                DebugInspectScreen.sidebarSectionLabel(
                        "Server, Player, and Location (Unavailable)"));
        assertEquals("Keybinds", DebugInspectScreen.sidebarSectionLabel("Keybinds"));
    }

    @Test
    void copyResultsDescribeShortenedAndFailedCopiesWithTheSavedPath() {
        assertEquals("waypointer.screen.debug.copied",
                DebugInspectScreen.copyFeedbackKey(DebugReportClipboard.Status.COPIED));
        assertEquals("waypointer.screen.debug.copied_shortened",
                DebugInspectScreen.copyFeedbackKey(DebugReportClipboard.Status.COPIED_SHORTENED));
        assertEquals("waypointer.screen.debug.copy_failed",
                DebugInspectScreen.copyFeedbackKey(DebugReportClipboard.Status.FAILED));

        assertNull(DebugInspectScreen.copyResultToast(
                new DebugReportClipboard.Result(DebugReportClipboard.Status.COPIED, null, null, null)));
        String display = "waypointer-reports/report-20261201-153012.txt";
        Path saved = Path.of(display).toAbsolutePath();
        assertToast(new DebugReportClipboard.Result(DebugReportClipboard.Status.COPIED_SHORTENED, saved, display, null),
                "waypointer.screen.debug.copy_toast.shortened.title",
                "waypointer.screen.debug.copy_toast.shortened.saved", display);
        assertToast(new DebugReportClipboard.Result(DebugReportClipboard.Status.COPIED_SHORTENED, null, null, null),
                "waypointer.screen.debug.copy_toast.shortened.title",
                "waypointer.screen.debug.copy_toast.shortened.unsaved");
        assertToast(new DebugReportClipboard.Result(DebugReportClipboard.Status.FAILED, saved, display,
                        new OutOfMemoryError("Out of stack space.")),
                "waypointer.screen.debug.copy_toast.failed.title",
                "waypointer.screen.debug.copy_toast.failed.saved", display);
        assertToast(new DebugReportClipboard.Result(DebugReportClipboard.Status.FAILED, null, null, null),
                "waypointer.screen.debug.copy_toast.failed.title",
                "waypointer.screen.debug.copy_toast.failed.unsaved");
    }

    private static void assertToast(DebugReportClipboard.Result result, String titleKey, String bodyKey,
                                    Object... bodyArgs) {
        Component[] toast = DebugInspectScreen.copyResultToast(result);
        assertEquals(2, toast.length);
        assertEquals(titleKey, ((TranslatableContents) toast[0].getContents()).getKey());
        TranslatableContents body = (TranslatableContents) toast[1].getContents();
        assertEquals(bodyKey, body.getKey());
        assertArrayEquals(bodyArgs, body.getArgs());
    }
}
