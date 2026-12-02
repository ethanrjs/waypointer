package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogPublication;

import java.util.List;
import java.util.Objects;

final class PublishedRoutesUiState {
    private PublishedRoutesUiState() {
    }

    /** What the footer offers for the selected route; disabled actions get a reason elsewhere. */
    record Actions(boolean copy, boolean edit, boolean delete, boolean publish, boolean chooseRoutes) {
    }

    static Actions actions(boolean selected, boolean identity, boolean busy,
                           PublishedRoutesScreen.LinkState link) {
        boolean ready = selected && identity && !busy;
        boolean unlinked = link == PublishedRoutesScreen.LinkState.NOT_LINKED
                || link == PublishedRoutesScreen.LinkState.MISSING;
        boolean publish = ready && link != PublishedRoutesScreen.LinkState.SAME
                && link != PublishedRoutesScreen.LinkState.UNKNOWN && link != null;
        return new Actions(selected && !busy, ready, ready, publish, unlinked);
    }

    /** How the detail panel explains the link between the published route and this device. */
    enum Notice { CHECKING, SAME, CHANGED, MISSING, NOT_LINKED }

    static Notice notice(PublishedRoutesScreen.LinkState link) {
        if (link == null) return Notice.CHECKING;
        return switch (link) {
            case UNKNOWN -> Notice.CHECKING;
            case SAME -> Notice.SAME;
            case CHANGED -> Notice.CHANGED;
            case MISSING -> Notice.MISSING;
            case NOT_LINKED -> Notice.NOT_LINKED;
        };
    }

    static List<CatalogPublication> forApiRoot(
            List<CatalogPublication> publications, String apiRoot) {
        if (publications == null || apiRoot == null) return List.of();
        return publications.stream()
                .filter(Objects::nonNull)
                .filter(record -> apiRoot.equals(record.apiRoot()))
                .toList();
    }
}
