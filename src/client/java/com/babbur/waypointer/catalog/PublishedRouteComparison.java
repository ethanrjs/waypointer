package com.babbur.waypointer.catalog;

import com.babbur.waypointer.config.Storage;
import com.babbur.waypointer.core.WaypointGroup;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Whether the routes a player published are still what their linked local routes would publish.
 *
 * <p>Payload bytes cannot answer that on their own: the same routes encode differently after a
 * restart (style keys are written in a per-launch map order), on another zlib build, or after a
 * codec change. So when the hashes differ, both payloads are decoded the way an install decodes
 * them and the decoded routes are compared, with JSON object keys sorted.
 */
public final class PublishedRouteComparison {

    public enum Result {
        SAME,
        CHANGED,
        /** The published payload was missing or could not be decoded; nothing was verified. */
        UNVERIFIED
    }

    private PublishedRouteComparison() {
    }

    /** Fast path: identical payload bytes are the same routes. */
    public static boolean sameBytes(String localPayloadSha256, String publishedPayloadSha256) {
        return localPayloadSha256 != null && localPayloadSha256.equals(publishedPayloadSha256);
    }

    /**
     * Compares a payload prepared from the local routes with the payload the catalog serves.
     * Never throws; an unreadable published payload is {@link Result#UNVERIFIED}, never SAME.
     */
    public static Result compare(String localPayload, String publishedPayload) {
        if (publishedPayload == null || publishedPayload.isEmpty()) return Result.UNVERIFIED;
        JsonArray published;
        try {
            published = canonical(CatalogProtocol.inspectPayload(publishedPayload).groups());
        } catch (RuntimeException unreadable) {
            return Result.UNVERIFIED;
        }
        JsonArray local;
        try {
            local = canonical(CatalogProtocol.inspectPayload(localPayload).groups());
        } catch (RuntimeException unreadable) {
            return Result.UNVERIFIED;
        }
        return local.equals(published) ? Result.SAME : Result.CHANGED;
    }

    /**
     * The decoded routes as share JSON (no ids, enabled state, progress, provenance or route
     * number), keys sorted. Like the catalog encoder's own v9-versus-v11 check, manual colors only
     * count for MANUAL gradients and the paint switch only when there is a paint.
     */
    static JsonArray canonical(List<WaypointGroup> groups) {
        JsonArray routes = new JsonArray();
        for (WaypointGroup group : groups) {
            JsonObject route = Storage.routeToShareJson(group);
            if (!route.has("paint")) route.remove("paintEnabled");
            JsonElement gradient = route.get("gradientMode");
            if (gradient == null || !"MANUAL".equals(gradient.getAsString())) route.remove("manualColors");
            routes.add(sorted(route));
        }
        return routes;
    }

    private static JsonElement sorted(JsonElement element) {
        if (element.isJsonObject()) {
            Map<String, JsonElement> keys = new TreeMap<>();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                keys.put(entry.getKey(), sorted(entry.getValue()));
            }
            JsonObject out = new JsonObject();
            keys.forEach(out::add);
            return out;
        }
        if (element.isJsonArray()) {
            JsonArray out = new JsonArray();
            for (JsonElement item : element.getAsJsonArray()) out.add(sorted(item));
            return out;
        }
        return element;
    }
}
