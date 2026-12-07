package com.babbur.waypointer.routejson;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.core.CatalogRouteProvenance;
import com.babbur.waypointer.core.RoutePack;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import com.babbur.waypointer.core.WaypointStyle;
import com.babbur.waypointer.dungeon.data.DungeonRoomData;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

/**
 * The JSON shape of one route, shared by {@code waypoints.json} and the V11 share format (whose
 * payload is this JSON). Changing a field name or default here changes both, so golden fixtures
 * and storage tests guard it.
 */
public final class RouteJson {

    /** A route's waypoints and, when any differs from what is shown, the manual colours they return to. */
    public record WaypointArrays(JsonArray waypoints, JsonArray manualColors) {
    }

    private final UnaryOperator<WaypointStyle> normalizeStyle;

    /** {@code normalizeStyle} cleans style overrides read back from JSON. */
    public RouteJson(UnaryOperator<WaypointStyle> normalizeStyle) {
        this.normalizeStyle = Objects.requireNonNull(normalizeStyle);
    }

    /** A route as share payloads carry it: storage JSON without the local-only fields. */
    public JsonObject routeToShareJson(WaypointGroup g) {
        JsonObject o = groupToJson(g, true);
        o.remove("id");
        o.remove("currentIndex");
        o.remove("enabled");
        o.remove("catalogSource");
        o.remove("routePack");
        o.remove("radiusSource");
        o.remove("routeNumber");
        return o;
    }

    public WaypointGroup routeFromShareJson(JsonObject o) {
        JsonObject copy = o.deepCopy();
        copy.remove("id");
        copy.remove("currentIndex");
        copy.remove("enabled");
        copy.remove("catalogSource");
        copy.remove("routePack");
        copy.remove("radiusSource");
        copy.remove("routeNumber");
        return groupFromJson(copy);
    }

    public JsonObject groupToJson(WaypointGroup g) {
        return groupToJson(g, false);
    }

    public JsonObject groupToJson(WaypointGroup g, boolean withTemporary) {
        return groupToJson(g, waypointsToJson(g, withTemporary));
    }

    /** One route, with its waypoint arrays already built (storage reuses them while unchanged). */
    public JsonObject groupToJson(WaypointGroup g, WaypointArrays waypoints) {
        JsonObject o = new JsonObject();
        o.addProperty("id", g.id());
        o.addProperty("name", g.name());
        o.addProperty("zone", g.zoneId());
        o.addProperty("enabled", g.enabled());
        o.addProperty("currentIndex", g.currentIndex());
        o.addProperty("gradientMode", g.gradientMode().name());
        o.addProperty("loadMode", g.loadMode().name());
        o.addProperty("routeKind", g.routeKind().name());
        o.addProperty("defaultRadius", g.defaultRadius());
        if (g.radiusSource() != WaypointGroup.RadiusSource.UNKNOWN) {
            o.addProperty("radiusSource", g.radiusSource().name());
        }
        if (g.routeNumber() > 0) o.addProperty("routeNumber", g.routeNumber());
        o.addProperty("skipAheadEnabled", g.skipAheadEnabled());
        o.addProperty("staticColor", g.staticColor());
        o.addProperty("gradientStartColor", g.gradientStartColor());
        o.addProperty("gradientEndColor", g.gradientEndColor());
        o.addProperty("paintEnabled", g.paintEnabled());
        if (!g.icon().isEmpty()) o.addProperty("icon", g.icon());
        if (!g.grottoLayout().isEmpty()) o.addProperty("grottoLayout", g.grottoLayout());
        if (!g.stylePresetId().isEmpty()) o.addProperty("stylePresetId", g.stylePresetId());
        if (!g.styleOverride().isEmpty()) o.add("styleOverride", styleToJson(g.styleOverride()));
        if (g.catalogProvenance() != null) {
            o.add("catalogSource", catalogProvenanceToJson(g.catalogProvenance()));
        }
        if (g.routePack() != null) {
            JsonObject pack = new JsonObject();
            pack.addProperty("id", g.routePack().id());
            pack.addProperty("name", g.routePack().name());
            o.add("routePack", pack);
        }
        if (g.paint() != null) o.add("paint", paintToJson(g.paint()));
        o.add("waypoints", waypoints.waypoints());
        if (waypoints.manualColors() != null) o.add("manualColors", waypoints.manualColors());
        return o;
    }

    /** The waypoints and, when any differs from what is shown, the manual colours they return to. */
    public WaypointArrays waypointsToJson(WaypointGroup g, boolean withTemporary) {
        JsonArray wps = new JsonArray();
        JsonArray manualColors = new JsonArray();
        List<Integer> manualColorSnapshot = g.manualColorSnapshot();
        boolean hasHiddenManualColors = false;
        for (int i = 0; i < g.size(); i++) {
            Waypoint w = g.get(i);
            if (w.isTemp() && !withTemporary) continue;
            wps.add(waypointToJson(w));
            int manualColor = manualColorSnapshot.get(i);
            manualColors.add(manualColor);
            hasHiddenManualColors |= manualColor != (w.color() & 0xFFFFFF);
        }
        return new WaypointArrays(wps, hasHiddenManualColors ? manualColors : null);
    }

    public WaypointGroup groupFromJson(JsonObject o) {
        return groupFromJson(o, null);
    }

    /**
     * Reads one group. With a {@code damage} list, waypoints that cannot be read are skipped and
     * noted there (loading a save); without one, any unreadable waypoint fails the group (shares).
     */
    public WaypointGroup groupFromJson(JsonObject o, List<String> damage) {
        String id = o.has("id") ? o.get("id").getAsString() : UUID.randomUUID().toString();
        String name = o.has("name") ? o.get("name").getAsString() : "";
        String zone = o.has("zone") ? o.get("zone").getAsString() : "unknown";
        WaypointGroup g = new WaypointGroup(id, name, zone);
        if (o.has("icon") && o.get("icon").isJsonPrimitive()) g.setIcon(o.get("icon").getAsString());
        if (o.has("grottoLayout") && o.get("grottoLayout").isJsonPrimitive())
            g.setGrottoLayout(o.get("grottoLayout").getAsString());
        if (o.has("stylePresetId") && o.get("stylePresetId").isJsonPrimitive())
            g.setStylePresetId(o.get("stylePresetId").getAsString());
        g.setStyleOverride(styleFromJson(o.get("styleOverride")));
        if (o.has("catalogSource") && !o.get("catalogSource").isJsonNull()) {
            try {
                g.setCatalogProvenance(catalogProvenanceFromJson(
                        o.getAsJsonObject("catalogSource")));
            } catch (RuntimeException invalidProvenance) {
                Waypointer.LOGGER.warn(
                        "Ignoring invalid catalog provenance for group {}", id,
                        invalidProvenance);
            }
        }
        if (o.has("routePack") && o.get("routePack").isJsonObject()) {
            try {
                JsonObject pack = o.getAsJsonObject("routePack");
                g.setRoutePack(new RoutePack(pack.get("id").getAsString(),
                        pack.has("name") ? pack.get("name").getAsString() : ""));
            } catch (RuntimeException invalidPack) {
                Waypointer.LOGGER.warn("Ignoring invalid route pack for group {}", id, invalidPack);
            }
        }
        if (o.has("enabled"))       g.setEnabled(o.get("enabled").getAsBoolean());
        if (o.has("defaultRadius")) g.setDefaultRadius(o.get("defaultRadius").getAsDouble());
        if (o.has("radiusSource") && o.get("radiusSource").isJsonPrimitive()) parseEnum(WaypointGroup.RadiusSource.class,
                o.get("radiusSource").getAsString()).ifPresent(g::setRadiusSource);
        if (o.has("routeNumber")) {
            int number = wholeNumber(o.get("routeNumber"));
            if (number > 0) g.setRouteNumber(number);
        }
        if (o.has("staticColor"))   g.setStaticColor(o.get("staticColor").getAsInt());
        if (o.has("gradientMode")) parseEnum(WaypointGroup.GradientMode.class,
                o.get("gradientMode").getAsString()).ifPresent(g::setGradientMode);
        if (o.has("loadMode")) parseEnum(WaypointGroup.LoadMode.class,
                o.get("loadMode").getAsString()).ifPresent(g::setLoadMode);
        if (o.has("routeKind")) {
            parseEnum(WaypointGroup.RouteKind.class,
                    o.get("routeKind").getAsString()).ifPresent(g::setRouteKind);
        } else if (DungeonRoomData.entry(zone) != null) {
            g.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        }
        if (o.has("skipAheadEnabled")) g.setSkipAheadEnabled(o.get("skipAheadEnabled").getAsBoolean());
        if (o.has("gradientStartColor")) g.setGradientStartColor(o.get("gradientStartColor").getAsInt());
        if (o.has("gradientEndColor"))   g.setGradientEndColor(o.get("gradientEndColor").getAsInt());
        if (o.has("paintEnabled")) g.setPaintEnabled(o.get("paintEnabled").getAsBoolean());
        if (o.has("paint") && !o.get("paint").isJsonNull()) {
            try {
                g.setPaint(paintFromJson(o.getAsJsonObject("paint")));
            } catch (RuntimeException invalidPaint) {
                Waypointer.LOGGER.warn("Ignoring invalid waypoint paint for group {}", id, invalidPaint);
            }
        }
        List<Integer> skipped = new ArrayList<>();
        if (o.has("waypoints")) {
            JsonArray encoded = o.getAsJsonArray("waypoints");
            List<Waypoint> waypoints = new ArrayList<>(encoded.size());
            for (int index = 0; index < encoded.size(); index++) {
                try {
                    waypoints.add(waypointFromJson(encoded.get(index).getAsJsonObject()));
                } catch (RuntimeException unreadable) {
                    if (damage == null) throw unreadable;
                    damage.add("route " + id + " waypoint " + (index + 1) + ": " + unreadable.getMessage());
                    skipped.add(index);
                }
            }
            g.addAll(waypoints);
        }
        if (o.has("manualColors") && !o.get("manualColors").isJsonNull()) {
            try {
                JsonArray encodedColors = o.getAsJsonArray("manualColors");
                List<Integer> manualColors = new ArrayList<>(encodedColors.size());
                for (int index = 0; index < encodedColors.size(); index++) {
                    if (!skipped.contains(index)) manualColors.add(encodedColors.get(index).getAsInt());
                }
                if (!g.setManualColorSnapshot(manualColors)) {
                    Waypointer.LOGGER.warn("Ignoring invalid manual colors for group {}", id);
                }
            } catch (RuntimeException invalidManualColors) {
                Waypointer.LOGGER.warn(
                        "Ignoring invalid manual colors for group {}", id, invalidManualColors);
            }
        }
        if (o.has("currentIndex")) g.setCurrentIndex(o.get("currentIndex").getAsInt());
        return g;
    }

    private static JsonObject catalogProvenanceToJson(CatalogRouteProvenance provenance) {
        JsonObject out = new JsonObject();
        out.addProperty("apiRoot", provenance.apiRoot());
        out.addProperty("routeId", provenance.routeId());
        out.addProperty("routeVersion", provenance.routeVersion());
        out.addProperty("codecVersion", provenance.codecVersion());
        out.addProperty("payloadSha256", provenance.payloadSha256());
        out.addProperty("groupIndex", provenance.groupIndex());
        out.addProperty("groupCount", provenance.groupCount());
        return out;
    }

    private static CatalogRouteProvenance catalogProvenanceFromJson(JsonObject object) {
        if (object == null) throw new IllegalArgumentException("catalogSource must be an object");
        return new CatalogRouteProvenance(
                object.get("apiRoot").getAsString(),
                object.get("routeId").getAsString(),
                object.get("routeVersion").getAsInt(),
                object.get("codecVersion").getAsInt(),
                object.get("payloadSha256").getAsString(),
                object.get("groupIndex").getAsInt(),
                object.get("groupCount").getAsInt());
    }

    public JsonObject waypointToJson(Waypoint w) {
        JsonObject o = new JsonObject();
        o.addProperty("x", w.x());
        o.addProperty("y", w.y());
        o.addProperty("z", w.z());
        if (!w.styleOverride().isEmpty()) o.add("styleOverride", styleToJson(w.styleOverride()));
        if (w.hasName())            o.addProperty("name", w.name());
        o.addProperty("color", w.color());
        if (w.flags() != 0)          o.addProperty("flags", w.flags());
        if (w.customRadius() > 0)    o.addProperty("radius", w.customRadius());
        if (w.hasCustomPrecisePosition()) {
            o.addProperty("preciseX", w.preciseX());
            o.addProperty("preciseY", w.preciseY());
            o.addProperty("preciseZ", w.preciseZ());
        }
        return o;
    }

    public Waypoint waypointFromJson(JsonObject o) {
        int x = o.get("x").getAsInt();
        int y = o.get("y").getAsInt();
        int z = o.get("z").getAsInt();
        String name  = o.has("name")   ? o.get("name").getAsString()   : "";
        int color    = o.has("color")  ? o.get("color").getAsInt()     : Waypoint.DEFAULT_COLOR;
        int flags    = o.has("flags")  ? o.get("flags").getAsInt()     : 0;
        double rad   = o.has("radius") ? o.get("radius").getAsDouble() : 0.0;
        Waypoint base = new Waypoint(x, y, z, name, color, flags, rad);
        int preciseX = o.has("preciseX") ? o.get("preciseX").getAsInt() : base.preciseX();
        int preciseY = o.has("preciseY") ? o.get("preciseY").getAsInt() : base.preciseY();
        int preciseZ = o.has("preciseZ") ? o.get("preciseZ").getAsInt() : base.preciseZ();
        return base.withPreciseSixteenths(preciseX, preciseY, preciseZ)
                .withStyleOverride(styleFromJson(o.get("styleOverride")));
    }

    private static JsonObject styleToJson(WaypointStyle style) {
        JsonObject object = new JsonObject();
        style.values().forEach(object::addProperty);
        return object;
    }

    private WaypointStyle styleFromJson(JsonElement value) {
        if (value == null || !value.isJsonObject()) return WaypointStyle.EMPTY;
        Map<String, String> values = new LinkedHashMap<>();
        value.getAsJsonObject().entrySet().forEach(entry -> {
            if (entry.getValue().isJsonPrimitive())
                values.put(entry.getKey(), entry.getValue().getAsString());
        });
        return normalizeStyle.apply(new WaypointStyle(values));
    }

    public static JsonObject paintToJson(WaypointPaint paint) {
        JsonObject out = new JsonObject();
        JsonArray palette = new JsonArray();
        for (int color : paint.paletteCopy()) palette.add(color);
        out.add("palette", palette);
        out.addProperty("pixels", paint.pixelsBase64());
        return out;
    }

    public static WaypointPaint paintFromJson(JsonObject o) {
        if (o != null && o.has("frames")) {
            JsonArray frames = o.getAsJsonArray("frames");
            if (frames.isEmpty()) throw new IllegalArgumentException("waypoint paint has no frames");
            o = frames.get(0).getAsJsonObject();
        }
        if (o == null || !o.has("palette") || !o.get("palette").isJsonArray()) {
            throw new IllegalArgumentException("waypoint paint palette is missing");
        }
        JsonArray paletteJson = o.getAsJsonArray("palette");
        if (paletteJson.size() != WaypointPaint.PALETTE_SIZE) {
            throw new IllegalArgumentException("waypoint paint palette must contain 16 colors");
        }
        int[] palette = new int[WaypointPaint.PALETTE_SIZE];
        for (int i = 0; i < palette.length; i++) {
            palette[i] = paletteJson.get(i).getAsInt();
        }
        if (!o.has("pixels") || !o.get("pixels").isJsonPrimitive()) {
            throw new IllegalArgumentException("waypoint paint pixels are missing");
        }
        return new WaypointPaint(palette,
                WaypointPaint.decodePixels(o.get("pixels").getAsString()));
    }

    private static <E extends Enum<E>> Optional<E> parseEnum(Class<E> type, String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        try {
            return Optional.of(Enum.valueOf(type, raw.trim()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** A positive whole number from saved JSON, or 0 when the value is anything else. */
    public static int wholeNumber(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return 0;
        try {
            return Math.max(0, value.getAsBigDecimal().intValueExact());
        } catch (ArithmeticException | NumberFormatException notWhole) {
            return 0;
        }
    }
}
