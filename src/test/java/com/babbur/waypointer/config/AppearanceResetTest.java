package com.babbur.waypointer.config;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import com.babbur.waypointer.core.WaypointStyle;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppearanceResetTest {

    @Test
    void everyLevelLosesItsLookAndGlobalStays() {
        WaypointerConfig config = new WaypointerConfig();
        config.setBeaconOpacity(0.4);
        config.setZoneStyle("hub", WaypointStyle.EMPTY.with("beaconOpacity", 0.9));
        WaypointGroup route = WaypointGroup.create("Route", "hub");
        route.add(Waypoint.at(1, 2, 3));
        route.add(Waypoint.at(4, 5, 6));
        route.setStyleOverride(WaypointStyle.EMPTY.with("labelOpacity", 0.5));
        route.setWaypointStyle(1, WaypointStyle.EMPTY.with("beaconOpacity", 0.1));
        WaypointGroup generated = WaypointGroup.create("Generated", "hub");
        generated.setRuntimeOnly(true);
        generated.setStyleOverride(WaypointStyle.EMPTY.with("labelOpacity", 0.2));

        AppearanceReset.Counts planned = AppearanceReset.count(config, List.of(route, generated));
        assertEquals(1, planned.zones());
        assertEquals(1, planned.routes());
        assertEquals(1, planned.waypoints());
        assertTrue(config.zoneStyle("hub").values().containsKey("beaconOpacity"), "counting changes nothing");

        AppearanceReset.apply(config, List.of(route, generated));
        assertTrue(config.zoneStyle("hub").isEmpty());
        assertTrue(route.styleOverride().isEmpty());
        assertTrue(route.get(1).styleOverride().isEmpty());
        assertEquals(0.4, config.beaconOpacity());
        assertFalse(generated.styleOverride().isEmpty(), "generated groups keep their code-set look");
        assertFalse(AppearanceReset.count(config, List.of(route, generated)).any());
    }

    @Test
    void aRoutesOwnPaintIsClearedWithItsLook() {
        WaypointerConfig config = new WaypointerConfig();
        WaypointGroup painted = WaypointGroup.create("Painted", "dungeon_f1");
        painted.setPaint(WaypointPaint.solid(0x444444));

        assertEquals(1, AppearanceReset.count(config, List.of(painted)).routes());
        AppearanceReset.apply(config, List.of(painted));
        assertNull(painted.paint());
        assertFalse(AppearanceReset.count(config, List.of(painted)).any());
    }

    @Test
    void resettingARouteLevelClearsItsPaint() {
        WaypointerConfig config = new WaypointerConfig();
        WaypointGroup painted = WaypointGroup.create("Painted", "dungeon_f1");
        painted.setPaint(WaypointPaint.solid(0x444444));
        AppearanceScope scope = AppearanceScope.route(config, painted, painted::setStyleOverride);

        assertEquals(1, scope.count());
        scope.clear();
        assertNull(painted.paint());
        assertEquals(0, scope.count());
    }

    @Test
    void aZoneResetClearsEverythingInsideItAndNothingElse() {
        WaypointerConfig config = new WaypointerConfig();
        config.setZoneStyle("dungeon", WaypointStyle.EMPTY.with("beaconOpacity", 0.9));
        config.setZoneStyle("hub", WaypointStyle.EMPTY.with("beaconOpacity", 0.8));
        WaypointGroup room = WaypointGroup.create("Room", "dungeon_f1");
        room.setPaint(WaypointPaint.solid(0x444444));
        WaypointGroup hub = WaypointGroup.create("Hub", "hub");
        hub.setStyleOverride(WaypointStyle.EMPTY.with("labelOpacity", 0.5));

        AppearanceReset.Counts planned = AppearanceReset.countInZone(config, List.of(room, hub), "dungeon");
        assertEquals(1, planned.zones());
        assertEquals(1, planned.routes());
        AppearanceReset.applyInZone(config, List.of(room, hub), "dungeon");
        assertTrue(config.zoneStyle("dungeon").isEmpty());
        assertNull(room.paint());
        assertFalse(config.zoneStyle("hub").isEmpty(), "other zones keep their look");
        assertFalse(hub.styleOverride().isEmpty(), "routes elsewhere keep their look");
    }
}
