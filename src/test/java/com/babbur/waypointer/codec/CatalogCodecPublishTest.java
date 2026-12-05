package com.babbur.waypointer.codec;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointStyle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Publishing must fall back to v11 rather than fail when the v9 self-check refuses its payload. */
class CatalogCodecPublishTest {

    @Test
    void aV9PayloadTheInstallCheckRefusesIsNotPublished() {
        List<WaypointGroup> groups = List.of(route(new Random(1), 12));
        String v9 = WaypointCodec.encodeCatalog(groups);
        assertTrue(CatalogCodec.installsAsSameRoutes(groups, v9));
        assertFalse(CatalogCodec.installsAsSameRoutes(groups, v9 + " "));
        assertFalse(CatalogCodec.installsAsSameRoutes(groups, v9 + "A"));
        assertFalse(CatalogCodec.installsAsSameRoutes(groups, WaypointCodec.MAGIC));
    }

    @Test
    void everyPublishedPayloadPassesTheInstallCheck() {
        Random random = new Random(1515);
        int v9 = 0;
        for (int round = 0; round < 300; round++) {
            List<WaypointGroup> groups = new ArrayList<>();
            for (int g = 0, count = 1 + random.nextInt(3); g < count; g++) {
                groups.add(route(random, 1 + random.nextInt(40)));
            }
            String payload = CatalogCodec.encode(groups);
            if (CatalogCodec.isV11(payload)) {
                assertEquals(groups.size(), CatalogCodec.decodeV11(payload).groups().size());
            } else {
                assertEquals(groups.size(), WaypointCodec.decodeCanonicalV9(payload).groups().size());
                v9++;
            }
        }
        assertTrue(v9 > 0);
    }

    @Test
    void routesTheV9EncoderRefusesArePublishedAsV11() {
        WaypointGroup formatted = route(new Random(7), 6);
        formatted.setName("§cRuby");
        List<WaypointGroup> groups = List.of(formatted);
        assertThrows(IllegalArgumentException.class, () -> WaypointCodec.encodeCatalog(groups));

        String payload = CatalogCodec.encode(groups);

        assertTrue(CatalogCodec.isV11(payload));
        assertEquals(formatted.size(), CatalogCodec.decodeV11(payload).groups().getFirst().size());
    }

    private static WaypointGroup route(Random random, int size) {
        WaypointGroup route = WaypointGroup.create(random.nextBoolean() ? "Route " + random.nextInt(99) : "",
                random.nextBoolean() ? "dwarven_mines" : "crystal_hollows");
        route.setGradientMode(WaypointGroup.GradientMode.values()[random.nextInt(3)]);
        if (random.nextInt(4) == 0) route.setDefaultRadius(1.5 + random.nextInt(4));
        if (random.nextInt(4) == 0) {
            route.setStyleOverride(new WaypointStyle(Map.of("showTracer", "false", "labelScale", "1.5")));
        }
        int x = random.nextInt(400) - 200;
        int z = random.nextInt(400) - 200;
        for (int i = 0; i < size; i++) {
            x += random.nextInt(21) - 10;
            z += random.nextInt(21) - 10;
            Waypoint point = new Waypoint(x, 60 + random.nextInt(80), z,
                    random.nextInt(3) == 0 ? "P" + i : "", random.nextInt(3) == 0 ? random.nextInt(0x1000000)
                    : Waypoint.DEFAULT_COLOR, random.nextInt(5) == 0 ? Waypoint.FLAG_SUBWAYPOINT : 0,
                    random.nextInt(6) == 0 ? 2.5 : 0.0);
            route.add(point);
        }
        return route;
    }
}
