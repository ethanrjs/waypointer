package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.screen.ui.ScrollState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GroupEditRowsTest {

    @Test
    void removingTheRowUnderTheNameEditorDropsTheEditInsteadOfRenamingANeighbour() {
        WaypointGroup group = route(4);
        LabelEditSession editing = LabelEditSession.begin(group, 2);

        group.remove(2);

        assertEquals(-1, editing.indexIn(group), "the renamed waypoint is gone");
    }

    @Test
    void theNameEditorFollowsItsWaypointWhenEarlierRowsMove() {
        WaypointGroup group = route(4);
        Waypoint target = group.get(2);
        LabelEditSession editing = LabelEditSession.begin(group, 2);

        group.remove(0);

        assertEquals(1, editing.indexIn(group));
        assertEquals(target, group.get(editing.indexIn(group)));
    }

    @Test
    void theNameEditorKeepsItsRowWhenTheWaypointIsRewrittenInPlace() {
        WaypointGroup group = route(3);
        LabelEditSession editing = LabelEditSession.begin(group, 1);

        group.set(1, group.get(1).withFlags(Waypoint.FLAG_DEPTH_CHECKED));

        assertEquals(1, editing.indexIn(group));
    }

    @Test
    void rowHitTestsAreHalfOpenAndFollowTheScrollOffset() {
        WaypointGroup group = route(40);
        GroupEditLayout layout = new GroupEditLayout(40, 240, 16, 172, 188, 600);
        ScrollState scroll = new ScrollState();
        scroll.setBounds(layout.listHeight(), group.size() * GroupEditGeometry.ROW_PITCH);
        GroupEditRows rows = new GroupEditRows(group, layout, scroll, -1, -1);

        int top = layout.listTop();
        assertEquals(0, rows.rowIndexAt(layout.mainLeft(), top));
        assertEquals(1, rows.rowIndexAt(layout.mainLeft(), top + GroupEditGeometry.ROW_PITCH));
        assertEquals(-1, rows.rowIndexAt(layout.mainRight(), top), "the right edge is outside the list");
        assertEquals(-1, rows.rowIndexAt(layout.mainLeft(), top - 1));

        scroll.setOffset(GroupEditGeometry.ROW_PITCH * 3);
        assertEquals(3, rows.rowIndexAt(layout.mainLeft(), top));
        assertEquals(-1, rows.rowIndexAt(layout.rowRight() - 1, top), "the scrollbar is not a row");
    }

    @Test
    void controlsAreOnlyHitOnTheSelectedRow() {
        WaypointGroup group = route(3);
        GroupEditLayout layout = new GroupEditLayout(40, 240, 16, 172, 188, 600);
        ScrollState scroll = new ScrollState();
        scroll.setBounds(layout.listHeight(), group.size() * GroupEditGeometry.ROW_PITCH);
        int depthX = GroupEditRows.waypointControlButtonX(layout.rowRight(),
                GroupEditPolicy.WaypointControl.DEPTH_CHECK.slotFromRight) + 1;

        GroupEditRows selectedFirst = new GroupEditRows(group, layout, scroll, 0, -1);
        int firstRowY = selectedFirst.rowTop(0) + GroupEditGeometry.CONTROL_BUTTON_TOP + 1;
        assertEquals(GroupEditPolicy.WaypointControl.DEPTH_CHECK, selectedFirst.waypointControlAt(depthX, firstRowY));
        assertNull(selectedFirst.waypointControlAt(depthX, selectedFirst.rowTop(1) + 2),
                "unselected rows show no controls");
        assertNull(selectedFirst.subwaypointStyleAt(depthX, firstRowY), "main waypoints have no look toggles");
    }

    private static WaypointGroup route(int size) {
        WaypointGroup group = WaypointGroup.create("Route", "hub");
        group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        for (int i = 0; i < size; i++) group.add(Waypoint.at(i, 70, 0));
        return group;
    }
}
