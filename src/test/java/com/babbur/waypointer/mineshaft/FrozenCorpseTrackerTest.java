package com.babbur.waypointer.mineshaft;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrozenCorpseTrackerTest {

    private static final FrozenCorpseTracker.SpotSight SEES_ALL = (x, y, z) -> true;

    private static final List<FrozenCorpseSpots.Spot> SPOTS = List.of(
            new FrozenCorpseSpots.Spot(0, 10, 0),
            new FrozenCorpseSpots.Spot(50, 10, 0),
            new FrozenCorpseSpots.Spot(100, 10, 0));

    @Test
    void spotParsingSkipsJunk() {
        assertEquals(new FrozenCorpseSpots.Spot(-139, 4, -171), FrozenCorpseSpots.parseSpot("-139:4:-171"));
        assertNull(FrozenCorpseSpots.parseSpot("1:2"));
        assertNull(FrozenCorpseSpots.parseSpot("a:b:c"));
    }

    @Test
    void aSeenCorpseMarksItsSpotFound() {
        FrozenCorpseTracker tracker = tracker();
        assertTrue(tracker.tick(200, 10, 0, 5, List.of(
                new FrozenCorpseTracker.Sighting(50.5, 9, 1.5, FrozenCorpseTracker.Type.UMBER)), null, SEES_ALL));
        FrozenCorpseTracker.Marker found = tracker.markers().get(1);
        assertEquals(FrozenCorpseTracker.State.FOUND, found.state());
        assertEquals(FrozenCorpseTracker.Type.UMBER, found.type());
        assertFalse(tracker.tick(200, 10, 0, 5, List.of(
                new FrozenCorpseTracker.Sighting(50.5, 9, 1.5, FrozenCorpseTracker.Type.UMBER)), null, SEES_ALL));
    }

    @Test
    void anExploredEmptySpotIsRuledOut() {
        FrozenCorpseTracker tracker = tracker();
        int ticks = 0;
        while (ticks < FrozenCorpseTracker.EXPLORE_TICKS - 5) {
            assertFalse(tracker.tick(2, 10, 2, 5, List.of(), null, SEES_ALL));
            ticks += 5;
        }
        assertTrue(tracker.tick(2, 10, 2, 5, List.of(), null, SEES_ALL));
        assertEquals(2, tracker.markers().size());
        assertEquals(50, tracker.markers().getFirst().x());
    }

    @Test
    void anEmptySpotInViewFromAcrossARoomIsRuledOutQuickly() {
        FrozenCorpseTracker tracker = tracker();
        int ticks = 0;
        while (ticks < FrozenCorpseTracker.EXPLORE_TICKS) {
            tracker.tick(25, 10, 0, 5, List.of(), null, SEES_ALL);
            ticks += 5;
        }
        assertTrue(tracker.markers().stream().noneMatch(m -> m.x() == 0 || m.x() == 50));
        assertTrue(ticks <= 20);
    }

    @Test
    void aClickedCorpseDisappearsAndStaysGone() {
        FrozenCorpseTracker tracker = tracker();
        FrozenCorpseTracker.Sighting corpse =
                new FrozenCorpseTracker.Sighting(50.5, 10, 0.5, FrozenCorpseTracker.Type.TUNGSTEN);
        tracker.tick(200, 10, 0, 5, List.of(corpse), null, SEES_ALL);
        assertTrue(tracker.looted(corpse));
        assertTrue(tracker.markers().stream().noneMatch(m -> m.x() == 50));
        assertFalse(tracker.tick(200, 10, 0, 5, List.of(corpse), null, SEES_ALL));
        assertTrue(tracker.markers().stream().noneMatch(m -> m.x() == 50));
        assertFalse(tracker.looted(corpse));
    }

    @Test
    void clickingACorpseNeverSeenStillRemovesItsSpot() {
        FrozenCorpseTracker tracker = tracker();
        assertTrue(tracker.looted(new FrozenCorpseTracker.Sighting(0.5, 10, 0.5, FrozenCorpseTracker.Type.UMBER)));
        assertTrue(tracker.markers().stream().noneMatch(m -> m.x() == 0));
    }

    @Test
    void aLootedCorpseCountsTowardsTheTabListTotal() {
        FrozenCorpseTracker tracker = tracker();
        tracker.looted(new FrozenCorpseTracker.Sighting(0.5, 10, 0.5, FrozenCorpseTracker.Type.LAPIS));
        tracker.tick(500, 10, 500, 5, List.of(), Map.of(FrozenCorpseTracker.Type.LAPIS, 1), SEES_ALL);
        assertTrue(tracker.markers().isEmpty());
    }

    @Test
    void anEmptySpotBehindAWallIsNeverRuledOut() {
        FrozenCorpseTracker tracker = tracker();
        FrozenCorpseTracker.SpotSight walled = (x, y, z) -> false;
        for (int i = 0; i < 100; i++) {
            assertFalse(tracker.tick(2, 10, 2, 5, List.of(), null, walled));
        }
        assertEquals(3, tracker.markers().size());
        assertTrue(tracker.markers().stream().allMatch(m -> m.state() == FrozenCorpseTracker.State.POSSIBLE));
    }

    @Test
    void onlyTicksWithTheSpotInViewCountTowardsRulingItOut() {
        FrozenCorpseTracker tracker = tracker();
        boolean[] visible = {false};
        FrozenCorpseTracker.SpotSight sight = (x, y, z) -> visible[0];
        for (int i = 0; i < 10; i++) tracker.tick(2, 10, 2, 5, List.of(), null, sight);
        visible[0] = true;
        int ticks = 0;
        while (ticks < FrozenCorpseTracker.EXPLORE_TICKS - 5) {
            assertFalse(tracker.tick(2, 10, 2, 5, List.of(), null, sight));
            ticks += 5;
        }
        assertTrue(tracker.tick(2, 10, 2, 5, List.of(), null, sight));
    }

    @Test
    void aCorpseSeenLateStillCountsAfterItsSpotWasRuledOut() {
        FrozenCorpseTracker tracker = tracker();
        for (int i = 0; i < 10; i++) tracker.tick(0, 10, 0, 5, List.of(), null, SEES_ALL);
        assertEquals(2, tracker.markers().size());
        tracker.tick(0, 10, 0, 5, List.of(
                new FrozenCorpseTracker.Sighting(0.5, 10, 0.5, FrozenCorpseTracker.Type.LAPIS)), null, SEES_ALL);
        assertEquals(FrozenCorpseTracker.State.FOUND, tracker.markers().getFirst().state());
    }

    @Test
    void findingEveryCorpseTheTabListNamesClearsTheRest() {
        FrozenCorpseTracker tracker = tracker();
        Map<FrozenCorpseTracker.Type, Integer> spawned = Map.of(FrozenCorpseTracker.Type.LAPIS, 1,
                FrozenCorpseTracker.Type.TUNGSTEN, 1);
        tracker.tick(200, 10, 0, 5, List.of(
                new FrozenCorpseTracker.Sighting(0, 10, 0, FrozenCorpseTracker.Type.LAPIS)), spawned, SEES_ALL);
        assertEquals(3, tracker.markers().size());
        tracker.tick(200, 10, 0, 5, List.of(
                new FrozenCorpseTracker.Sighting(100, 10, 0, FrozenCorpseTracker.Type.TUNGSTEN)), spawned, SEES_ALL);
        assertEquals(2, tracker.markers().size());
        assertTrue(tracker.markers().stream()
                .allMatch(m -> m.state() == FrozenCorpseTracker.State.FOUND));
    }

    @Test
    void aCorpseOffTheListGetsItsOwnMarker() {
        FrozenCorpseTracker tracker = tracker();
        tracker.tick(200, 10, 0, 5, List.of(
                new FrozenCorpseTracker.Sighting(25.2, 3, 25.9, FrozenCorpseTracker.Type.LAPIS)), null, SEES_ALL);
        assertEquals(4, tracker.markers().size());
        FrozenCorpseTracker.Marker extra = tracker.markers().get(3);
        assertEquals(25, extra.x());
        assertEquals(FrozenCorpseTracker.State.FOUND, extra.state());
    }

    private static FrozenCorpseTracker tracker() {
        FrozenCorpseTracker tracker = new FrozenCorpseTracker();
        tracker.reset("TEST_1", SPOTS);
        return tracker;
    }
}
