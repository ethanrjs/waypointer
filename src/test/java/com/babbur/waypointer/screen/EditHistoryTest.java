package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import com.babbur.waypointer.core.WaypointStyle;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EditHistoryTest {
    @Test void dungeonEditsRestoreTheDurableSourceAndProjectedRouteTogether() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup stored = WaypointGroup.create("Stored", "room");
        stored.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        stored.add(Waypoint.at(1, 2, 3));
        manager.add(stored);
        WaypointGroup mirror = new WaypointGroup(
                com.babbur.waypointer.dungeon.DungeonRoomRouteProjection.generatedGroupId("room"), "Mirror", "room");
        mirror.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        mirror.setRuntimeOnly(true);
        mirror.setRuntimeSourceGroupId(stored.id());
        mirror.add(Waypoint.at(10, 20, 30));
        var before = GroupEditScreen.RouteHistoryEntry.capture(manager, mirror);
        stored.add(Waypoint.at(4, 5, 6));
        mirror.setName("Changed");
        before.restore(mirror);
        assertEquals(1, stored.size());
        assertEquals("Mirror", mirror.name());
        assertEquals(before.visible().points().getFirst(), mirror.get(0));
        assertEquals(before, GroupEditScreen.RouteHistoryEntry.capture(manager, mirror));
    }

    @Test void boundsHistoryAndClearsRedoOnlyForAnActualNewEdit() {
        EditHistory<Integer> history = new EditHistory<>(0);
        for (int i = 1; i <= 70; i++) history.record(i);
        for (int i = 0; i < 50; i++) history.undo();
        assertFalse(history.canUndo());
        assertEquals(20, history.undo());
        history.record(20);
        assertTrue(history.canRedo());
        assertEquals(21, history.redo());
        history.record(100);
        assertFalse(history.canRedo());
        assertEquals(21, history.undo());
    }

    @Test void typingInOneFieldIsOneUndoStepAndKeepsEarlierEdits() {
        EditHistory<String> history = new EditHistory<>("start");
        history.record("moved");
        for (String typed : new String[]{"moved N", "moved Na", "moved Nam", "moved Name"}) {
            history.recordContinuing("name", typed);
        }
        assertEquals("moved", history.undo());
        assertEquals("start", history.undo());
        assertFalse(history.canUndo());
        assertEquals("moved", history.redo());
        assertEquals("moved Name", history.redo());
    }

    @Test void aDifferentFieldOrAnotherEditStartsANewStep() {
        EditHistory<String> history = new EditHistory<>("");
        history.recordContinuing("x", "x1");
        history.recordContinuing("x", "x12");
        history.recordContinuing("y", "x12 y3");
        history.record("x12 y3 moved");
        history.recordContinuing("y", "x12 y34 moved");
        assertEquals("x12 y3 moved", history.undo());
        assertEquals("x12 y3", history.undo());
        assertEquals("x12", history.undo());
        assertEquals("", history.undo());
    }

    @Test void typingAfterUndoDoesNotRewriteTheStepUndoneTo() {
        EditHistory<String> history = new EditHistory<>("");
        history.recordContinuing("name", "a");
        history.recordContinuing("name", "ab");
        history.record("ab moved");
        assertEquals("ab", history.undo());
        history.recordContinuing("name", "abc");
        assertEquals("ab", history.undo());
        assertEquals("", history.undo());
    }

    @Test void typingBackToTheStartLeavesNothingToUndo() {
        EditHistory<String> history = new EditHistory<>("name");
        history.recordContinuing("name", "name!");
        history.recordContinuing("name", "name");
        assertFalse(history.canUndo());
        assertFalse(history.canRedo());
    }

    @Test void restoresCompleteRouteEditsWithoutReplacingTheGroupOrUsingACodec() {
        WaypointGroup group = WaypointGroup.create("Original", "hub");
        group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        group.add(new Waypoint(1, 2, 3, "First", 0x123456, 0, 2));
        group.add(new Waypoint(4, 5, 6, "Second", 0xABCDEF, Waypoint.FLAG_LOCKED_COLOR, 3));
        group.setGradientMode(WaypointGroup.GradientMode.AUTO);
        group.setCurrentIndex(1);
        group.markStaticWaypointReached(0);
        group.setPaint(WaypointPaint.solid(0x654321));
        group.setStyleOverride(WaypointStyle.EMPTY.with("showRouteLines", "false"));
        RouteEditState original = RouteEditState.capture(group);
        EditHistory<RouteEditState> history = new EditHistory<>(original);
        group.setName("Changed");
        group.setZoneId("private_island");
        group.setEnabled(false);
        group.remove(0);
        group.setGradientMode(WaypointGroup.GradientMode.STATIC);
        group.setDefaultRadius(7);
        group.setPaintEnabled(false);
        group.setStyleOverride(WaypointStyle.EMPTY);
        RouteEditState changed = RouteEditState.capture(group);
        history.record(changed);
        history.undo().restore(group);
        assertEquals(original, RouteEditState.capture(group));
        assertEquals("hub", group.zoneId());
        history.redo().restore(group);
        assertEquals(changed, RouteEditState.capture(group));
    }
}
