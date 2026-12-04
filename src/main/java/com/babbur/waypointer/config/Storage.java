package com.babbur.waypointer.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.CatalogRouteProvenance;
import com.babbur.waypointer.core.RoutePack;
import com.babbur.waypointer.core.RouteFolder;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointStyle;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import com.babbur.waypointer.dungeon.data.DungeonRoomData;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class Storage {

    public static final int SCHEMA_VERSION = 2;
    private static final String FILE_NAME = "waypoints.json";

    private static final long SAVE_DEBOUNCE_MS = 400L;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private AsyncSaver saver;
    private ActiveGroupManager managerRef;
    private volatile String pendingSnapshotJson;

    private boolean snapshotStale;
    private int snapshotCount;
    private volatile int writeCount;
    private volatile boolean writesBlocked;
    private int pendingCanonicalRewriteGroups;
    private boolean pendingSchemaRewrite;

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
                saver != null, writesBlocked, pendingSnapshotJson != null, snapshotCount, writeCount);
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
        writesBlocked = false;
        pendingCanonicalRewriteGroups = parsedGroups.canonicalizedZoneCount();
        pendingSchemaRewrite = parsedGroups.requiresRewrite()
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
        this.pendingSnapshotJson = captureSnapshot(manager);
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
        this.pendingSnapshotJson = captureSnapshot(manager);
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
        pendingSnapshotJson = captureSnapshot(manager);
        if (saver != null) saver.markDirty();
    }

    private void markDirtyFromManager() {
        if (managerRef == null) return;
        snapshotStale = true;
    }

    private void writeToDisk() {
        String json = pendingSnapshotJson;
        if (json == null || writesBlocked) return;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            writeDurably(tmp, json);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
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

    private static String snapshotToJson(ActiveGroupManager manager) {
        if (manager == null) return null;
        JsonObject root = new JsonObject();
        root.addProperty("schema", SCHEMA_VERSION);
        JsonObject routeNumbers = new JsonObject();
        manager.routeNumberHighWatermarks().forEach(routeNumbers::addProperty);
        root.add("routeNumberHighWatermarks", routeNumbers);
        JsonArray groups = new JsonArray();
        for (WaypointGroup g : manager.allGroups()) {
            if (!g.temp() && !g.runtimeOnly()) groups.add(groupToJson(g));
        }
        root.add("groups", groups);
        JsonArray folders = new JsonArray();
        for (RouteFolder folder : manager.folders()) {
            if (folder.runtimeOnly()) continue;
            JsonObject encoded = new JsonObject();
            encoded.addProperty("id", folder.id());
            encoded.addProperty("name", folder.name());
            encoded.addProperty("zone", folder.zoneId());
            encoded.addProperty("collapsed", folder.collapsed());
            encoded.addProperty("color", folder.color());
            JsonArray groupIds = new JsonArray();
            for (String groupId : manager.groupIdsInFolder(folder.id())) {
                if (persistableFolderMember(manager.get(groupId), folder)) groupIds.add(groupId);
            }
            encoded.add("groupIds", groupIds);
            folders.add(encoded);
        }
        root.add("folders", folders);
        return GSON.toJson(root);
    }

    private String captureSnapshot(ActiveGroupManager manager) {
        snapshotCount++;
        return snapshotToJson(manager);
    }

    int snapshotCount() {
        return snapshotCount;
    }

    int writeCount() {
        return writeCount;
    }

    private record ParsedGroups(List<WaypointGroup> groups, List<RouteFolder> folders,
                                Map<String, String> memberships,
                                Map<String, Integer> routeNumbers,
                                int canonicalizedZoneCount, boolean requiresRewrite) {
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
        int canonicalizedZoneCount = 0;
        for (JsonElement el : groupsJson) {
            if (el == null || !el.isJsonObject()) {
                throw new IllegalArgumentException("waypoint group entry must be a JSON object");
            }
            JsonObject groupJson = el.getAsJsonObject();
            String storedZone = groupJson.has("zone")
                    ? groupJson.get("zone").getAsString()
                    : "unknown";
            WaypointGroup group = groupFromJson(groupJson);
            if (!group.zoneId().equals(storedZone)) canonicalizedZoneCount++;
            if (!groupIds.add(group.id())) {
                throw new IllegalArgumentException("duplicate waypoint group id " + group.id());
            }
            groups.add(group);
        }
        if (schema == 1) {
            return new ParsedGroups(List.copyOf(groups), List.of(), Map.of(), Map.of(),
                    canonicalizedZoneCount, true);
        }

        JsonElement foldersElement = root.get("folders");
        if (foldersElement == null || foldersElement.isJsonNull() || !foldersElement.isJsonArray()) {
            throw new IllegalArgumentException("waypoints folders must be a JSON array");
        }
        Map<String, WaypointGroup> groupsById = new LinkedHashMap<>();
        for (WaypointGroup group : groups) groupsById.put(group.id(), group);
        List<RouteFolder> folders = new ArrayList<>();
        Map<String, String> memberships = new LinkedHashMap<>();
        Set<String> folderIds = new HashSet<>();
        for (JsonElement element : foldersElement.getAsJsonArray()) {
            if (element == null || !element.isJsonObject()) {
                throw new IllegalArgumentException("route folder entry must be a JSON object");
            }
            JsonObject encoded = element.getAsJsonObject();
            String id = encoded.get("id").getAsString();
            String name = encoded.get("name").getAsString();
            String storedZone = encoded.get("zone").getAsString();
            boolean collapsed = encoded.has("collapsed") && encoded.get("collapsed").getAsBoolean();
            int color = folderColorFromJson(encoded);
            RouteFolder folder = new RouteFolder(id, name, storedZone, collapsed, color);
            if (!folderIds.add(folder.id())) {
                throw new IllegalArgumentException("duplicate route folder id " + folder.id());
            }
            if (!folder.zoneId().equals(storedZone)) canonicalizedZoneCount++;
            JsonElement memberElement = encoded.get("groupIds");
            if (memberElement == null || memberElement.isJsonNull() || !memberElement.isJsonArray()) {
                throw new IllegalArgumentException("route folder groupIds must be a JSON array");
            }
            for (JsonElement member : memberElement.getAsJsonArray()) {
                if (member == null || !member.isJsonPrimitive()
                        || !member.getAsJsonPrimitive().isString()) {
                    throw new IllegalArgumentException("route folder group ID must be a string");
                }
                String groupId = member.getAsString();
                WaypointGroup group = groupsById.get(groupId);
                if (group == null) {
                    throw new IllegalArgumentException("route folder references missing group " + groupId);
                }
                if (!persistableFolderMember(group, folder)) {
                    throw new IllegalArgumentException("invalid route folder member " + groupId);
                }
                if (memberships.putIfAbsent(groupId, folder.id()) != null) {
                    throw new IllegalArgumentException("route belongs to more than one folder " + groupId);
                }
            }
            folders.add(folder);
        }
        Map<String, Integer> routeNumbers = new LinkedHashMap<>();
        if (root.has("routeNumberHighWatermarks")) {
            JsonElement element = root.get("routeNumberHighWatermarks");
            JsonObject saved = element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
            for (Map.Entry<String, JsonElement> entry : saved.entrySet()) {
                // A damaged counter only costs that zone's "numbers are not reused" memory;
                // it must not send every saved route to quarantine.
                int number = wholeNumber(entry.getValue());
                if (number > 0) routeNumbers.put(entry.getKey(), number);
            }
        }
        return new ParsedGroups(List.copyOf(groups), List.copyOf(folders),
                Map.copyOf(memberships), Map.copyOf(routeNumbers), canonicalizedZoneCount,
                canonicalizedZoneCount > 0 || !root.has("routeNumberHighWatermarks"));
    }

    /** A positive whole number from saved JSON, or 0 when the value is anything else. */
    private static int wholeNumber(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return 0;
        try {
            return Math.max(0, value.getAsBigDecimal().intValueExact());
        } catch (ArithmeticException | NumberFormatException notWhole) {
            return 0;
        }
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

    public static WaypointGroup routeFromShareJson(JsonObject o) {
        JsonObject copy = o.deepCopy();
        copy.remove("id");
        copy.remove("currentIndex");
        copy.remove("enabled");
        copy.remove("catalogSource");
        copy.remove("routePack");
        copy.remove("routeNumber");
        return groupFromJson(copy);
    }

        static JsonObject groupToJson(WaypointGroup g) {
        return groupToJson(g, false);
    }

    static JsonObject groupToJson(WaypointGroup g, boolean withTemporary) {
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
        o.addProperty("gradientEndColor",   g.gradientEndColor());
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
        o.add("waypoints", wps);
        if (hasHiddenManualColors) o.add("manualColors", manualColors);
        return o;
    }

        static WaypointGroup groupFromJson(JsonObject o) {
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
        if (o.has("waypoints")) {
            List<Waypoint> waypoints = new ArrayList<>(o.getAsJsonArray("waypoints").size());
            for (JsonElement el : o.getAsJsonArray("waypoints")) {
                waypoints.add(waypointFromJson(el.getAsJsonObject()));
            }
            g.addAll(waypoints);
        }
        if (o.has("manualColors") && !o.get("manualColors").isJsonNull()) {
            try {
                JsonArray encodedColors = o.getAsJsonArray("manualColors");
                List<Integer> manualColors = new ArrayList<>(encodedColors.size());
                for (JsonElement color : encodedColors) manualColors.add(color.getAsInt());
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

    static JsonObject waypointToJson(Waypoint w) {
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

    static Waypoint waypointFromJson(JsonObject o) {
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

    private static WaypointStyle styleFromJson(JsonElement value) {
        if (value == null || !value.isJsonObject()) return WaypointStyle.EMPTY;
        Map<String, String> values = new LinkedHashMap<>();
        value.getAsJsonObject().entrySet().forEach(entry -> {
            if (entry.getValue().isJsonPrimitive())
                values.put(entry.getKey(), entry.getValue().getAsString());
        });
        return WaypointStyles.normalizeKeepingUnknown(new WaypointStyle(values));
    }

    static JsonObject paintToJson(WaypointPaint paint) {
        JsonObject out = new JsonObject();
        JsonArray palette = new JsonArray();
        for (int color : paint.paletteCopy()) palette.add(color);
        out.add("palette", palette);
        out.addProperty("pixels", paint.pixelsBase64());
        return out;
    }

    static WaypointPaint paintFromJson(JsonObject o) {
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
}
