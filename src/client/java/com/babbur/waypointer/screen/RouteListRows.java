package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteFolder;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.dungeon.DungeonRoomRouteProjection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

import static com.babbur.waypointer.screen.WaypointerZoneCatalog.currentDungeonRoomZoneId;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.displayZoneLabel;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.generatedStructureZoneId;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isDungeonRoomZone;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isDungeonRoomsZone;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isStructureBrowseZone;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isTemporaryZone;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.orderedDungeonRoomIds;

/**
 * The route menu's row model. Building it walks every route, and with a search query every
 * waypoint, so it is cached: it is rebuilt only when the zone, the search, the player's zone or the
 * route data change, or once a second as a fallback for changes that fire no event.
 */
final class RouteListRows {

    /** Rebuild at least this often, so a change that fired no data event still shows up. */
    private static final long MAX_AGE_MS = 1_000L;

    private final ActiveGroupManager manager;
    private final LongSupplier clock;
    private final Runnable dataListener = this::invalidate;
    private long dataGeneration;
    private boolean listening;
    private Key builtFor;
    private long builtAt;
    private List<Row> rows = List.of();
    private Map<String, Integer> routeIndices = Map.of();

    private record Key(String zoneId, String query, String currentZoneId, long dataGeneration) {}

    /** One row of the route menu. */
    record Row(Kind kind, WaypointGroup group, RouteFolder folder, Room room, Indent indent,
               int folderRouteCount, boolean searchReveal) {

        enum Kind { ROUTE, ROOM_HEADER, ROOM_ROUTE, FOLDER, EMPTY_FOLDER }

        enum Indent { NONE, ROOM_CHILD, FOLDER_CHILD }

        /** The dungeon room a row belongs to, with the counts its header shows. */
        record Room(String zoneId, int routeCount, int secretCount, boolean current) {}

        static Row group(String roomZoneId, WaypointGroup group, boolean indented, boolean folderChild) {
            Room room = roomZoneId == null ? null : new Room(roomZoneId, 0, 0, false);
            Indent indent = folderChild ? Indent.FOLDER_CHILD : indented ? Indent.ROOM_CHILD : Indent.NONE;
            return new Row(Kind.ROUTE, group, null, room, indent, 0, false);
        }

        static Row room(String roomZoneId, int routeCount, int secretCount, boolean currentRoom) {
            return new Row(Kind.ROOM_HEADER, null, null,
                    new Room(roomZoneId, routeCount, secretCount, currentRoom), Indent.NONE, 0, false);
        }

        static Row roomRoute(String roomZoneId, WaypointGroup group, int secretCount, boolean currentRoom) {
            return new Row(Kind.ROOM_ROUTE, group, null,
                    new Room(roomZoneId, 1, secretCount, currentRoom), Indent.NONE, 0, false);
        }

        static Row folder(RouteFolder folder, int routeCount, boolean searchReveal) {
            return new Row(Kind.FOLDER, null, folder, null, Indent.NONE, routeCount, searchReveal);
        }

        static Row emptyFolderRow() {
            return new Row(Kind.EMPTY_FOLDER, null, null, null, Indent.FOLDER_CHILD, 0, false);
        }

        boolean roomHeader() {
            return kind == Kind.ROOM_HEADER;
        }

        boolean roomRoute() {
            return kind == Kind.ROOM_ROUTE;
        }

        boolean emptyFolder() {
            return kind == Kind.EMPTY_FOLDER;
        }

        String roomZoneId() {
            return room == null ? null : room.zoneId();
        }

        boolean currentRoom() {
            return room != null && room.current();
        }

        boolean indented() {
            return indent != Indent.NONE;
        }

        boolean folderChild() {
            return indent == Indent.FOLDER_CHILD;
        }

        /** A selectable route row (not a header or placeholder). */
        boolean selectableRoute() {
            return group != null && (kind == Kind.ROUTE || kind == Kind.ROOM_ROUTE);
        }
    }

    RouteListRows(ActiveGroupManager manager) {
        this(manager, System::currentTimeMillis);
    }

    RouteListRows(ActiveGroupManager manager, LongSupplier clock) {
        this.manager = manager;
        this.clock = clock;
    }

    /** Starts following route data events; call when the screen is shown. */
    void listen() {
        if (listening) return;
        manager.addDataListener(dataListener);
        listening = true;
        invalidate();
    }

    /** Stops following route data events; call when the screen is hidden. */
    void stopListening() {
        if (!listening) return;
        manager.removeDataListener(dataListener);
        listening = false;
    }

    void invalidate() {
        dataGeneration++;
    }

    long dataGeneration() {
        return dataGeneration;
    }

    List<Row> rows(String zoneId, String searchQuery) {
        refresh(zoneId, searchQuery);
        return rows;
    }

    /** Route numbers as {@code /wp list} shows them, for the zone the rows were built for. */
    Map<String, Integer> routeIndices(String zoneId, String searchQuery) {
        refresh(zoneId, searchQuery);
        return routeIndices;
    }

    private void refresh(String zoneId, String searchQuery) {
        Key key = new Key(zoneId, normalizedQuery(searchQuery), WaypointerZoneCatalog.currentZoneId(manager),
                dataGeneration);
        long now = clock.getAsLong();
        if (key.equals(builtFor) && now - builtAt < MAX_AGE_MS) return;
        rows = List.copyOf(build(manager, zoneId, key.query()));
        routeIndices = zoneId == null ? Map.of()
                : RouteListPresentation.routeCommandIndices(RouteFolderListModel.orderedRoutes(manager, zoneId));
        builtFor = key;
        builtAt = now;
    }

    static String normalizedQuery(String query) {
        return query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    }

    /** The routes the current zone shows, filtered by the search; not cached (used on actions). */
    static List<WaypointGroup> visibleGroups(ActiveGroupManager manager, String zoneId, String searchQuery) {
        List<WaypointGroup> out = new ArrayList<>();
        if (isTemporaryZone(zoneId)) {
            out.addAll(temporaryGroups(manager));
        } else if (isDungeonRoomsZone(zoneId)) {
            for (WaypointGroup group : manager.allGroups()) {
                if (!group.temp() && group.routeKind() == WaypointGroup.RouteKind.DUNGEON) out.add(group);
            }
        } else {
            for (WaypointGroup group : manager.groupsForZone(zoneId)) {
                if (!group.temp()) out.add(group);
            }
        }
        String query = normalizedQuery(searchQuery);
        if (query.isEmpty()) return out;
        out.removeIf(group -> !RouteListPresentation.groupMatchesSearch(
                group, query, displayZoneLabel(group.zoneId())));
        return out;
    }

    static List<Row> build(ActiveGroupManager manager, String zoneId, String query) {
        List<Row> rows = new ArrayList<>();
        if (isStructureBrowseZone(zoneId)) {
            for (WaypointGroup group : manager.allGroups()) {
                if (zoneId.equals(generatedStructureZoneId(group)) && containsSearch(group.name(), query)) {
                    rows.add(Row.group(null, group, false, false));
                }
            }
            return rows;
        }
        if (isTemporaryZone(zoneId)) {
            for (WaypointGroup group : visibleGroups(manager, zoneId, query)) {
                rows.add(Row.group(null, group, false, false));
            }
            return rows;
        }
        if (!isDungeonRoomsZone(zoneId)) {
            RouteFolderListModel.Snapshot snapshot = RouteFolderListModel.build(manager, zoneId, query);
            for (RouteFolderListModel.FolderSection section : snapshot.folders()) {
                rows.add(Row.folder(section.folder(), section.groups().size(), section.searchReveal()));
                if (!section.folder().collapsed() || section.searchReveal()) {
                    if (section.folder().runtimeOnly() && section.groups().isEmpty()) {
                        rows.add(Row.emptyFolderRow());
                    }
                    for (WaypointGroup group : section.groups()) {
                        rows.add(Row.group(null, group, true, true));
                    }
                }
            }
            for (WaypointGroup group : snapshot.unfiled()) {
                rows.add(Row.group(null, group, false, false));
            }
            return rows;
        }

        boolean searching = !query.isEmpty();
        String currentRoomZoneId = currentDungeonRoomZoneId(manager);
        // Grouped once: a dungeon pack has hundreds of rooms, and each used to scan every route.
        Map<String, List<WaypointGroup>> dungeonByZone = dungeonGroupsByZone(manager);
        for (String roomZoneId : dungeonRoomZoneIds(manager, dungeonByZone, currentRoomZoneId)) {
            List<WaypointGroup> roomGroups = dungeonRoomGroupsForZone(dungeonByZone, roomZoneId);
            boolean roomMatches = searching && containsSearch(displayZoneLabel(roomZoneId), query);
            List<WaypointGroup> displayGroups = new ArrayList<>();
            for (WaypointGroup group : roomGroups) {
                if (!searching || roomMatches || RouteListPresentation.groupMatchesSearch(
                        group, query, displayZoneLabel(group.zoneId()))) {
                    displayGroups.add(group);
                }
            }
            if (searching && !roomMatches && displayGroups.isEmpty()) continue;
            displayGroups.sort(Comparator.comparing(group -> !group.enabled()));

            boolean currentRoom = roomZoneId.equals(currentRoomZoneId);
            int secretCount = RouteListPresentation.displayedInstalledSecretCount(
                    installedSecretCountForRoom(dungeonByZone, roomZoneId), roomGroups);
            if (roomGroups.size() == 1 && displayGroups.size() == 1) {
                WaypointGroup only = displayGroups.getFirst();
                rows.add(Row.roomRoute(roomZoneId, only,
                        Math.max(secretCount, RouteListPresentation.secretWaypointCount(only)), currentRoom));
                continue;
            }
            rows.add(Row.room(roomZoneId, roomGroups.size(), secretCount, currentRoom));
            for (WaypointGroup group : displayGroups) {
                rows.add(Row.group(roomZoneId, group, true, false));
            }
        }
        return rows;
    }

    /** Every saved or generated dungeon route by its room, in the manager's order. */
    private static Map<String, List<WaypointGroup>> dungeonGroupsByZone(ActiveGroupManager manager) {
        Map<String, List<WaypointGroup>> byZone = new HashMap<>();
        for (WaypointGroup group : manager.allGroups()) {
            if (!group.temp() && group.routeKind() == WaypointGroup.RouteKind.DUNGEON) {
                byZone.computeIfAbsent(group.zoneId(), zone -> new ArrayList<>()).add(group);
            }
        }
        return byZone;
    }

    private static List<String> dungeonRoomZoneIds(ActiveGroupManager manager,
                                                   Map<String, List<WaypointGroup>> dungeonByZone,
                                                   String currentRoomZoneId) {
        List<String> roomIds = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (WaypointGroup group : manager.allGroups()) {
            if (!group.temp() && !group.runtimeOnly()
                    && group.routeKind() == WaypointGroup.RouteKind.DUNGEON
                    && seen.add(group.zoneId())) {
                roomIds.add(group.zoneId());
            }
        }
        if (isDungeonRoomZone(currentRoomZoneId) && seen.add(currentRoomZoneId)) {
            roomIds.add(0, currentRoomZoneId);
        }

        Set<String> active = new HashSet<>();
        for (String roomId : roomIds) {
            if (dungeonRoomGroupsForZone(dungeonByZone, roomId).stream().anyMatch(WaypointGroup::enabled)) {
                active.add(roomId);
            }
        }
        return orderedDungeonRoomIds(roomIds, active, currentRoomZoneId);
    }

    private static List<WaypointGroup> dungeonRoomGroupsForZone(Map<String, List<WaypointGroup>> dungeonByZone,
                                                                String roomZoneId) {
        List<WaypointGroup> out = new ArrayList<>(dungeonByZone.getOrDefault(roomZoneId, List.of()));
        boolean hasStoredRoute = false;
        for (WaypointGroup group : out) {
            if (!group.runtimeOnly() && !group.isEmpty()) hasStoredRoute = true;
        }
        if (hasStoredRoute) out.removeIf(DungeonRoomRouteProjection::isGeneratedGroup);
        return out;
    }

    private static List<WaypointGroup> temporaryGroups(ActiveGroupManager manager) {
        List<WaypointGroup> out = new ArrayList<>();
        for (WaypointGroup group : manager.allGroups()) {
            if (group.temp() && !group.isEmpty()) out.add(group);
        }
        return out;
    }

    private static int installedSecretCountForRoom(Map<String, List<WaypointGroup>> dungeonByZone,
                                                   String roomZoneId) {
        int count = 0;
        for (WaypointGroup group : dungeonByZone.getOrDefault(Zone.canonicalId(roomZoneId), List.of())) {
            if (!group.runtimeOnly()) count = Math.max(count, group.mainWaypointCount());
        }
        return count;
    }

    private static boolean containsSearch(String text, String query) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(query);
    }
}
