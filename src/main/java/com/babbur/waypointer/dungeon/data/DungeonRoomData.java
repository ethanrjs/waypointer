package com.babbur.waypointer.dungeon.data;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.dungeon.DungeonRoomShape;
import com.babbur.waypointer.dungeon.DungeonRoomType;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class DungeonRoomData {

    public interface BlockLookup {
        String blockIdAt(int x, int y, int z);

        /** Whether the column's blocks can be read yet; a column that is not loaded reads as air. */
        default boolean isLoaded(int x, int z) {
            return true;
        }
    }

    private static final String BUNDLED_RESOURCE =
            "/assets/" + Waypointer.MOD_ID + "/dungeons/catacombs/rooms.json";
    private static final int SCHEMA_VERSION = 1;
    // Declared before ENTRIES: loading the bundled catalog already records unknown types here.
    private static final Set<String> LOGGED_UNKNOWN_TYPES = ConcurrentHashMap.newKeySet();
    private static final Map<String, DungeonRoomCatalogEntry> ENTRIES = loadBundledEntries();
    /** Core hash to the one room that has it; a hash two rooms share maps to null. */
    private static final Map<Integer, DungeonRoomCatalogEntry> BY_CORE_HASH = indexCoreHashes(ENTRIES.values());

    private DungeonRoomData() {}

    public static Collection<DungeonRoomCatalogEntry> allEntries() {
        return ENTRIES.values();
    }

    public static DungeonRoomCatalogEntry entry(String id) {
        return ENTRIES.get(DungeonRoomCatalogEntry.normalizeId(id));
    }

    /** The room a scanned core hash belongs to, or null when no room or more than one has it. */
    public static DungeonRoomCatalogEntry entryForCoreHash(int coreHash) {
        return BY_CORE_HASH.get(coreHash);
    }

    private static Map<Integer, DungeonRoomCatalogEntry> indexCoreHashes(
            Collection<DungeonRoomCatalogEntry> entries) {
        Map<Integer, DungeonRoomCatalogEntry> index = new HashMap<>();
        for (DungeonRoomCatalogEntry entry : entries) {
            for (Integer coreHash : entry.coreHashes()) {
                if (index.containsKey(coreHash) && index.get(coreHash) != entry) index.put(coreHash, null);
                else index.put(coreHash, entry);
            }
        }
        return index;
    }

    static Map<String, DungeonRoomCatalogEntry> parseEntries(String json) {
        if (json == null || json.isBlank()) return Collections.emptyMap();
        return parseEntries(JsonParser.parseString(json).getAsJsonObject());
    }

    private static Map<String, DungeonRoomCatalogEntry> parseEntries(JsonObject root) {
        if (root.has("schema") && root.get("schema").getAsInt() != SCHEMA_VERSION) {
            throw new IllegalArgumentException(
                    "Unsupported dungeon room catalog schema: " + root.get("schema"));
        }
        JsonArray rooms = root.has("rooms") ? root.getAsJsonArray("rooms") : new JsonArray();
        Map<String, DungeonRoomCatalogEntry> entries = new LinkedHashMap<>();
        for (JsonElement element : rooms) {
            DungeonRoomCatalogEntry entry = entryFromJson(element.getAsJsonObject());
            if (entries.putIfAbsent(entry.id(), entry) != null) {
                throw new IllegalArgumentException(
                        "Duplicate dungeon room id after normalization: " + entry.id());
            }
        }
        return Map.copyOf(entries);
    }

    private static Map<String, DungeonRoomCatalogEntry> loadBundledEntries() {
        try (InputStream stream = DungeonRoomData.class.getResourceAsStream(BUNDLED_RESOURCE)) {
            if (stream == null) return Collections.emptyMap();
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return parseEntries(JsonParser.parseReader(reader).getAsJsonObject());
            }
        } catch (Exception e) {
            Waypointer.LOGGER.error("Failed to load bundled dungeon room catalog", e);
            return Collections.emptyMap();
        }
    }

    private static DungeonRoomCatalogEntry entryFromJson(JsonObject json) {
        String id = string(json, "id", "");
        String name = string(json, "name", id);
        DungeonRoomType type = parseType(string(json, "type", "ROOM"));
        DungeonRoomShape shape = parseShape(string(json, "shape", "UNKNOWN"));

        List<Integer> coreHashes = new ArrayList<>();
        if (json.has("coreHashes")) {
            for (JsonElement element : json.getAsJsonArray("coreHashes")) {
                coreHashes.add(element.getAsInt());
            }
        }

        List<DungeonRoomFingerprint> fingerprints = new ArrayList<>();
        if (json.has("fingerprints")) {
            for (JsonElement element : json.getAsJsonArray("fingerprints")) {
                JsonObject fingerprint = element.getAsJsonObject();
                fingerprints.add(new DungeonRoomFingerprint(
                        integer(fingerprint, "x", 0),
                        integer(fingerprint, "y", 70),
                        integer(fingerprint, "z", 0),
                        string(fingerprint, "block", "minecraft:air")));
            }
        }

        return new DungeonRoomCatalogEntry(
                id, name, type, shape, coreHashes, fingerprints,
                integer(json, "secrets", DungeonRoomCatalogEntry.UNKNOWN_COUNT),
                integer(json, "crypts", DungeonRoomCatalogEntry.UNKNOWN_COUNT),
                integer(json, "trappedChests", DungeonRoomCatalogEntry.UNKNOWN_COUNT));
    }

    private static DungeonRoomType parseType(String raw) {
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        try {
            return DungeonRoomType.valueOf(normalized);
        } catch (IllegalArgumentException unknown) {
            if (LOGGED_UNKNOWN_TYPES.add(normalized)) {
                Waypointer.LOGGER.info(
                        "Unknown dungeon room type {} in the room catalog, treating it as ROOM",
                        normalized);
            }
            return DungeonRoomType.ROOM;
        }
    }

    private static DungeonRoomShape parseShape(String raw) {
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        return switch (normalized) {
            case "1X1", "ONE_BY_ONE" -> DungeonRoomShape.ONE_BY_ONE;
            case "1X2", "ONE_BY_TWO" -> DungeonRoomShape.ONE_BY_TWO;
            case "1X3", "ONE_BY_THREE" -> DungeonRoomShape.ONE_BY_THREE;
            case "1X4", "ONE_BY_FOUR" -> DungeonRoomShape.ONE_BY_FOUR;
            case "2X2", "TWO_BY_TWO" -> DungeonRoomShape.TWO_BY_TWO;
            case "L_SHAPE", "L" -> DungeonRoomShape.L_SHAPE;
            default -> DungeonRoomShape.UNKNOWN;
        };
    }

    private static int integer(JsonObject json, String name, int fallback) {
        return json.has(name) ? json.get(name).getAsInt() : fallback;
    }

    private static String string(JsonObject json, String name, String fallback) {
        return json.has(name) ? json.get(name).getAsString() : fallback;
    }
}
