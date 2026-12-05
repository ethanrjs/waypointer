package com.babbur.waypointer.mineshaft;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrozenCorpseTrackerTest {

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
                new FrozenCorpseTracker.Sighting(50.5, 9, 1.5, FrozenCorpseTracker.Type.UMBER)), null));
        FrozenCorpseTracker.Marker found = tracker.markers().get(1);
        assertEquals(FrozenCorpseTracker.State.FOUND, found.state());
        assertEquals(FrozenCorpseTracker.Type.UMBER, found.type());
        assertFalse(tracker.tick(200, 10, 0, 5, List.of(
                new FrozenCorpseTracker.Sighting(50.5, 9, 1.5, FrozenCorpseTracker.Type.UMBER)), null));
    }

    @Test
    void anExploredEmptySpotIsRuledOut() {
        FrozenCorpseTracker tracker = tracker();
        int ticks = 0;
        while (ticks < FrozenCorpseTracker.EXPLORE_TICKS - 5) {
            assertFalse(tracker.tick(2, 10, 2, 5, List.of(), null));
            ticks += 5;
        }
        assertTrue(tracker.tick(2, 10, 2, 5, List.of(), null));
        assertEquals(2, tracker.markers().size());
        assertEquals(50, tracker.markers().getFirst().x());
    }

    @Test
    void aCorpseSeenLateStillCountsAfterItsSpotWasRuledOut() {
        FrozenCorpseTracker tracker = tracker();
        for (int i = 0; i < 10; i++) tracker.tick(0, 10, 0, 5, List.of(), null);
        assertEquals(2, tracker.markers().size());
        tracker.tick(0, 10, 0, 5, List.of(
                new FrozenCorpseTracker.Sighting(0.5, 10, 0.5, FrozenCorpseTracker.Type.LAPIS)), null);
        assertEquals(FrozenCorpseTracker.State.FOUND, tracker.markers().getFirst().state());
    }

    @Test
    void findingEveryCorpseTheTabListNamesClearsTheRest() {
        FrozenCorpseTracker tracker = tracker();
        Map<FrozenCorpseTracker.Type, Integer> spawned = Map.of(FrozenCorpseTracker.Type.LAPIS, 1,
                FrozenCorpseTracker.Type.TUNGSTEN, 1);
        tracker.tick(200, 10, 0, 5, List.of(
                new FrozenCorpseTracker.Sighting(0, 10, 0, FrozenCorpseTracker.Type.LAPIS)), spawned);
        assertEquals(3, tracker.markers().size());
        tracker.tick(200, 10, 0, 5, List.of(
                new FrozenCorpseTracker.Sighting(100, 10, 0, FrozenCorpseTracker.Type.TUNGSTEN)), spawned);
        assertEquals(2, tracker.markers().size());
        assertTrue(tracker.markers().stream()
                .allMatch(m -> m.state() == FrozenCorpseTracker.State.FOUND));
    }

    @Test
    void aCorpseOffTheListGetsItsOwnMarker() {
        FrozenCorpseTracker tracker = tracker();
        tracker.tick(200, 10, 0, 5, List.of(
                new FrozenCorpseTracker.Sighting(25.2, 3, 25.9, FrozenCorpseTracker.Type.LAPIS)), null);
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
