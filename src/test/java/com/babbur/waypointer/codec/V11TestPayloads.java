package com.babbur.waypointer.codec;

import com.babbur.waypointer.core.WaypointGroup;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Test-only payloads for other packages that need package-private V11 encoders. */
public final class V11TestPayloads {

    private V11TestPayloads() {
    }

    /**
     * The compact V11 code another JVM launch writes for {@code groups}: every style object's keys
     * in the reverse of this launch's map order (the order is salted per launch).
     */
    public static String withReversedStyleKeys(List<WaypointGroup> groups) throws IOException {
        JsonObject share = V11Codec.toJson(
                V11Codec.project(groups, WaypointCodec.Options.FULL_FIDELITY), "", List.of());
        for (JsonElement route : share.getAsJsonArray("routes")) {
            JsonObject object = route.getAsJsonObject();
            reverseStyle(object);
            for (JsonElement waypoint : object.getAsJsonArray("waypoints")) reverseStyle(waypoint.getAsJsonObject());
        }
        return WaypointCodec.MAGIC + V10Transport.direct(V11CompactCodec.encodeShare(share)).transport();
    }

    private static void reverseStyle(JsonObject owner) {
        if (!owner.has("styleOverride")) return;
        JsonObject style = owner.getAsJsonObject("styleOverride");
        List<Map.Entry<String, JsonElement>> entries = new ArrayList<>(style.entrySet());
        for (Map.Entry<String, JsonElement> entry : entries) style.remove(entry.getKey());
        for (int i = entries.size() - 1; i >= 0; i--) style.add(entries.get(i).getKey(), entries.get(i).getValue());
    }
}
