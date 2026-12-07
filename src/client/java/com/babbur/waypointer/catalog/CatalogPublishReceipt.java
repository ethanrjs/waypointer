package com.babbur.waypointer.catalog;

import java.util.List;

/**
 * A publish the catalog accepted (it answered 201, so the route is live). {@code mismatches}
 * lists what its answer said differently from the request; the route is still recorded so it
 * can be managed, and the player is warned.
 */
record CatalogPublishReceipt(
        CatalogPublishResult result,
        CatalogPublishRequest request,
        PublisherIdentity identity,
        String payloadSha256,
        List<String> mismatches) {

    CatalogPublishReceipt {
        mismatches = List.copyOf(mismatches);
    }

    CatalogPublishReceipt(CatalogPublishResult result, CatalogPublishRequest request,
                          PublisherIdentity identity, String payloadSha256) {
        this(result, request, identity, payloadSha256, List.of());
    }
}
