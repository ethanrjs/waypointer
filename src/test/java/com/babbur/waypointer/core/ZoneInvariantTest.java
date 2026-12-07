package com.babbur.waypointer.core;

import com.babbur.waypointer.crystal.CrystalHollowsStructureZones;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Invariants of {@link Zone} that its callers rely on but the class does not state. Known zones are
 * checked exhaustively; arbitrary strings come from a fixed-seed generator.
 */
class ZoneInvariantTest {

    private static final long SEED = 0x5EED_2026L;
    private static final int RANDOM_CASES = 20_000;

    /** Fragments that steer random strings towards the branches Zone special-cases. */
    private static final String[] FRAGMENTS = {
            "mineshaft", "mineshaft_", "_crystal", "crystal", "dungeon", "dungeon_m", "dungeon_f",
            "foraging_3", "great_glacite_lake", "glacite_tunnels", "dwarven_base_camp", "unknown",
            "private_world", "Mineshaft: ", "Topaz 1", "TOPA_1", "RUBY_C", "Catacombs", "Galatea",
            "crystal_hollows_structure_", "Littlefoot's Den", "Kuudra", "_", " ", "  ", "-", "'",
            "\u00A7a", "\u00A7", "\t", "\n", "İ", "ß", "ﬁ", "é", "Ω", "🎃", " ", " ", "7",
            "M7", "F1", "İ", "ı", "K", "Σ"
    };

    /**
     * Characters of trim() that are not whitespace (U+0000-U+0008, U+000E-U+001B). A string made only
     * of these and whitespace is not blank yet trims to empty; that slice is the counterexample in
     * the report and is kept out of the random domain here.
     */
    private static boolean trimsToEmptyWithoutBeingBlank(String s) {
        return s != null && !s.isBlank() && s.trim().isEmpty();
    }

    private static String randomString(Random r) {
        int parts = r.nextInt(5);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts; i++) {
            switch (r.nextInt(4)) {
                case 0 -> sb.append(FRAGMENTS[r.nextInt(FRAGMENTS.length)]);
                case 1 -> sb.append((char) ('a' + r.nextInt(26)));
                case 2 -> sb.append((char) r.nextInt(0x3000));
                default -> {
                    String f = FRAGMENTS[r.nextInt(FRAGMENTS.length)];
                    sb.append(r.nextBoolean() ? f.toUpperCase(Locale.ROOT) : f);
                }
            }
        }
        return sb.toString();
    }

    private static List<String> domain() {
        List<String> out = new ArrayList<>();
        out.add(null);
        out.add("");
        out.add(" ");
        for (Zone z : Zone.knownZones()) {
            out.add(z.id());
            out.add(z.displayName());
            out.add(z.id().toUpperCase(Locale.ROOT));
            out.add("  " + z.id() + "\t");
        }
        for (String f : FRAGMENTS) out.add(f);
        Random r = new Random(SEED);
        for (int i = 0; i < RANDOM_CASES; i++) {
            String s = randomString(r);
            if (!trimsToEmptyWithoutBeingBlank(s)) out.add(s);
        }
        return out;
    }

    // canonicalId(canonicalId(s)) == canonicalId(s): every rewrite rule lands on a fixed point of the
    // others. Domain: known ids/names and 20k seeded strings (minus the trims-to-empty slice).
    @Test
    void canonicalIdIsIdempotent() {
        for (String s : domain()) {
            String once = Zone.canonicalId(s);
            assertEquals(once, Zone.canonicalId(once), () -> "input " + escape(s));
        }
    }

    // A Zone's id is always canonical and never blank, whatever id the constructor was given.
    @Test
    void constructedZoneIdIsCanonicalAndNonBlank() {
        for (String s : domain()) {
            Zone z = new Zone(s, "x");
            assertFalse(z.id().isBlank(), () -> "input " + escape(s));
            assertEquals(z.id(), Zone.canonicalId(z.id()), () -> "input " + escape(s));
            assertFalse(z.displayName() == null || z.displayName().isBlank(), () -> "input " + escape(s));
        }
    }

    // fromId is total and a projection: fromId(fromId(s).id()) == fromId(s), so a stored zone id
    // reloads to the same zone it was saved from.
    @Test
    void fromIdIsAProjection() {
        for (String s : domain()) {
            Zone z = Zone.fromId(s);
            assertNotNull(z);
            assertEquals(z, Zone.fromId(z.id()), () -> "input " + escape(s));
        }
    }

    // Every known zone survives a save/load through its id, also with case and padding noise.
    @Test
    void everyKnownZoneRoundTripsThroughItsId() {
        for (Zone z : Zone.knownZones()) {
            assertEquals(z, Zone.fromId(z.id()));
            assertEquals(z, Zone.fromId(z.id().toUpperCase(Locale.ROOT)));
            assertEquals(z, Zone.fromId(" " + z.id() + " "));
            assertEquals(z.id(), Zone.canonicalId(z.id()));
        }
    }

    // Known zones are a set: no two share an id (the editor lists them keyed by id).
    @Test
    void knownZoneIdsAreUnique() {
        Set<String> ids = new HashSet<>();
        for (Zone z : Zone.knownZones()) assertTrue(ids.add(z.id()), z.id());
    }

    // Display-name resolution agrees with id resolution: typing a known zone's display name finds the
    // same zone as its id. Structure zones are excluded by design (they never resolve from names);
    // mineshaft_littlefoots_den is the counterexample in the report and is excluded here.
    @Test
    void displayNameResolutionAgreesWithIdResolution() {
        Set<String> reportedCounterexamples = Set.of("mineshaft_littlefoots_den");
        for (Zone z : Zone.knownZones()) {
            if (CrystalHollowsStructureZones.isStructureZone(z.id())) continue;
            if (reportedCounterexamples.contains(z.id())) continue;
            assertEquals(z, Zone.resolveFromDisplayName(z.displayName()), z.id());
            assertEquals(z.id(), Zone.resolveFromDisplayName(
                    "  " + z.displayName().toUpperCase(Locale.ROOT) + " ").id(), z.id());
        }
    }

    // Whatever resolveFromDisplayName returns has a canonical id, so it is stable under fromId's
    // canonicalisation (ids only differ in display name, never in identity).
    @Test
    void displayNameResolutionYieldsCanonicalIds() {
        for (String s : domain()) {
            Zone z = Zone.resolveFromDisplayName(s);
            if (s == null || s.isBlank()) {
                assertNull(z);
                continue;
            }
            assertNotNull(z, () -> escape(s));
            assertEquals(z.id(), Zone.fromId(z.id()).id(), () -> escape(s));
        }
    }

    // No resolution entry point throws on any string (they all run on server- or user-provided text).
    @Test
    void resolutionNeverThrows() {
        List<String> d = domain();
        Random r = new Random(SEED + 1);
        Zone dwarven = Zone.fromId("dwarven_mines");
        Zone unknownShaft = Zone.fromId("mineshaft_unknown");
        for (String s : d) {
            String t = d.get(r.nextInt(d.size()));
            assertDoesNotThrow(() -> {
                Zone.resolve("SKYBLOCK", s, t);
                Zone.resolve(s, t, s);
                Zone.resolveFromDisplayName(s);
                Zone.fromId(s);
                Zone.canonicalId(s);
                Zone.routeZoneKey(s);
                Zone.sharesRoutes(s, t);
                Zone.mineshaftLayoutCode(s);
                Zone.isSpecificMineshaftZone(s);
                Zone.isCatacombsFloor(s);
                Zone.shouldRetargetImportedZone(s, t);
                Zone.tryResolveMineshaftTypeFromSidebarBlob(s);
                Zone.tryResolveDwarvenSubAreaFromSidebarBlob(s);
                Zone.refineIfDwarvenMinesContext(dwarven, s);
                Zone.refineIfDwarvenMinesContext(unknownShaft, s);
            }, () -> escape(s) + " / " + escape(t));
        }
    }

    // resolve answers null exactly for non-SkyBlock servers, and otherwise a zone whose id is canonical.
    @Test
    void packetResolutionIsNullOnlyOffSkyBlock() {
        List<String> d = domain();
        Random r = new Random(SEED + 2);
        for (String map : d) {
            String mode = d.get(r.nextInt(d.size()));
            assertNull(Zone.resolve("PROTOTYPE", map, mode));
            assertNull(Zone.resolve(null, map, mode));
            Zone z = Zone.resolve(r.nextBoolean() ? "SKYBLOCK" : "skyblock", map, mode);
            assertNotNull(z);
            assertEquals(z.id(), Zone.canonicalId(z.id()), () -> escape(map) + " / " + escape(mode));
        }
    }

    // sharesRoutes is an equivalence on non-null ids (reflexive, symmetric, transitive), because it
    // reduces to equality of routeZoneKey. Checked on all triples of a 90-id pool.
    @Test
    void sharesRoutesIsAnEquivalence() {
        List<String> pool = new ArrayList<>();
        for (Zone z : Zone.knownZones()) pool.add(z.id());
        pool.addAll(List.of("DUNGEON_M7", "dungeon_m7", " dungeon_f7 ", "Dungeon_M1", "dungeon_m10",
                "dungeon_m", "mineshaft", "MINESHAFT", "mineshaft_ruby_crystal", "great_glacite_lake",
                "foraging_3", "unknown", "", " ", "dungeon_mx"));
        Random r = new Random(SEED + 3);
        while (pool.size() < 150) {
            String s = randomString(r);
            if (!trimsToEmptyWithoutBeingBlank(s)) pool.add(s);
        }
        for (String a : pool) {
            assertTrue(Zone.sharesRoutes(a, a), a);
            assertEquals(Zone.routeZoneKey(a), Zone.routeZoneKey(Zone.routeZoneKey(a)), a);
            for (String b : pool) {
                boolean ab = Zone.sharesRoutes(a, b);
                assertEquals(ab, Zone.sharesRoutes(b, a), a + " / " + b);
                assertEquals(ab, Zone.routeZoneKey(a).equals(Zone.routeZoneKey(b)), a + " / " + b);
            }
        }
        // Transitivity follows from the key equality above; spot-check it on the known pool.
        Map<String, String> key = new HashMap<>();
        for (String a : pool) key.put(a, Zone.routeZoneKey(a));
        for (String a : pool) for (String b : pool) {
            if (!Zone.sharesRoutes(a, b)) continue;
            for (String c : pool) {
                if (Zone.sharesRoutes(b, c)) assertTrue(Zone.sharesRoutes(a, c), a + "/" + b + "/" + c);
            }
        }
        assertFalse(Zone.sharesRoutes(null, "hub"));
        assertFalse(Zone.sharesRoutes("hub", null));
    }

    // A route stored under any spelling of a zone id shares routes with the zone that id loads as.
    @Test
    void sharesRoutesSurvivesCanonicalisation() {
        for (String s : domain()) {
            if (s == null) continue;
            assertTrue(Zone.sharesRoutes(s, Zone.fromId(s).id()), () -> escape(s));
        }
    }

    // Every specific mineshaft zone has a layout code; nothing else does; distinct known zones get
    // distinct codes (crystal variants are a single known zone).
    @Test
    void mineshaftZonesMapToDistinctLayoutCodes() {
        Map<String, String> codeToZone = new HashMap<>();
        for (Zone z : Zone.knownZones()) {
            String code = Zone.mineshaftLayoutCode(z.id());
            assertEquals(Zone.isSpecificMineshaftZone(z.id()), code != null, z.id());
            if (code == null) {
                assertFalse(z.id().startsWith("mineshaft_") && !z.id().equals("mineshaft_unknown"), z.id());
                continue;
            }
            String previous = codeToZone.put(code, z.id());
            assertNull(previous, code + " used by " + previous + " and " + z.id());
        }
        assertFalse(codeToZone.isEmpty());
    }

    // mineshaftLayoutCode and isSpecificMineshaftZone agree on every string, and both ignore id
    // case/padding the same way canonicalId does.
    @Test
    void layoutCodeAgreesWithSpecificMineshaftOnEveryString() {
        for (String s : domain()) {
            String code = Zone.mineshaftLayoutCode(s);
            assertEquals(Zone.isSpecificMineshaftZone(s), code != null, () -> escape(s));
            if (s != null) {
                assertEquals(code, Zone.mineshaftLayoutCode(Zone.canonicalId(s)), () -> escape(s));
                assertEquals(code, Zone.mineshaftLayoutCode(Zone.fromId(s).id()), () -> escape(s));
            }
        }
    }

    // The sidebar code of a mineshaft resolves back to the zone whose layout code it is: a zone found
    // by its scoreboard code reports that code (or the shared crystal code) as its layout.
    @Test
    void sidebarCodeRoundTripsThroughLayoutCode() {
        for (Zone z : Zone.knownZones()) {
            String code = Zone.mineshaftLayoutCode(z.id());
            if (code == null || code.equals(Zone.MINESHAFT_CRYSTAL_LAYOUT_CODE)) continue;
            for (String blob : List.of(code, "09/12/26 m96M " + code, code + "\n⏣ Glacite Mineshafts",
                    "(" + code + ")")) {
                assertEquals(z, Zone.tryResolveMineshaftTypeFromSidebarBlob(blob), blob);
            }
            assertNull(Zone.tryResolveMineshaftTypeFromSidebarBlob("X" + code), code);
            assertNull(Zone.tryResolveMineshaftTypeFromSidebarBlob(code + "9"), code);
        }
        for (String s : domain()) {
            Zone z = Zone.tryResolveMineshaftTypeFromSidebarBlob(s);
            if (z == null) continue;
            assertNotNull(Zone.mineshaftLayoutCode(z.id()), () -> escape(s));
            assertTrue(Zone.knownZones().contains(z), () -> escape(s));
        }
    }

    // Refinement only touches the two broad Dwarven contexts; any other packet zone passes through
    // unchanged (same instance), and the result is never null for a non-null zone.
    @Test
    void dwarvenRefinementOnlyTouchesBroadContexts() {
        List<String> d = domain();
        Random r = new Random(SEED + 4);
        for (Zone z : Zone.knownZones()) {
            boolean broad = z.id().equals("dwarven_mines") || z.id().equals("mineshaft_unknown");
            for (int i = 0; i < 200; i++) {
                String blob = d.get(r.nextInt(d.size()));
                Zone out = Zone.refineIfDwarvenMinesContext(z, blob);
                assertNotNull(out);
                if (!broad) assertSame(z, out, z.id());
            }
        }
    }

    // A zone never retargets onto itself, and nothing retargets onto the unknown zone.
    @Test
    void importRetargetingIsIrreflexiveAndNeverTargetsUnknown() {
        List<String> d = domain();
        Random r = new Random(SEED + 5);
        for (String s : d) {
            assertFalse(Zone.shouldRetargetImportedZone(s, s), () -> escape(s));
            assertFalse(Zone.shouldRetargetImportedZone(s, "unknown"), () -> escape(s));
            String t = d.get(r.nextInt(d.size()));
            if (Zone.shouldRetargetImportedZone(s, t)) {
                assertFalse(Zone.canonicalId(s).equals(Zone.canonicalId(t)), () -> escape(s) + "/" + escape(t));
            }
        }
    }

    static String escape(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c < 0x20 || c > 0x7E) sb.append(String.format("\\u%04X", (int) c));
            else sb.append(c);
        }
        return sb.append('"').toString();
    }

    // Counterexamples found by this suite, now fixed.
    @org.junit.jupiter.api.Test
    void everyKnownDisplayNameResolvesBackToItsZone() {
        for (Zone zone : Zone.knownZones()) {
            org.junit.jupiter.api.Assertions.assertEquals(zone.id(),
                    Zone.resolveFromDisplayName(zone.displayName()).id(), zone.displayName());
        }
        org.junit.jupiter.api.Assertions.assertEquals("unknown", Zone.canonicalId(String.valueOf((char) 1)));
    }
}
