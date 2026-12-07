package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteFolder;
import com.babbur.waypointer.core.WaypointGroup;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ExportImportSliceScreenTest {

    @Test
    void topLevelExportPrefersSelectedRouteOverVisibleRoutes() {
        WaypointGroup selected = WaypointGroup.create("Selected", "hub");
        WaypointGroup selectedSecond = WaypointGroup.create("Selected 2", "hub");
        WaypointGroup firstVisible = WaypointGroup.create("First", "hub");
        WaypointGroup secondVisible = WaypointGroup.create("Second", "hub");
        List<WaypointGroup> visible = List.of(firstVisible, secondVisible);

        assertEquals(List.of(selected),
                RouteMenuExport.exportGroupsForSelection(List.of(selected), visible));
        assertEquals(List.of(selected, selectedSecond),
                RouteMenuExport.exportGroupsForSelection(
                        List.of(selected, selectedSecond), visible));
        assertEquals(visible, RouteMenuExport.exportGroupsForSelection(List.of(), visible));
        assertEquals(visible, RouteMenuExport.exportGroupsForSelection(null, visible));
        assertEquals(List.of(), RouteMenuExport.exportGroupsForSelection(null, null));
    }

    @Test
    void routeSelectionHelperSupportsCtrlToggleAndShiftRange() {
        List<String> visible = List.of("a", "b", "c", "d");

        assertEquals(List.of("c"), List.copyOf(RouteSelectionPolicy.afterClick(
                visible, new LinkedHashSet<>(), null, "c", false, false)));
        assertEquals(List.of("a", "c"), List.copyOf(RouteSelectionPolicy.afterClick(
                visible, new LinkedHashSet<>(List.of("a")), "a", "c", true, false)));
        assertEquals(List.of("c"), List.copyOf(RouteSelectionPolicy.afterClick(
                visible, new LinkedHashSet<>(List.of("a", "c")), "a", "a", true, false)));
        assertEquals(List.of("b", "c", "d"), List.copyOf(RouteSelectionPolicy.afterClick(
                visible, new LinkedHashSet<>(List.of("b")), "b", "d", false, true)));
        assertEquals(List.of("c"), List.copyOf(RouteSelectionPolicy.afterClick(
                visible, new LinkedHashSet<>(), null, "c", false, true)));
    }

    @Test
    void collapsedFolderSelectionStaysScopedToTheSelectedRoutes() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup first = WaypointGroup.create("First", "hub");
        WaypointGroup second = WaypointGroup.create("Second", "hub");
        WaypointGroup outside = WaypointGroup.create("Outside", "the_end");
        manager.addAll(List.of(first, second, outside));
        RouteFolder folder = new RouteFolder(
                "folder", "Mining", "hub", false, 0x123456);
        manager.addFolder(folder, List.of(first.id(), second.id()));
        manager.toggleFolderCollapsed(folder.id());

        assertEquals(List.of(second), RouteMenuExport.logicalSelectedGroups(
                manager, "hub", new LinkedHashSet<>(List.of(second.id()))));
        assertEquals(List.of(first, second), RouteMenuExport.exportFolderGroups(manager, folder));
    }

}
