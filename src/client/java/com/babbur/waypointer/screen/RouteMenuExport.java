package com.babbur.waypointer.screen;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteFolder;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.babbur.waypointer.screen.WaypointerZoneCatalog.displayZoneLabel;
import static com.babbur.waypointer.screen.WaypointerZoneCatalog.isDungeonRoomsZone;

/** Which routes "Export" in the route menu hands to the export screen. */
final class RouteMenuExport {

    private RouteMenuExport() {}

    /** Where the exported routes came from; the export screen titles each differently. */
    enum Source { FOLDER, SELECTION, ZONE }

    /** The routes to export and their title ({@code label}: folder name or zone label). */
    record Targets(Source source, List<WaypointGroup> groups, String label) {
        static final Targets NONE = new Targets(Source.ZONE, List.of(), null);

        boolean isEmpty() {
            return groups.isEmpty();
        }
    }

    /**
     * Resolves what to export: a selected folder, the selected routes, or (with nothing
     * selected) everything the zone shows. Returns {@link Targets#NONE} when there is nothing.
     */
    static Targets resolve(ActiveGroupManager manager, String selectedZoneId, Set<String> selectedIds,
                           String selectedFolderId, List<WaypointGroup> visibleGroups) {
        String zoneLabel = displayZoneLabel(selectedZoneId);
        if (!isDungeonRoomsZone(selectedZoneId) && selectedFolderId != null) {
            RouteFolder folder = manager.folder(selectedFolderId);
            List<WaypointGroup> folderGroups = exportFolderGroups(manager, folder);
            return folder == null || folderGroups.isEmpty()
                    ? Targets.NONE : new Targets(Source.FOLDER, folderGroups, folder.name());
        }
        List<WaypointGroup> selected = logicalSelectedGroups(manager, selectedZoneId, selectedIds);
        if (!selectedIds.isEmpty() && selected.isEmpty()) return Targets.NONE;
        if (isDungeonRoomsZone(selectedZoneId)) {
            List<WaypointGroup> routes = dungeonRouteGroupsForExport(selected, manager.allGroups());
            return routes.isEmpty() ? Targets.NONE : new Targets(Source.ZONE, routes, zoneLabel);
        }
        if (!selected.isEmpty()) return new Targets(Source.SELECTION, selected, zoneLabel);
        List<WaypointGroup> groups = exportGroupsForSelection(List.of(), visibleGroups);
        return groups.isEmpty() ? Targets.NONE : new Targets(Source.ZONE, groups, zoneLabel);
    }

    static List<WaypointGroup> exportFolderGroups(ActiveGroupManager manager, RouteFolder folder) {
        if (manager == null || folder == null) return List.of();
        List<WaypointGroup> groups = new ArrayList<>();
        for (String groupId : manager.groupIdsInFolder(folder.id())) {
            WaypointGroup group = manager.get(groupId);
            if (group != null && !group.temp() && !group.runtimeOnly()) groups.add(group);
        }
        return List.copyOf(groups);
    }

    static List<WaypointGroup> logicalSelectedGroups(
            ActiveGroupManager manager, String selectedZoneId, Set<String> selectedIds) {
        if (manager == null || selectedIds == null || selectedIds.isEmpty()) return List.of();
        List<WaypointGroup> groups = new ArrayList<>();
        for (WaypointGroup group : manager.allGroups()) {
            if (group == null || group.temp() || group.runtimeOnly()
                    || !selectedIds.contains(group.id())) continue;
            boolean inZone = isDungeonRoomsZone(selectedZoneId)
                    ? group.routeKind() == WaypointGroup.RouteKind.DUNGEON
                    : Zone.sharesRoutes(group.zoneId(), selectedZoneId);
            if (inZone) groups.add(group);
        }
        return List.copyOf(groups);
    }

    static List<WaypointGroup> dungeonRouteGroupsForExport(List<WaypointGroup> selectedGroups,
                                                           Iterable<WaypointGroup> allGroups) {
        if (selectedGroups != null && !selectedGroups.isEmpty()) return selectedGroups;
        return shownDungeonRoomGroups(allGroups);
    }

    static List<WaypointGroup> shownDungeonRoomGroups(Iterable<WaypointGroup> groups) {
        List<WaypointGroup> out = new ArrayList<>();
        if (groups == null) return out;
        for (WaypointGroup group : groups) {
            if (group != null && !group.temp() && group.enabled()
                    && group.routeKind() == WaypointGroup.RouteKind.DUNGEON) {
                out.add(group);
            }
        }
        return out;
    }

    static List<WaypointGroup> exportGroupsForSelection(List<WaypointGroup> selectedGroups,
                                                        List<WaypointGroup> visibleGroups) {
        List<WaypointGroup> source = selectedGroups != null && !selectedGroups.isEmpty()
                ? selectedGroups
                : visibleGroups;
        if (source == null) return List.of();
        return source.stream().filter(group -> group != null && !group.runtimeOnly()).toList();
    }

    static Component emptyExportNotice(String selectedZoneId) {
        return Component.translatable("waypointer.screen.main.export.empty", displayZoneLabel(selectedZoneId));
    }
}
