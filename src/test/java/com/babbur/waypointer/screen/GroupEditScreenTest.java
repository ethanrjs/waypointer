package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointStyle;
import com.babbur.waypointer.screen.ui.FooterLayout;
import com.babbur.waypointer.screen.ui.Theme;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.babbur.waypointer.screen.ui.Theme.GAP;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GroupEditScreenTest {

    @Test
    void parseCoordinateInputAcceptsTrimmedWholeNumbers() {
        assertEquals(64, GroupEditGeometry.parseCoordinate("64"));
        assertEquals(-12, GroupEditGeometry.parseCoordinate("  -12  "));
        assertEquals(12, GroupEditGeometry.parseCoordinate("+12"));
        assertEquals(123, GroupEditGeometry.parseCoordinate("\u0661\u0662\u0663"));
        assertEquals(-123, GroupEditGeometry.parseCoordinate("\u200e\u2212\u06f1\u06f2\u06f3"));
    }

    @Test
    void parseCoordinateInputRejectsBlankOrNonIntegerValues() {
        assertNull(GroupEditGeometry.parseCoordinate(null));
        assertNull(GroupEditGeometry.parseCoordinate(""));
        assertNull(GroupEditGeometry.parseCoordinate("   "));
        assertNull(GroupEditGeometry.parseCoordinate("-"));
        assertNull(GroupEditGeometry.parseCoordinate("1 2"));
        assertNull(GroupEditGeometry.parseCoordinate("12.5"));
        assertNull(GroupEditGeometry.parseCoordinate("north"));
    }

    @Test
    void coordinateWheelStepsMoveByWholeNotchesAndStopAtIntegerBounds() {
        assertEquals(13, GroupEditGeometry.coordinateAfterSteps(12, 1));
        assertEquals(8, GroupEditGeometry.coordinateAfterSteps(12, -4));
        assertEquals(12, GroupEditGeometry.coordinateAfterSteps(12, 0));
        assertEquals(Integer.MAX_VALUE, GroupEditGeometry.coordinateAfterSteps(Integer.MAX_VALUE, 1));
        assertEquals(Integer.MIN_VALUE, GroupEditGeometry.coordinateAfterSteps(Integer.MIN_VALUE + 1, -3));
    }

    @Test
    void waypointRowTextWidthReservesControlAndMetadataSpace() {
        int textLeft = 220;
        int rowRight = 560;
        int metadataWidth = 48;

        int normalWidth = GroupEditRows.textWidth(
                textLeft, rowRight, false, false, true, 0);
        int withMetadataWidth = GroupEditRows.textWidth(
                textLeft, rowRight, false, false, true, metadataWidth);
        int dungeonWidth = GroupEditRows.textWidth(
                textLeft, rowRight, false, true, true, 0);
        int subwaypointWidth = GroupEditRows.textWidth(
                textLeft, rowRight, true, false, true, 0);
        int dungeonSubwaypointWidth = GroupEditRows.textWidth(
                textLeft, rowRight, true, true, true, 0);
        int unselectedDungeonSubwaypointWidth = GroupEditRows.textWidth(
                textLeft, rowRight, true, true, false, 0);

        assertEquals(normalWidth - metadataWidth - GAP, withMetadataWidth);
        assertTrue(dungeonWidth < normalWidth);
        assertTrue(subwaypointWidth < normalWidth);
        assertTrue(dungeonSubwaypointWidth < subwaypointWidth);
        assertTrue(unselectedDungeonSubwaypointWidth > normalWidth,
                "unselected rows should reclaim the repeated control columns");
        assertEquals(GroupEditRows.waypointControlButtonX(rowRight, 4),
                GroupEditRows.dungeonTypeButtonX(rowRight));
    }

    @Test
    void dungeonTypePickerUsesFourByTwoGridAndFlipsAboveNearTheBottom() {
        GroupEditRows.PickerBounds below = GroupEditRows.pickerBounds(
                500, 80, 180, 560, 40, 260);
        GroupEditRows.PickerBounds above = GroupEditRows.pickerBounds(
                500, 220, 180, 560, 40, 260);

        assertTrue(below.top() > 80);
        assertTrue(above.bottom() < 220);
        assertEquals(0, GroupEditRows.pickerCell(below, 0).typeIndex());
        assertEquals(3, GroupEditRows.pickerCell(below, 3).typeIndex());
        assertEquals(4, GroupEditRows.pickerCell(below, 4).typeIndex());
        assertEquals(7, GroupEditRows.pickerCell(below, 7).typeIndex());
        assertNull(GroupEditRows.pickerCell(below, 8));
    }

    @Test
    void waypointRowTextWidthClampsWhenReservedSpaceConsumesTheRow() {
        assertEquals(0, GroupEditRows.textWidth(
                400, 420, true, true, true, 120));
    }

    @Test
    void waypointControlsUseProgressiveDisclosureForTheSelectedRow() {
        assertTrue(GroupEditPolicy.shouldShowWaypointControls(3, 3));
        assertFalse(GroupEditPolicy.shouldShowWaypointControls(2, 3));
        assertFalse(GroupEditPolicy.shouldShowWaypointControls(-1, -1));
    }

    @Test
    void idleWaypointSummaryKeepsActiveStateScannableWithoutButtonFrames() {
        Waypoint waypoint = Waypoint.at(0, 70, 0).withFlags(
                Waypoint.FLAG_SMALL_SUBWAYPOINT
                        | Waypoint.FLAG_FILLED_SUBWAYPOINT
                        | Waypoint.FLAG_SKIP_ON_INTERACT
                        | Waypoint.FLAG_DEPTH_CHECKED);

        assertEquals(4, summaryParts(GroupEditPolicy.waypointControlSummary(waypoint, true, true)),
                "a dungeon subwaypoint lists its two looks, its skip trigger and its depth check");
        assertEquals(1, summaryParts(GroupEditPolicy.waypointControlSummary(waypoint, false, false)),
                "a plain main waypoint only lists its depth check");
        assertEquals("", GroupEditPolicy.waypointControlSummary(null, true, true));

        Waypoint dungeonItem = Waypoint.at(0, 70, 0).withFlags(
                Waypoint.FLAG_DUNGEON_SECRET
                        | Waypoint.FLAG_DUNGEON_ITEM
                        | Waypoint.FLAG_SKIP_ON_STAND);
        assertEquals(3, summaryParts(GroupEditPolicy.waypointControlSummary(dungeonItem, false, true)));
    }

    private static int summaryParts(String summary) {
        return summary.isEmpty() ? 0 : summary.split(GroupEditPolicy.SUMMARY_SEPARATOR, -1).length;
    }

    @Test
    void summaryMarksAWaypointWithItsOwnLook() {
        Waypoint plain = Waypoint.at(0, 70, 0).withFlags(Waypoint.FLAG_DEPTH_CHECKED);
        Waypoint styled = plain.withStyleOverride(WaypointStyle.EMPTY.with("labelScale", 2.0));
        assertEquals(summaryParts(GroupEditPolicy.waypointControlSummary(plain, false, false)) + 1,
                summaryParts(GroupEditPolicy.waypointControlSummary(styled, false, false)));
    }

    @Test
    void connectorSegmentsKeepSubwaypointColorsOutOfTheMainSpine() {
        int cyan = 0x31CFE8;
        int orange = 0xFFB000;
        int blue = 0x3150E0;
        WaypointGroup group = WaypointGroup.create("Route", "dungeon_f7");
        group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        group.add(Waypoint.at(0, 70, 0).withColor(cyan));
        group.add(Waypoint.at(1, 70, 0).withColor(orange));
        group.add(Waypoint.at(2, 70, 0).withColor(orange));
        group.add(Waypoint.at(3, 70, 0).withColor(blue));
        group.add(Waypoint.at(4, 70, 0).withColor(orange));
        group.add(Waypoint.at(5, 70, 0).withColor(orange));
        assertTrue(group.toggleSubwaypoint(1));
        assertTrue(group.toggleSubwaypoint(2));
        assertTrue(group.toggleSubwaypoint(4));
        assertTrue(group.toggleSubwaypoint(5));

        assertEquals(List.of(
                new GroupEditPolicy.ConnectorSegment(false, 0, 3, cyan, blue),
                new GroupEditPolicy.ConnectorSegment(false, 3, 5, blue, blue),
                new GroupEditPolicy.ConnectorSegment(true, 1, 1, 0x31A5E5, orange),
                new GroupEditPolicy.ConnectorSegment(true, 2, 2, 0x317AE3, orange),
                new GroupEditPolicy.ConnectorSegment(true, 4, 4, blue, orange),
                new GroupEditPolicy.ConnectorSegment(true, 5, 5, blue, orange)
        ), GroupEditPolicy.connectorSegments(group));
    }

    @Test
    void connectorSegmentsForARowRangeAreTheOnesTouchingIt() {
        WaypointGroup group = WaypointGroup.create("Route", "dungeon_f7");
        group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        for (int i = 0; i < 14; i++) group.add(Waypoint.at(i, 70, 0).withColor(0x101010 * (i + 1)));
        for (int sub : new int[]{2, 3, 6, 9, 10, 12, 13}) assertTrue(group.toggleSubwaypoint(sub));
        List<GroupEditPolicy.ConnectorSegment> all = GroupEditPolicy.connectorSegments(group);

        for (int from = 0; from < group.size(); from++) {
            for (int to = from; to < group.size(); to++) {
                List<GroupEditPolicy.ConnectorSegment> ranged = GroupEditPolicy.connectorSegments(group, from, to);
                int first = from;
                int last = to;
                List<GroupEditPolicy.ConnectorSegment> touching = all.stream()
                        .filter(segment -> segment.fromIndex() <= last && segment.toIndex() >= first)
                        .toList();
                assertTrue(ranged.containsAll(touching), "rows " + from + ".." + to + " miss a segment");
                assertTrue(all.containsAll(ranged), "rows " + from + ".." + to + " invent a segment");
            }
        }
        assertEquals(List.of(), GroupEditPolicy.connectorSegments(group, group.size(), group.size() + 3));
        assertEquals(all, GroupEditPolicy.connectorSegments(group, -5, group.size() + 5));
    }

    @Test
    void connectorColourMatchesTheGradientInsideAPieceAndStaysAColourOutsideIt() {
        int from = 0x31CFE8;
        int to = 0xFFB000;
        for (double t : new double[]{0, 0.25, 0.5, 1}) {
            assertEquals(GroupEditPolicy.interpolateRgb(from, to, t),
                    GroupEditRowRenderer.connectorColor(from, to, t) & 0xFFFFFF);
        }
        assertEquals(0xFF, (GroupEditRowRenderer.connectorColor(0xF0F0F0, 0xFFFFFF, 4) >> 16) & 0xFF);
        assertEquals(0x00, GroupEditRowRenderer.connectorColor(0x101010, 0x000000, 4) & 0xFF);
    }

    @Test
    void labelEditorWidthNeverOverlapsReservedRightColumn() {
        assertEquals(72, GroupEditGeometry.labelEditorWidth(208, 280));
        assertEquals(0, GroupEditGeometry.labelEditorWidth(300, 280));
    }

    @Test
    void tallFootersStayBelowTheContentPanels() {
        int footer = FooterLayout.HEIGHT + Theme.BTN_H + Theme.GAP;
        GroupEditLayout layout = GroupEditLayout.of(480, 262, footer);
        assertTrue(layout.bottom() <= 262 - footer, "a wrapped footer must not overlap the panels");
        assertTrue(layout.sidebarViewportBottom() >= layout.sidebarViewportTop());
        assertTrue(layout.mainLeft() > layout.sidebarRight());
    }

    @Test
    void waypointRowVisualStateKeepsHeldSubwaypointParentAndChildrenActive() {
        WaypointGroup group = routeWithSubwaypoints();
        group.advancePast(0);

        assertTrue(GroupEditPolicy.isWaypointRowVisuallyActive(group, 0),
                "the reached parent should stay highlighted during subwaypoint visual hold");
        assertTrue(GroupEditPolicy.isWaypointRowVisuallyActive(group, 1),
                "the first child under the held parent should stay highlighted");
        assertTrue(GroupEditPolicy.isWaypointRowVisuallyActive(group, 2),
                "the second child under the held parent should stay highlighted");
        assertTrue(GroupEditPolicy.isWaypointRowVisuallyActive(group, 3),
                "the next main waypoint should remain highlighted as the actual route target");
        assertFalse(GroupEditPolicy.isWaypointRowVisuallyActive(group, -1));
    }

    @Test
    void waypointRowVisualStateTreatsExactSubwaypointTargetAsActive() {
        WaypointGroup group = routeWithSubwaypoints();
        group.setCurrentTargetIndex(2);

        assertEquals(2, group.currentIndex());
        assertEquals(-1, group.activeSubwaypointParentIndex(),
                "exact child targets do not expose a visual hold until the route advances to the next main");
        assertFalse(GroupEditPolicy.isWaypointRowVisuallyActive(group, 0),
                "the parent is completed, not active, for an exact child target");
        assertFalse(GroupEditPolicy.isWaypointRowVisuallyActive(group, 1),
                "sibling children are completed, not active, for an exact child target");
        assertTrue(GroupEditPolicy.isWaypointRowVisuallyActive(group, 2),
                "the exact child target should be active in the editor");
        assertFalse(GroupEditPolicy.isWaypointRowVisuallyActive(group, 3),
                "the next main is not active until the child chain advances past it");
    }

    @Test
    void waypointControlFlagsKeepDungeonSkipActionsDungeonOnly() {
        assertEquals(Waypoint.FLAG_SKIP_ON_STAND, GroupEditPolicy.WaypointControl.STAND_SKIP.flagFor(true));
        assertEquals(Waypoint.FLAG_SKIP_ON_INTERACT, GroupEditPolicy.WaypointControl.INTERACT_SKIP.flagFor(true));
        assertEquals(Waypoint.FLAG_SKIP_ON_MINE, GroupEditPolicy.WaypointControl.MINE_SKIP.flagFor(true));
        assertEquals(0, GroupEditPolicy.WaypointControl.STAND_SKIP.flagFor(false));
        assertEquals(0, GroupEditPolicy.WaypointControl.INTERACT_SKIP.flagFor(false));
        assertEquals(0, GroupEditPolicy.WaypointControl.MINE_SKIP.flagFor(false));
        assertEquals(Waypoint.FLAG_DEPTH_CHECKED, GroupEditPolicy.WaypointControl.DEPTH_CHECK.flagFor(false));
    }

    @Test
    void waypointControlButtonsFitWithoutOverlapAndKeepTheirOrder() {
        int rowLeft = 16;
        for (int rowRight : new int[]{300, 500}) {
            int nextButtonLeft = rowRight;
            for (int indexFromRight = 0; indexFromRight < 7; indexFromRight++) {
                int buttonLeft = GroupEditRows.waypointControlButtonX(rowRight, indexFromRight);
                assertTrue(buttonLeft >= rowLeft, "controls must stay inside the row");
                assertTrue(buttonLeft + Theme.BTN_H < nextButtonLeft,
                        "each button needs a full hit target and separation from its neighbor");
                nextButtonLeft = buttonLeft;
            }
        }
    }

    @Test
    void colorModeCycleAndLabelsMatchEditorControls() {
        assertEquals(GroupEditPolicy.RouteColorMode.GRADIENT,
                GroupEditPolicy.nextColorMode(GroupEditPolicy.RouteColorMode.COLOR));
        assertEquals(GroupEditPolicy.RouteColorMode.ONE,
                GroupEditPolicy.nextColorMode(GroupEditPolicy.RouteColorMode.GRADIENT));
        assertEquals(GroupEditPolicy.RouteColorMode.PAINT,
                GroupEditPolicy.nextColorMode(GroupEditPolicy.RouteColorMode.ONE));
        assertEquals(GroupEditPolicy.RouteColorMode.COLOR,
                GroupEditPolicy.nextColorMode(GroupEditPolicy.RouteColorMode.PAINT));

        assertEquals(GroupEditPolicy.RouteColorMode.COLOR,
                GroupEditPolicy.routeColorMode(WaypointGroup.GradientMode.MANUAL, false));
        assertEquals(GroupEditPolicy.RouteColorMode.PAINT,
                GroupEditPolicy.routeColorMode(WaypointGroup.GradientMode.AUTO, true));
    }

    @Test
    void selectedIndexAfterRemovalKeepsAVisibleNeighborSelected() {
        assertEquals(1, GroupEditPolicy.selectedIndexAfterRemoval(1, 2),
                "removing a middle row should select the next row now occupying that index");
        assertEquals(1, GroupEditPolicy.selectedIndexAfterRemoval(2, 2),
                "removing the last row should select the new last row");
        assertEquals(-1, GroupEditPolicy.selectedIndexAfterRemoval(0, 0),
                "removing the only row should leave no selection");
        assertEquals(-1, GroupEditPolicy.selectedIndexAfterRemoval(-1, 3),
                "invalid removal indexes should not invent a selection");
    }

    @Test
    void moveWaypointSelectionUsesTheGroupHierarchyRules() {
        WaypointGroup group = WaypointGroup.create("Route", "hub");
        group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        Waypoint first = Waypoint.at(0, 70, 0);
        Waypoint child = Waypoint.at(1, 70, 0);
        Waypoint second = Waypoint.at(2, 70, 0);
        group.add(first);
        group.add(child);
        group.add(second);
        assertTrue(group.toggleSubwaypoint(1));
        child = group.get(1);

        int movedTo = GroupEditPolicy.moveWaypointSelection(group, 0, 1);

        assertEquals(1, movedTo);
        assertSame(first, group.get(1));
        assertSame(child, group.get(2),
                "moving a main waypoint must keep its subwaypoint attached");
        assertEquals(1, GroupEditPolicy.moveWaypointSelection(group, movedTo, 1),
                "a blocked move must keep the selected row unchanged");
        assertEquals(-1, GroupEditPolicy.moveWaypointSelection(group, -1, 1));
    }

    @Test
    void waypointDragPreservesBlocksAndRejectsReparenting() {
        WaypointGroup group = WaypointGroup.create("Route", "hub");
        group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        for (int i = 0; i < 5; i++) group.add(Waypoint.at(i, 70, 0));
        group.toggleSubwaypoint(1);
        group.toggleSubwaypoint(2);
        Waypoint parent = group.get(0);
        Waypoint firstChild = group.get(1);
        Waypoint secondChild = group.get(2);
        assertEquals(-1, GroupEditPolicy.waypointDropSlot(group, 1, 0));
        assertEquals(-1, GroupEditPolicy.waypointDropSlot(group, 1, 4));
        assertEquals(2, GroupEditPolicy.dropWaypointSelection(group, 1, 3));
        assertSame(firstChild, group.get(2));
        assertSame(secondChild, group.get(1));
        assertEquals(2, GroupEditPolicy.dropWaypointSelection(group, 0, 5));
        assertSame(parent, group.get(2));
        assertSame(secondChild, group.get(3));
        assertSame(firstChild, group.get(4));
        assertEquals(2, GroupEditPolicy.dropWaypointSelection(group, 2, 4));
        assertEquals(0, GroupEditPolicy.dropWaypointSelection(group, 2, 0));
        assertSame(parent, group.get(0));
        assertEquals(0, GroupEditPolicy.waypointDropSlot(group, 4, 1));
        assertEquals(3, GroupEditPolicy.waypointDropSlot(group, 4, 2));
        assertEquals(0, GroupEditPolicy.dropWaypointSelection(group, 0, -1));
    }

    @Test
    void routeNameChangePublishesOnceWhenEditorIsRemoved() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup group = WaypointGroup.create("Original", "hub");
        manager.add(group);
        AtomicInteger dataChanges = new AtomicInteger();
        manager.addDataListener(dataChanges::incrementAndGet);
        String publishedName = group.name();

        publishedName = GroupEditPolicy.publishNameChangeIfNeeded(manager, group, publishedName);
        assertEquals(0, dataChanges.get(), "closing without a rename should not schedule a save");

        group.setName("Renamed");
        publishedName = GroupEditPolicy.publishNameChangeIfNeeded(manager, group, publishedName);
        GroupEditPolicy.publishNameChangeIfNeeded(manager, group, publishedName);

        assertEquals(1, dataChanges.get(),
                "a completed rename should publish once instead of once per keystroke");
    }

    private static WaypointGroup routeWithSubwaypoints() {
        WaypointGroup group = WaypointGroup.create("Subway Route", "dungeon_f7");
        group.add(Waypoint.at(0, 70, 0));
        group.add(Waypoint.at(1, 70, 0));
        group.add(Waypoint.at(2, 70, 0));
        group.add(Waypoint.at(3, 70, 0));
        assertTrue(group.toggleSubwaypoint(1));
        assertTrue(group.toggleSubwaypoint(2));
        assertTrue(group.isSubwaypoint(1));
        assertTrue(group.isSubwaypoint(2));
        assertEquals(0, group.parentMainIndex(1));
        assertEquals(0, group.parentMainIndex(2));
        return group;
    }
}
