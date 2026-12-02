package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.PublishedRouteComparison;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PublishedRoutesLinkStateTest {

    @Test
    void onlyAVerifiedMatchShowsUnchanged() {
        assertEquals(PublishedRoutesScreen.LinkState.SAME,
                PublishedRoutesScreen.linkState(PublishedRouteComparison.Result.SAME));
        assertEquals(PublishedRoutesScreen.LinkState.CHANGED,
                PublishedRoutesScreen.linkState(PublishedRouteComparison.Result.CHANGED));
        // A missing or unreadable published payload keeps the state a hash mismatch showed before.
        assertEquals(PublishedRoutesScreen.LinkState.CHANGED,
                PublishedRoutesScreen.linkState(PublishedRouteComparison.Result.UNVERIFIED));
    }
}
