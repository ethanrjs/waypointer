package com.babbur.waypointer.mineshaft;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.core.Zone;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every block a Frozen Corpse can spawn on, per Glacite Mineshaft layout (issue #204). The bundled
 * list comes from the SkyHanni-REPO {@code constants/FrozenCorpses.json} (MIT, see
 * THIRD_PARTY_NOTICES.md). The Vanguard layout is left out: its one corpse is always in plain sight.
 */
public final class FrozenCorpseSpots {

    static final String RESOURCE = "/assets/waypointer/mineshaft/frozen_corpses.json";
    static final String VANGUARD_LAYOUT = "FAIR_1";

    public record Spot(int x, int y, int z) {}

    private static volatile Map<String, List<Spot>> bundled;

    private FrozenCorpseSpots() {}

    /** Spots for a layout code from {@link Zone#mineshaftLayoutCode}; empty when unknown. */
    public static List<Spot> forLayout(String layoutCode) {
        return forLayout(bundled(), layoutCode);
    }

    static List<Spot> forLayout(Map<String, List<Spot>> byCode, String layoutCode) {
        if (layoutCode == null || VANGUARD_LAYOUT.equals(layoutCode)) return List.of();
        if (Zone.MINESHAFT_CRYSTAL_LAYOUT_CODE.equals(layoutCode)) {
            // Every crystal variant shares one layout; any _C entry holds its spots.
            for (Map.Entry<String, List<Spot>> entry : byCode.entrySet()) {
                if (entry.getKey().endsWith("_C")) return entry.getValue();
            }
            return List.of();
        }
        return byCode.getOrDefault(layoutCode, List.of());
    }

    private static Map<String, List<Spot>> bundled() {
        Map<String, List<Spot>> loaded = bundled;
        if (loaded != null) return loaded;
        synchronized (FrozenCorpseSpots.class) {
            if (bundled != null) return bundled;
            Map<String, List<Spot>> parsed = Map.of();
            try (InputStream in = FrozenCorpseSpots.class.getResourceAsStream(RESOURCE)) {
                if (in != null) parsed = parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            } catch (Exception e) {
                Waypointer.LOGGER.warn("Could not read bundled frozen corpse spots", e);
            }
            bundled = parsed;
            return parsed;
        }
    }

    static Map<String, List<Spot>> parse(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonObject locations = root.getAsJsonObject("locations");
        Map<String, List<Spot>> out = new LinkedHashMap<>();
        if (locations == null) return Map.of();
        for (Map.Entry<String, JsonElement> entry : locations.entrySet()) {
            if (!entry.getValue().isJsonArray()) continue;
            List<Spot> spots = new ArrayList<>();
            for (JsonElement element : entry.getValue().getAsJsonArray()) {
                Spot spot = parseSpot(element.isJsonPrimitive() ? element.getAsString() : null);
                if (spot != null) spots.add(spot);
            }
            out.put(entry.getKey(), List.copyOf(spots));
        }
        return Map.copyOf(out);
    }

    static Spot parseSpot(String text) {
        if (text == null) return null;
        String[] parts = text.split(":");
        if (parts.length != 3) return null;
        try {
            return new Spot(Integer.parseInt(parts[0].trim()), Integer.parseInt(parts[1].trim()),
                    Integer.parseInt(parts[2].trim()));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
