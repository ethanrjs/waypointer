package com.babbur.waypointer.codec;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointStyle;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compact V11 bodies carry style objects as JSON text in the encoder's map iteration order, which
 * differs between JVMs, so catalog routes with styles failed to install for some players.
 */
class V11StyleKeyOrderTest {

    private static final Map<String, Integer> CATALOG_WAYPOINTS = Map.of(
            "7d1WlCr9KjtpspAZ-4hjkA", 45,
            "DQSEiS_RgzFAVsGjPbONUg", 21,
            "MruabKZA4_OACkt7uDJ5mw", 21,
            "WevIn_Z3hjhNyUBN7fg_-g", 42,
            "fSj8IKbitKUNqWZbYZegRQ", 43);

    @Test
    void installsTheCatalogRoutesThatWereRejected() throws Exception {
        List<String> lines = Files.readAllLines(
                Path.of(System.getProperty("waypointer.projectDir", "."), "src/test/resources/fixtures/v11-catalog-style-key-order-routes.txt"), StandardCharsets.UTF_8);
        assertEquals(CATALOG_WAYPOINTS.size(), lines.size());
        for (String line : lines) {
            String[] parts = line.split("\t", 2);
            V11Codec.Decoded decoded = CatalogCodec.decodeV11(parts[1]);
            assertEquals(1, decoded.groups().size(), parts[0]);
            assertEquals(CATALOG_WAYPOINTS.get(parts[0]), decoded.groups().getFirst().size(), parts[0]);
        }
    }

    @Test
    void theCatalogRoutesKeepTheirStyles() throws Exception {
        WaypointGroup diamond = catalogRoute("DQSEiS_RgzFAVsGjPbONUg");
        assertEquals("Diamond simplified", diamond.name());
        assertEquals(Map.of("showWaypointDistances", "false", "numberUnnamedWaypoints", "false",
                "waypointOutlineOpacity", "0.5", "lineOfSightOnly", "true",
                "waypointMarkerScale", "1.01", "waypointOutlineThickness", "2.0"), diamond.styleOverride().values());

        WaypointGroup veins = catalogRoute("WevIn_Z3hjhNyUBN7fg_-g");
        assertEquals(Map.of("waypointOutlineThickness", "5.0", "maxStaticWaypointRenderDistance", "10.0"),
                veins.get(1).styleOverride().values());
        assertEquals(List.of(-118, 155, 357), List.of(veins.get(3).x(), veins.get(3).y(), veins.get(3).z()));
    }

    @Test
    void acceptsStyleKeysInWhicheverOrderTheEncoderIterated() throws Exception {
        WaypointGroup route = styledRoute();
        byte[] here = V11CompactCodec.encode(List.of(route), "", List.of());
        JsonObject share = V11Codec.toJson(List.of(route), "", List.of());
        JsonObject written = share.getAsJsonArray("routes").get(0).getAsJsonObject();
        reverse(written.getAsJsonObject("styleOverride"));
        reverse(written.getAsJsonArray("waypoints").get(1).getAsJsonObject().getAsJsonObject("styleOverride"));
        byte[] elsewhere = V11CompactCodec.encodeShare(share);
        assertFalse(Arrays.equals(here, elsewhere), "another JVM writes different bytes for the same route");

        for (byte[] body : List.of(here, elsewhere)) {
            V11Codec.Decoded decoded = V11Codec.decode(code(body));
            WaypointGroup back = decoded.groups().getFirst();
            assertEquals(route.styleOverride(), back.styleOverride());
            assertEquals(route.waypoints(), back.waypoints());
        }
    }

    @Test
    void equalStylesEncodeIdenticallyWhateverOrderTheyWereBuiltIn() throws Exception {
        List<String> keys = List.of("showWaypointDistances", "numberUnnamedWaypoints", "waypointOutlineOpacity",
                "lineOfSightOnly", "waypointMarkerScale", "waypointOutlineThickness");
        List<List<String>> orders = new ArrayList<>();
        permutations(new ArrayList<>(), keys, orders);
        java.util.Set<String> bodies = new java.util.HashSet<>();
        for (List<String> order : orders) {
            Map<String, String> values = new java.util.LinkedHashMap<>();
            for (String key : order) values.put(key, key.length() % 2 == 0 ? "true" : "0.5");
            WaypointGroup route = styledRoute();
            route.setStyleOverride(new WaypointStyle(values));
            route.set(1, route.get(1).withStyleOverride(new WaypointStyle(values)));
            bodies.add(Arrays.toString(V11CompactCodec.encode(List.of(route), "", List.of())));
        }
        assertEquals(1, bodies.size(), orders.size() + " insertion orders");
    }

    private static void permutations(List<String> prefix, List<String> rest, List<List<String>> out) {
        if (rest.isEmpty()) {
            out.add(prefix);
            return;
        }
        for (String key : rest) {
            List<String> next = new ArrayList<>(prefix);
            next.add(key);
            List<String> remaining = new ArrayList<>(rest);
            remaining.remove(key);
            permutations(next, remaining, out);
        }
    }

    @Test
    void stillRejectsBodiesTheEncoderNeverWrites() throws Exception {
        byte[] body = V11CompactCodec.encode(List.of(styledRoute()), "", List.of());
        List<byte[]> broken = new ArrayList<>();
        broken.add(Arrays.copyOf(body, body.length + 1));
        byte[] trailing = Arrays.copyOf(body, body.length + 1);
        trailing[body.length] = 0x5A;
        broken.add(trailing);
        broken.add(Arrays.copyOf(body, body.length / 2));
        broken.add(Arrays.copyOf(body, 1));
        for (byte[] bad : broken) {
            assertThrows(IllegalArgumentException.class, () -> V11Codec.decode(code(bad)),
                    () -> "accepted " + bad.length + " of " + body.length + " bytes");
        }

        // The frame's checksum is what catches corruption; most flipped bits inside a re-framed
        // body still decode to something the encoder would not have written.
        int accepted = 0;
        int flips = 0;
        for (int i = 1; i < body.length; i++) {
            for (int bit = 0; bit < 8; bit++) {
                byte[] flipped = body.clone();
                flipped[i] ^= (byte) (1 << bit);
                flips++;
                try {
                    V11Codec.decode(code(flipped));
                    accepted++;
                } catch (IllegalArgumentException rejected) {
                }
            }
        }
        assertTrue(accepted * 10 < flips,accepted + " of " + flips + " flipped bodies decoded");
    }

    private static WaypointGroup catalogRoute(String id) throws Exception {
        for (String line : Files.readAllLines(
                Path.of(System.getProperty("waypointer.projectDir", "."), "src/test/resources/fixtures/v11-catalog-style-key-order-routes.txt"), StandardCharsets.UTF_8)) {
            if (line.startsWith(id + "\t")) return V11Codec.decode(line.substring(id.length() + 1)).groups().getFirst();
        }
        throw new AssertionError(id);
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

    private static void reverse(JsonObject object) {
        List<Map.Entry<String, JsonElement>> entries = new ArrayList<>(object.entrySet());
        for (Map.Entry<String, JsonElement> entry : entries) object.remove(entry.getKey());
        for (int i = entries.size() - 1; i >= 0; i--) object.add(entries.get(i).getKey(), entries.get(i).getValue());
    }

    private static String code(byte[] body) {
        return WaypointCodec.MAGIC + V10Transport.direct(body).transport();
    }
}
