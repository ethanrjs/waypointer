package com.babbur.waypointer.location;

import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.mineshaft.FrozenCorpseTracker;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Invariants of the pure location helpers: the catacombs refiner, layout retention, the sidebar
 * zone state machine and the tab list parsers. Seeded generation; bounds are in each comment.
 */
class LocationInvariantTest {

    private static final long SEED = 0xA11CE_2026L;
    private static final String CODES = "0123456789abcdefklmnor";

    private static List<Zone> floorZones() {
        List<Zone> out = new ArrayList<>();
        for (Zone z : Zone.knownZones()) {
            if (z.id().startsWith("dungeon_f") || z.id().startsWith("dungeon_m")) out.add(z);
        }
        return out;
    }

    private static String marker(Zone floor) {
        return floor.id().substring("dungeon_".length()).toUpperCase(Locale.ROOT);
    }

    /** Sidebar blobs that touch every branch of resolveSidebarText. */
    private static List<String> sidebarPool() {
        List<String> pool = new ArrayList<>();
        pool.add("");
        pool.add("Purse: 10");
        pool.add("⏣ ");
        pool.add("⏣ Glacite Mineshafts");
        pool.add("⏣ The Catacombs");
        pool.add("⏣ Dungeon");
        pool.add("⏣ Great Glacite Lake");
        pool.add("⏣ Jungle");
        pool.add("⏣ Nowhere Special");
        pool.add("⏣ Hub, ");
        for (Zone z : Zone.knownZones()) {
            String code = Zone.mineshaftLayoutCode(z.id());
            if (code != null && !code.equals(Zone.MINESHAFT_CRYSTAL_LAYOUT_CODE)) {
                pool.add("09/12/26 m96M " + code);
                pool.add("⏣ Glacite Mineshafts\n09/12/26 m96M " + code);
            }
        }
        for (Zone f : floorZones()) pool.add("⏣ The Catacombs (" + marker(f) + ")");
        for (String name : List.of("Hub", "Private Island", "Dwarven Mines", "Crystal Hollows", "Garden",
                "The End", "Spider's Den", "Galatea")) {
            pool.add("⏣ " + name);
        }
        return pool;
    }

    // refine never changes a non-catacombs packet zone (same instance back), and for catacombs zones
    // it is idempotent and lands on a floor zone or the input. 37 known zones x every pool blob.
    @Test
    void catacombsRefinementOnlyNarrowsCatacombsZones() {
        List<String> blobs = sidebarPool();
        blobs.add(null);
        for (Zone z : Zone.knownZones()) {
            boolean catacombs = z.id().equals("dungeon") || z.id().startsWith("dungeon_f")
                    || z.id().startsWith("dungeon_m");
            assertEquals(catacombs, CatacombsFloorRefiner.shouldPoll(z), z.id());
            for (String blob : blobs) {
                Zone out = CatacombsFloorRefiner.refine(z, blob);
                if (!catacombs) {
                    assertSame(z, out, z.id());
                    continue;
                }
                assertEquals(out, CatacombsFloorRefiner.refine(out, blob), z.id() + " " + blob);
                assertTrue(out == z || floorZones().contains(out), z.id() + " " + blob);
            }
        }
        assertNull(CatacombsFloorRefiner.refine(null, "⏣ The Catacombs (F1)"));
    }

    // Each floor zone's own marker in a catacombs sidebar resolves back to that floor, regardless of
    // case and surrounding lines (floors are derived from known zone ids, 14 of them).
    @Test
    void everyFloorMarkerResolvesToItsFloor() {
        List<Zone> floors = floorZones();
        assertFalse(floors.isEmpty());
        for (Zone f : floors) {
            String m = marker(f);
            assertEquals(f, CatacombsFloorRefiner.tryResolveFromSidebarBlob("⏣ The Catacombs (" + m + ")"));
            assertEquals(f, CatacombsFloorRefiner.tryResolveFromSidebarBlob(
                    "Purse: 5\n⏣ the catacombs (" + m.toLowerCase(Locale.ROOT) + ")\nTime Elapsed: 0s"));
            assertNull(CatacombsFloorRefiner.tryResolveFromSidebarBlob("⏣ Hub (" + m + ")"));
        }
    }

    // retain(p, n, s) is always p or n; it is the identity when nothing was emitted, when the next
    // zone is null or equal, and applying it twice is the same as once. 5k seeded triples.
    @Test
    void retentionOnlyChoosesBetweenItsInputsAndIsIdempotent() {
        List<Zone> zones = new ArrayList<>(Zone.knownZones());
        zones.add(null);
        zones.add(Zone.fromId("the_catacombs"));
        zones.add(Zone.UNKNOWN);
        List<String> blobs = sidebarPool();
        Random r = new Random(SEED);
        for (int i = 0; i < 5_000; i++) {
            Zone p = zones.get(r.nextInt(zones.size()));
            Zone n = zones.get(r.nextInt(zones.size()));
            String s = blobs.get(r.nextInt(blobs.size()));
            Zone out = ConfirmedLayoutRetention.retain(p, n, s);
            assertTrue(out == p || out == n, p + " " + n + " " + s);
            assertEquals(out, ConfirmedLayoutRetention.retain(p, out, s), p + " " + n + " " + s);
            assertSame(n, ConfirmedLayoutRetention.retain(null, n, s));
            assertNull(ConfirmedLayoutRetention.retain(p, null, s));
            if (out == p && !Objects.equals(p, n)) {
                // Only a broad zone is ever held back, and only when the sidebar does not name a layout.
                if (n.id().equals("mineshaft_unknown")) {
                    assertTrue(Zone.isSpecificMineshaftZone(p.id()), p + " " + n);
                    assertNull(Zone.tryResolveMineshaftTypeFromSidebarBlob(s), s);
                } else {
                    assertTrue(n.id().equals("dungeon") || n.id().equals("the_catacombs"), p + " " + n);
                    assertTrue(p.id().startsWith("dungeon_f") || p.id().startsWith("dungeon_m"), p + " " + n);
                    assertNull(CatacombsFloorRefiner.tryResolveFromSidebarBlob(s), s);
                }
            }
        }
    }

    // State machine over 300 seeded runs of 200 steps (sidebar polls, player-list areas, world
    // changes): the listener never sees the same value twice in a row, a world change after an
    // emission always emits null, a sidebar naming a mineshaft code always lands on that mineshaft,
    // and a player-list zone is only adopted after PLAYER_LIST_CONFIRM_POLLS identical polls.
    @Test
    void sidebarStateMachineEmitsCoherently() {
        List<String> sidebars = sidebarPool();
        List<String> areas = new ArrayList<>(List.of("Hub", "Mineshaft", "Dwarven Mines", "Nowhere", ""));
        areas.add(null);
        Random r = new Random(SEED + 1);
        int playerListAdoptions = 0;
        for (int run = 0; run < 300; run++) {
            List<Zone> emitted = new ArrayList<>();
            ScoreboardZoneResolver resolver = new ScoreboardZoneResolver(emitted::add);
            resolver.updateWorld(new Object());
            List<String> areasThisWorld = new ArrayList<>();
            int steps = 0;
            while (steps < 200) {
                if (r.nextInt(12) == 0) {
                    // A world change (the client always passes through a new level object; null is
                    // the disconnected state, in which no sidebar is polled).
                    for (Object world : r.nextBoolean() ? new Object[] {null, new Object()} : new Object[] {new Object()}) {
                        int before = emitted.size();
                        boolean hadZone = current(emitted) != null;
                        resolver.updateWorld(world);
                        assertEquals(hadZone ? before + 1 : before, emitted.size(), "world change");
                        if (hadZone) assertNull(emitted.getLast());
                    }
                    areasThisWorld.clear();
                    steps++;
                    continue;
                }
                // A phase: the same sidebar and player-list area for a few polls.
                String sidebar = r.nextInt(3) == 0 ? "" : sidebars.get(r.nextInt(sidebars.size()));
                String area = areas.get(r.nextInt(areas.size()));
                int length = 1 + r.nextInt(14);
                for (int k = 0; k < length; k++, steps++) {
                    int before = emitted.size();
                    areasThisWorld.add(area);
                    resolver.acceptSidebar(sidebar, () -> area);
                    if (emitted.size() > before) {
                        assertEquals(before + 1, emitted.size(), "one emission per poll");
                        if (before > 0) assertNotEquals(emitted.get(before - 1), emitted.getLast());
                    }
                    Zone code = Zone.tryResolveMineshaftTypeFromSidebarBlob(sidebar);
                    if (code != null) assertEquals(code, current(emitted), sidebar);
                    if (emitted.size() > before && emitted.getLast() != null
                            && ScoreboardZoneResolver.resolveSidebarText(sidebar) == null) {
                        playerListAdoptions++;
                        int n = ScoreboardZoneResolver.PLAYER_LIST_CONFIRM_POLLS;
                        assertTrue(areasThisWorld.size() >= n, "adopted a player-list zone too early");
                        List<String> tail = areasThisWorld.subList(areasThisWorld.size() - n, areasThisWorld.size());
                        assertTrue(tail.stream().allMatch(a -> Objects.equals(a, area)), "tail " + tail);
                        assertEquals(ScoreboardZoneResolver.resolveKnownAreaName(area), emitted.getLast());
                    }
                }
            }
        }
        assertTrue(playerListAdoptions > 0, "the generator reaches player-list adoption");
    }

    private static Zone current(List<Zone> emitted) {
        return emitted.isEmpty() ? null : emitted.getLast();
    }

    // Feeding the same sidebar poll twice never emits on the second poll when the poll resolves a
    // zone from the sidebar itself (the player-list counter is the only intended poll-to-poll state).
    @Test
    void repeatingASidebarPollIsQuiet() {
        Random r = new Random(SEED + 2);
        List<String> sidebars = sidebarPool();
        for (int run = 0; run < 2_000; run++) {
            List<Zone> emitted = new ArrayList<>();
            ScoreboardZoneResolver resolver = new ScoreboardZoneResolver(emitted::add);
            resolver.updateWorld(new Object());
            for (int i = 0; i < 3; i++) resolver.acceptSidebar(sidebars.get(r.nextInt(sidebars.size())));
            String s = sidebars.get(r.nextInt(sidebars.size()));
            resolver.acceptSidebar(s);
            int size = emitted.size();
            resolver.acceptSidebar(s);
            assertEquals(size, emitted.size(), s);
        }
    }

    private static String sprinkle(Random r, String text, int protectFrom, int protectTo) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i <= text.length(); i++) {
            boolean inside = i > protectFrom && i < protectTo;
            if (!inside && r.nextInt(3) == 0) {
                sb.append('§').append(CODES.charAt(r.nextInt(CODES.length())));
            }
            if (i < text.length()) sb.append(text.charAt(i));
        }
        return sb.toString();
    }

    private static String randomName(Random r) {
        String alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789 '-:()⏣é漢";
        int len = 1 + r.nextInt(20);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
        return sb.toString();
    }

    // The tab list "Area:" parser sees only visible text: formatting codes sprinkled anywhere outside
    // the literal "Area:" (counterexample for inside: see report) do not change the parsed name, and
    // the name is the trimmed visible text after the colon. 10k seeded names.
    @Test
    void tabAreaNameIgnoresFormattingOutsideTheLabel() {
        Random r = new Random(SEED + 3);
        for (int i = 0; i < 10_000; i++) {
            String name = randomName(r);
            String visible = " Area: " + name;
            String line = sprinkle(r, visible, 1, 1 + "Area:".length());
            String expected = name.trim().isEmpty() ? null : name.trim();
            assertEquals(expected, TabListTexts.areaName(line), ZoneEscape.of(line));
            assertEquals(TabListTexts.areaName(visible), TabListTexts.areaName(line), ZoneEscape.of(line));
        }
        for (String junk : List.of("", "Area:", "Area:   ", "Areas", "Zone: Hub")) {
            assertNull(TabListTexts.areaName(junk), junk);
        }
        assertNull(TabListTexts.areaName((String) null));
    }

    // Every tracked corpse type's tab list line parses back to that type, through formatting codes
    // and either status; the parser and the tracker agree on the names.
    @Test
    void corpseTabLinesRoundTripToTrackerTypes() {
        Random r = new Random(SEED + 4);
        for (FrozenCorpseTracker.Type type : FrozenCorpseTracker.Type.values()) {
            String tabName = null;
            for (String candidate : List.of("Lapis", "Tungsten", "Umber")) {
                if (FrozenCorpseTracker.Type.fromTabName(candidate) == type) tabName = candidate;
            }
            assertNotNull(tabName, "a tab list name for " + type);
            for (int i = 0; i < 500; i++) {
                String status = r.nextBoolean() ? "NOT LOOTED" : "LOOTED";
                String line = sprinkle(r, " " + tabName + ": " + status, -1, -1);
                String parsed = TabListTexts.frozenCorpseName(line);
                assertNotNull(parsed, ZoneEscape.of(line));
                assertEquals(type, FrozenCorpseTracker.Type.fromTabName(parsed), ZoneEscape.of(line));
            }
        }
        Random g = new Random(SEED + 5);
        for (int i = 0; i < 10_000; i++) {
            String line = randomName(g);
            assertDoesNotThrow(() -> TabListTexts.frozenCorpseName(line));
            assertDoesNotThrow(() -> TabListTexts.areaName(line));
        }
    }

    /** Escapes non-ASCII so failure messages show formatting codes. */
    static final class ZoneEscape {
        static String of(String s) {
            StringBuilder sb = new StringBuilder();
            for (char c : s.toCharArray()) {
                if (c < 0x20 || c > 0x7E) sb.append(String.format("\\u%04X", (int) c));
                else sb.append(c);
            }
            return sb.toString();
        }
    }
}
