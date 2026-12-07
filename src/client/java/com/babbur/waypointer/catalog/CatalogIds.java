package com.babbur.waypointer.catalog;

import java.util.regex.Pattern;

/**
 * The shapes of the identifiers the catalog hands out. Route, publisher and hash IDs come from
 * {@link com.babbur.waypointer.util.CatalogIds}; the rest are the catalog protocol's own.
 */
final class CatalogIds {
    static final Pattern ROUTE_ID = com.babbur.waypointer.util.CatalogIds.ROUTE_ID;
    static final Pattern PUBLISHER_ID = com.babbur.waypointer.util.CatalogIds.PUBLISHER_ID;
    static final Pattern ZONE_ID = Pattern.compile("[a-z0-9_]{1,64}");
    static final Pattern TAG = Pattern.compile("[a-z0-9][a-z0-9-]{0,31}");
    static final Pattern CURSOR = Pattern.compile("[A-Za-z0-9_-]{1,683}");
    static final Pattern SIGNATURE_AUDIENCE = Pattern.compile("[a-z0-9:-]{1,64}");
    /** SHA-256, URL-safe Base64 without padding. */
    static final Pattern PAYLOAD_HASH = com.babbur.waypointer.util.CatalogIds.SHA256;

    private CatalogIds() {
    }

    static boolean routeId(String value) {
        return com.babbur.waypointer.util.CatalogIds.isRouteId(value);
    }

    static boolean publisherId(String value) {
        return com.babbur.waypointer.util.CatalogIds.isPublisherId(value);
    }

    static boolean zoneId(String value) {
        return value != null && ZONE_ID.matcher(value).matches();
    }
}
