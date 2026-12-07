package com.babbur.waypointer.catalog;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CatalogPayloadEditTest {

    private static WaypointGroup route(String name, String zone, WaypointGroup.LoadMode mode, int seed) {
        WaypointGroup group = WaypointGroup.create(name, zone);
        group.setLoadMode(mode);
        for (int i = 0; i < 6; i++) group.add(new Waypoint(seed + i * 3, 30 + i, -seed - i, "P" + i, 0x4FE05A, 0, 3.0));
        return group;
    }

    @Test
    void republishingADownloadedPackChangesOnlyTheEditedLoadMode() {
        String published = CatalogProtocol.prepareCatalogPayload(List.of(
                route("Crystal", "mineshaft_crystal", WaypointGroup.LoadMode.STATIC, 10),
                route("Jasper", "mineshaft_jasper", WaypointGroup.LoadMode.SEQUENCE, 40))).payload();

        List<WaypointGroup> downloaded = CatalogProtocol.inspectPayload(published).groups();
        downloaded.getFirst().setLoadMode(WaypointGroup.LoadMode.SEQUENCE);
        List<WaypointGroup> republished = CatalogProtocol.inspectPayload(
                CatalogProtocol.prepareCatalogPayload(downloaded).payload()).groups();

        List<WaypointGroup> original = CatalogProtocol.inspectPayload(published).groups();
        assertEquals(WaypointGroup.LoadMode.SEQUENCE, republished.get(0).loadMode());
        assertEquals(WaypointGroup.LoadMode.SEQUENCE, republished.get(1).loadMode());
        for (int i = 0; i < original.size(); i++) {
            assertEquals(original.get(i).name(), republished.get(i).name());
            assertEquals(original.get(i).zoneId(), republished.get(i).zoneId());
            assertEquals(original.get(i).waypoints(), republished.get(i).waypoints());
        }
    }
}
