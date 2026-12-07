package com.babbur.waypointer.catalog;

import java.util.Set;

/** The catalog answered, but not with what was asked for. */
public final class CatalogApiException extends RuntimeException {
    /**
     * What a failure means for the player, from the catalog's error code and HTTP status. Every
     * screen reads this one table, so the same answer cannot mean two things in two places.
     */
    public enum Kind {
        NOT_FOUND,
        RATE_LIMITED,
        TOO_LARGE,
        /** Publishing is switched off, or the catalog is down for maintenance. */
        UNAVAILABLE,
        /** The Minecraft account must be proven (again) before this write. */
        ACCOUNT_LINK,
        /** The catalog's answer could not be trusted or read. */
        INVALID_RESPONSE,
        OTHER
    }

    /**
     * Answers that mean "prove the account again". The name codes come from catalogs that still
     * expected a typed publisher name; linking now settles those too.
     */
    static final Set<String> ACCOUNT_LINK_CODES = Set.of(
            "minecraft_link_expired", "minecraft_link_required",
            "publisher_name_required", "publisher_name_taken", "invalid_publisher_name");
    private static final Set<String> NOT_FOUND_CODES = Set.of("not_found", "route_not_found");
    private static final Set<String> TOO_LARGE_CODES = Set.of(
            "payload_too_large", "request_too_large", "route_too_large");
    private static final Set<String> INVALID_RESPONSE_CODES = Set.of(
            "invalid_response", "route_id_mismatch", "publish_response_mismatch");

    private final int status;
    private final String code;

    CatalogApiException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }

    public Kind kind() {
        if (NOT_FOUND_CODES.contains(code)) return Kind.NOT_FOUND;
        if (status == 429 || "rate_limited".equals(code)) return Kind.RATE_LIMITED;
        if (status == 413 || TOO_LARGE_CODES.contains(code)) return Kind.TOO_LARGE;
        if (status == 503 || "publishing_disabled".equals(code)) return Kind.UNAVAILABLE;
        if (ACCOUNT_LINK_CODES.contains(code)) return Kind.ACCOUNT_LINK;
        if (INVALID_RESPONSE_CODES.contains(code)) return Kind.INVALID_RESPONSE;
        return Kind.OTHER;
    }
}
