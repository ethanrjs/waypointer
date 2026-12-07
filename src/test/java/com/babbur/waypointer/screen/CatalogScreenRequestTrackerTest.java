package com.babbur.waypointer.screen;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogScreenRequestTrackerTest {

    @Test
    void previewsSurviveSearchesButNotLeavingTheScreen() {
        CatalogScreenRequestTracker requests = new CatalogScreenRequestTracker();
        requests.activate();
        long ticket = requests.previewTicket();
        requests.invalidateForSearch();
        requests.selectionChanged();
        assertTrue(requests.acceptsPreview(ticket));

        requests.deactivate();
        requests.activate();
        assertFalse(requests.acceptsPreview(ticket));
        assertTrue(requests.acceptsPreview(requests.previewTicket()));
    }

    @Test
    void aNewSearchSupersedesAnEarlierListRequest() {
        CatalogScreenRequestTracker requests = new CatalogScreenRequestTracker();
        requests.activate();
        long first = requests.beginList(true);
        requests.invalidateForSearch();
        assertFalse(requests.acceptsList(first));
        assertTrue(requests.acceptsList(requests.beginList(true)));
    }
}
