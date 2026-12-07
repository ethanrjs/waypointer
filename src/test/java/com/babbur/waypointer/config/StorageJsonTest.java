package com.babbur.waypointer.config;

import com.babbur.waypointer.core.TempMode;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.babbur.waypointer.codec.WaypointImporter;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.CatalogRouteProvenance;
import com.babbur.waypointer.core.RouteFolder;
import com.babbur.waypointer.core.RoutePack;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class StorageJsonTest {

    @Test
    void routeIconIsSavedOnlyWhenChosen() {
        WaypointGroup group = WaypointGroup.create("Icon", "hub");
        assertFalse(Storage.groupToJson(group).has("icon"));
        group.setIcon("minecraft:prismarine_shard*");
        JsonObject encoded = Storage.groupToJson(group);
        assertEquals("minecraft:prismarine_shard*", encoded.get("icon").getAsString());
        assertEquals("minecraft:prismarine_shard*", Storage.groupFromJson(encoded).icon());
        encoded.addProperty("icon", "<script>");
        assertEquals("", Storage.groupFromJson(encoded).icon());
    }

    @Test
    void radiusSourceIsSavedLocallyButNotShared() {
        WaypointGroup group = WaypointGroup.create("Radius", "hub");
        assertFalse(Storage.groupToJson(group).has("radiusSource"));
        group.setCustomRadius(7.5);

        JsonObject encoded = Storage.groupToJson(group);
        assertEquals(WaypointGroup.RadiusSource.CUSTOM, Storage.groupFromJson(encoded).radiusSource());
        assertFalse(Storage.routeToShareJson(group).has("radiusSource"));
        assertEquals(WaypointGroup.RadiusSource.UNKNOWN,
                Storage.groupFromJson(Storage.routeToShareJson(group)).radiusSource());

        JsonObject crafted = Storage.routeToShareJson(group);
        crafted.addProperty("radiusSource", WaypointGroup.RadiusSource.CUSTOM.name());
        assertEquals(WaypointGroup.RadiusSource.UNKNOWN, Storage.routeFromShareJson(crafted).radiusSource(),
                "a share cannot say where the importer's radius came from");
    }

    @Test
    void formerAnimatedPaintKeepsItsFirstFrameWhenLoadingAndSaving() {
        WaypointPaint first = WaypointPaint.solid(0x123456);
        JsonArray frames = new JsonArray();
        frames.add(Storage.paintToJson(first));
        frames.add(Storage.paintToJson(WaypointPaint.solid(0xABCDEF)));
        JsonObject paint = new JsonObject();
        paint.add("frames", frames);
        WaypointGroup group = WaypointGroup.create("Paint", "hub");
        JsonObject encoded = Storage.groupToJson(group);
        encoded.add("paint", paint);
        WaypointGroup loaded = Storage.groupFromJson(encoded);
        assertEquals(first, loaded.paint());
        assertFalse(Storage.groupToJson(loaded).getAsJsonObject("paint").has("frames"));
        frames.remove(1);
        frames.remove(0);
        assertThrows(IllegalArgumentException.class, () -> Storage.paintFromJson(paint));
    }

    @Test
    void styleKeysFromANewerVersionSurviveLoadAndSave() {
        WaypointGroup group = WaypointGroup.create("Styled", "hub");
        group.add(Waypoint.at(1, 2, 3));
        JsonObject encoded = Storage.groupToJson(group);
        JsonObject style = new JsonObject();
        style.addProperty("showTracer", "true");
        style.addProperty("labelScale", "not-a-number");
        style.addProperty("futureGlowRadius", "3");
        style.addProperty("crystalHollowsSkyblockerSharing", "true");
        encoded.add("styleOverride", style);
        encoded.getAsJsonArray("waypoints").get(0).getAsJsonObject().add("styleOverride", style.deepCopy());

        WaypointGroup loaded = Storage.groupFromJson(encoded);
        JsonObject saved = Storage.groupToJson(loaded);

        for (JsonObject savedStyle : List.of(saved.getAsJsonObject("styleOverride"),
                saved.getAsJsonArray("waypoints").get(0).getAsJsonObject().getAsJsonObject("styleOverride"))) {
            assertEquals("true", savedStyle.get("showTracer").getAsString());
            assertEquals("3", savedStyle.get("futureGlowRadius").getAsString());
            assertFalse(savedStyle.has("labelScale"), "invalid values of known properties are still dropped");
            assertFalse(savedStyle.has("crystalHollowsSkyblockerSharing"), "styles never carry behaviour settings");
        }
        assertEquals(1, WaypointStyles.setCount(loaded.styleOverride()));
    }

    @TempDir
    Path tempDir;

    @Test
    void loadBoundsUnsafePersistedReachRadii() {
        JsonObject groupJson = new JsonObject();
        groupJson.addProperty("zone", "hub");
        groupJson.addProperty("defaultRadius", Double.POSITIVE_INFINITY);
        WaypointGroup group = Storage.groupFromJson(groupJson);

        JsonObject waypointJson = new JsonObject();
        waypointJson.addProperty("x", 0);
        waypointJson.addProperty("y", 64);
        waypointJson.addProperty("z", 0);
        waypointJson.addProperty("radius", 1_000_000.0);
        Waypoint waypoint = Storage.waypointFromJson(waypointJson);

        assertEquals(Waypoint.DEFAULT_REACH_RADIUS, group.defaultRadius());
        assertEquals(Waypoint.MAX_REACH_RADIUS, waypoint.customRadius());
    }

    @Test
    void waypointRoundTripPreservesAllFields() {
        Waypoint original = new Waypoint(-123, 67, 512, "Terminal 3", 0xABCDEF,
                Waypoint.FLAG_THROUGH_WALL | Waypoint.FLAG_LOCKED_COLOR
                        | Waypoint.FLAG_DISABLED, 4.5);
        JsonObject json = Storage.waypointToJson(original);
        Waypoint copy = Storage.waypointFromJson(json);
        assertEquals(original, copy);
    }

    @Test
    void waypointOmitsOptionalFieldsWhenDefault() {
        Waypoint plain = Waypoint.at(1, 2, 3);
        JsonObject json = Storage.waypointToJson(plain);
        assertFalse(json.has("name"),   "empty name should not serialize");
        assertFalse(json.has("flags"),  "zero flags should not serialize");
        assertFalse(json.has("radius"), "default radius should not serialize");
        assertFalse(json.has("preciseX"), "default block-center precision should not serialize");
    }

    @Test
    void waypointPrecisePositionRoundTripsWhenCustom() {
        Waypoint original = Waypoint.at(1, 2, -2)
                .withPreciseSixteenths(20, 39, -25);

        JsonObject json = Storage.waypointToJson(original);
        Waypoint copy = Storage.waypointFromJson(json);

        assertEquals(20, json.get("preciseX").getAsInt());
        assertEquals(39, json.get("preciseY").getAsInt());
        assertEquals(-25, json.get("preciseZ").getAsInt());
        assertEquals(original.preciseX(), copy.preciseX());
        assertEquals(original.preciseY(), copy.preciseY());
        assertEquals(original.preciseZ(), copy.preciseZ());
        assertEquals(1, copy.x());
        assertEquals(2, copy.y());
        assertEquals(-2, copy.z());
    }

    @Test
    void groupDropsTempWaypointsOnSave() {
        WaypointGroup g = WaypointGroup.create("temp-route", "dungeon_f7");
        g.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        g.add(Waypoint.at(1, 10, 1).withName("keeper"));
        g.add(Waypoint.at(2, 10, 2).withName("timed")
                .withTemp(TempMode.TIME, System.currentTimeMillis() + 60_000));
        g.add(Waypoint.at(3, 10, 3).withName("reach")
                .withTemp(TempMode.UNTIL_REACHED, 0L));
        g.add(Waypoint.at(4, 10, 4).withName("leave")
                .withTemp(TempMode.UNTIL_LEAVE, 0L));

        JsonObject json = Storage.groupToJson(g);
        WaypointGroup copy = Storage.groupFromJson(json);

        assertEquals(1, copy.size(), "temp waypoints must not round-trip");
        assertEquals("keeper", copy.get(0).name());
        assertFalse(copy.get(0).isTemp(), "surviving waypoint is not temporary");
    }

    @Test
    void groupCatalogProvenanceRoundTripsButMalformedOptionalDataIsDropped() {
        WaypointGroup group = WaypointGroup.create("Catalog route", "hub");
        CatalogRouteProvenance provenance = new CatalogRouteProvenance(
                "https://catalog.example/api/", "Abcdefghijklmnopqrstuv",
                3, 9, "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", 1, 2);
        group.setCatalogProvenance(provenance);

        JsonObject json = Storage.groupToJson(group);
        assertEquals(provenance, Storage.groupFromJson(json).catalogProvenance());

        json.getAsJsonObject("catalogSource").addProperty("groupIndex", 5);
        WaypointGroup recovered = assertDoesNotThrow(() -> Storage.groupFromJson(json));
        assertNull(recovered.catalogProvenance());
        assertEquals(group.id(), recovered.id());
    }

    @Test
    void groupRoutePackIsSavedButNeverShared() {
        WaypointGroup group = WaypointGroup.create("Altar", "altar");
        group.add(Waypoint.at(1, 2, 3));
        group.setRoutePack(new RoutePack("pack-1", "FlameOfWar"));

        JsonObject json = Storage.groupToJson(group);
        assertEquals(new RoutePack("pack-1", "FlameOfWar"), Storage.groupFromJson(json).routePack());
        assertFalse(Storage.routeToShareJson(group).has("routePack"));
        assertNull(Storage.routeFromShareJson(json).routePack());

        json.getAsJsonObject("routePack").addProperty("id", "");
        WaypointGroup recovered = assertDoesNotThrow(() -> Storage.groupFromJson(json));
        assertNull(recovered.routePack());
    }

    @Test
    void saveSkipsTempGroups() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup real = WaypointGroup.create("real", "hub");
        real.add(Waypoint.at(1, 2, 3).withName("keeper"));
        WaypointGroup temp = new WaypointGroup("temp::hub", "Temporary", "hub");
        temp.setTemp(true);
        temp.add(Waypoint.at(4, 5, 6).withTemp(TempMode.UNTIL_LEAVE, 0L));
        manager.add(real);
        manager.add(temp);

        Path file = tempDir.resolve("waypoints.json");
        new Storage(file).save(manager);
        JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();

        assertEquals(1, root.getAsJsonArray("groups").size());
        assertEquals("real", root.getAsJsonArray("groups").get(0).getAsJsonObject().get("name").getAsString());
    }

    @Test
    void saveSkipsRuntimeOnlyGroups() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup real = WaypointGroup.create("real", "hub");
        real.add(Waypoint.at(1, 2, 3).withName("keeper"));
        WaypointGroup runtime = new WaypointGroup("runtime::hub", "Runtime", "hub");
        runtime.setRuntimeOnly(true);
        runtime.add(Waypoint.at(4, 5, 6).withName("generated"));
        manager.add(real);
        manager.add(runtime);

        Path file = tempDir.resolve("waypoints.json");
        new Storage(file).save(manager);
        JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();

        assertEquals(1, root.getAsJsonArray("groups").size());
        assertEquals("real", root.getAsJsonArray("groups").get(0).getAsJsonObject().get("name").getAsString());
    }

    @Test
    void attachedSaveSnapshotsLiveStateAtPumpTime() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        Path file = tempDir.resolve("waypoints.json");
        Storage storage = new Storage(file);
        storage.attach(manager);

        WaypointGroup group = WaypointGroup.create("snap", "hub");
        group.add(Waypoint.at(1, 2, 3).withName("before"));
        manager.add(group);
        group.add(Waypoint.at(4, 5, 6).withName("after"));

        storage.flush();

        JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        JsonObject savedGroup = root.getAsJsonArray("groups").get(0).getAsJsonObject();

        assertEquals(2, savedGroup.getAsJsonArray("waypoints").size());
        assertEquals("before", savedGroup.getAsJsonArray("waypoints")
                .get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("after", savedGroup.getAsJsonArray("waypoints")
                .get(1).getAsJsonObject().get("name").getAsString());
    }

    @Test
    void failedFlushRemainsDirtyAndRetriesTheSameSnapshot() throws Exception {
        Path blockedParent = tempDir.resolve("not-a-directory");
        Files.writeString(blockedParent, "occupied");
        Path file = blockedParent.resolve("waypoints.json");
        ActiveGroupManager manager = new ActiveGroupManager();
        Storage storage = new Storage(file);
        storage.attach(manager);
        manager.add(WaypointGroup.create("Retry me", "hub"));

        assertThrows(UncheckedIOException.class, storage::flush);
        assertEquals(0, storage.debugSnapshot().writesCompleted());

        Files.delete(blockedParent);
        Files.createDirectory(blockedParent);
        storage.flush();

        assertEquals(1, storage.debugSnapshot().writesCompleted());
        JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals("Retry me", root.getAsJsonArray("groups").get(0)
                .getAsJsonObject().get("name").getAsString());
    }

    @Test
    void attachedStorageIgnoresTransientGroupsAndSnapshotsPersistentChangesOnce() {
        ActiveGroupManager manager = new ActiveGroupManager();
        Storage storage = new Storage(tempDir.resolve("waypoints.json"));
        storage.attach(manager);
        int snapshotsAfterAttach = storage.debugSnapshot().snapshotsCaptured();

        WaypointGroup temp = new WaypointGroup("temp::hub", "Temporary", "hub");
        temp.setTemp(true);
        temp.add(Waypoint.at(1, 2, 3).withTemp(TempMode.UNTIL_LEAVE, 0L));
        manager.add(temp);
        manager.clearTemporaryWaypoints();

        WaypointGroup overlay = new WaypointGroup("api-overlay::test", "Overlay", "hub");
        overlay.setTemp(true);
        overlay.add(Waypoint.at(4, 5, 6).withTemp(TempMode.UNTIL_LEAVE, 0L));
        manager.add(overlay);
        manager.remove(overlay.id());

        WaypointGroup runtime = new WaypointGroup("dungeon:auto:test", "Runtime", "hub");
        runtime.setRuntimeOnly(true);
        manager.add(runtime);
        WaypointGroup rebuiltRuntime = new WaypointGroup(runtime.id(), "Rebuilt", "hub");
        rebuiltRuntime.setRuntimeOnly(true);
        manager.add(rebuiltRuntime);
        manager.removeAll(List.of(rebuiltRuntime.id()));
        storage.flush();

        assertEquals(snapshotsAfterAttach, storage.debugSnapshot().snapshotsCaptured());
        assertEquals(0, storage.debugSnapshot().writesCompleted());

        boolean[] nestedRuntimeAdded = {false};
        manager.addDataListener(() -> {
            if (nestedRuntimeAdded[0]) return;
            nestedRuntimeAdded[0] = true;
            WaypointGroup nestedRuntime = new WaypointGroup(
                    "dungeon:auto:nested", "Nested runtime", "hub");
            nestedRuntime.setRuntimeOnly(true);
            manager.add(nestedRuntime);
        });
        manager.add(WaypointGroup.create("Persistent", "hub"));
        storage.pumpPendingSnapshot();
        assertEquals(snapshotsAfterAttach + 1, storage.debugSnapshot().snapshotsCaptured());
        storage.flush();
        assertEquals(1, storage.debugSnapshot().writesCompleted());
    }

    @Test
    void aBurstOfPersistentChangesCostsOneSnapshot() {
        ActiveGroupManager manager = new ActiveGroupManager();
        Storage storage = new Storage(tempDir.resolve("waypoints.json"));
        storage.attach(manager);
        int before = storage.debugSnapshot().snapshotsCaptured();

        for (int i = 0; i < 50; i++) {
            manager.add(WaypointGroup.create("Route " + i, "hub"));
        }

        assertEquals(before, storage.debugSnapshot().snapshotsCaptured(), "no snapshot until the pump runs");

        storage.pumpPendingSnapshot();
        assertEquals(before + 1, storage.debugSnapshot().snapshotsCaptured());

        storage.pumpPendingSnapshot();
        assertEquals(before + 1, storage.debugSnapshot().snapshotsCaptured(), "a clean pump is free");
    }

    @Test
    void flushSnapshotsPendingChangesSoShutdownCannotLoseThem() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        Path file = tempDir.resolve("waypoints.json");
        Storage storage = new Storage(file);
        storage.attach(manager);

        manager.add(WaypointGroup.create("Persistent", "hub"));
        storage.flush();

        assertEquals(1, storage.debugSnapshot().writesCompleted());
        assertTrue(Files.readString(file).contains("Persistent"));
    }

    @Test
    void loadReplacesGroupsOnlyAfterWholeFileParses() throws Exception {
        ActiveGroupManager manager = managerWithExistingGroup();
        Path file = tempDir.resolve("waypoints.json");
        Files.writeString(file, """
                {
                  "schema": 1,
                  "groups": [
                    {
                      "id": "loaded",
                      "name": "Loaded",
                      "zone": "hub",
                      "waypoints": [{"x": 4, "y": 5, "z": 6}]
                    }
                  ]
                }
                """);

        new Storage(file).load(manager);

        assertNull(manager.get("existing"));
        assertNotNull(manager.get("loaded"));
        assertEquals(WaypointGroup.LoadMode.SEQUENCE, manager.get("loaded").loadMode());
        assertEquals(1, manager.allGroups().size());
    }

    @Test
    void loadKeepsExistingGroupsWhenRootOrGroupsAreMalformed() throws Exception {
        List<String> malformedFiles = List.of(
                " ",
                "null",
                "[]",
                "{\"groups\": []}",
                "{\"schema\": 1.5, \"groups\": []}",
                "{\"schema\": 1, \"groups\": null}",
                "{\"schema\": 1, \"groups\": {\"id\": \"not-array\"}}",
                "{\"schema\": 1, \"groups\": [null]}"
        );

        for (int i = 0; i < malformedFiles.size(); i++) {
            ActiveGroupManager manager = managerWithExistingGroup();
            Path file = tempDir.resolve("malformed-" + i + ".json");
            Files.writeString(file, malformedFiles.get(i));

            new Storage(file).load(manager);

            assertExistingGroupSurvived(manager, "case " + i);
            assertQuarantined(file, malformedFiles.get(i));
        }
    }

    @Test
    void loadKeepsANewerSchemaFileInPlaceAndBlocksWrites() throws Exception {
        ActiveGroupManager manager = managerWithExistingGroup();
        Path file = tempDir.resolve("future-schema.json");
        String raw = """
                {
                  "schema": 3,
                  "groups": [{"id": "future", "name": "Future", "zone": "hub"}]
                }
                """;
        Files.writeString(file, raw);

        Storage storage = new Storage(file);
        storage.load(manager);
        storage.attach(manager);
        storage.save(manager);
        storage.flush();

        assertExistingGroupSurvived(manager, "future schema must not replace live data");
        assertTrue(storage.debugSnapshot().writesBlocked());
        assertEquals(raw, Files.readString(file), "a newer build must find its file untouched");
        try (Stream<Path> files = Files.list(tempDir)) {
            assertEquals(List.of(file), files.toList(), "nothing is moved aside");
        }
    }

    @Test
    void loadKeepsTheFirstOfTwoRoutesWithOneIdAndCopiesTheOriginalAside() throws Exception {
        ActiveGroupManager manager = managerWithExistingGroup();
        Path file = tempDir.resolve("duplicate-ids.json");
        String raw = """
                {
                  "schema": 1,
                  "groups": [
                    {"id": "same", "name": "First", "zone": "hub"},
                    {"id": "same", "name": "Second", "zone": "hub"}
                  ]
                }
                """;
        Files.writeString(file, raw);

        Storage storage = new Storage(file);
        storage.load(manager);

        assertEquals(1, manager.allGroups().size());
        assertEquals("First", manager.get("same").name());
        assertEquals(raw, Files.readString(findDamagedCopy(file)));
        assertFalse(storage.debugSnapshot().writesBlocked(), "the copy makes the cleaned file safe to save");
    }

    @Test
    void laterSavesCannotDestroyQuarantinedStartupData() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        Path file = tempDir.resolve("startup-corruption.json");
        String invalidData = "{not-json";
        Files.writeString(file, invalidData);
        Storage storage = new Storage(file);

        storage.load(manager);
        storage.attach(manager);
        manager.add(WaypointGroup.create("Replacement", "hub"));
        storage.flush();

        assertTrue(Files.exists(file), "new valid state may use the canonical path");
        assertEquals(invalidData, Files.readString(findQuarantine(file)),
                "the rejected startup data must survive later saves unchanged");
        assertEquals(1, JsonParser.parseString(Files.readString(file)).getAsJsonObject()
                .getAsJsonArray("groups").size());
    }

    @Test
    void loadKeepsExistingGroupsWhenLaterGroupFailsToParse() throws Exception {
        ActiveGroupManager manager = managerWithExistingGroup();
        Path file = tempDir.resolve("mid-array-failure.json");
        String raw = """
                {
                  "schema": 1,
                  "groups": [
                    {
                      "id": "loaded",
                      "name": "Loaded",
                      "zone": "hub",
                      "waypoints": [{"x": 4, "y": 5, "z": 6}]
                    },
                    {
                      "id": "broken",
                      "name": "Broken",
                      "zone": "hub",
                      "waypoints": [{"x": "not-a-number", "y": 5, "z": 6}]
                    }
                  ]
                }
                """;
        Files.writeString(file, raw);

        Storage storage = new Storage(file);
        storage.load(manager);
        storage.attach(manager);
        storage.flush();

        assertNull(manager.get("existing"));
        assertEquals(1, manager.get("loaded").size());
        assertEquals(0, manager.get("broken").size(), "only the unreadable waypoint is left out");
        assertEquals(raw, Files.readString(findDamagedCopy(file)), "the original survives the next save");
        JsonObject saved = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals(2, saved.getAsJsonArray("groups").size());
    }

    @Test
    void loadDropsAFolderMemberThatNamesNoRouteButKeepsTheFolder() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        Path file = tempDir.resolve("folder-member.json");
        Files.writeString(file, """
                {
                  "schema": 2,
                  "groups": [{"id": "kept", "name": "Kept", "zone": "hub"}],
                  "folders": [{"id": "f", "name": "Folder", "zone": "hub", "groupIds": ["kept", "gone"]}],
                  "routeNumberHighWatermarks": {}
                }
                """);

        new Storage(file).load(manager);

        assertEquals("f", manager.folderIdForGroup("kept"));
        assertNotNull(manager.folder("f"));
        assertTrue(Files.exists(findDamagedCopy(file)));
    }

    @Test
    void unchangedRoutesAreNotRewritten() throws Exception {
        Path file = tempDir.resolve("waypoints.json");
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup route = WaypointGroup.create("Route", "hub");
        route.add(Waypoint.at(1, 2, 3));
        manager.add(route);
        new Storage(file).save(manager);

        ActiveGroupManager reloaded = new ActiveGroupManager();
        Storage storage = new Storage(file);
        storage.load(reloaded);
        storage.attach(reloaded);
        reloaded.fireDataChanged();
        storage.flush();

        assertEquals(0, storage.debugSnapshot().writesCompleted());

        reloaded.allGroups().iterator().next().add(Waypoint.at(4, 5, 6));
        reloaded.fireDataChanged();
        storage.flush();

        assertEquals(1, storage.debugSnapshot().writesCompleted());
    }

    @Test
    void groupPerGroupGradientEndpointsRoundTrip() {
        WaypointGroup g = WaypointGroup.create("palette", "galatea");

        g.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        g.setGradientStartColor(0x112233);
        g.setGradientEndColor(0xFEDCBA);

        JsonObject json = Storage.groupToJson(g);
        WaypointGroup copy = Storage.groupFromJson(json);

        assertEquals(0x112233, copy.gradientStartColor());
        assertEquals(0xFEDCBA, copy.gradientEndColor());
    }

    @Test
    void groupHiddenManualColorsSurviveNonManualModeRoundTrip() {
        WaypointGroup group = WaypointGroup.create("subway colors", "hub");
        group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        group.add(Waypoint.at(0, 70, 0).withColor(0xAA1100));
        group.add(Waypoint.at(1, 70, 0).withColor(0xFF9900));
        group.add(Waypoint.at(2, 70, 0).withColor(0x0033CC));
        assertTrue(group.toggleSubwaypoint(1));
        group.setGradientStartColor(0x123456);
        group.setGradientEndColor(0xABCDEF);
        group.setStaticColor(0x556677);
        group.setGradientMode(WaypointGroup.GradientMode.STATIC);

        JsonObject json = Storage.groupToJson(group);
        WaypointGroup copy = Storage.groupFromJson(json);

        assertTrue(json.has("manualColors"));
        assertEquals(WaypointGroup.GradientMode.STATIC, copy.gradientMode());
        copy.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        assertEquals(List.of(0xAA1100, 0xFF9900, 0x0033CC),
                copy.waypoints().stream().map(Waypoint::color).toList());
        assertEquals(0x123456, copy.gradientStartColor());
        assertEquals(0xABCDEF, copy.gradientEndColor());
    }

    @Test
    void groupRouteKindRoundTripsIncludingExplicitRegularForKnownRoom() {
        WaypointGroup dungeon = WaypointGroup.create("Dungeon route", "admin");
        dungeon.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        WaypointGroup regular = WaypointGroup.create("Regular route", "admin");

        JsonObject dungeonJson = Storage.groupToJson(dungeon);
        JsonObject regularJson = Storage.groupToJson(regular);

        assertEquals("DUNGEON", dungeonJson.get("routeKind").getAsString());
        assertEquals(WaypointGroup.RouteKind.DUNGEON,
                Storage.groupFromJson(dungeonJson).routeKind());
        assertEquals("REGULAR", regularJson.get("routeKind").getAsString());
        assertEquals(WaypointGroup.RouteKind.REGULAR,
                Storage.groupFromJson(regularJson).routeKind());
    }

    @Test
    void groupMissingRouteKindUsesTemporaryDungeonCatalogInference() {
        JsonObject knownRoom = Storage.groupToJson(WaypointGroup.create("Legacy", "admin"));
        knownRoom.remove("routeKind");
        JsonObject ordinaryZone = Storage.groupToJson(WaypointGroup.create("Legacy", "hub"));
        ordinaryZone.remove("routeKind");

        assertEquals(WaypointGroup.RouteKind.DUNGEON,
                Storage.groupFromJson(knownRoom).routeKind());
        assertEquals(WaypointGroup.RouteKind.REGULAR,
                Storage.groupFromJson(ordinaryZone).routeKind());
    }

    @Test
    void groupWaypointPaintRoundTripsAndInvalidOptionalPaintIsIgnored() {
        WaypointGroup group = WaypointGroup.create("painted", "hub");
        byte[] pixels = new byte[WaypointPaint.PIXEL_COUNT];
        pixels[WaypointPaint.pixelOffset(WaypointPaint.Face.UP, 4, 5)] = 7;
        WaypointPaint paint = new WaypointPaint(
                WaypointPaint.defaultPalette(0x123456), pixels);
        group.setPaint(paint);
        group.setPaintEnabled(false);

        JsonObject json = Storage.groupToJson(group);
        assertEquals(paint, Storage.groupFromJson(json).paint());
        assertFalse(Storage.groupFromJson(json).paintEnabled());

        json.remove("paintEnabled");
        assertTrue(Storage.groupFromJson(json).paintEnabled(),
                "old routes inherit future Apply to All paint by default");

        json.getAsJsonObject("paint").addProperty("pixels", "AA==");
        assertNull(Storage.groupFromJson(json).paint(),
                "bad optional paint must not discard the otherwise valid group");
    }

    @Test
    void groupStaticColorAndModeRoundTrip() {
        WaypointGroup g = WaypointGroup.create("one-color", "hub");
        g.add(Waypoint.at(1, 2, 3).withColor(0x111111));
        g.add(Waypoint.at(4, 5, 6).withColor(0x222222));
        g.setStaticColor(0x135724);
        g.setGradientMode(WaypointGroup.GradientMode.STATIC);

        JsonObject json = Storage.groupToJson(g);
        WaypointGroup copy = Storage.groupFromJson(json);

        assertEquals(0x135724, json.get("staticColor").getAsInt());
        assertEquals(WaypointGroup.GradientMode.STATIC, copy.gradientMode());
        assertEquals(0x135724, copy.staticColor());
        assertEquals(0x135724, copy.get(0).color());
        assertEquals(0x135724, copy.get(1).color());
    }

    @Test
    void movedSkyHanniRouteCanChangeColorModeAndReload() {
        String skyHanniRoute = "{\"waypoints\":["
                + "{\"x\":100,\"y\":64,\"z\":200,\"r\":0,\"g\":1,\"b\":0,"
                + "\"options\":{\"name\":\"1\"}},"
                + "{\"x\":110,\"y\":65,\"z\":210,\"r\":0,\"g\":1,\"b\":0,"
                + "\"options\":{\"name\":\"2\"}}]}";
        WaypointGroup imported = WaypointImporter.importAny(skyHanniRoute).groups().get(0);

        imported.setZoneId("crystal_hollows");
        imported.setStaticColor(0x135724);
        imported.setGradientMode(WaypointGroup.GradientMode.STATIC);
        imported.setGradientMode(WaypointGroup.GradientMode.AUTO);

        WaypointGroup reloaded = Storage.groupFromJson(Storage.groupToJson(imported));

        assertEquals("crystal_hollows", reloaded.zoneId());
        assertEquals(WaypointGroup.GradientMode.AUTO, reloaded.gradientMode());
        assertEquals(2, reloaded.size());
        assertEquals("1", reloaded.get(0).name());
        assertEquals("2", reloaded.get(1).name());
    }

    @Test
    void groupLegacyGradientModeJsonStillLoads() {
        JsonObject json = JsonParser.parseString("""
                {
                  "id": "legacy-gradient",
                  "name": "Legacy Gradient",
                  "zone": "hub",
                  "gradientMode": "AUTO",
                  "waypoints": [
                    {"x": 1, "y": 2, "z": 3}
                  ]
                }
                """).getAsJsonObject();

        WaypointGroup copy = Storage.groupFromJson(json);

        assertEquals(WaypointGroup.GradientMode.AUTO, copy.gradientMode());
    }

    @Test
    void groupSkipAheadSettingRoundTrips() {
        WaypointGroup g = WaypointGroup.create("strict-route", "dungeon_f7");
        g.setSkipAheadEnabled(false);

        JsonObject json = Storage.groupToJson(g);
        WaypointGroup copy = Storage.groupFromJson(json);

        assertFalse(copy.skipAheadEnabled(),
                "per-route skip-ahead preference must survive reloads");
    }

    @Test
    void groupIgnoresLegacyBestRouteTime() {
        JsonObject legacy = Storage.groupToJson(WaypointGroup.create("route", "hub"));
        legacy.addProperty("bestTimeMillis", 573_000L);

        WaypointGroup copy = Storage.groupFromJson(legacy);

        assertFalse(Storage.groupToJson(copy).has("bestTimeMillis"));
    }

    @Test
    void groupSubwaypointStructureRoundTrips() {
        WaypointGroup g = WaypointGroup.create("subway-route", "dungeon_f7");
        g.add(Waypoint.at(1, 10, 1).withName("main"));
        g.add(Waypoint.at(2, 10, 2).withName("helper"));
        g.toggleSubwaypoint(1);

        JsonObject json = Storage.groupToJson(g);
        WaypointGroup copy = Storage.groupFromJson(json);

        assertFalse(copy.isSubwaypoint(0));
        assertTrue(copy.isSubwaypoint(1));
        assertEquals(0, copy.parentMainIndex(1));
    }

    @Test
    void groupRoundTripPreservesProgressAndOrder() {
        WaypointGroup g = WaypointGroup.create("my-route", "dungeon_f7");
        g.setName("Terminals route");
        g.setDefaultRadius(2.5);
        g.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        g.add(Waypoint.at(1, 10, 1).withName("a"));
        g.add(Waypoint.at(2, 10, 2).withName("b"));
        g.add(Waypoint.at(3, 10, 3).withName("c"));
        g.advancePast(1);

        JsonObject json = Storage.groupToJson(g);
        WaypointGroup copy = Storage.groupFromJson(json);

        assertEquals(g.id(), copy.id());
        assertEquals(g.name(), copy.name());
        assertEquals(g.zoneId(), copy.zoneId());
        assertEquals(g.defaultRadius(), copy.defaultRadius());
        assertEquals(g.gradientMode(), copy.gradientMode());
        assertEquals(g.size(), copy.size());
        assertEquals(g.currentIndex(), copy.currentIndex());
        for (int i = 0; i < g.size(); i++) {
            assertEquals(g.get(i).name(), copy.get(i).name(), "waypoint order preserved at " + i);
        }
    }

    @Test
    void loadAndAttachRewritesRetiredDwarvenZonesWithoutMergingOrLosingRouteData() throws Exception {
        Path file = tempDir.resolve("waypoints.json");
        Files.writeString(file, """
                {
                  "schema": 1,
                  "groups": [
                    {
                      "id": "tunnels-route",
                      "name": "Tunnels Route",
                      "zone": "glacite_tunnels",
                      "enabled": false,
                      "currentIndex": 1,
                      "gradientMode": "MANUAL",
                      "loadMode": "STATIC",
                      "defaultRadius": 3.5,
                      "skipAheadEnabled": false,
                      "bestTimeMillis": 12345,
                      "staticColor": 1193046,
                      "gradientStartColor": 1122867,
                      "gradientEndColor": 16702650,
                      "paintEnabled": false,
                      "waypoints": [
                        {"x": 1, "y": 151, "z": 387, "name": "First", "color": 4478310},
                        {"x": 2, "y": 152, "z": 388, "name": "Second", "color": 7833753}
                      ]
                    },
                    {
                      "id": "camp-route",
                      "name": "Camp Route",
                      "zone": "dwarven_base_camp",
                      "waypoints": [{"x": 3, "y": 153, "z": 389, "name": "Camp"}]
                    },
                    {
                      "id": "lake-route",
                      "name": "Lake Route",
                      "zone": "great_glacite_lake",
                      "waypoints": [{"x": 4, "y": 154, "z": 390, "name": "Lake"}]
                    }
                  ]
                }
                """);
        ActiveGroupManager manager = new ActiveGroupManager();
        Storage storage = new Storage(file);

        storage.load(manager);

        assertEquals(List.of("tunnels-route", "camp-route", "lake-route"),
                manager.allGroups().stream().map(WaypointGroup::id).toList());
        assertTrue(manager.allGroups().stream()
                .allMatch(group -> "dwarven_mines".equals(group.zoneId())));
        WaypointGroup tunnels = manager.get("tunnels-route");
        assertEquals("Tunnels Route", tunnels.name());
        assertFalse(tunnels.enabled());
        assertEquals(1, tunnels.currentIndex());
        assertEquals(WaypointGroup.GradientMode.MANUAL, tunnels.gradientMode());
        assertEquals(WaypointGroup.LoadMode.STATIC, tunnels.loadMode());
        assertEquals(3.5, tunnels.defaultRadius());
        assertFalse(tunnels.skipAheadEnabled());
        assertEquals(0x123456, tunnels.staticColor());
        assertEquals(0x112233, tunnels.gradientStartColor());
        assertEquals(0xFEDCBA, tunnels.gradientEndColor());
        assertFalse(tunnels.paintEnabled());
        assertEquals(List.of("First", "Second"),
                tunnels.waypoints().stream().map(Waypoint::name).toList());

        storage.attach(manager);
        storage.flush();

        assertEquals(1, storage.debugSnapshot().writesCompleted());
        JsonObject saved = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals(2, saved.get("schema").getAsInt());
        assertTrue(saved.getAsJsonArray("folders").isEmpty());
        assertEquals(3, saved.getAsJsonArray("groups").size());
        for (int index = 0; index < 3; index++) {
            assertEquals("dwarven_mines", saved.getAsJsonArray("groups").get(index)
                    .getAsJsonObject().get("zone").getAsString());
        }
        JsonObject savedTunnels = saved.getAsJsonArray("groups").get(0).getAsJsonObject();
        assertEquals("tunnels-route", savedTunnels.get("id").getAsString());
        assertEquals(1, savedTunnels.get("currentIndex").getAsInt());
        assertEquals("First", savedTunnels.getAsJsonArray("waypoints").get(0)
                .getAsJsonObject().get("name").getAsString());
        assertEquals("Second", savedTunnels.getAsJsonArray("waypoints").get(1)
                .getAsJsonObject().get("name").getAsString());

        ActiveGroupManager reloadedManager = new ActiveGroupManager();
        Storage reloadedStorage = new Storage(file);
        reloadedStorage.load(reloadedManager);
        reloadedStorage.attach(reloadedManager);
        reloadedStorage.flush();

        assertEquals(0, reloadedStorage.debugSnapshot().writesCompleted(),
                "the canonical file must not be rewritten on every startup");
        assertEquals(List.of("tunnels-route", "camp-route", "lake-route"),
                reloadedManager.allGroups().stream().map(WaypointGroup::id).toList());
        assertEquals(List.of("First", "Second"),
                reloadedManager.get("tunnels-route").waypoints().stream()
                        .map(Waypoint::name).toList());
    }

    @Test
    void loadAndAttachRewritesLegacyMineshaftRouteAndFolderOnce() throws Exception {
        Path file = tempDir.resolve("legacy-mineshaft.json");
        Files.writeString(file, """
                {
                  "schema": 2,
                  "groups": [{
                    "id": "shaft-route",
                    "name": "Shaft Route",
                    "zone": "mineshaft",
                    "waypoints": [{"x": 1, "y": 2, "z": 3}]
                  }],
                  "folders": [{
                    "id": "shaft-folder",
                    "name": "Shafts",
                    "zone": "mineshaft",
                    "groupIds": ["shaft-route"]
                  }]
                }
                """);
        ActiveGroupManager manager = new ActiveGroupManager();
        Storage storage = new Storage(file);

        storage.load(manager);

        assertEquals("mineshaft_unknown", manager.get("shaft-route").zoneId());
        assertEquals("mineshaft_unknown", manager.folder("shaft-folder").zoneId());
        assertEquals(List.of("shaft-route"), manager.groupIdsInFolder("shaft-folder"));

        storage.attach(manager);
        storage.flush();

        assertEquals(1, storage.debugSnapshot().writesCompleted());
        JsonObject saved = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals("mineshaft_unknown", saved.getAsJsonArray("groups").get(0)
                .getAsJsonObject().get("zone").getAsString());
        assertEquals("mineshaft_unknown", saved.getAsJsonArray("folders").get(0)
                .getAsJsonObject().get("zone").getAsString());

        ActiveGroupManager reloadedManager = new ActiveGroupManager();
        Storage reloadedStorage = new Storage(file);
        reloadedStorage.load(reloadedManager);
        reloadedStorage.attach(reloadedManager);
        reloadedStorage.flush();
        assertEquals(0, reloadedStorage.debugSnapshot().writesCompleted());
    }

    @Test
    void foldersRoundTripWithOrderCollapseAndMembership() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup first = new WaypointGroup("first", "First", "hub");
        WaypointGroup second = new WaypointGroup("second", "Second", "hub");
        manager.addAll(List.of(first, second));
        manager.addFolder(new RouteFolder("folder", "Mining", "hub", true, 0xC46DFF),
                List.of(second.id(), first.id()));
        Path file = tempDir.resolve("folders.json");

        new Storage(file).save(manager);
        ActiveGroupManager loaded = new ActiveGroupManager();
        new Storage(file).load(loaded);

        assertEquals(2, JsonParser.parseString(Files.readString(file)).getAsJsonObject()
                .get("schema").getAsInt());
        JsonObject saved = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals(0xC46DFF, saved.getAsJsonArray("folders").get(0)
                .getAsJsonObject().get("color").getAsInt());
        assertEquals(List.of(new RouteFolder(
                        "folder", "Mining", "hub", true, 0xC46DFF)),
                loaded.folders());
        assertEquals(List.of("first", "second"), loaded.groupIdsInFolder("folder"),
                "folder membership follows the manager's global route order");
    }

    @Test
    void aRouteThatStopsQualifyingForItsFolderLeavesItInsteadOfInvalidatingTheFile() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup kept = new WaypointGroup("kept", "Kept", "hub");
        WaypointGroup converted = new WaypointGroup("converted", "Converted", "hub");
        manager.addAll(List.of(kept, converted));
        manager.addFolder(new RouteFolder("folder", "Mining", "hub", false),
                List.of(kept.id(), converted.id()));
        converted.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        Path file = tempDir.resolve("folder-member-changed.json");

        new Storage(file).save(manager);
        ActiveGroupManager loaded = new ActiveGroupManager();
        new Storage(file).load(loaded);

        assertFalse(Files.exists(file.resolveSibling(file.getFileName() + ".invalid")));
        assertEquals(2, loaded.allGroups().size());
        assertEquals(List.of("kept"), loaded.groupIdsInFolder("folder"));
    }

    @Test
    void runtimeFoldersAndTheirRuntimeRoutesAreNeverPersisted() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup runtime = new WaypointGroup("runtime", "Odawa", "crystal_hollows");
        runtime.setRuntimeOnly(true);
        manager.add(runtime);
        manager.addFolder(new RouteFolder("runtime-folder", "Structures", "crystal_hollows",
                false, 0x55FFFF, true), List.of(runtime.id()));
        Path file = tempDir.resolve("runtime-folder.json");

        new Storage(file).save(manager);
        JsonObject saved = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertTrue(saved.getAsJsonArray("groups").isEmpty());
        assertTrue(saved.getAsJsonArray("folders").isEmpty());

        ActiveGroupManager loaded = new ActiveGroupManager();
        new Storage(file).load(loaded);
        assertTrue(loaded.allGroups().isEmpty());
        assertTrue(loaded.folders().isEmpty());
    }

    @Test
    void runtimeFolderLifecycleNotifiesDataWithoutCapturingOrWriting() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup runtime = new WaypointGroup("runtime", "Odawa", "crystal_hollows");
        runtime.setRuntimeOnly(true);
        manager.add(runtime);

        Storage storage = new Storage(tempDir.resolve("runtime-folder-lifecycle.json"));
        storage.attach(manager);
        int snapshotsAfterAttach = storage.debugSnapshot().snapshotsCaptured();
        AtomicInteger allChanges = new AtomicInteger();
        AtomicInteger persistentChanges = new AtomicInteger();
        manager.addDataListener(allChanges::incrementAndGet);
        manager.addPersistentDataListener(persistentChanges::incrementAndGet);

        RouteFolder folder = new RouteFolder("runtime-folder", "Structures",
                "crystal_hollows", false, 0x55FFFF, true);
        manager.addFolder(folder, List.of());
        assertTrue(manager.renameFolder(folder.id(), "Generated structures"));
        assertTrue(manager.setFolderCollapsed(folder.id(), true));
        assertTrue(manager.setFolderColor(folder.id(), 0xC46DFF));
        assertTrue(manager.assignGroupToFolder(runtime.id(), folder.id()));
        assertTrue(manager.removeGroupFromFolder(runtime.id()));
        assertTrue(manager.deleteFolder(folder.id()));

        storage.flush();

        assertEquals(7, allChanges.get());
        assertEquals(0, persistentChanges.get());
        assertEquals(snapshotsAfterAttach, storage.debugSnapshot().snapshotsCaptured());
        assertEquals(0, storage.debugSnapshot().writesCompleted());
        assertFalse(Files.exists(storage.file()));
    }

    @Test
    void savedFolderLifecycleCapturesAndWritesOnceForAChangeBurst() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup saved = new WaypointGroup("saved", "Saved", "hub");
        manager.add(saved);

        Path file = tempDir.resolve("saved-folder-lifecycle.json");
        Storage storage = new Storage(file);
        storage.attach(manager);
        int snapshotsAfterAttach = storage.debugSnapshot().snapshotsCaptured();
        AtomicInteger allChanges = new AtomicInteger();
        AtomicInteger persistentChanges = new AtomicInteger();
        manager.addDataListener(allChanges::incrementAndGet);
        manager.addPersistentDataListener(persistentChanges::incrementAndGet);

        RouteFolder folder = new RouteFolder("folder", "Saved routes", "hub", false);
        manager.addFolder(folder, List.of(saved.id()));
        assertTrue(manager.renameFolder(folder.id(), "Renamed routes"));
        assertTrue(manager.setFolderCollapsed(folder.id(), true));
        assertTrue(manager.setFolderColor(folder.id(), 0xC46DFF));
        assertTrue(manager.removeGroupFromFolder(saved.id()));
        assertTrue(manager.assignGroupToFolder(saved.id(), folder.id()));
        assertTrue(manager.deleteFolder(folder.id()));

        assertEquals(7, allChanges.get());
        assertEquals(7, persistentChanges.get());
        assertEquals(snapshotsAfterAttach, storage.debugSnapshot().snapshotsCaptured());

        storage.pumpPendingSnapshot();
        assertEquals(snapshotsAfterAttach + 1, storage.debugSnapshot().snapshotsCaptured());
        storage.flush();

        assertEquals(1, storage.debugSnapshot().writesCompleted());
        JsonObject savedJson = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertTrue(savedJson.getAsJsonArray("folders").isEmpty());
        assertEquals("saved", savedJson.getAsJsonArray("groups").get(0)
                .getAsJsonObject().get("id").getAsString());
    }

    @Test
    void clearPersistsRemovalOfAnOtherwiseEmptySavedFolder() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.addFolder(new RouteFolder("empty", "Empty", "hub", false), List.of());

        Path file = tempDir.resolve("clear-empty-folder.json");
        Storage storage = new Storage(file);
        storage.attach(manager);
        int snapshotsAfterAttach = storage.debugSnapshot().snapshotsCaptured();

        manager.clear();
        storage.flush();

        assertEquals(snapshotsAfterAttach + 1, storage.debugSnapshot().snapshotsCaptured());
        assertEquals(1, storage.debugSnapshot().writesCompleted());
        assertTrue(JsonParser.parseString(Files.readString(file)).getAsJsonObject()
                .getAsJsonArray("folders").isEmpty());
    }

    @Test
    void replaceAllPersistsReplacementOfAnOtherwiseEmptySavedFolder() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.addFolder(new RouteFolder("empty", "Empty", "hub", false), List.of());

        Path file = tempDir.resolve("replace-all-empty-folder.json");
        Storage storage = new Storage(file);
        storage.attach(manager);
        int snapshotsAfterAttach = storage.debugSnapshot().snapshotsCaptured();

        manager.replaceAll(List.of(), List.of(), Map.of());
        storage.flush();

        assertEquals(snapshotsAfterAttach + 1, storage.debugSnapshot().snapshotsCaptured());
        assertEquals(1, storage.debugSnapshot().writesCompleted());
        assertTrue(JsonParser.parseString(Files.readString(file)).getAsJsonObject()
                .getAsJsonArray("folders").isEmpty());
    }

    @Test
    void duplicateRuntimeFolderCannotReplaceSavedFolderOrDirtyStorage() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup saved = new WaypointGroup("saved", "Saved", "hub");
        manager.add(saved);
        manager.addFolder(new RouteFolder("shared", "Saved routes", "hub", false),
                List.of(saved.id()));

        Path file = tempDir.resolve("duplicate-folder-lifetime.json");
        Storage storage = new Storage(file);
        storage.attach(manager);
        int snapshotsAfterAttach = storage.debugSnapshot().snapshotsCaptured();
        AtomicInteger allChanges = new AtomicInteger();
        AtomicInteger persistentChanges = new AtomicInteger();
        manager.addDataListener(allChanges::incrementAndGet);
        manager.addPersistentDataListener(persistentChanges::incrementAndGet);

        assertThrows(IllegalArgumentException.class, () -> manager.addFolder(
                new RouteFolder("shared", "Generated routes", "hub", false,
                        RouteFolder.DEFAULT_COLOR, true), List.of()));
        storage.flush();

        assertEquals("shared", manager.folderForGroup(saved.id()).id());
        assertFalse(manager.folderForGroup(saved.id()).runtimeOnly());
        assertEquals(0, allChanges.get());
        assertEquals(0, persistentChanges.get());
        assertEquals(snapshotsAfterAttach, storage.debugSnapshot().snapshotsCaptured());
        assertEquals(0, storage.debugSnapshot().writesCompleted());
        assertFalse(Files.exists(file));
    }

    @Test
    void schemaTwoFolderWithoutColorUsesTheCyanDefault() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup route = new WaypointGroup("route", "Route", "hub");
        manager.add(route);
        manager.addFolder(new RouteFolder("folder", "Mining", "hub", false),
                List.of(route.id()));
        Path file = tempDir.resolve("legacy-folder-color.json");
        new Storage(file).save(manager);
        JsonObject saved = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        saved.getAsJsonArray("folders").get(0).getAsJsonObject().remove("color");
        Files.writeString(file, saved.toString());

        ActiveGroupManager loaded = new ActiveGroupManager();
        new Storage(file).load(loaded);

        assertEquals(RouteFolder.DEFAULT_COLOR, loaded.folder("folder").color());
        assertEquals(List.of("route"), loaded.groupIdsInFolder("folder"));
    }

    @Test
    void malformedOptionalFolderColorKeepsTheFolderWithTheCyanDefault() throws Exception {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup route = new WaypointGroup("route", "Route", "hub");
        manager.add(route);
        manager.addFolder(new RouteFolder("folder", "Mining", "hub", false),
                List.of(route.id()));
        Path file = tempDir.resolve("malformed-folder-color.json");
        new Storage(file).save(manager);
        JsonObject saved = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        saved.getAsJsonArray("folders").get(0).getAsJsonObject()
                .addProperty("color", "not-a-color");
        Files.writeString(file, saved.toString());

        ActiveGroupManager loaded = new ActiveGroupManager();
        new Storage(file).load(loaded);

        assertEquals(RouteFolder.DEFAULT_COLOR, loaded.folder("folder").color());
        assertEquals(List.of("route"), loaded.groupIdsInFolder("folder"));
    }

    private static ActiveGroupManager managerWithExistingGroup() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup existing = new WaypointGroup("existing", "Existing", "hub");
        existing.add(Waypoint.at(1, 2, 3).withName("keeper"));
        manager.add(existing);
        return manager;
    }

    private static void assertExistingGroupSurvived(ActiveGroupManager manager, String message) {
        assertNotNull(manager.get("existing"), message);
        assertEquals(1, manager.allGroups().size(), message);
        assertEquals("keeper", manager.get("existing").get(0).name(), message);
    }

    private static void assertQuarantined(Path original, String expectedContents) throws Exception {
        assertFalse(Files.exists(original), "invalid source should be moved out of the live storage path");
        assertEquals(expectedContents, Files.readString(findQuarantine(original)));
    }

    private static Path findDamagedCopy(Path original) throws Exception {
        String prefix = original.getFileName() + ".damaged";
        try (Stream<Path> files = Files.list(original.getParent())) {
            List<Path> matches = files
                    .filter(path -> path.getFileName().toString().startsWith(prefix))
                    .toList();
            assertEquals(1, matches.size(), "exactly one copy of the damaged file should be kept");
            return matches.get(0);
        }
    }

    private static Path findQuarantine(Path original) throws Exception {
        String prefix = original.getFileName() + ".invalid";
        try (Stream<Path> files = Files.list(original.getParent())) {
            List<Path> matches = files
                    .filter(path -> path.getFileName().toString().startsWith(prefix))
                    .toList();
            assertEquals(1, matches.size(), "exactly one quarantine copy should be kept");
            return matches.get(0);
        }
    }

    @Test
    void routeNumbersAreSavedButNeverShared() throws Exception {
        Path file = tempDir.resolve("waypoints.json");
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup route = WaypointGroup.create("Route", "hub");
        route.add(Waypoint.at(1, 70, 1));
        route.setRouteNumber(7);
        manager.add(route);
        new Storage(file).save(manager);

        ActiveGroupManager loaded = new ActiveGroupManager();
        new Storage(file).load(loaded);

        assertEquals(7, loaded.get(route.id()).routeNumber());
        assertFalse(Storage.routeToShareJson(route).has("routeNumber"));
    }

    @Test
    void deletedRouteNumbersStayReservedAfterRestart() throws Exception {
        Path file = tempDir.resolve("waypoints.json");
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup route = WaypointGroup.create("Deleted", "hub");
        manager.add(route);
        manager.remove(route.id());
        new Storage(file).save(manager);
        ActiveGroupManager loaded = new ActiveGroupManager();
        new Storage(file).load(loaded);
        WaypointGroup replacement = WaypointGroup.create("Replacement", "hub");
        loaded.add(replacement);
        assertEquals(2, replacement.routeNumber());
        assertNull(loaded.findRoute(com.babbur.waypointer.core.RouteIds.parse("@hub:1")));
    }

    @Test
    void routesSavedBeforeRouteIdsAreNumberedAndRewritten() throws Exception {
        Path file = tempDir.resolve("waypoints.json");
        ActiveGroupManager original = new ActiveGroupManager();
        original.add(WaypointGroup.create("First", "hub"));
        original.add(WaypointGroup.create("Second", "hub"));
        new Storage(file).save(original);
        JsonObject legacy = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        legacy.remove("routeNumberHighWatermarks");
        legacy.getAsJsonArray("groups").forEach(group -> group.getAsJsonObject().remove("routeNumber"));
        Files.writeString(file, legacy.toString());

        ActiveGroupManager manager = new ActiveGroupManager();
        Storage storage = new Storage(file);
        storage.load(manager);
        storage.attach(manager);
        storage.flush();

        assertEquals(List.of(1, 2), manager.allGroupsList().stream().map(WaypointGroup::routeNumber).toList());
        JsonObject saved = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        assertEquals(2, saved.getAsJsonArray("groups").get(1).getAsJsonObject().get("routeNumber").getAsInt());
    }


}
