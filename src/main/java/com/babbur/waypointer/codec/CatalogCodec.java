package com.babbur.waypointer.codec;

import com.babbur.waypointer.core.WaypointGroup;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.List;

public final class CatalogCodec {
    public static final int V11_CODEC_VERSION = V11Codec.WIRE_VERSION;

    private CatalogCodec() {}

    public static String encode(List<WaypointGroup> groups) {
        if (groups == null) throw new IllegalArgumentException("groups cannot be null");
        String v9 = null;
        try {
            v9 = WaypointCodec.encodeCatalog(groups);
        } catch (IllegalArgumentException | IllegalStateException refused) {
            // Names, sizes or zones v9 cannot carry: v11 below carries them.
        }
        if (v9 != null && installsAsSameRoutes(groups, v9)) return v9;
        return V11Codec.encodeBest(groups, WaypointCodec.Options.FULL_FIDELITY, RouteLibraryMetadata.empty());
    }

    public static boolean isV11(String payload) {
        return V11Codec.isPayload(payload);
    }

    public static V11Codec.Decoded decodeV11(String payload) {
        return V11Codec.decode(payload);
    }

    /** A v9 payload the install check refuses is never published; v11 carries those routes. */
    static boolean installsAsSameRoutes(List<WaypointGroup> groups, String v9) {
        WaypointCodec.Decoded decoded;
        try {
            decoded = WaypointCodec.decodeCanonicalV9(v9);
        } catch (RuntimeException refused) {
            return false;
        }
        return shown(groups, "").equals(shown(decoded.groups(), decoded.label()));
    }

    /** The routes as a player sees them: manual colours only count on manually coloured routes. */
    private static String shown(List<WaypointGroup> groups, String label) {
        JsonObject root = V11Codec.toJson(
                V11Codec.project(groups, WaypointCodec.Options.FULL_FIDELITY), label, List.of());
        for (JsonElement route : root.getAsJsonArray("routes")) {
            JsonObject object = route.getAsJsonObject();
            if (!"MANUAL".equals(object.get("gradientMode").getAsString())) object.remove("manualColors");
        }
        return V11Codec.fingerprint(root);
    }
}
