package com.babbur.waypointer.progression;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldJoinProgressResetTest {

    private static WaypointGroup twoWaypoints(WaypointGroup group) {
        group.add(Waypoint.at(0, 64, 0));
        group.add(Waypoint.at(10, 64, 0));
        return group;
    }

    @Test
    void resetReportsWhetherASavedRouteMoved() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup saved = twoWaypoints(WaypointGroup.create("Saved", "hub"));
        manager.add(saved);

        assertFalse(WorldJoinProgressReset.resetForWorldJoin(manager, true), "already at its start");

        saved.setCurrentIndex(1);
        assertFalse(WorldJoinProgressReset.resetForWorldJoin(manager, false));
        assertEquals(1, saved.currentIndex(), "the setting is off");

        assertTrue(WorldJoinProgressReset.resetForWorldJoin(manager, true));
        assertEquals(0, saved.currentIndex());
    }

    @Test
    void aRouteThatIsNeverSavedResetsWithoutCountingAsSavedProgress() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup live = twoWaypoints(new WaypointGroup("live", "Live", "hub"));
        live.setRuntimeOnly(true);
        live.setCurrentIndex(1);
        manager.add(live);

        assertFalse(WorldJoinProgressReset.resetForWorldJoin(manager, true));
        assertEquals(0, live.currentIndex());
    }
}
