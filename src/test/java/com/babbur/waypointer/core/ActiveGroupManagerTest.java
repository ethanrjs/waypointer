package com.babbur.waypointer.core;

import com.babbur.waypointer.dungeon.data.DungeonRoomData;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class ActiveGroupManagerTest {

    @Test
    void aDungeonRoomShowsItsRoutesWithoutTellingZoneListenersAndAMoveDropsIt() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup floor = WaypointGroup.create("Floor", "dungeon_f7");
        WaypointGroup room = WaypointGroup.create("Room", "spider");
        manager.add(floor);
        manager.add(room);
        List<Zone> zoneEvents = new ArrayList<>();
        List<Zone> roomEvents = new ArrayList<>();
        manager.addZoneListener(zoneEvents::add);
        manager.addDungeonRoomListener(roomEvents::add);

        manager.onZoneChanged(Zone.fromId("dungeon_f7"));
        manager.setDungeonRoom(new Zone("spider", "Spider"));

        assertEquals(List.of(room), manager.activeGroups());
        assertEquals("spider", manager.currentZone().id());
        assertEquals("dungeon_f7", manager.locationZone().id());
        assertEquals(1, zoneEvents.size(), "entering a room is not a zone change");
        assertEquals(1, roomEvents.size());

        manager.onZoneChanged(Zone.fromId("dungeon_f7"));
        assertEquals("spider", manager.currentZone().id(), "the same location keeps the room");

        manager.onZoneChanged(Zone.fromId("hub"));
        assertNull(manager.dungeonRoom());
        assertEquals("hub", manager.currentZone().id());
    }

    @Test
    void addAllPublishesMultiGroupImportAsOneDataChange() {
        ActiveGroupManager manager = new ActiveGroupManager();
        AtomicInteger dataChanges = new AtomicInteger();
        manager.addDataListener(dataChanges::incrementAndGet);

        WaypointGroup first = WaypointGroup.create("First", "hub");
        WaypointGroup second = WaypointGroup.create("Second", "hub");
        manager.addAll(List.of(first, second));

        assertEquals(1, dataChanges.get());
        assertEquals(List.of(first, second), List.copyOf(manager.allGroups()));
    }

    @Test
    void defaultReachRadiusChangeMovesOnlyRoutesStillOnTheDefault() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup created = WaypointGroup.create("Created", "hub");
        created.setDefaultRadius(5.0);
        created.setRadiusSource(WaypointGroup.RadiusSource.DEFAULT);
        WaypointGroup edited = WaypointGroup.create("Edited", "hub");
        edited.setCustomRadius(5.0);
        WaypointGroup olderMatching = WaypointGroup.create("Older matching", "hub");
        olderMatching.setDefaultRadius(5.0);
        WaypointGroup olderDifferent = WaypointGroup.create("Older different", "hub");
        olderDifferent.setDefaultRadius(12.0);
        manager.addAll(List.of(created, edited, olderMatching, olderDifferent));
        AtomicInteger dataChanges = new AtomicInteger();
        manager.addDataListener(dataChanges::incrementAndGet);

        assertTrue(manager.followDefaultReachRadius(5.0, 40.0));

        assertEquals(40.0, created.defaultRadius());
        assertEquals(5.0, edited.defaultRadius());
        assertEquals(40.0, olderMatching.defaultRadius());
        assertEquals(WaypointGroup.RadiusSource.DEFAULT, olderMatching.radiusSource());
        assertEquals(12.0, olderDifferent.defaultRadius());
        assertEquals(WaypointGroup.RadiusSource.UNKNOWN, olderDifferent.radiusSource());
        assertEquals(1, dataChanges.get());

        manager.followDefaultReachRadius(40.0, 8.0);
        assertEquals(8.0, created.defaultRadius());
        assertEquals(8.0, olderMatching.defaultRadius());
        assertEquals(5.0, edited.defaultRadius());
    }

    @Test
    void importsWithoutTheirOwnRadiusTakeTheDefaultAndKeepFollowingIt() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup imported = WaypointGroup.create("Imported", "hub");
        WaypointGroup carriesRadius = WaypointGroup.create("Carries radius", "hub");
        carriesRadius.setDefaultRadius(7.0);
        WaypointGroup edited = WaypointGroup.create("Edited", "hub");
        edited.setCustomRadius(Waypoint.DEFAULT_REACH_RADIUS);
        manager.addAll(List.of(imported, carriesRadius, edited));

        assertTrue(manager.adoptDefaultReachRadius(5.0));
        assertEquals(5.0, imported.defaultRadius());
        assertEquals(WaypointGroup.RadiusSource.DEFAULT, imported.radiusSource());
        assertEquals(7.0, carriesRadius.defaultRadius());
        assertEquals(WaypointGroup.RadiusSource.UNKNOWN, carriesRadius.radiusSource());
        assertEquals(Waypoint.DEFAULT_REACH_RADIUS, edited.defaultRadius());
        assertFalse(manager.adoptDefaultReachRadius(5.0));

        manager.followDefaultReachRadius(5.0, 40.0);
        assertEquals(40.0, imported.defaultRadius());
        assertEquals(7.0, carriesRadius.defaultRadius());
        assertEquals(Waypoint.DEFAULT_REACH_RADIUS, edited.defaultRadius());
    }

    @Test
    void unknownRoutesOnTheBuiltInRadiusFollowEvenWhenThePreviousDefaultDiffered() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup older = WaypointGroup.create("Older import", "hub");
        manager.add(older);

        assertTrue(manager.followDefaultReachRadius(5.0, 40.0));
        assertEquals(40.0, older.defaultRadius());
        assertEquals(WaypointGroup.RadiusSource.DEFAULT, older.radiusSource());
    }

    @Test
    void retiredDwarvenSurfaceZoneGroupsActivateInThePacketBackedZone() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup route = new WaypointGroup(
                "legacy-tunnels", "Legacy Tunnels", "glacite_tunnels");
        manager.add(route);
        manager.onZoneChanged(Zone.fromId("dwarven_mines"));

        assertEquals("dwarven_mines", route.zoneId());
        assertEquals(List.of(route), manager.activeGroups());
        assertEquals(List.of(route), manager.groupsForZone("glacite_tunnels"));
    }

    @Test
    void deletingTheRouteEditedAloneShowsTheOtherRoutesAgain() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup edited = new WaypointGroup("edited", "Edited", "hub");
        WaypointGroup other = new WaypointGroup("other", "Other", "hub");
        manager.add(edited);
        manager.add(other);
        manager.onZoneChanged(new Zone("hub", "Hub"));

        manager.isolateRouteForEditing(edited);
        assertEquals(List.of(edited), manager.activeGroups());

        manager.remove(edited.id());
        assertEquals(List.of(other), manager.activeGroups());
    }

    @Test
    void clearingTemporaryWaypointsLeavesTemporaryRoutesOthersAdded() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup bucket = manager.addTempWaypoint(1, 2, 3);
        WaypointGroup overlay = new WaypointGroup("api-overlay::test", "Overlay", "hub");
        overlay.setTemp(true);
        overlay.add(Waypoint.at(4, 5, 6).withTemp(TempMode.UNTIL_LEAVE, 0L));
        manager.add(overlay);

        assertEquals(1, manager.clearTemporaryWaypoints());

        assertTrue(bucket.isEmpty());
        assertEquals(1, overlay.size(), "an overlay lasts until its owner removes it");
    }

    @Test
    void hidingWaypointsEmptiesTheActiveRoutesWithoutChangingThemOrSaving() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup route = new WaypointGroup("route", "Route", "hub");
        manager.add(route);
        manager.onZoneChanged(new Zone("hub", "Hub"));
        AtomicInteger persistentChanges = new AtomicInteger();
        manager.addPersistentDataListener(persistentChanges::incrementAndGet);

        manager.setWaypointsHidden(true);
        assertTrue(manager.activeGroups().isEmpty());
        assertTrue(route.enabled());
        manager.isolateRouteForEditing(route);
        assertEquals(List.of(route), manager.activeGroups(), "the route being edited still shows");
        manager.isolateRouteForEditing(null);

        manager.setWaypointsHidden(false);
        assertEquals(List.of(route), manager.activeGroups());
        assertEquals(0, persistentChanges.get());
    }

    @Test
    void persistentListenersIgnoreTransientChangesWhileDataListenersSeeAllChanges() {
        ActiveGroupManager manager = new ActiveGroupManager();
        AtomicInteger allChanges = new AtomicInteger();
        AtomicInteger persistentChanges = new AtomicInteger();
        manager.addDataListener(allChanges::incrementAndGet);
        manager.addPersistentDataListener(persistentChanges::incrementAndGet);

        WaypointGroup temp = new WaypointGroup("temp", "Temp", "hub");
        temp.setTemp(true);
        WaypointGroup runtime = new WaypointGroup("runtime", "Runtime", "hub");
        runtime.setRuntimeOnly(true);
        manager.add(temp);
        manager.add(runtime);
        manager.removeAll(List.of(temp.id(), runtime.id()));

        assertEquals(3, allChanges.get());
        assertEquals(0, persistentChanges.get());

        manager.add(WaypointGroup.create("Persistent", "hub"));

        assertEquals(4, allChanges.get());
        assertEquals(1, persistentChanges.get());
    }

    @Test
    void batchChangesPersistOnlyWhenTheyIncludeASavedGroup() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup runtime = new WaypointGroup("runtime", "Runtime", "hub");
        runtime.setRuntimeOnly(true);
        WaypointGroup saved = new WaypointGroup("saved", "Saved", "hub");
        manager.addAll(List.of(runtime, saved));
        AtomicInteger allChanges = new AtomicInteger();
        AtomicInteger persistentChanges = new AtomicInteger();
        manager.addDataListener(allChanges::incrementAndGet);
        manager.addPersistentDataListener(persistentChanges::incrementAndGet);

        manager.fireDataChangedFor(List.of(runtime));
        manager.fireDataChangedFor(List.of(runtime, saved));

        assertEquals(2, allChanges.get());
        assertEquals(1, persistentChanges.get());
    }

    @Test
    void dataListenersCanAddAndRemoveListenersDuringCallback() {
        ActiveGroupManager manager = new ActiveGroupManager();
        List<String> calls = new ArrayList<>();
        Runnable[] first = new Runnable[1];
        first[0] = () -> {
            calls.add("first");
            manager.removeDataListener(first[0]);
            manager.addDataListener(() -> calls.add("added"));
        };
        manager.addDataListener(first[0]);
        manager.addDataListener(() -> calls.add("second"));

        assertDoesNotThrow(manager::fireDataChanged);
        assertEquals(List.of("first", "second"), calls);

        manager.fireDataChanged();

        assertEquals(List.of("first", "second", "second", "added"), calls);
    }

    @Test
    void zoneListenersCanAddAndRemoveListenersDuringCallback() {
        ActiveGroupManager manager = new ActiveGroupManager();
        List<String> calls = new ArrayList<>();
        AtomicReference<Consumer<Zone>> first = new AtomicReference<>();
        Consumer<Zone> listener = zone -> {
            calls.add("first:" + zone.id());
            manager.removeZoneListener(first.get());
            manager.addZoneListener(next -> calls.add("added:" + next.id()));
        };
        first.set(listener);
        manager.addZoneListener(listener);
        manager.addZoneListener(zone -> calls.add("second:" + zone.id()));

        assertDoesNotThrow(() -> manager.onZoneChanged(new Zone("hub", "Hub")));
        assertEquals(List.of("first:hub", "second:hub"), calls);

        manager.onZoneChanged(new Zone("the_park", "The Park"));

        assertEquals(List.of("first:hub", "second:hub", "second:the_park", "added:the_park"),
                calls);
    }

    @Test
    void dataChangeInvalidatesActiveGroupCache() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup group = WaypointGroup.create("Route", "hub");
        manager.add(group);

        List<WaypointGroup> cached = manager.activeGroups();
        assertEquals(1, cached.size());

        group.setEnabled(false);
        assertSame(cached, manager.activeGroups(), "group mutations need an explicit data change");

        manager.fireDataChanged();

        assertEquals(0, manager.activeGroups().size());
    }

    @Test
    void offlineAuthoringFocusSurfacesAndEditsOnlyTheSelectedRoute() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup first = WaypointGroup.create("First", "hub");
        WaypointGroup selected = WaypointGroup.create("Selected", "the_park");
        manager.addAll(List.of(first, selected));

        manager.focusRouteForAuthoring(selected);

        assertEquals(List.of(selected), manager.activeGroups());
        assertSame(selected, manager.getOrCreateActiveGroup());

        manager.focusRouteForAuthoring(null);

        assertTrue(manager.activeGroups().isEmpty());
    }

    @Test
    void detectedZoneTakesPriorityOverOfflineAuthoringFocus() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup hub = WaypointGroup.create("Hub", "hub");
        WaypointGroup selected = WaypointGroup.create("Selected", "the_park");
        manager.addAll(List.of(hub, selected));
        manager.focusRouteForAuthoring(selected);

        manager.onZoneChanged(new Zone("hub", "Hub"));

        assertEquals(List.of(hub), manager.activeGroups());
    }

    @Test
    void waypointPreviewRendersWithoutJoiningPersistedGroups() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup preview = WaypointGroup.create("Preview", "unknown");
        preview.setRuntimeOnly(true);
        preview.setTemp(true);
        preview.add(Waypoint.at(1, 2, 3));

        manager.setWaypointPreview(preview);

        assertEquals(List.of(preview), manager.activeGroups());
        assertFalse(manager.allGroups().contains(preview));

        manager.clearWaypointPreview(preview);

        assertTrue(manager.activeGroups().isEmpty());
    }

    @Test
    void completedDungeonRoomRouteIsHiddenFromActiveGroups() {
        assertNotNull(DungeonRoomData.entry("spider"));
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("spider", "Spider"));
        WaypointGroup group = new WaypointGroup("dungeon:auto:spider", "Room Route", "spider");
        group.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        group.setRuntimeOnly(true);
        group.add(Waypoint.at(0, 0, 0));
        manager.add(group);

        assertEquals(1, manager.activeGroups().size());

        group.advancePast(0);
        manager.fireDataChanged();

        assertEquals(0, manager.activeGroups().size());
        assertTrue(manager.allGroups().contains(group));
        assertEquals(List.of(group), manager.completedDungeonRoomGroupsInCurrentZone());
    }

    @Test
    void storedDungeonRoomRoutesActOnlyThroughTheirRuntimeMirror() {
        assertNotNull(DungeonRoomData.entry("spider"));
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("spider", "Spider"));
        WaypointGroup stored = WaypointGroup.create("Room Route", "spider");
        stored.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        stored.add(Waypoint.at(0, 0, 0));
        manager.add(stored);

        assertEquals(0, manager.activeGroups().size(),
                "room-local stored groups must not render at raw local coordinates");
        assertTrue(manager.allGroups().contains(stored));
    }

    @Test
    void clearTemporaryWaypointsWipesOnlyTempBucketsAndFocus() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("hub", "Hub"));

        WaypointGroup route = WaypointGroup.create("Route", "hub");
        route.add(Waypoint.at(1, 2, 3));
        manager.add(route);

        WaypointGroup temp = manager.addTempWaypoint(4, 5, 6, "From Someone");
        manager.focusTempWaypoint(temp, 0);
        assertTrue(manager.tempWaypointFocusActive());

        assertEquals(1, manager.clearTemporaryWaypoints());

        assertEquals(1, route.size(), "permanent route data should be left alone");
        assertEquals(0, temp.size(), "temporary menu bucket should be emptied");
        assertFalse(manager.tempWaypointFocusActive(), "focused temp render mode should be cleared too");
    }

    @Test
    void tempFocusKeepsEnabledStructureMarkersAndRestoresRoutesWhenCleared() {
        var manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("crystal_hollows", "Crystal Hollows"));
        var route = WaypointGroup.create("Route", "crystal_hollows");
        manager.add(route);
        var structure = new WaypointGroup("crystal_hollows:structure:odawa", "Odawa", "crystal_hollows");
        structure.setRuntimeOnly(true);
        structure.add(Waypoint.at(350, 100, 350));
        manager.add(structure);
        var hidden = new WaypointGroup("crystal_hollows:structure:divan", "Divan", "crystal_hollows");
        hidden.setRuntimeOnly(true);
        hidden.setEnabled(false);
        manager.add(hidden);
        var temp = manager.addTempWaypoint(400, 100, 400, "Target");
        manager.focusTempWaypoint(temp, 0);
        assertEquals(List.of(structure, temp), manager.activeGroups());
        manager.clearTempWaypointFocus();
        assertEquals(List.of(route, structure, temp), manager.activeGroups());
    }

    @Test
    void tempFocusInvalidatesActiveGroupCache() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("hub", "Hub"));
        WaypointGroup route = WaypointGroup.create("Route", "hub");
        route.add(Waypoint.at(1, 2, 3));
        manager.add(route);
        WaypointGroup temp = manager.addTempWaypoint(4, 5, 6, "From Someone");

        List<WaypointGroup> cachedRoute = manager.activeGroups();
        assertEquals(List.of(route, temp), cachedRoute);

        manager.focusTempWaypoint(temp, 0);

        assertEquals(List.of(temp), manager.activeGroups());

        manager.clearTempWaypointFocus();

        assertEquals(List.of(route, temp), manager.activeGroups());
    }

    @Test
    void addTempWaypointUsesCallerSuppliedColor() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("hub", "Hub"));

        WaypointGroup temp = manager.addTempWaypoint(4, 5, 6, "Someone", "Someone",
                TempMode.TIME, 123_456L, 0xAA112233);

        assertEquals(1, temp.size());
        assertEquals(0x112233, temp.get(0).color());
        assertEquals(TempMode.TIME, temp.get(0).tempMode());
    }

    @Test
    void canFindAndRemoveTempWaypointsBySender() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(new Zone("hub", "Hub"));

        WaypointGroup temp = manager.addTempWaypoint(6, 1, 1,
                "\u00A76[MVP\u00A7d++\u00A76] Babbur", "Babbur", TempMode.UNTIL_LEAVE, 0L, 0);
        manager.addTempWaypoint(7, 2, 3, "\u00A7eSomeoneElse", "SomeoneElse", TempMode.UNTIL_LEAVE, 0L, 0);

        ActiveGroupManager.TempWaypointSelection selection =
                manager.findTempWaypoint(6, 1, 1, "babbur");

        assertNotNull(selection);
        assertSame(temp, selection.group());
        assertEquals(0, selection.index());

        assertEquals(1, manager.removeTempWaypointsFromSender("BABBUR"));
        assertEquals(1, temp.size());
        assertEquals("\u00A7eSomeoneElse", temp.get(0).name());
    }

    @Test
    void tempWaypointLookupStaysInTheCurrentZone() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("hub"));
        manager.addTempWaypoint(6, 1, 1, "Babbur", "Babbur", TempMode.UNTIL_LEAVE, 0L, 0);
        manager.onZoneChanged(Zone.fromId("the_park"));
        WaypointGroup park = manager.addTempWaypoint(6, 1, 1, "Babbur", "Babbur", TempMode.UNTIL_LEAVE, 0L, 0);

        ActiveGroupManager.TempWaypointSelection selection =
                manager.findTempWaypoint(6, 1, 1, "Babbur");

        assertNotNull(selection);
        assertSame(park, selection.group());
    }

    @Test
    void foldersOwnLocalMembershipAndReorderOnlyWithinTheirContainer() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup first = new WaypointGroup("first", "First", "hub");
        WaypointGroup second = new WaypointGroup("second", "Second", "hub");
        WaypointGroup third = new WaypointGroup("third", "Third", "hub");
        manager.addAll(List.of(first, second, third));
        RouteFolder folder = new RouteFolder("folder", "Mining", "hub", false);

        manager.addFolder(folder, List.of(first.id(), second.id()));

        assertEquals(folder, manager.folderForGroup(first.id()));
        assertEquals(List.of(first.id(), second.id()), manager.groupIdsInFolder(folder.id()));
        assertTrue(manager.moveGroupBy(second.id(), -1));
        assertEquals(List.of(second, first, third), manager.allGroupsList());
        assertFalse(manager.moveGroupBy(first.id(), 1),
                "a route cannot cross from its folder into the unfiled list");

        assertTrue(manager.deleteFolder(folder.id()));
        assertNull(manager.folderForGroup(first.id()));
        assertEquals(List.of(second, first, third), manager.allGroupsList(),
                "deleting a folder must not delete or reorder its routes");
    }

    @Test
    void folderColorAndDragMovesPublishOneCanonicalChange() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup filedFirst = new WaypointGroup("filed-first", "Filed First", "hub");
        WaypointGroup filedSecond = new WaypointGroup("filed-second", "Filed Second", "hub");
        WaypointGroup unfiledFirst = new WaypointGroup("free-first", "Free First", "hub");
        WaypointGroup unfiledSecond = new WaypointGroup("free-second", "Free Second", "hub");
        manager.addAll(List.of(filedFirst, filedSecond, unfiledFirst, unfiledSecond));
        RouteFolder folder = new RouteFolder("folder", "Mining", "hub", false);
        manager.addFolder(folder, List.of(filedFirst.id(), filedSecond.id()));
        AtomicInteger persistentChanges = new AtomicInteger();
        manager.addPersistentDataListener(persistentChanges::incrementAndGet);

        assertTrue(manager.setFolderColor(folder.id(), 0xC46DFF));
        assertEquals(0xC46DFF, manager.folder(folder.id()).color());
        assertEquals(1, persistentChanges.get());

        assertTrue(manager.moveGroupToContainer(
                unfiledSecond.id(), folder.id(), filedSecond.id()));
        assertEquals(List.of(filedFirst.id(), unfiledSecond.id(), filedSecond.id()),
                manager.groupIdsInFolder(folder.id()));
        assertEquals(2, persistentChanges.get());

        assertTrue(manager.moveGroupToContainer(
                filedFirst.id(), null, unfiledFirst.id()));
        assertNull(manager.folderForGroup(filedFirst.id()));
        assertEquals(List.of(unfiledSecond, filedSecond, filedFirst, unfiledFirst),
                manager.allGroupsList());
        assertEquals(List.of(unfiledSecond.id(), filedSecond.id()),
                manager.groupIdsInFolder(folder.id()));
        assertEquals(3, persistentChanges.get());
    }

    @Test
    void dragMoveRejectsCrossZoneRuntimeAndMismatchedFolderTargets() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup source = new WaypointGroup("source", "Source", "hub");
        WaypointGroup otherZone = new WaypointGroup("other", "Other", "the_park");
        WaypointGroup runtime = new WaypointGroup("runtime", "Runtime", "hub");
        runtime.setRuntimeOnly(true);
        manager.addAll(List.of(source, otherZone, runtime));
        RouteFolder hubFolder = new RouteFolder("hub-folder", "Hub", "hub", false);
        RouteFolder runtimeFolder = new RouteFolder(
                "runtime-folder", "Runtime", "hub", false, RouteFolder.DEFAULT_COLOR, true);
        RouteFolder parkFolder = new RouteFolder("park-folder", "Park", "the_park", false);
        manager.addFolder(hubFolder, List.of());
        manager.addFolder(runtimeFolder, List.of());
        manager.addFolder(parkFolder, List.of(otherZone.id()));

        assertFalse(manager.canMoveGroupToContainer(
                source.id(), parkFolder.id(), null));
        assertFalse(manager.canMoveGroupToContainer(
                source.id(), runtimeFolder.id(), null));
        assertFalse(manager.moveGroupToContainer(
                source.id(), runtimeFolder.id(), null));
        assertFalse(manager.moveGroupToContainer(
                source.id(), parkFolder.id(), null));
        assertFalse(manager.moveGroupToContainer(
                source.id(), null, otherZone.id()));
        assertFalse(manager.moveGroupToContainer(
                runtime.id(), hubFolder.id(), null));
        assertEquals(List.of(source, otherZone, runtime), manager.allGroupsList());
        assertNull(manager.folderForGroup(source.id()));
    }

    @Test
    void runtimeRoutesCanOnlyBelongToRuntimeFolders() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup saved = new WaypointGroup("saved", "Saved", "crystal_hollows");
        WaypointGroup runtime = new WaypointGroup("runtime", "Runtime", "crystal_hollows");
        runtime.setRuntimeOnly(true);
        manager.addAll(List.of(saved, runtime));
        RouteFolder persisted = new RouteFolder(
                "persisted", "Saved", "crystal_hollows", false);
        RouteFolder runtimeFolder = new RouteFolder(
                "runtime-folder", "Structures", "crystal_hollows", false, 0x55FFFF, true);
        assertThrows(IllegalArgumentException.class,
                () -> manager.addFolder(new RouteFolder(
                        "runtime-with-saved", "Runtime", "crystal_hollows", false,
                        RouteFolder.DEFAULT_COLOR, true), List.of(saved.id())));
        assertThrows(IllegalArgumentException.class,
                () -> manager.addFolder(new RouteFolder(
                        "saved-with-runtime", "Saved", "crystal_hollows", false),
                        List.of(runtime.id())));
        manager.addFolder(persisted, List.of());
        manager.addFolder(runtimeFolder, List.of());

        assertThrows(IllegalArgumentException.class,
                () -> manager.assignGroupToFolder(saved.id(), runtimeFolder.id()));
        assertThrows(IllegalArgumentException.class,
                () -> manager.assignGroupToFolder(runtime.id(), persisted.id()));
        WaypointGroup runtimeReplacement = new WaypointGroup(
                "runtime-replacement", "Runtime replacement", "crystal_hollows");
        runtimeReplacement.setRuntimeOnly(true);
        WaypointGroup savedReplacement = new WaypointGroup(
                "saved-replacement", "Saved replacement", "crystal_hollows");
        assertThrows(IllegalArgumentException.class,
                () -> manager.replaceGroupsAtomically(List.of(saved.id()),
                        List.of(runtimeReplacement),
                        Map.of(runtimeReplacement.id(), persisted.id())));
        assertThrows(IllegalArgumentException.class,
                () -> manager.replaceGroupsAtomically(List.of(runtime.id()),
                        List.of(savedReplacement),
                        Map.of(savedReplacement.id(), runtimeFolder.id())));
        assertTrue(manager.assignGroupToFolder(runtime.id(), runtimeFolder.id()));
        assertEquals(runtimeFolder, manager.folderForGroup(runtime.id()));

        WaypointGroup replacement = new WaypointGroup("runtime", "Updated", "crystal_hollows");
        replacement.setRuntimeOnly(true);
        manager.replaceGroupsAtomically(List.of(runtime.id()), List.of(replacement),
                Map.of(replacement.id(), runtimeFolder.id()));
        assertEquals(runtimeFolder, manager.folderForGroup(replacement.id()));
    }

    @Test
    void dungeonReorderUsesOnlyPersistedPeersInTheSameRoom() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup regularFirst = new WaypointGroup("regular-first", "First", "hub");
        WaypointGroup roomAFirst = dungeonGroup("room-a-first", "room-a");
        WaypointGroup runtimeProjection = dungeonGroup("runtime", "room-a");
        runtimeProjection.setRuntimeOnly(true);
        WaypointGroup roomBOnly = dungeonGroup("room-b", "room-b");
        WaypointGroup regularSecond = new WaypointGroup("regular-second", "Second", "hub");
        WaypointGroup roomASecond = dungeonGroup("room-a-second", "room-a");
        manager.addAll(List.of(regularFirst, roomAFirst, runtimeProjection,
                roomBOnly, regularSecond, roomASecond));
        RouteFolder folder = new RouteFolder("regular-folder", "Regular", "hub", false);
        manager.addFolder(folder, List.of(regularFirst.id(), regularSecond.id()));

        assertFalse(manager.canMoveGroupBy(roomAFirst.id(), -1));
        assertTrue(manager.canMoveGroupBy(roomAFirst.id(), 1));
        assertFalse(manager.canMoveGroupBy(runtimeProjection.id(), -1));
        assertFalse(manager.canMoveGroupBy(runtimeProjection.id(), 1));
        assertFalse(manager.canMoveGroupBy(roomBOnly.id(), -1));
        assertFalse(manager.canMoveGroupBy(roomBOnly.id(), 1));

        assertTrue(manager.moveGroupBy(roomASecond.id(), -1));
        assertEquals(List.of(regularFirst, roomASecond, runtimeProjection,
                        roomBOnly, regularSecond, roomAFirst),
                manager.allGroupsList());
        assertEquals(List.of(regularFirst.id(), regularSecond.id()),
                manager.groupIdsInFolder(folder.id()),
                "dungeon reordering must not change regular folder membership or order");
        assertFalse(manager.moveGroupBy(roomASecond.id(), -1));
        assertFalse(manager.moveGroupBy(roomAFirst.id(), 1));
    }

    @Test
    void atomicReplacementTransfersValidatedFolderMembershipInOneChange() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup original = new WaypointGroup("old", "Old", "hub");
        WaypointGroup neighbor = new WaypointGroup("neighbor", "Neighbor", "hub");
        manager.addAll(List.of(original, neighbor));
        RouteFolder folder = new RouteFolder("folder", "Catalog", "hub", false);
        manager.addFolder(folder, List.of(original.id(), neighbor.id()));
        AtomicInteger changes = new AtomicInteger();
        manager.addPersistentDataListener(changes::incrementAndGet);
        WaypointGroup replacement = new WaypointGroup("new", "New", "hub");

        manager.replaceGroupsAtomically(
                List.of(original.id()), List.of(replacement),
                Map.of(replacement.id(), folder.id()),
                Map.of(original.id(), replacement.id()));

        assertEquals(1, changes.get());
        assertNull(manager.get(original.id()));
        assertEquals(folder, manager.folderForGroup(replacement.id()));
        assertEquals(List.of(replacement, neighbor), manager.allGroupsList());
        assertEquals(List.of(replacement.id(), neighbor.id()),
                manager.groupIdsInFolder(folder.id()));

        WaypointGroup wrongZone = new WaypointGroup("wrong-zone", "Wrong", "the_park");
        assertThrows(IllegalArgumentException.class, () -> manager.replaceGroupsAtomically(
                List.of(replacement.id()), List.of(wrongZone),
                Map.of(wrongZone.id(), folder.id()),
                Map.of(replacement.id(), wrongZone.id())));
        assertSame(replacement, manager.get(replacement.id()),
                "failed validation must not mutate the live manager");
        assertEquals(folder, manager.folderForGroup(replacement.id()));
    }

    @Test
    void rejectedReplaceAllLeavesTheManagerAsItWas() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup kept = new WaypointGroup("kept", "Kept", "hub");
        manager.add(kept);
        RouteFolder folder = new RouteFolder("folder", "Folder", "hub", false);
        manager.addFolder(folder, List.of(kept.id()));
        AtomicInteger changes = new AtomicInteger();
        manager.addDataListener(changes::incrementAndGet);
        WaypointGroup incoming = new WaypointGroup("incoming", "Incoming", "hub");
        RouteFolder incomingFolder = new RouteFolder("incoming-folder", "Incoming", "hub", false);

        assertThrows(IllegalArgumentException.class, () -> manager.replaceAll(
                List.of(incoming), List.of(incomingFolder), Map.of(incoming.id(), "missing-folder")));
        assertThrows(IllegalArgumentException.class, () -> manager.replaceAll(
                List.of(incoming), List.of(incomingFolder, incomingFolder), Map.of()));
        assertThrows(IllegalArgumentException.class, () -> manager.replaceAll(
                List.of(incoming), List.of(incomingFolder), Map.of("not-incoming", incomingFolder.id())));

        assertEquals(List.of(kept), manager.allGroupsList());
        assertEquals(List.of(folder), manager.folders());
        assertEquals(folder, manager.folderForGroup(kept.id()));
        assertEquals(0, changes.get());

        manager.replaceAll(List.of(incoming), List.of(incomingFolder),
                Map.of(incoming.id(), incomingFolder.id()));
        assertEquals(List.of(incoming), manager.allGroupsList());
        assertEquals(incomingFolder, manager.folderForGroup(incoming.id()));
        assertEquals(1, changes.get());
    }

    @Test
    void theSameZoneUnderAnotherNameIsNotAZoneChange() {
        ActiveGroupManager manager = new ActiveGroupManager();
        AtomicInteger changes = new AtomicInteger();
        manager.addZoneListener(zone -> changes.incrementAndGet());

        manager.onZoneChanged(new Zone("mineshaft_unknown", "Glacite Mineshafts"));
        manager.onZoneChanged(new Zone("mineshaft_unknown", "Unknown Mineshaft"));

        assertEquals(1, changes.get());
    }

    private static WaypointGroup dungeonGroup(String id, String roomId) {
        WaypointGroup group = new WaypointGroup(id, id, roomId);
        group.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        return group;
    }

    @Test
    void tempWaypointsMatchTheirRecordedSenderWhateverTheLabelSays() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("hub"));
        manager.addTempWaypoint(1, 2, 3, "Ruby vein", "Steve", TempMode.UNTIL_LEAVE, 0L, 0xFF0000);
        manager.addTempWaypoint(1, 2, 3, "Ruby vein", "Alex", TempMode.UNTIL_LEAVE, 0L, 0x00FF00);

        ActiveGroupManager.TempWaypointSelection alex = manager.findTempWaypoint(1, 2, 3, "alex");
        assertEquals(0x00FF00, alex.group().get(alex.index()).color());
        assertEquals(1, manager.removeTempWaypointsFromSender("STEVE"));
        assertEquals(1, manager.getOrCreateTempGroup().size());
    }

    @Test
    void aTempWaypointLabelNeverStandsInForItsSender() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("hub"));
        manager.addTempWaypoint(1, 2, 3, "Steve");
        manager.addTempWaypoint(4, 5, 6, "Steve's corpse", "Alex", TempMode.UNTIL_LEAVE, 0L, 0);

        assertEquals(0, manager.removeTempWaypointsFromSender("Steve"));
        assertEquals(1, manager.removeTempWaypointsFromSender("Alex"));
    }

    @Test
    void lookingUpARemovedRecordingTargetChangesNothingUntilTheNextEvent() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("hub"));
        WaypointGroup route = WaypointGroup.create("Route", "hub");
        manager.add(route);
        manager.setRecordingTarget(route);
        route.setTemp(true);

        assertNull(manager.recordingTarget());
        route.setTemp(false);
        assertSame(route, manager.recordingTarget(), "a getter does not forget the target");

        route.setTemp(true);
        manager.fireTransientDataChanged();
        route.setTemp(false);
        assertNull(manager.recordingTarget(), "a data event drops a target that stopped qualifying");
    }

    @Test
    void aZoneChangeToAnotherZoneDropsTheTempFocus() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("hub"));
        WaypointGroup temp = manager.addTempWaypoint(1, 2, 3);
        manager.focusTempWaypoint(temp, 0);
        assertTrue(manager.tempWaypointFocusActive());

        manager.onZoneChanged(null);
        manager.onZoneChanged(Zone.fromId("hub"));
        assertTrue(manager.tempWaypointFocusActive(), "leaving the server briefly keeps the focus");

        manager.onZoneChanged(Zone.fromId("dwarven_mines"));
        manager.onZoneChanged(Zone.fromId("hub"));
        assertFalse(manager.tempWaypointFocusActive());
    }

    @Test
    void aRouteMovedToAnotherZoneIsRenumberedThere() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointGroup hub = WaypointGroup.create("Hub", "hub");
        WaypointGroup mines = WaypointGroup.create("Mines", "dwarven_mines");
        manager.add(hub);
        manager.add(mines);
        assertEquals(1, mines.routeNumber());

        hub.setZoneId("dwarven_mines");
        manager.fireDataChangedFor(hub);

        assertTrue(hub.routeNumberMatchesZone());
        assertNotEquals(mines.routeNumber(), hub.routeNumber());
    }

    @Test
    void createdRoutesTakeTheirNamesFromTheNamer() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("hub"));
        manager.setRouteNamer(new ActiveGroupManager.RouteNamer() {
            @Override
            public String newRoute(Zone zone) {
                return "Strecke " + zone.id();
            }

            @Override
            public String temporary() {
                return "Vorlaeufig";
            }
        });

        assertEquals("Strecke hub", manager.getOrCreateActiveGroup().name());
        assertEquals("Vorlaeufig", manager.getOrCreateTempGroup().name());
    }
}
