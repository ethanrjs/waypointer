package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogPublication;
import com.babbur.waypointer.core.Zone;

import java.util.List;
import java.util.Locale;

/** The player's publications, the search over them and the selected one. The list scrolls; it has no pages. */
final class PublishedRoutesModel {
    private List<CatalogPublication> allPublications = List.of();
    private List<CatalogPublication> publications = List.of();
    private String query = "";
    private String selectedRouteId;

    /** Replaces the records, keeping the selection when it is still listed, else selecting the first. */
    void replace(List<CatalogPublication> replacement) {
        allPublications = List.copyOf(replacement);
        filter();
        keepSelectionOrFirst();
    }

    String query() {
        return query;
    }

    /** Returns whether the query changed. */
    boolean setQuery(String value) {
        String replacement = value == null ? "" : value;
        if (replacement.equals(query)) return false;
        query = replacement;
        filter();
        if (selected() == null) selectedRouteId = null;
        return true;
    }

    private void filter() {
        String needle = query.trim().toLowerCase(Locale.ROOT);
        publications = needle.isEmpty() ? allPublications : allPublications.stream()
                .filter(publication -> (publication.title() + " " + publication.description()
                        + " " + publication.zoneId() + " "
                        + Zone.fromId(publication.zoneId()).displayName())
                        .toLowerCase(Locale.ROOT).contains(needle))
                .toList();
    }

    /** Every record that matches the search, in order. */
    List<CatalogPublication> publications() {
        return publications;
    }

    /** All records, whatever the search. */
    List<CatalogPublication> allPublications() {
        return allPublications;
    }

    /**
     * Selects a listed record. Returns whether the selection changed; an id that the search hides
     * clears the selection.
     */
    boolean select(String routeId) {
        String replacement = find(routeId) == null ? null : routeId;
        boolean changed = replacement == null ? selectedRouteId != null : !replacement.equals(selectedRouteId);
        selectedRouteId = replacement;
        return changed;
    }

    CatalogPublication selected() {
        return find(selectedRouteId);
    }

    String selectedRouteId() {
        return selectedRouteId;
    }

    private CatalogPublication find(String routeId) {
        if (routeId == null) return null;
        for (CatalogPublication publication : publications) {
            if (publication.routeId().equals(routeId)) return publication;
        }
        return null;
    }

    private void keepSelectionOrFirst() {
        if (selected() != null) return;
        selectedRouteId = publications.isEmpty() ? null : publications.getFirst().routeId();
    }
}
