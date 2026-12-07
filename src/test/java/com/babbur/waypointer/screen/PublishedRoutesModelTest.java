package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogPublication;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublishedRoutesModelTest {
    @Test
    void searchMatchesFriendlyZonesAndSurvivesReplacement() {
        PublishedRoutesModel model = modelWithFiveRoutes();
        assertTrue(model.setQuery("TITLE 4"));
        assertEquals(List.of(publication(4)), model.publications());
        assertFalse(model.setQuery("TITLE 4"));

        model.replace(List.of(publication(0), publication(4)));
        assertEquals(List.of(publication(4)), model.publications());
        model.setQuery(" Crystal Hollows ");
        assertEquals(2, model.publications().size());
        model.setQuery("missing");
        assertTrue(model.publications().isEmpty());
        assertEquals(2, model.allPublications().size());
        model.setQuery("");
        assertEquals(2, model.publications().size());
    }

    @Test
    void searchKeepsUnlistedBundles() {
        CatalogPublication route = publication(0);
        CatalogPublication bundle = new CatalogPublication(
                "unlisted-bundle", route.publisherId(), route.publisherName(),
                "Mining bundle", route.description(),
                CatalogPublishRequest.Visibility.UNLISTED,
                "multiple", route.version(), route.codecVersion(), route.serverCreatedAt(),
                "/r/unlisted-bundle", route.apiRoot(), route.payloadSha256(), route.recordedAt());
        PublishedRoutesModel model = new PublishedRoutesModel();
        model.replace(List.of(route, bundle));
        model.setQuery("bundle");
        assertEquals(List.of(bundle), model.publications());
    }

    @Test
    void selectReportsChangesNotVisibility() {
        PublishedRoutesModel model = modelWithFiveRoutes();
        assertEquals("route-0", model.selectedRouteId());

        assertFalse(model.select("route-0"));
        assertTrue(model.select("route-3"));
        assertEquals("route-3", model.selected().routeId());

        model.setQuery("Title 1");
        assertNull(model.selected());
        assertFalse(model.select("route-3"));
        assertNull(model.selected());
    }

    @Test
    void replacementKeepsListedSelectionAndFallsBackToFirst() {
        PublishedRoutesModel model = modelWithFiveRoutes();
        model.select("route-4");

        model.replace(List.of(publication(1), publication(4)));
        assertEquals("route-4", model.selected().routeId());

        model.replace(List.of(publication(0), publication(1)));
        assertEquals("route-0", model.selected().routeId());

        model.replace(List.of());
        assertNull(model.selected());
    }

    private static PublishedRoutesModel modelWithFiveRoutes() {
        PublishedRoutesModel model = new PublishedRoutesModel();
        model.replace(List.of(
                publication(0), publication(1), publication(2), publication(3), publication(4)));
        return model;
    }

    private static CatalogPublication publication(int index) {
        return new CatalogPublication(
                "route-" + index, "publisher", "Publisher", "Title " + index,
                "A route description.",
                CatalogPublishRequest.Visibility.PUBLIC,
                "crystal_hollows", 1, 9, "2026-01-01T00:00:00Z",
                "/r/route-" + index, "https://catalog.example", "sha256", Instant.EPOCH);
    }
}
