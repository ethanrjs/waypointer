package com.babbur.waypointer.catalog;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Folds the catalog's list of the linked account's routes into the local publication records.
 * Pure: it only computes the new record list.
 *
 * <ul>
 *   <li>A known record (filed under the account, or under this device before the link) takes the
 *       catalog's owner, author name and metadata; its local payload hash and history stay.</li>
 *   <li>A route the records do not know was published from another computer: it is added
 *       without a payload hash, which is how {@link CatalogPublication#fromAnotherDevice()} tells.</li>
 *   <li>Records the catalog no longer lists are left alone: the screen's usual "route gone"
 *       handling applies to them. Records of other accounts and other catalogs are untouched.</li>
 * </ul>
 */
final class AccountRouteReconciler {
    private static final Pattern ROUTE_ID = Pattern.compile("[A-Za-z0-9_-]{22}");
    private static final Pattern ZONE_ID = Pattern.compile("[a-z0-9_]{1,64}");

    record Result(List<CatalogPublication> records, int changed) {
    }

    private AccountRouteReconciler() {
    }

    static Result reconcile(
            List<CatalogPublication> records,
            String devicePublisherId,
            String accountPublisherId,
            String fallbackName,
            List<CatalogRouteSummary> routes,
            String apiRoot,
            Instant now) {
        Objects.requireNonNull(records, "records");
        Objects.requireNonNull(routes, "routes");
        List<CatalogPublication> result = new ArrayList<>(records);
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < result.size(); i++) index.put(result.get(i).routeId(), i);
        int changed = 0;
        for (CatalogRouteSummary route : routes) {
            CatalogPublishRequest.Visibility visibility = visibility(route);
            if (!valid(route, accountPublisherId) || visibility == null) continue;
            String name = PublisherNamePolicy.valid(route.authorName()) ? route.authorName() : fallbackName;
            if (!PublisherNamePolicy.valid(name)) continue;
            Integer at = index.get(route.id());
            if (at != null) {
                CatalogPublication existing = result.get(at);
                if (!existing.apiRoot().equals(apiRoot)) continue;
                if (!existing.publisherId().equals(accountPublisherId)
                        && !existing.publisherId().equals(devicePublisherId)) continue;
                CatalogPublication updated = new CatalogPublication(existing.routeId(), accountPublisherId,
                        name, route.title(), description(route), visibility, route.zoneId(),
                        route.version(), route.codecVersion(),
                        existing.serverCreatedAt().isEmpty() ? instantText(route.createdAt())
                                : existing.serverCreatedAt(),
                        existing.sharePath(), existing.apiRoot(), existing.payloadSha256(),
                        existing.recordedAt());
                if (!updated.equals(existing)) {
                    result.set(at, updated);
                    changed++;
                }
                continue;
            }
            String created = instantText(route.createdAt());
            Instant recordedAt = created.isEmpty() ? now : Instant.parse(created);
            result.add(new CatalogPublication(route.id(), accountPublisherId, name, route.title(),
                    description(route), visibility, route.zoneId(), route.version(),
                    route.codecVersion(), created, "/r/" + route.id(), apiRoot, "", recordedAt));
            index.put(route.id(), result.size() - 1);
            changed++;
        }
        return new Result(List.copyOf(result), changed);
    }

    /** The catalog files the route under the account and it fits what the records can hold. */
    private static boolean valid(CatalogRouteSummary route, String accountPublisherId) {
        if (route == null || !accountPublisherId.equals(route.publisherId())) return false;
        if (route.id() == null || !ROUTE_ID.matcher(route.id()).matches()) return false;
        if (route.zoneId() == null || !ZONE_ID.matcher(route.zoneId()).matches()) return false;
        int titleLength = route.title() == null ? 0 : route.title().codePointCount(0, route.title().length());
        return titleLength >= 1 && titleLength <= 80 && route.version() > 0 && route.codecVersion() > 0;
    }

    private static CatalogPublishRequest.Visibility visibility(CatalogRouteSummary route) {
        return switch (route == null || route.visibility() == null ? "" : route.visibility()) {
            case "public" -> CatalogPublishRequest.Visibility.PUBLIC;
            case "unlisted" -> CatalogPublishRequest.Visibility.UNLISTED;
            default -> null;
        };
    }

    private static String description(CatalogRouteSummary route) {
        return route.description() == null ? "" : route.description();
    }

    private static String instantText(String value) {
        if (value == null || value.isEmpty()) return "";
        try {
            Instant.parse(value);
            return value;
        } catch (DateTimeParseException invalid) {
            return "";
        }
    }
}
