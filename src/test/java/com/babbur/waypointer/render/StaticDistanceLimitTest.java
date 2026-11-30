package com.babbur.waypointer.render;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.crystal.CrystalHollowsStructureFolder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StaticDistanceLimitTest {

    @Test
    void onlyStaticRoutesAreLimited() {
        WaypointGroup route = WaypointGroup.create("route", "hub");
        route.setLoadMode(WaypointGroup.LoadMode.STATIC);
        assertTrue(beyond(route));
        route.setLoadMode(WaypointGroup.LoadMode.SEQUENCE);
        assertFalse(beyond(route));

        WaypointGroup temp = new ActiveGroupManager().addTempWaypoint(0, 64, 0);
        assertFalse(beyond(temp));

        WaypointGroup marker = new WaypointGroup(
                CrystalHollowsStructureFolder.GROUP_PREFIX + "nucleus", "Nucleus", "crystal_hollows");
        marker.setLoadMode(WaypointGroup.LoadMode.STATIC);
        marker.setRuntimeOnly(true);
        assertFalse(beyond(marker));
    }

    private static boolean beyond(WaypointGroup group) {
        return WaypointWorldRenderer.isStaticBeyondDistanceLimit(group, 200.0 * 200.0, 128.0 * 128.0);
    }
}
