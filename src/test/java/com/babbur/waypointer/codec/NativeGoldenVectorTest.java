package com.babbur.waypointer.codec;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Every committed native golden code (wire v1 to v9) still decodes to exactly what it did. */
class NativeGoldenVectorTest {

    private static final String FIXTURE = "/fixtures/waypointer-native-golden-vectors.json";

    @Test
    void everyCommittedVectorDecodesToItsRecordedRoutes() throws Exception {
        JsonObject root;
        try (InputStream input = getClass().getResourceAsStream(FIXTURE)) {
            assertNotNull(input, "missing committed native codec golden fixture");
            root = JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }

        JsonObject dictionaries = root.getAsJsonObject("dictionaries");
        assertDictionary(dictionaries.getAsJsonObject("legacyV1ToV8"), CodecDictionary.bytes());
        assertDictionary(dictionaries.getAsJsonObject("v9"), V9CodecDictionary.BYTES);

        Set<Integer> versions = new HashSet<>();
        Set<Integer> v9Kinds = new HashSet<>();
        for (JsonElement element : root.getAsJsonArray("vectors")) {
            JsonObject vector = element.getAsJsonObject();
            String id = vector.get("id").getAsString();
            String code = vector.get("code").getAsString();
            int version = vector.get("wireVersion").getAsInt();
            versions.add(version);

            DecodeDebug debug = WaypointCodec.debugDecode(code);
            assertEquals(version, debug.version(), id);
            assertEquals(vector.getAsJsonObject("decoded"), decodedSemantics(code), id);
            if (version == V9Wire.V9) {
                int kind = vector.get("v9ContentKind").getAsInt();
                v9Kinds.add(kind);
                assertEquals(kind, V9Wire.contentKind(debug.headerByte()), id);
            }
        }

        assertEquals(Set.of(1, 2, 3, 4, 5, 6, 7, 8, 9), versions);
        assertEquals(Set.of(
                V9Wire.CONTENT_KIND_GENERAL_ROUTE,
                V9Wire.CONTENT_KIND_COMPACT_ROUTE,
                V9Wire.CONTENT_KIND_COORDINATE_ROUTE,
                V9Wire.CONTENT_KIND_COORDINATE_ROUTE_WITH_META), v9Kinds);
    }

    private static void assertDictionary(JsonObject recorded, byte[] bytes) throws Exception {
        assertEquals(recorded.get("bytes").getAsInt(), bytes.length);
        assertEquals(recorded.get("sha256").getAsString(),
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
    }

    private static JsonObject decodedSemantics(String code) {
        WaypointCodec.Decoded decoded = WaypointCodec.decodeFull(code);
        JsonObject result = new JsonObject();
        result.addProperty("label", decoded.label());
        JsonArray groups = new JsonArray();
        for (WaypointGroup group : decoded.groups()) groups.add(groupSemantics(group));
        result.add("groups", groups);
        return result;
    }

    private static JsonObject groupSemantics(WaypointGroup group) {
        JsonObject json = new JsonObject();
        json.addProperty("name", group.name());
        json.addProperty("zoneId", group.zoneId());
        json.addProperty("gradientMode", group.gradientMode().name());
        json.addProperty("loadMode", group.loadMode().name());
        json.addProperty("routeKind", group.routeKind().name());
        json.addProperty("defaultRadius", group.defaultRadius());
        json.addProperty("skipAheadEnabled", group.skipAheadEnabled());
        json.addProperty("staticColor", group.staticColor());
        json.addProperty("gradientStartColor", group.gradientStartColor());
        json.addProperty("gradientEndColor", group.gradientEndColor());
        json.addProperty("enabled", group.enabled());
        json.addProperty("currentIndex", group.currentIndex());
        JsonArray waypoints = new JsonArray();
        for (Waypoint waypoint : group.waypoints()) {
            JsonObject point = new JsonObject();
            point.addProperty("x", waypoint.x());
            point.addProperty("y", waypoint.y());
            point.addProperty("z", waypoint.z());
            point.addProperty("preciseX", waypoint.preciseX());
            point.addProperty("preciseY", waypoint.preciseY());
            point.addProperty("preciseZ", waypoint.preciseZ());
            point.addProperty("name", waypoint.name());
            point.addProperty("color", waypoint.color());
            point.addProperty("flags", waypoint.flags());
            point.addProperty("flagsUnsigned", Integer.toUnsignedLong(waypoint.flags()));
            point.addProperty("customRadius", waypoint.customRadius());
            point.addProperty("tempMode", waypoint.tempMode().code());
            point.addProperty("expiresAtMillis", waypoint.expiresAtMillis());
            waypoints.add(point);
        }
        json.add("waypoints", waypoints);
        return json;
    }
}
