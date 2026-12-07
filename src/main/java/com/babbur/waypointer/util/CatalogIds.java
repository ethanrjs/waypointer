package com.babbur.waypointer.util;

import java.util.regex.Pattern;

/** Shapes of the identifiers the route catalog hands out, in one place. */
public final class CatalogIds {

    /** A published route's ID: 22 base64url characters. */
    public static final Pattern ROUTE_ID = Pattern.compile("[A-Za-z0-9_-]{22}");
    /** A SHA-256 digest in unpadded base64url (payload hashes). */
    public static final Pattern SHA256 = Pattern.compile("[A-Za-z0-9_-]{43}");
    /** A publisher ID: {@code wp_} and 43 base64url characters. */
    public static final Pattern PUBLISHER_ID = Pattern.compile("wp_[A-Za-z0-9_-]{43}");

    private CatalogIds() {}

    public static boolean isRouteId(String value) {
        return value != null && ROUTE_ID.matcher(value).matches();
    }

    public static boolean isSha256(String value) {
        return value != null && SHA256.matcher(value).matches();
    }

    public static boolean isPublisherId(String value) {
        return value != null && PUBLISHER_ID.matcher(value).matches();
    }
}
