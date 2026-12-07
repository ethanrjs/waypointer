package com.babbur.waypointer.mineshaft;

import com.babbur.waypointer.core.Zone;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Invariants of the Frozen Corpse spot list and tracker. The tracker is driven by seeded random
 * worlds: listed spots on a 30-block grid, corpses either on a listed spot (jitter up to 1.5) or
 * off-list at least 12 blocks from every spot and every other corpse. That is the physical model
 * (one corpse per spawn block); sightings closer together are the counterexample in the report.
 */
class FrozenCorpseInvariantTest {

    private static final FrozenCorpseTracker.SpotSight SEES_ALL = (x, y, z) -> true;

    private static final long SEED = 0xC0_45EL;
    private static final FrozenCorpseTracker.Type[] TYPES = FrozenCorpseTracker.Type.values();

    // ---- bundled spot list ----

    private static JsonObject rawLocations() throws Exception {
        try (InputStream in = FrozenCorpseSpots.class.getResourceAsStream(FrozenCorpseSpots.RESOURCE)) {
            assertNotNull(in, "bundled resource");
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonObject("locations");
        }
    }

    // Every bundled entry parses: no element is silently dropped by parseSpot, for every layout.
    @Test
    void everyBundledEntryParses() throws Exception {
        JsonObject raw = rawLocations();
        Map<String, List<FrozenCorpseSpots.Spot>> parsed = FrozenCorpseSpots.parse("{\"locations\":" + raw + "}");
        assertEquals(raw.keySet(), parsed.keySet());
        for (Map.Entry<String, JsonElement> e : raw.entrySet()) {
            assertTrue(e.getValue().isJsonArray(), e.getKey());
            assertEquals(e.getValue().getAsJsonArray().size(), parsed.get(e.getKey()).size(), e.getKey());
        }
    }

    // Crystal variants share one layout, so every _C entry holds the same spots; otherwise
    // forLayout(CRYSTAL) would depend on Map.copyOf's unspecified iteration order.
    @Test
    void crystalVariantsShareOneSpotList() throws Exception {
        Map<String, List<FrozenCorpseSpots.Spot>> parsed = FrozenCorpseSpots.parse("{\"locations\":" + rawLocations() + "}");
        Set<Set<FrozenCorpseSpots.Spot>> distinct = new HashSet<>();
        for (Map.Entry<String, List<FrozenCorpseSpots.Spot>> e : parsed.entrySet()) {
            if (e.getKey().endsWith("_C")) distinct.add(Set.copyOf(e.getValue()));
        }
        assertEquals(1, distinct.size(), "crystal variants disagree: " + distinct);
        assertEquals(distinct.iterator().next(), Set.copyOf(FrozenCorpseSpots.forLayout(Zone.MINESHAFT_CRYSTAL_LAYOUT_CODE)));
    }

    // No layout lists the same block twice (a duplicate would make two markers for one corpse).
    @Test
    void noDuplicateSpotsWithinALayout() throws Exception {
        Map<String, List<FrozenCorpseSpots.Spot>> parsed = FrozenCorpseSpots.parse("{\"locations\":" + rawLocations() + "}");
        for (Map.Entry<String, List<FrozenCorpseSpots.Spot>> e : parsed.entrySet()) {
            assertEquals(e.getValue().size(), new HashSet<>(e.getValue()).size(), e.getKey());
        }
    }

    // Every bundled key is a code the mod can ask for: its sidebar code resolves to a mineshaft zone
    // whose layout code is that key (or the shared crystal code for _C keys); and the Vanguard
    // exclusion names a real layout.
    @Test
    void everyBundledKeyIsAReachableLayout() throws Exception {
        Set<String> codes = new HashSet<>();
        for (Zone z : Zone.knownZones()) {
            String code = Zone.mineshaftLayoutCode(z.id());
            if (code != null) codes.add(code);
        }
        assertTrue(codes.contains(FrozenCorpseSpots.VANGUARD_LAYOUT));
        for (String key : rawLocations().keySet()) {
            Zone zone = Zone.tryResolveMineshaftTypeFromSidebarBlob(key);
            assertNotNull(zone, key);
            String expected = key.endsWith("_C") ? Zone.MINESHAFT_CRYSTAL_LAYOUT_CODE : key;
            assertEquals(expected, Zone.mineshaftLayoutCode(zone.id()), key);
        }
        assertTrue(FrozenCorpseSpots.forLayout(FrozenCorpseSpots.VANGUARD_LAYOUT).isEmpty());
        assertTrue(FrozenCorpseSpots.forLayout((String) null).isEmpty());
    }

    // A corpse standing on any bundled spot marks exactly that spot found (spots are distinct enough
    // for nearest-match), for every layout the mod uses.
    @Test
    void aCorpseOnABundledSpotFindsThatSpot() {
        Set<String> layouts = new HashSet<>();
        for (Zone z : Zone.knownZones()) {
            String code = Zone.mineshaftLayoutCode(z.id());
            if (code != null) layouts.add(code);
        }
        for (String layout : layouts) {
            List<FrozenCorpseSpots.Spot> spots = FrozenCorpseSpots.forLayout(layout);
            for (FrozenCorpseSpots.Spot spot : spots) {
                FrozenCorpseTracker t = new FrozenCorpseTracker();
                t.reset(layout, spots);
                t.tick(1e6, 0, 1e6, 5, List.of(new FrozenCorpseTracker.Sighting(
                        spot.x() + 0.5, spot.y(), spot.z() + 0.5, FrozenCorpseTracker.Type.LAPIS)), null, SEES_ALL);
                List<FrozenCorpseTracker.Marker> found = t.markers().stream()
                        .filter(m -> m.state() == FrozenCorpseTracker.State.FOUND).toList();
                assertEquals(1, found.size(), layout + " " + spot);
                assertEquals(spot, new FrozenCorpseSpots.Spot(found.getFirst().x(), found.getFirst().y(), found.getFirst().z()));
                assertEquals(spots.size(), t.markers().size(), layout);
            }
        }
    }

    // parseSpot reads back what x:y:z formatting wrote for any ints, and never throws on junk.
    @Test
    void parseSpotRoundTripsAndIsTotal() {
        Random r = new Random(SEED);
        for (int i = 0; i < 20_000; i++) {
            int x = r.nextInt(), y = r.nextInt(), z = r.nextInt();
            assertEquals(new FrozenCorpseSpots.Spot(x, y, z), FrozenCorpseSpots.parseSpot(x + ":" + y + ":" + z));
            StringBuilder junk = new StringBuilder();
            int len = r.nextInt(16);
            for (int k = 0; k < len; k++) junk.append(":- 0123456789a§".charAt(r.nextInt(15)));
            assertDoesNotThrow(() -> FrozenCorpseSpots.parseSpot(junk.toString()));
        }
        assertNull(FrozenCorpseSpots.parseSpot(null));
    }

    // ---- tracker ----

    private record World(List<FrozenCorpseSpots.Spot> spots, List<FrozenCorpseTracker.Sighting> corpses) {}

    private static World world(Random r) {
        int n = 1 + r.nextInt(6);
        List<FrozenCorpseSpots.Spot> spots = new ArrayList<>();
        for (int i = 0; i < n; i++) spots.add(new FrozenCorpseSpots.Spot(i * 30, 10 + r.nextInt(5), (i % 2) * 30));
        List<FrozenCorpseTracker.Sighting> corpses = new ArrayList<>();
        for (FrozenCorpseSpots.Spot s : spots) {
            if (r.nextInt(3) == 0) continue;
            corpses.add(new FrozenCorpseTracker.Sighting(
                    s.x() + 0.5 + (r.nextDouble() - 0.5) * 2, s.y() + r.nextDouble(), s.z() + 0.5 + (r.nextDouble() - 0.5) * 2,
                    TYPES[r.nextInt(TYPES.length)]));
        }
        int extras = r.nextInt(3);
        for (int i = 0; i < extras; i++) {
            // Off-list corpses sit on a separate row 15 blocks from the grid and 30 apart.
            corpses.add(new FrozenCorpseTracker.Sighting(i * 30 + 15.25, 12, -15.75, TYPES[r.nextInt(TYPES.length)]));
        }
        return new World(spots, corpses);
    }

    private static Map<FrozenCorpseTracker.Type, Integer> spawnedCounts(World w, Random r) {
        if (r.nextInt(3) == 0) return null;
        Map<FrozenCorpseTracker.Type, Integer> counts = new EnumMap<>(FrozenCorpseTracker.Type.class);
        for (FrozenCorpseTracker.Sighting c : w.corpses()) counts.merge(c.type(), 1, Integer::sum);
        return counts;
    }

    private static List<FrozenCorpseTracker.Sighting> visible(World w, Random r) {
        List<FrozenCorpseTracker.Sighting> out = new ArrayList<>();
        for (FrozenCorpseTracker.Sighting c : w.corpses()) if (r.nextInt(3) == 0) out.add(c);
        return out;
    }

    private static String key(FrozenCorpseTracker.Marker m) {
        return m.x() + "," + m.y() + "," + m.z();
    }

    // Over 2k seeded runs of 40 ticks: a spot never returns to POSSIBLE and FOUND is never lost;
    // FOUND markers carry a type and POSSIBLE ones none; markers never exceed spots + sightings;
    // tick's return value is true exactly when the marker list changed.
    @Test
    void markerStatesOnlyMoveForward() {
        Random r = new Random(SEED + 1);
        for (int run = 0; run < 2_000; run++) {
            World w = world(r);
            FrozenCorpseTracker t = new FrozenCorpseTracker();
            t.reset("TEST", w.spots());
            Map<String, FrozenCorpseTracker.State> last = new HashMap<>();
            for (FrozenCorpseTracker.Marker m : t.markers()) last.put(key(m), m.state());
            int sightingsSoFar = 0;
            for (int tick = 0; tick < 40; tick++) {
                List<FrozenCorpseTracker.Sighting> seen = visible(w, r);
                sightingsSoFar += seen.size();
                List<FrozenCorpseTracker.Marker> before = t.markers();
                double px = r.nextInt(200) - 20, pz = r.nextInt(80) - 30;
                boolean changed = t.tick(px, 12, pz, r.nextInt(8) - 1, seen, spawnedCounts(w, r), SEES_ALL);
                List<FrozenCorpseTracker.Marker> after = t.markers();
                assertEquals(!before.equals(after), changed, "changed flag");
                assertTrue(after.size() <= w.spots().size() + sightingsSoFar);
                Set<String> present = new HashSet<>();
                for (FrozenCorpseTracker.Marker m : after) {
                    present.add(key(m));
                    assertEquals(m.state() == FrozenCorpseTracker.State.FOUND, m.type() != null, m.toString());
                    assertNotEquals(FrozenCorpseTracker.State.RULED_OUT, m.state());
                    FrozenCorpseTracker.State prev = last.get(key(m));
                    if (prev == FrozenCorpseTracker.State.FOUND) assertEquals(FrozenCorpseTracker.State.FOUND, m.state());
                    if (m.state() == FrozenCorpseTracker.State.POSSIBLE) {
                        assertTrue(prev == null || prev == FrozenCorpseTracker.State.POSSIBLE, "back to possible");
                    }
                    last.put(key(m), m.state());
                }
                for (Map.Entry<String, FrozenCorpseTracker.State> e : last.entrySet()) {
                    if (present.contains(e.getKey())) continue;
                    assertNotEquals(FrozenCorpseTracker.State.FOUND, e.getValue(), "found spot vanished");
                    e.setValue(FrozenCorpseTracker.State.RULED_OUT);
                }
            }
        }
    }

    // A spot is ruled out only if (a) the player spent at least EXPLORE_TICKS (each tick counting
    // max(1, ticks)) within EXPLORE_RADIUS of it, or (b) in that tick the tab list's spawned counts
    // were all met by FOUND markers. 2k seeded runs of 40 ticks.
    @Test
    void spotsAreRuledOutOnlyWhenJustified() {
        Random r = new Random(SEED + 2);
        int byExploring = 0, byAllFound = 0;
        for (int run = 0; run < 2_000; run++) {
            World w = world(r);
            FrozenCorpseTracker t = new FrozenCorpseTracker();
            t.reset("TEST", w.spots());
            Map<FrozenCorpseSpots.Spot, Integer> nearTicks = new HashMap<>();
            for (int tick = 0; tick < 40; tick++) {
                double px = r.nextInt(200) - 20, py = 12, pz = r.nextInt(80) - 30;
                if (r.nextBoolean()) {
                    // Walk near a spot half the time so exploration actually happens.
                    FrozenCorpseSpots.Spot s = w.spots().get(r.nextInt(w.spots().size()));
                    px = s.x() + r.nextInt(17) - 8;
                    pz = s.z() + r.nextInt(17) - 8;
                }
                int ticks = r.nextInt(8) - 1;
                Set<String> before = new HashSet<>();
                for (FrozenCorpseTracker.Marker m : t.markers()) before.add(key(m));
                for (FrozenCorpseSpots.Spot s : w.spots()) {
                    double dx = s.x() + 0.5 - px, dy = s.y() + 0.5 - py, dz = s.z() + 0.5 - pz;
                    if (dx * dx + dy * dy + dz * dz <= FrozenCorpseTracker.EXPLORE_RADIUS * FrozenCorpseTracker.EXPLORE_RADIUS) {
                        nearTicks.merge(s, Math.max(1, ticks), Integer::sum);
                    }
                }
                Map<FrozenCorpseTracker.Type, Integer> spawned = spawnedCounts(w, r);
                t.tick(px, py, pz, ticks, visible(w, r), spawned, SEES_ALL);
                List<FrozenCorpseTracker.Marker> after = t.markers();
                Map<FrozenCorpseTracker.Type, Integer> found = new EnumMap<>(FrozenCorpseTracker.Type.class);
                Set<String> present = new HashSet<>();
                for (FrozenCorpseTracker.Marker m : after) {
                    present.add(key(m));
                    if (m.state() == FrozenCorpseTracker.State.FOUND) found.merge(m.type(), 1, Integer::sum);
                }
                boolean allFound = spawned != null && !spawned.isEmpty() && spawned.entrySet().stream()
                        .allMatch(e -> found.getOrDefault(e.getKey(), 0) >= e.getValue());
                for (FrozenCorpseSpots.Spot s : w.spots()) {
                    String k = s.x() + "," + s.y() + "," + s.z();
                    if (before.contains(k) && !present.contains(k)) {
                        boolean explored = nearTicks.getOrDefault(s, 0) >= FrozenCorpseTracker.EXPLORE_TICKS;
                        assertTrue(allFound || explored, "ruled out without reason: " + s);
                        if (allFound) byAllFound++;
                        else byExploring++;
                    }
                }
            }
        }
        assertTrue(byExploring > 20 && byAllFound > 100, byExploring + " / " + byAllFound);
    }

    // Within one tick, the order of sightings does not matter: every permutation of up to 5
    // sightings (exhaustive, 120 orders) gives the same marker set and the same changed flag.
    // 400 seeded worlds, each from a random prior state.
    @Test
    void sightingOrderWithinATickDoesNotMatter() {
        Random r = new Random(SEED + 3);
        int multi = 0;
        for (int run = 0; run < 400; run++) {
            World w = world(r);
            List<FrozenCorpseTracker.Sighting> sightings = new ArrayList<>(w.corpses());
            while (sightings.size() > 5) sightings.removeLast();
            if (sightings.size() >= 3) multi++;
            List<FrozenCorpseTracker.Sighting> warmup = visible(w, r);
            long warmSeed = r.nextLong();
            Map<FrozenCorpseTracker.Type, Integer> spawned = spawnedCounts(w, r);
            Set<FrozenCorpseTracker.Marker> reference = null;
            Boolean referenceChanged = null;
            for (List<FrozenCorpseTracker.Sighting> order : permutations(sightings)) {
                FrozenCorpseTracker t = new FrozenCorpseTracker();
                t.reset("TEST", w.spots());
                Random warm = new Random(warmSeed);
                t.tick(warm.nextInt(200) - 20, 12, warm.nextInt(80) - 30, 10, warmup, null, SEES_ALL);
                boolean changed = t.tick(500, 12, 500, 5, order, spawned, SEES_ALL);
                Set<FrozenCorpseTracker.Marker> markers = Set.copyOf(t.markers());
                if (reference == null) {
                    reference = markers;
                    referenceChanged = changed;
                } else {
                    assertEquals(reference, markers, "order " + order);
                    assertEquals(referenceChanged, changed, "order " + order);
                }
            }
        }
        assertTrue(multi > 100, "worlds with 3+ sightings: " + multi);
    }

    private static <T> List<List<T>> permutations(List<T> items) {
        List<List<T>> out = new ArrayList<>();
        permute(new ArrayList<>(items), 0, out);
        return out;
    }

    private static <T> void permute(List<T> items, int k, List<List<T>> out) {
        if (k == items.size()) {
            out.add(List.copyOf(items));
            return;
        }
        for (int i = k; i < items.size(); i++) {
            java.util.Collections.swap(items, k, i);
            permute(items, k + 1, out);
            java.util.Collections.swap(items, k, i);
        }
    }

    // Seeing the same corpses again with the player far away changes nothing (no marker churn).
    @Test
    void repeatingASightingIsQuiet() {
        Random r = new Random(SEED + 4);
        for (int run = 0; run < 2_000; run++) {
            World w = world(r);
            FrozenCorpseTracker t = new FrozenCorpseTracker();
            t.reset("TEST", w.spots());
            List<FrozenCorpseTracker.Sighting> seen = visible(w, r);
            t.tick(500, 12, 500, 5, seen, null, SEES_ALL);
            List<FrozenCorpseTracker.Marker> once = t.markers();
            assertFalse(t.tick(500, 12, 500, 5, seen, null, SEES_ALL));
            assertEquals(once, t.markers());
        }
    }

    // reset fully clears state: after any history, reset behaves exactly like a fresh tracker on the
    // same inputs; clear leaves no layout, no markers and an inert tick. 1k seeded histories.
    @Test
    void resetForgetsEverything() {
        Random r = new Random(SEED + 5);
        for (int run = 0; run < 1_000; run++) {
            World w = world(r);
            FrozenCorpseTracker used = new FrozenCorpseTracker();
            used.reset("OLD", world(r).spots());
            for (int i = 0; i < 20; i++) {
                used.tick(r.nextInt(200) - 20, 12, r.nextInt(80) - 30, 5, visible(w, r), spawnedCounts(w, r), SEES_ALL);
            }
            used.reset("NEW", w.spots());
            FrozenCorpseTracker fresh = new FrozenCorpseTracker();
            fresh.reset("NEW", w.spots());
            assertEquals(fresh.markers(), used.markers());
            assertEquals(fresh.layout(), used.layout());
            long seed = r.nextLong();
            Random a = new Random(seed), b = new Random(seed);
            for (int i = 0; i < 20; i++) {
                boolean ca = used.tick(a.nextInt(200) - 20, 12, a.nextInt(80) - 30, 5, visible(w, a), spawnedCounts(w, a), SEES_ALL);
                boolean cb = fresh.tick(b.nextInt(200) - 20, 12, b.nextInt(80) - 30, 5, visible(w, b), spawnedCounts(w, b), SEES_ALL);
                assertEquals(cb, ca);
                assertEquals(fresh.markers(), used.markers());
            }
            used.clear();
            assertNull(used.layout());
            assertTrue(used.markers().isEmpty());
            assertFalse(used.tick(0, 12, 0, 5, w.corpses(), spawnedCounts(w, r), SEES_ALL));
            assertTrue(used.markers().isEmpty());
        }
    }

    // Counterexample found by this suite, now fixed: two corpses by one spot flipped its type.
    @org.junit.jupiter.api.Test
    void twoCorpsesNearOneSpotBothStayFoundWithoutChurn() {
        FrozenCorpseTracker tracker = new FrozenCorpseTracker();
        tracker.reset("X", java.util.List.of(new FrozenCorpseSpots.Spot(0, 10, 0)));
        var sightings = java.util.List.of(
                new FrozenCorpseTracker.Sighting(0.5, 10.5, 0.5, FrozenCorpseTracker.Type.LAPIS),
                new FrozenCorpseTracker.Sighting(1.5, 10.5, 0.5, FrozenCorpseTracker.Type.UMBER));
        org.junit.jupiter.api.Assertions.assertTrue(tracker.tick(500, 10, 0, 5, sightings, null, SEES_ALL));
        org.junit.jupiter.api.Assertions.assertFalse(tracker.tick(500, 10, 0, 5, sightings, null, SEES_ALL));
        org.junit.jupiter.api.Assertions.assertEquals(2, tracker.markers().size());
    }
}
