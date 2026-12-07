package com.babbur.waypointer.config;


import com.babbur.waypointer.util.AsyncSaver;
import com.babbur.waypointer.util.FileMoves;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteFolder;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import com.babbur.waypointer.routejson.RouteJson;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class Storage {

    public static final int SCHEMA_VERSION = 2;
    private static final String FILE_NAME = "waypoints.json";

    private static final long SAVE_DEBOUNCE_MS = 400L;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final RouteJson ROUTE_JSON = new RouteJson(WaypointStyles::normalizeKeepingUnknown);

    private final Path file;
    private AsyncSaver saver;
    private ActiveGroupManager managerRef;
    /** Built on the client thread and never changed afterwards; the saver thread turns it into text. */
    private volatile JsonObject pendingSnapshot;
    /** What the file holds as far as this session knows; a snapshot that serialises to it is not written. */
    private volatile String lastWrittenJson;
    /** Waypoint arrays of each saved route, reused while the route's waypoint list is unchanged. */
    private final Map<WaypointGroup, CachedWaypoints> waypointCache = new IdentityHashMap<>();

    private boolean snapshotStale;
    private int snapshotCount;
    private volatile int writeCount;
    private volatile boolean writesBlocked;
    private int pendingCanonicalRewriteGroups;
    private boolean pendingSchemaRewrite;

    private record CachedWaypoints(long version, RouteJson.WaypointArrays arrays) {
    }

    public Storage(Path file) {
        this.file = file;
    }

    public static Storage defaultLocation() {
        Path dir = FabricLoader.getInstance().getConfigDir().resolve(Waypointer.MOD_ID);
        return new Storage(dir.resolve(FILE_NAME));
    }

    public Path file() {
        return file;
    }

    public DebugSnapshot debugSnapshot() {
        boolean exists = Files.isRegularFile(file);
        long size = -1L;
        long modifiedAtMillis = -1L;
        if (exists) {
            try {
                size = Files.size(file);
                modifiedAtMillis = Files.getLastModifiedTime(file).toMillis();
            } catch (IOException ignored) {
            }
        }
        return new DebugSnapshot(file.getFileName().toString(), exists, size, modifiedAtMillis,
                saver != null, writesBlocked, pendingSnapshot != null, snapshotCount, writeCount);
    }

    public record DebugSnapshot(String fileName, boolean exists, long sizeBytes,
                                long modifiedAtMillis, boolean attached,
                                boolean writesBlocked, boolean snapshotReady,
                                int snapshotsCaptured, int writesCompleted) {
    }

    public void load(ActiveGroupManager manager) {
        pendingCanonicalRewriteGroups = 0;
        pendingSchemaRewrite = false;
        if (!Files.exists(file)) return;

        String raw;
        try {
            raw = Files.readString(file);
        } catch (IOException e) {
            writesBlocked = true;
            Waypointer.LOGGER.error("Failed to load waypoints from {}", file, e);
            return;
        }

        ParsedGroups parsedGroups;
        try {
            parsedGroups = parseGroups(raw);
        } catch (NewerSchemaException newer) {
            // Written by a newer Waypointer: the routes are fine, this build just cannot read them.
            writesBlocked = true;
            Waypointer.LOGGER.error(
                    "Waypoints at {} use newer schema version {} (current {}); starting without them and blocking writes to preserve the original file",
                    file, newer.schema, SCHEMA_VERSION);
            return;
        } catch (RuntimeException e) {
            quarantineInvalidFile(e);
            return;
        }
        // What could be read loads either way; without a copy of the damaged original, nothing is saved.
        writesBlocked = !parsedGroups.damage().isEmpty() && !keepDamagedOriginal(parsedGroups.damage());
        lastWrittenJson = raw;
        pendingCanonicalRewriteGroups = parsedGroups.canonicalizedZoneCount();
        pendingSchemaRewrite = !parsedGroups.damage().isEmpty() || parsedGroups.requiresRewrite()
                || parsedGroups.groups().stream().anyMatch(group -> group.routeNumber() <= 0);
        manager.restoreRouteNumberHighWatermarks(parsedGroups.routeNumbers());
        List<Integer> savedNumbers = parsedGroups.groups().stream().map(WaypointGroup::routeNumber).toList();
        manager.replaceAll(parsedGroups.groups(), parsedGroups.folders(), parsedGroups.memberships());
        pendingSchemaRewrite |= !savedNumbers.equals(
                parsedGroups.groups().stream().map(WaypointGroup::routeNumber).toList());
        Waypointer.LOGGER.info("Loaded {} waypoint group(s) from {}", parsedGroups.groups().size(), file);
    }

    public void attach(ActiveGroupManager manager) {
        this.managerRef = manager;
        this.pendingSnapshot = captureSnapshot(manager);
        this.saver = new AsyncSaver("waypoints", this::writeToDisk, SAVE_DEBOUNCE_MS);
        manager.addPersistentDataListener(this::markDirtyFromManager);
        if (pendingCanonicalRewriteGroups > 0 || pendingSchemaRewrite) {
            Waypointer.LOGGER.info("Migrating waypoint storage in {} ({} canonicalized zone ID(s))",
                    file, pendingCanonicalRewriteGroups);
            pendingCanonicalRewriteGroups = 0;
            pendingSchemaRewrite = false;
            saver.markDirty();
        }
    }

    public void save(ActiveGroupManager manager) {
        boolean attachedToSameManager = saver != null && managerRef == manager;
        this.managerRef = manager;
        this.pendingSnapshot = captureSnapshot(manager);
        if (attachedToSameManager) {
            saver.markDirty();
            return;
        }
        writeToDisk();
    }

    public void flush() {
        pumpPendingSnapshot();
        if (saver != null) saver.flush();
    }

    public void pumpPendingSnapshot() {
        if (!snapshotStale) return;
        ActiveGroupManager manager = managerRef;
        if (manager == null) {
            snapshotStale = false;
            return;
        }
        snapshotStale = false;
        pendingSnapshot = captureSnapshot(manager);
        if (saver != null) saver.markDirty();
    }

    private void markDirtyFromManager() {
        if (managerRef == null) return;
        snapshotStale = true;
    }

    private void writeToDisk() {
        JsonObject snapshot = pendingSnapshot;
        if (snapshot == null || writesBlocked) return;
        String json = GSON.toJson(snapshot);
        // A world join resets progress to where it already was: nothing changed, nothing to write.
        if (json.equals(lastWrittenJson)) return;
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            writeDurably(tmp, json);
            FileMoves.replace(tmp, file);
            lastWrittenJson = json;
            writeCount++;
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to save waypoints to " + file, e);
        }
    }

    static void writeDurably(Path target, String json) throws IOException {
        try (FileChannel channel = FileChannel.open(target,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE)) {
            ByteBuffer bytes = StandardCharsets.UTF_8.encode(json);
            while (bytes.hasRemaining()) channel.write(bytes);
            channel.force(true);
        }
    }

    /**
     * Some entries could not be read and are left out of what loads. The file as it was is copied
     * aside first, so the next save cannot lose them; without that copy nothing is written.
     */
    private boolean keepDamagedOriginal(List<String> damage) {
        Path copy = file.resolveSibling(file.getFileName() + ".damaged");
        int suffix = 1;
        while (Files.exists(copy)) {
            copy = file.resolveSibling(file.getFileName() + ".damaged." + suffix++);
        }
        try {
            Files.copy(file, copy);
            Waypointer.LOGGER.error("Skipped unreadable waypoint data in {} ({}); the original is kept at {}",
                    file, String.join("; ", damage), copy);
            return true;
        } catch (IOException copyFailure) {
            Waypointer.LOGGER.error(
                    "Skipped unreadable waypoint data in {} ({}) but could not keep a copy; saves are disabled to prevent data loss",
                    file, String.join("; ", damage), copyFailure);
            return false;
        }
    }

    private void quarantineInvalidFile(RuntimeException cause) {
        writesBlocked = true;
        Path quarantine = file.resolveSibling(file.getFileName() + ".invalid");
        int suffix = 1;
        while (Files.exists(quarantine)) {
            quarantine = file.resolveSibling(file.getFileName() + ".invalid." + suffix++);
        }

        try {
            Files.move(file, quarantine);
            writesBlocked = false;
            Waypointer.LOGGER.error("Invalid waypoint data moved from {} to {}", file, quarantine, cause);
        } catch (IOException quarantineFailure) {
            writesBlocked = true;
            cause.addSuppressed(quarantineFailure);
            Waypointer.LOGGER.error(
                    "Invalid waypoint data at {} could not be quarantined; saves are disabled to prevent data loss",
                    file, cause);
        }
    }

    private JsonObject snapshotToJson(ActiveGroupManager manager) {
        if (manager == null) return null;
        JsonObject root = new JsonObject();
        root.addProperty("schema", SCHEMA_VERSION);
        JsonObject routeNumbers = new JsonObject();
        manager.routeNumberHighWatermarks().forEach(routeNumbers::addProperty);
        root.add("routeNumberHighWatermarks", routeNumbers);
        JsonArray groups = new JsonArray();
        Set<WaypointGroup> saved = Collections.newSetFromMap(new IdentityHashMap<>());
        for (WaypointGroup g : manager.allGroups()) {
            if (g.temp() || g.runtimeOnly()) continue;
            groups.add(ROUTE_JSON.groupToJson(g, cachedWaypoints(g).arrays()));
            saved.add(g);
        }
        waypointCache.keySet().retainAll(saved);
        root.add("groups", groups);
        // One pass over the routes, in their order, instead of one per folder.
        Map<String, JsonArray> membersByFolder = new HashMap<>();
        for (WaypointGroup g : manager.allGroups()) {
            RouteFolder folder = manager.folderForGroup(g.id());
            if (folder != null && persistableFolderMember(g, folder)) {
                membersByFolder.computeIfAbsent(folder.id(), id -> new JsonArray()).add(g.id());
            }
        }
        JsonArray folders = new JsonArray();
        for (RouteFolder folder : manager.folders()) {
            if (folder.runtimeOnly()) continue;
            JsonObject encoded = new JsonObject();
            encoded.addProperty("id", folder.id());
            encoded.addProperty("name", folder.name());
            encoded.addProperty("zone", folder.zoneId());
            encoded.addProperty("collapsed", folder.collapsed());
            encoded.addProperty("color", folder.color());
            JsonArray groupIds = membersByFolder.get(folder.id());
            encoded.add("groupIds", groupIds == null ? new JsonArray() : groupIds);
            folders.add(encoded);
        }
        root.add("folders", folders);
        return root;
    }

    private CachedWaypoints cachedWaypoints(WaypointGroup g) {
        long version = g.storedWaypointsVersion();
        CachedWaypoints cached = waypointCache.get(g);
        if (cached == null || cached.version() != version) {
            cached = new CachedWaypoints(version, ROUTE_JSON.waypointsToJson(g, false));
            waypointCache.put(g, cached);
        }
        return cached;
    }

    private JsonObject captureSnapshot(ActiveGroupManager manager) {
        snapshotCount++;
        return snapshotToJson(manager);
    }

    /** {@code damage} describes the entries left out because they could not be read. */
    private record ParsedGroups(List<WaypointGroup> groups, List<RouteFolder> folders,
                                Map<String, String> memberships,
                                Map<String, Integer> routeNumbers,
                                int canonicalizedZoneCount, boolean requiresRewrite,
                                List<String> damage) {
    }

    private static final class NewerSchemaException extends IllegalArgumentException {
        final int schema;

        NewerSchemaException(int schema) {
            super("waypoints schema " + schema + " is newer than " + SCHEMA_VERSION);
            this.schema = schema;
        }
    }

    private static ParsedGroups parseGroups(String raw) {
        if (raw.isBlank()) {
            throw new IllegalArgumentException("waypoints file must not be blank");
        }
        JsonElement parsed = GSON.fromJson(raw, JsonElement.class);
        if (parsed == null || !parsed.isJsonObject()) {
            throw new IllegalArgumentException("waypoints root must be a JSON object");
        }

        JsonObject root = parsed.getAsJsonObject();
        JsonElement schemaElement = root.get("schema");
        if (schemaElement == null
                || schemaElement.isJsonNull()
                || !schemaElement.isJsonPrimitive()
                || !schemaElement.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("waypoints schema must be " + SCHEMA_VERSION);
        }
        int schema = schemaElement.getAsBigDecimal().intValueExact();
        if (schema > SCHEMA_VERSION) throw new NewerSchemaException(schema);
        if (schema != 1 && schema != SCHEMA_VERSION) {
            throw new IllegalArgumentException("unsupported waypoints schema " + schema);
        }

        if (!root.has("groups")) {
            throw new IllegalArgumentException("waypoints groups are missing");
        }

        JsonElement groupsElement = root.get("groups");
        if (groupsElement == null || groupsElement.isJsonNull() || !groupsElement.isJsonArray()) {
            throw new IllegalArgumentException("waypoints groups must be a JSON array");
        }

        JsonArray groupsJson = groupsElement.getAsJsonArray();
        List<WaypointGroup> groups = new ArrayList<>(groupsJson.size());
        Set<String> groupIds = new HashSet<>(groupsJson.size());
        List<String> damage = new ArrayList<>();
        int canonicalizedZoneCount = 0;
        int entry = 0;
        for (JsonElement el : groupsJson) {
            entry++;
            if (el == null || !el.isJsonObject()) {
                damage.add("route entry " + entry + " is not an object");
                continue;
            }
            JsonObject groupJson = el.getAsJsonObject();
            WaypointGroup group;
            String storedZone;
            try {
                storedZone = groupJson.has("zone") ? groupJson.get("zone").getAsString() : "unknown";
                group = ROUTE_JSON.groupFromJson(groupJson, damage);
            } catch (RuntimeException unreadable) {
                damage.add("route entry " + entry + ": " + unreadable.getMessage());
                continue;
            }
            if (!groupIds.add(group.id())) {
                damage.add("route entry " + entry + " repeats the ID " + group.id());
                continue;
            }
            if (!group.zoneId().equals(storedZone)) canonicalizedZoneCount++;
            groups.add(group);
        }
        // Nothing salvaged from a file that had routes: treat it as unreadable, as before.
        if (groups.isEmpty() && !damage.isEmpty()) {
            throw new IllegalArgumentException("no waypoint group could be read: " + String.join("; ", damage));
        }
        if (schema == 1) {
            return new ParsedGroups(List.copyOf(groups), List.of(), Map.of(), Map.of(),
                    canonicalizedZoneCount, true, List.copyOf(damage));
        }

        JsonElement foldersElement = root.get("folders");
        Map<String, WaypointGroup> groupsById = new LinkedHashMap<>();
        for (WaypointGroup group : groups) groupsById.put(group.id(), group);
        List<RouteFolder> folders = new ArrayList<>();
        Map<String, String> memberships = new LinkedHashMap<>();
        Set<String> folderIds = new HashSet<>();
        if (foldersElement == null || foldersElement.isJsonNull() || !foldersElement.isJsonArray()) {
            damage.add("the folder list is not an array");
        } else {
            for (JsonElement element : foldersElement.getAsJsonArray()) {
                try {
                    RouteFolder folder = folderFromJson(element, groupsById, folderIds, memberships, damage);
                    if (!folder.zoneId().equals(element.getAsJsonObject().get("zone").getAsString())) {
                        canonicalizedZoneCount++;
                    }
                    folders.add(folder);
                } catch (RuntimeException unreadable) {
                    damage.add("folder entry: " + unreadable.getMessage());
                }
            }
        }
        Map<String, Integer> routeNumbers = new LinkedHashMap<>();
        if (root.has("routeNumberHighWatermarks")) {
            JsonElement element = root.get("routeNumberHighWatermarks");
            JsonObject saved = element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
            for (Map.Entry<String, JsonElement> watermark : saved.entrySet()) {
                // A damaged counter only costs that zone's "numbers are not reused" memory.
                int number = RouteJson.wholeNumber(watermark.getValue());
                if (number > 0) routeNumbers.put(watermark.getKey(), number);
            }
        }
        return new ParsedGroups(List.copyOf(groups), List.copyOf(folders),
                Map.copyOf(memberships), Map.copyOf(routeNumbers), canonicalizedZoneCount,
                canonicalizedZoneCount > 0 || !root.has("routeNumberHighWatermarks"),
                List.copyOf(damage));
    }

    /**
     * One saved folder. Members that name a missing or unsuitable route, or that another folder
     * already holds, are left out and noted in {@code damage}; the folder itself still loads.
     */
    private static RouteFolder folderFromJson(JsonElement element, Map<String, WaypointGroup> groupsById,
                                              Set<String> folderIds, Map<String, String> memberships,
                                              List<String> damage) {
        if (element == null || !element.isJsonObject()) {
            throw new IllegalArgumentException("route folder entry must be a JSON object");
        }
        JsonObject encoded = element.getAsJsonObject();
        String id = encoded.get("id").getAsString();
        String name = encoded.get("name").getAsString();
        String storedZone = encoded.get("zone").getAsString();
        boolean collapsed = encoded.has("collapsed") && encoded.get("collapsed").getAsBoolean();
        RouteFolder folder = new RouteFolder(id, name, storedZone, collapsed, folderColorFromJson(encoded));
        if (!folderIds.add(folder.id())) {
            throw new IllegalArgumentException("folder ID " + folder.id() + " appears twice");
        }
        JsonElement memberElement = encoded.get("groupIds");
        if (memberElement == null || memberElement.isJsonNull() || !memberElement.isJsonArray()) {
            throw new IllegalArgumentException("route folder groupIds must be a JSON array");
        }
        for (JsonElement member : memberElement.getAsJsonArray()) {
            if (member == null || !member.isJsonPrimitive() || !member.getAsJsonPrimitive().isString()) {
                damage.add("folder " + id + " has a member that is not a route ID");
                continue;
            }
            String groupId = member.getAsString();
            WaypointGroup group = groupsById.get(groupId);
            if (group == null || !persistableFolderMember(group, folder)) {
                damage.add("folder " + id + " lists route " + groupId + ", which cannot be in it");
            } else if (memberships.putIfAbsent(groupId, folder.id()) != null) {
                damage.add("route " + groupId + " is in more than one folder");
            }
        }
        return folder;
    }

    private static boolean persistableFolderMember(WaypointGroup group, RouteFolder folder) {
        return group != null && !group.temp() && !group.runtimeOnly()
                && group.routeKind() == WaypointGroup.RouteKind.REGULAR
                && folder.zoneId().equals(group.zoneId());
    }

    private static int folderColorFromJson(JsonObject encoded) {
        JsonElement color = encoded.get("color");
        if (color == null || color.isJsonNull() || !color.isJsonPrimitive()
                || !color.getAsJsonPrimitive().isNumber()) {
            return RouteFolder.DEFAULT_COLOR;
        }
        try {
            return color.getAsBigDecimal().intValueExact();
        } catch (ArithmeticException | NumberFormatException failure) {
            return RouteFolder.DEFAULT_COLOR;
        }
    }

    public static JsonObject routeToShareJson(WaypointGroup g) {
        return ROUTE_JSON.routeToShareJson(g);
    }

    public static WaypointGroup routeFromShareJson(JsonObject o) {
        return ROUTE_JSON.routeFromShareJson(o);
    }

    static JsonObject groupToJson(WaypointGroup g) {
        return ROUTE_JSON.groupToJson(g);
    }

    static JsonObject groupToJson(WaypointGroup g, boolean withTemporary) {
        return ROUTE_JSON.groupToJson(g, withTemporary);
    }

    static WaypointGroup groupFromJson(JsonObject o) {
        return ROUTE_JSON.groupFromJson(o);
    }

    static JsonObject waypointToJson(Waypoint w) {
        return ROUTE_JSON.waypointToJson(w);
    }

    static Waypoint waypointFromJson(JsonObject o) {
        return ROUTE_JSON.waypointFromJson(o);
    }

    static JsonObject paintToJson(WaypointPaint paint) {
        return RouteJson.paintToJson(paint);
    }

    static WaypointPaint paintFromJson(JsonObject o) {
        return RouteJson.paintFromJson(o);
    }
}
