package com.babbur.waypointer.core;

import com.babbur.waypointer.util.CatalogIds;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Objects;
import java.util.regex.Pattern;

public record CatalogRouteProvenance(
        String apiRoot,
        String routeId,
        int routeVersion,
        int codecVersion,
        String payloadSha256,
        int groupIndex,
        int groupCount) {

    private static final int MAX_GROUPS = 256;

    public CatalogRouteProvenance {
        apiRoot = normalizeApiRoot(apiRoot);
        routeId = requireMatch(routeId, "route ID", CatalogIds.ROUTE_ID);
        payloadSha256 = requireMatch(payloadSha256, "payload hash", CatalogIds.SHA256);
        if (routeVersion <= 0) throw new IllegalArgumentException("Invalid route version");
        if (codecVersion <= 0) throw new IllegalArgumentException("Invalid codec version");
        if (groupCount <= 0 || groupCount > MAX_GROUPS) {
            throw new IllegalArgumentException("Invalid catalog group count");
        }
        if (groupIndex < 0 || groupIndex >= groupCount) {
            throw new IllegalArgumentException("Invalid catalog group index");
        }
    }

    public boolean belongsTo(String expectedApiRoot, String expectedRouteId) {
        return apiRoot.equals(normalizeApiRoot(expectedApiRoot))
                && routeId.equals(expectedRouteId);
    }

    public static String normalizeApiRoot(String value) {
        Objects.requireNonNull(value, "apiRoot");
        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException malformed) {
            throw new IllegalArgumentException("Invalid catalog API root", malformed);
        }
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null
                || uri.getFragment() != null) {
            throw new IllegalArgumentException("Invalid catalog API root");
        }
        String text = uri.toString();
        return text.endsWith("/") ? text : text + "/";
    }

    private static String requireMatch(String value, String name, Pattern pattern) {
        if (value == null || !pattern.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid " + name);
        }
        return value;
    }
}
