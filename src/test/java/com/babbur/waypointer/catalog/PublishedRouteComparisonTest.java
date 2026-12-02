package com.babbur.waypointer.catalog;

import com.babbur.waypointer.codec.CatalogCodec;
import com.babbur.waypointer.codec.V11TestPayloads;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointStyle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublishedRouteComparisonTest {

    @Test
    void sameRouteWrittenWithStyleKeysInAnotherOrderHashesDifferentlyButIsTheSameRoute() throws Exception {
        List<WaypointGroup> routes = List.of(styledRoute());
        CatalogProtocol.PreparedCatalogPayload here = CatalogProtocol.prepareCatalogPayload(routes);
        String afterRestart = V11TestPayloads.withReversedStyleKeys(routes);

        assertTrue(CatalogCodec.isV11(here.payload()));
        // The 1.15.0 link check compared these hashes, so a restart alone reported "changed".
        assertNotEquals(here.payloadSha256(), CatalogProtocol.payloadHash(afterRestart));
        assertFalse(PublishedRouteComparison.sameBytes(
                here.payloadSha256(), CatalogProtocol.payloadHash(afterRestart)));

        assertEquals(PublishedRouteComparison.Result.SAME,
                PublishedRouteComparison.compare(here.payload(), afterRestart));
    }

    @Test
    void identicalRoutesWithADifferentStoredHashAreTheSame() {
        String published = CatalogProtocol.prepareCatalogPayload(List.of(styledRoute())).payload();
        WaypointGroup local = styledRoute();
        local.setEnabled(false);
        local.setCurrentIndex(2);
        String prepared = CatalogProtocol.prepareCatalogPayload(List.of(local.exportSnapshot())).payload();

        assertFalse(PublishedRouteComparison.sameBytes("another-launch-hash", "stored-hash"));
        assertEquals(PublishedRouteComparison.Result.SAME,
                PublishedRouteComparison.compare(prepared, published));

        String plain = CatalogProtocol.prepareCatalogPayload(List.of(plainRoute())).payload();
        assertFalse(CatalogCodec.isV11(plain));
        assertEquals(PublishedRouteComparison.Result.SAME, PublishedRouteComparison.compare(
                CatalogProtocol.prepareCatalogPayload(List.of(plainRoute())).payload(), plain));
    }

    @Test
    void sameBytesIsTheFastPath() {
        assertTrue(PublishedRouteComparison.sameBytes("abc", "abc"));
        assertFalse(PublishedRouteComparison.sameBytes(null, "abc"));
        assertFalse(PublishedRouteComparison.sameBytes("abc", null));
    }

    @Test
    void genuineEditsAreChanged() {
        String published = CatalogProtocol.prepareCatalogPayload(List.of(styledRoute())).payload();
        List<Consumer<WaypointGroup>> edits = List.of(
                route -> route.replaceWaypoints(moved(route.waypoints(), 1, 1, 0, 0)),
                route -> route.add(new Waypoint(5, 140, 5, "", 0xFF0000, 0, 0.0)),
                route -> route.replaceWaypoints(new ArrayList<>(route.waypoints().subList(0, 2))),
                route -> route.setName("Styled again"),
                route -> route.setStyleOverride(new WaypointStyle(Map.of("showWaypointDistances", "true",
                        "waypointOutlineOpacity", "0.5", "lineOfSightOnly", "true"))),
                route -> route.setStyleOverride(WaypointStyle.EMPTY),
                route -> route.replaceWaypoints(recolored(route.waypoints())));
        for (int i = 0; i < edits.size(); i++) {
            WaypointGroup local = styledRoute();
            edits.get(i).accept(local);
            String prepared = CatalogProtocol.prepareCatalogPayload(List.of(local)).payload();
            assertEquals(PublishedRouteComparison.Result.CHANGED,
                    PublishedRouteComparison.compare(prepared, published), "edit " + i);
        }

        String plain = CatalogProtocol.prepareCatalogPayload(List.of(plainRoute())).payload();
        WaypointGroup edited = plainRoute();
        edited.replaceWaypoints(moved(edited.waypoints(), 0, 0, 1, 0));
        assertEquals(PublishedRouteComparison.Result.CHANGED, PublishedRouteComparison.compare(
                CatalogProtocol.prepareCatalogPayload(List.of(edited)).payload(), plain));
    }

    @Test
    void missingOrUnreadablePublishedPayloadIsNeverSame() {
        String local = CatalogProtocol.prepareCatalogPayload(List.of(styledRoute())).payload();
        for (String published : new String[] {null, "", "not a route", "WP:!!!!", local.substring(0, local.length() / 2)}) {
            assertEquals(PublishedRouteComparison.Result.UNVERIFIED,
                    PublishedRouteComparison.compare(local, published), String.valueOf(published));
        }
        assertEquals(PublishedRouteComparison.Result.UNVERIFIED,
                PublishedRouteComparison.compare(null, local));
    }

    private static List<Waypoint> moved(List<Waypoint> waypoints, int index, int dx, int dy, int dz) {
        List<Waypoint> out = new ArrayList<>(waypoints);
        Waypoint waypoint = out.get(index);
        out.set(index, waypoint.translated(dx, dy, dz));
        return out;
    }

    private static List<Waypoint> recolored(List<Waypoint> waypoints) {
        List<Waypoint> out = new ArrayList<>(waypoints);
        out.set(2, out.get(2).withColor(0x123456));
        return out;
    }

    private static WaypointGroup styledRoute() {
        WaypointGroup route = WaypointGroup.create("Styled", "dwarven_mines");
        route.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        route.setStyleOverride(new WaypointStyle(Map.of("showWaypointDistances", "false",
                "waypointOutlineOpacity", "0.5", "lineOfSightOnly", "true")));
        route.add(new Waypoint(153, 129, 41, "teleport", 0x8000FF, Waypoint.FLAG_SUBWAYPOINT, 0.0));
        route.add(new Waypoint(110, 140, 332, "", 0xFF0000, 0, 0.0)
                .withStyleOverride(new WaypointStyle(Map.of("waypointOutlineThickness", "5.0",
                        "maxStaticWaypointRenderDistance", "10.0"))));
        route.add(new Waypoint(-118, 152, 357, "", 0x00FF00, 0, 0.0));
        return route;
    }

    private static WaypointGroup plainRoute() {
        WaypointGroup group = WaypointGroup.create("Gemstones", "crystal_hollows");
        group.add(new Waypoint(10, 70, -4, "Start", 0x44AA66, 0, 0.0));
        group.add(new Waypoint(14, 71, -2, "", 0x44AA66, 0, 0.0));
        group.add(new Waypoint(18, 72, 0, "End", 0x44AA66, 0, 0.0));
        return group;
    }
}
