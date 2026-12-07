package com.babbur.waypointer.core;

import com.babbur.waypointer.dungeon.data.DungeonRoomData;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Invariants of route and waypoint IDs: what format writes, parse reads back. */
class RouteIdsInvariantTest {

    private static final int[] NUMBERS = numbers();

    /** 1..130 (every digit-count boundary up to three digits) plus large values up to the cap. */
    private static int[] numbers() {
        List<Integer> out = new ArrayList<>();
        for (int n = 1; n <= 130; n++) out.add(n);
        for (int n : new int[]{999, 1000, 1001, 65_535, 1_000_000, 123_456_789, RouteIds.MAX_ROUTE_NUMBER}) out.add(n);
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Every zone a route can really be in: known zones, dungeon rooms, listed IDs, and raw Hypixel modes. */
    private static Set<String> reachableZones() {
        Set<String> zones = new LinkedHashSet<>();
        for (Zone zone : Zone.knownZones()) zones.add(zone.id());
        for (var room : DungeonRoomData.allEntries()) zones.add(room.id());
        zones.addAll(RouteIds.shortNames().keySet());
        zones.addAll(List.of("mining_1", "mining_3", "combat_1", "farming_1", "foraging_2", "fishing_1",
                "dynamic", "some_new_island", "custom_island_name", "mineshaft_ruby_crystal",
                "great_glacite_lake", "unknown", "a", "z9", "x-y", "_", "123"));
        return zones;
    }

    // parse(routeId(g)) names g's zone and number, and find() resolves it back to g, for every
    // reachable zone (known zones, all dungeon rooms, listed IDs, Hypixel mode IDs) and 137 route
    // numbers from 1 to MAX_ROUTE_NUMBER.
    @Test
    void parseInvertsRouteIdForEveryReachableZone() {
        for (String zone : reachableZones()) {
            for (int number : NUMBERS) {
                WaypointGroup group = WaypointGroup.create("R", zone);
                group.setRouteNumber(number);
                String id = RouteIds.routeId(group);
                assertNotNull(id, zone);
                RouteIds.Reference reference = RouteIds.parse(id);
                assertNotNull(reference, id);
                assertEquals(group.zoneId(), reference.zoneId(), id);
                assertEquals(number, reference.routeNumber(), id);
                assertFalse(reference.hasWaypoint(), id);
                assertSame(group, RouteIds.find(List.of(group), reference), id);
                assertEquals(reference, RouteIds.parse("  " + id.toUpperCase() + "  "), "case/space " + id);
            }
        }
    }

    // Different (zone, number) pairs never share an ID: format is injective over every reachable
    // zone (aliases such as mineshaft_ruby_crystal count as their canonical zone) and the 137
    // numbers, about 37k IDs.
    @Test
    void routeIdsAreUnique() {
        java.util.Map<String, String> owner = new java.util.HashMap<>();
        for (String zone : reachableZones()) {
            for (int number : NUMBERS) {
                WaypointGroup group = WaypointGroup.create("R", zone);
                group.setRouteNumber(number);
                String key = group.zoneId() + "#" + number;
                String previous = owner.putIfAbsent(RouteIds.routeId(group), key);
                assertTrue(previous == null || previous.equals(key),
                        RouteIds.routeId(group) + " names both " + previous + " and " + key);
            }
        }
    }

    // Waypoint IDs: parse(waypointId(g, i)) gives g's route and exactly the editor label of i, for
    // every index of routes of 1..40 waypoints with every main/subwaypoint pattern of length <= 8
    // and seeded patterns beyond, in letter-ending and digit-ending zones.
    @Test
    void parseInvertsWaypointIds() {
        for (String zone : List.of("crystal_hollows_structure_mines_of_divan", "dungeon_f7", "hub", "123", "atlas")) {
            for (int size = 1; size <= 8; size++) {
                for (int mask = 0; mask < 1 << size; mask++) checkWaypointIds(zone, size, mask);
            }
            java.util.Random random = new java.util.Random(zone.hashCode());
            for (int round = 0; round < 50; round++) {
                checkWaypointIds(zone, 9 + random.nextInt(32), random.nextLong());
            }
        }
    }

    private static void checkWaypointIds(String zone, int size, long subMask) {
        WaypointGroup group = WaypointGroup.create("R", zone);
        for (int i = 0; i < size; i++) {
            Waypoint waypoint = Waypoint.at(i, 70, i);
            if ((subMask >>> i & 1) != 0) waypoint = waypoint.withSubwaypoint(true);
            group.add(waypoint);
        }
        group.setRouteNumber(3);
        for (int i = 0; i < size; i++) {
            String id = RouteIds.waypointId(group, i);
            assertNotNull(id);
            RouteIds.Reference reference = RouteIds.parse(id);
            assertNotNull(reference, id);
            assertEquals(group.zoneId(), reference.zoneId(), id);
            assertEquals(3, reference.routeNumber(), id);
            assertEquals(group.displayIndexLabel(i).substring(1), reference.waypointLabel(), id);
        }
        assertNull(RouteIds.waypointId(group, size));
        assertNull(RouteIds.waypointId(group, -1));
    }

    // Zone-only IDs: parse(routePrefixForZone(z) minus a trailing colon) names zone z's only route,
    // for every listed zone and room, and zone-less IDs fill in the current zone.
    @Test
    void zoneOnlyAndZonelessIdsResolve() {
        for (String zone : RouteIds.shortNames().keySet()) {
            String prefix = RouteIds.routePrefixForZone(zone);
            String bare = prefix.endsWith(":") ? prefix.substring(0, prefix.length() - 1) : prefix;
            RouteIds.Reference reference = RouteIds.parse(bare);
            assertNotNull(reference, bare);
            assertTrue(reference.anyRoute(), bare);
            assertEquals(Zone.canonicalId(zone), reference.zoneId(), bare);
            WaypointGroup only = WaypointGroup.create("Only", zone);
            only.setRouteNumber(5);
            assertSame(only, RouteIds.find(List.of(only), reference), bare);
            RouteIds.Reference zoneless = RouteIds.parse("@5").inZone(zone);
            assertEquals(RouteIds.parse(prefix + "5").zoneId(), zoneless.zoneId(), zone);
            assertEquals(5, zoneless.routeNumber(), zone);
        }
    }

    // shortName and zoneId are mutually inverse on the listed names: zoneId(shortName(z)) is z's
    // canonical ID for every listed zone and room, and for unlisted zones shortName is the identity.
    @Test
    void shortNamesInvertForListedZones() {
        for (String zone : RouteIds.shortNames().keySet()) {
            assertEquals(Zone.canonicalId(zone), RouteIds.zoneId(RouteIds.shortName(zone)), zone);
        }
        for (String zone : List.of("some_new_island", "mining_3", "a", "z9")) {
            assertEquals(zone, RouteIds.shortName(zone));
            assertEquals(zone, RouteIds.zoneId(zone));
        }
    }

    // Exhaustive over every zone ID of length 1..4 over {a, f, m, s, 1, 2, 7, _, -} (7380 IDs) and
    // route numbers 1..12: parse(routeId) names the route, even where short name and number run
    // into a listed name (zone f, route 7).
    @Test
    void parseInvertsRouteIdForSmallUnlistedZones() {
        char[] alphabet = {'a', 'f', 'm', 's', '1', '2', '7', '_', '-'};
        int checked = 0;
        for (int length = 1; length <= 4; length++) {
            int total = (int) Math.pow(alphabet.length, length);
            for (int n = 0; n < total; n++) {
                StringBuilder zone = new StringBuilder();
                int rest = n;
                for (int i = 0; i < length; i++) {
                    zone.append(alphabet[rest % alphabet.length]);
                    rest /= alphabet.length;
                }
                for (int number = 1; number <= 12; number++) {
                    WaypointGroup group = WaypointGroup.create("R", zone.toString());
                    group.setRouteNumber(number);
                    String id = RouteIds.routeId(group);
                    assertNotNull(id, zone.toString());
                    RouteIds.Reference reference = RouteIds.parse(id);
                    assertNotNull(reference, id);
                    assertSame(group, RouteIds.find(List.of(group), reference), id);
                    checked++;
                }
            }
        }
        assertTrue(checked > 80_000);
    }

    // A crafted zone whose ID is a listed short name (mod), or such a name with numbers added
    // (mod-2, mod-2-2), sits beside the listed zone with the same route numbers: every route has
    // its own ID and that ID finds it, for every listed short name and numbers 1..3.
    @Test
    void routesOfZonesNamedLikeShortNamesKeepTheirOwnIds() {
        for (var entry : RouteIds.shortNames().entrySet()) {
            String name = entry.getValue();
            List<WaypointGroup> groups = new ArrayList<>();
            for (String zone : List.of(entry.getKey(), name, name + "-2", name + "-2-2", name + "-3")) {
                for (int number = 1; number <= 3; number++) {
                    WaypointGroup group = WaypointGroup.create("R", zone);
                    group.setRouteNumber(number);
                    if (groups.stream().noneMatch(g -> g.zoneId().equals(group.zoneId())
                            && g.routeNumber() == group.routeNumber())) {
                        groups.add(group);
                    }
                }
            }
            Set<String> ids = new HashSet<>();
            for (WaypointGroup group : groups) {
                String id = RouteIds.routeId(group);
                assertNotNull(id, group.zoneId());
                assertTrue(ids.add(id), id + " names two routes");
                assertSame(group, RouteIds.find(groups, RouteIds.parse(id)), id);
            }
        }
    }
}
