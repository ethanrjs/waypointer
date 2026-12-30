package com.babbur.waypointer.core;

import com.babbur.waypointer.crystal.CrystalHollowsStructureFolder;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class ActiveGroupManager {

    /** Starts the ID of each zone's temporary route, which holds that zone's temporary waypoints. */
    private static final String TEMP_GROUP_PREFIX = "temp::";

    private final Map<String, WaypointGroup> byId = new LinkedHashMap<>();
    private final Map<String, Integer> routeNumberHighWatermarks = new LinkedHashMap<>();
    private final Collection<WaypointGroup> allGroupsView = Collections.unmodifiableCollection(byId.values());
    private final Map<String, RouteFolder> foldersById = new LinkedHashMap<>();
    private final Map<String, String> folderIdByGroupId = new LinkedHashMap<>();
    /** Where the player is, as the location sources report it. */
    private Zone locationZone;
    /** The dungeon room the player stands in, laid over {@link #locationZone}; null outside a room. */
    private Zone dungeonRoom;
    /** {@link #dungeonRoom} when there is one, else {@link #locationZone}: the zone routes show for. */
    private Zone currentZone;
    private Supplier<String> structureZone = () -> null;

    public void setStructureZoneSource(Supplier<String> source) {
        structureZone = Objects.requireNonNull(source);
    }
    private final List<Consumer<Zone>> zoneListeners = new ArrayList<>();
    private final List<Consumer<Zone>> dungeonRoomListeners = new ArrayList<>();
    private String focusedTempGroupId;
    private String focusedAuthoringGroupId;
    private String isolatedEditingGroupId;
    private String recordingTargetGroupId;
    private final Map<String, String> lastEditedGroupIdByZone = new LinkedHashMap<>();
    private WaypointGroup waypointPreview;

    private final List<Runnable> dataListeners = new ArrayList<>();
    private final List<Runnable> persistentDataListeners = new ArrayList<>();

    private List<WaypointGroup> cachedActive;
    private boolean inDungeonBoss;
    private boolean waypointsHidden;
    private RouteNamer routeNamer = RouteNamer.ENGLISH;
    private Predicate<String> dungeonRoomZone = zoneId -> false;
    /** Groups or folders were added, removed or reordered since route numbers and folders were last checked. */
    private boolean membershipChanged = true;
    /** Sum of the groups' structure versions when they were last checked; versions only grow. */
    private long checkedStructureVersions = Long.MIN_VALUE;

    /** Names for the routes the manager creates itself; the client supplies translated ones. */
    public interface RouteNamer {
        RouteNamer ENGLISH = new RouteNamer() {
            @Override
            public String newRoute(Zone zone) {
                return "Route -- " + zone.displayName().toLowerCase(Locale.ROOT);
            }

            @Override
            public String temporary() {
                return "Temporary";
            }
        };

        String newRoute(Zone zone);

        String temporary();
    }

    public void setRouteNamer(RouteNamer namer) {
        routeNamer = namer == null ? RouteNamer.ENGLISH : namer;
    }

    /** Which zone ids are dungeon rooms; routes the manager creates there are dungeon routes. */
    public void setDungeonRoomZones(Predicate<String> isDungeonRoom) {
        dungeonRoomZone = isDungeonRoom == null ? zoneId -> false : isDungeonRoom;
    }

    /** The zone whose routes show: the current dungeon room inside one, else the location. */
    public Zone currentZone() {
        return currentZone;
    }

    /** Where the player is, without the dungeon room laid over it. */
    public Zone locationZone() {
        return locationZone;
    }

    /** The dungeon room the player stands in, or null. */
    public Zone dungeonRoom() {
        return dungeonRoom;
    }

    public void setInDungeonBoss(boolean inBoss) {
        if (inDungeonBoss == inBoss) return;
        inDungeonBoss = inBoss;
        cachedActive = null;
    }

    public boolean inDungeonBoss() {
        return inDungeonBoss;
    }

    public boolean waypointsHidden() {
        return waypointsHidden;
    }

    public void setWaypointsHidden(boolean hidden) {
        if (waypointsHidden == hidden) return;
        waypointsHidden = hidden;
        fireTransientDataChanged();
    }

    /**
     * The player moved to {@code newZone}. A dungeon room belongs to the place it was found in, so
     * it is dropped; zone listeners hear about it, room listeners do not.
     */
    public void onZoneChanged(Zone newZone) {
        if (Objects.equals(newZone, locationZone)) return;
        locationZone = newZone;
        dungeonRoom = null;
        updateCurrentZone();
        for (Consumer<Zone> l : List.copyOf(zoneListeners)) l.accept(newZone);
    }

    /**
     * The dungeon room the player stands in, or null between rooms. Its routes show while it is
     * set; only dungeon room listeners hear about it, so a room change costs zone listeners nothing.
     */
    public void setDungeonRoom(Zone room) {
        if (Objects.equals(room, dungeonRoom)) return;
        dungeonRoom = room;
        updateCurrentZone();
        for (Consumer<Zone> l : List.copyOf(dungeonRoomListeners)) l.accept(room);
    }

    private void updateCurrentZone() {
        currentZone = dungeonRoom != null ? dungeonRoom : locationZone;
        cachedActive = null;
        WaypointGroup focusedTemp = focusedTempGroupId == null ? null : byId.get(focusedTempGroupId);
        if (focusedTemp != null && currentZone != null && !currentZone.id().equals(focusedTemp.zoneId())) {
            clearTempWaypointFocus();
        }
    }

    public List<WaypointGroup> activeGroups() {
        if (cachedActive != null) return cachedActive;

        if (isolatedEditingGroupId != null) {
            WaypointGroup isolated = isolatedEditingGroup();
            cachedActive = isolated == null ? Collections.emptyList() : List.of(isolated);
            return cachedActive;
        }

        if (waypointsHidden) {
            cachedActive = withWaypointPreview(Collections.emptyList());
            return cachedActive;
        }

        if (currentZone == null) {
            WaypointGroup focused = focusedAuthoringGroup();
            List<WaypointGroup> active = focused != null
                    && focused.enabled()
                    && shouldSurfaceActiveGroup(focused)
                    ? List.of(focused)
                    : Collections.emptyList();
            cachedActive = withWaypointPreview(active);
            return cachedActive;
        }
        String zoneId = currentZone.id();
        WaypointGroup focused = focusedTempGroupForZone(zoneId);
        List<WaypointGroup> active = new ArrayList<>();
        for (WaypointGroup g : byId.values()) {
            if (g.enabled()
                    && Zone.sharesRoutes(g.zoneId(), zoneId) && shouldSurfaceActiveGroup(g)
                    && (focused == null || g == focused || g.runtimeOnly()
                        && g.id().startsWith(CrystalHollowsStructureFolder.GROUP_PREFIX))) {
                active.add(g);
            }
        }
        cachedActive = withWaypointPreview(active);
        return cachedActive;
    }

    private List<WaypointGroup> withWaypointPreview(List<WaypointGroup> active) {
        if (waypointPreview == null) return List.copyOf(active);
        List<WaypointGroup> combined = new ArrayList<>(active.size() + 1);
        combined.addAll(active);
        combined.add(waypointPreview);
        return List.copyOf(combined);
    }

    public void setWaypointPreview(WaypointGroup preview) {
        waypointPreview = preview;
        cachedActive = null;
    }

    public void clearWaypointPreview(WaypointGroup preview) {
        if (waypointPreview != preview) return;
        waypointPreview = null;
        cachedActive = null;
    }

    private boolean shouldSurfaceActiveGroup(WaypointGroup group) {
        return (group.showAllWaypoints() || !isCompletedDungeonRoomGroup(group))
                && !isStoredDungeonRoomGroup(group)
                && (inDungeonBoss || !isBossRoute(group));
    }

    /** Why a route is not showing, for the debug report; empty when it is active. */
    public List<String> inactiveReasons(WaypointGroup group) {
        for (WaypointGroup active : activeGroups()) {
            if (active == group) return List.of();
        }
        List<String> reasons = new ArrayList<>();
        if (isolatedEditingGroupId != null) reasons.add("another route is being edited alone");
        if (waypointsHidden) reasons.add("all waypoints are toggled off");
        if (!group.enabled()) reasons.add("route hidden");
        if (currentZone == null) reasons.add("no zone detected");
        else if (!Zone.sharesRoutes(group.zoneId(), currentZone.id())) reasons.add("belongs to another zone");
        if (!group.showAllWaypoints() && isCompletedDungeonRoomGroup(group)) reasons.add("dungeon room completed");
        if (isStoredDungeonRoomGroup(group)) reasons.add("saved dungeon route, shown through its live copy");
        if (!inDungeonBoss && isBossRoute(group)) reasons.add("boss route outside the boss room");
        if (currentZone != null && focusedTempGroupForZone(currentZone.id()) != null) {
            reasons.add("a temp waypoint is focused");
        }
        return reasons.isEmpty() ? List.of("unknown") : List.copyOf(reasons);
    }

    /**
     * A route that only shows in a Catacombs boss room: one stepped like a dungeon route, or any
     * saved route of a Catacombs floor zone (room routes cover the rest of the floor).
     */
    private static boolean isBossRoute(WaypointGroup group) {
        if (group.routeKind() != WaypointGroup.RouteKind.REGULAR) return false;
        if (group.usesDungeonSteps()) return true;
        return !group.temp() && !group.runtimeOnly() && Zone.isCatacombsFloor(group.zoneId());
    }

    private static boolean isStoredDungeonRoomGroup(WaypointGroup group) {
        return !group.temp()
                && !group.runtimeOnly()
                && group.routeKind() == WaypointGroup.RouteKind.DUNGEON;
    }

    private static boolean isCompletedDungeonRoomGroup(WaypointGroup group) {
        return !group.temp()
                && group.isComplete()
                && group.routeKind() == WaypointGroup.RouteKind.DUNGEON;
    }

    public List<WaypointGroup> completedDungeonRoomGroupsInCurrentZone() {
        if (currentZone == null) return Collections.emptyList();

        String zoneId = currentZone.id();
        List<WaypointGroup> completed = new ArrayList<>();
        for (WaypointGroup group : byId.values()) {
            if (group.enabled()
                    && zoneId.equals(group.zoneId())
                    && isCompletedDungeonRoomGroup(group)) {
                completed.add(group);
            }
        }
        return List.copyOf(completed);
    }

    public Collection<WaypointGroup> allGroups() {
        return allGroupsView;
    }

    public boolean followDefaultReachRadius(double previous, double current) {
        List<WaypointGroup> changed = new ArrayList<>();
        for (WaypointGroup group : allGroups()) {
            if (group.temp() || group.runtimeOnly()) continue;
            if (group.followDefaultRadius(previous, current)) changed.add(group);
        }
        if (changed.isEmpty()) return false;
        fireDataChangedFor(changed);
        return true;
    }

    /**
     * Saved routes of unknown origin on the built-in reach radius take the global default
     * (issue #191: imports and older saves never followed it). Returns whether any changed.
     */
    public boolean adoptDefaultReachRadius(double current) {
        List<WaypointGroup> changed = new ArrayList<>();
        for (WaypointGroup group : allGroups()) {
            if (group.temp() || group.runtimeOnly()) continue;
            if (group.adoptDefaultRadius(current)) changed.add(group);
        }
        if (changed.isEmpty()) return false;
        fireDataChangedFor(changed);
        return true;
    }

    public List<WaypointGroup> allGroupsList() {
        return List.copyOf(byId.values());
    }

    public List<RouteFolder> folders() {
        return List.copyOf(foldersById.values());
    }

    public List<RouteFolder> foldersForZone(String zoneId) {
        String canonical = Zone.canonicalId(Objects.requireNonNull(zoneId, "zoneId"));
        List<RouteFolder> out = new ArrayList<>();
        for (RouteFolder folder : foldersById.values()) {
            if (canonical.equals(folder.zoneId())) out.add(folder);
        }
        return List.copyOf(out);
    }

    public RouteFolder folder(String folderId) {
        return foldersById.get(folderId);
    }

    public RouteFolder folderForGroup(String groupId) {
        return foldersById.get(folderIdByGroupId.get(groupId));
    }

    public String folderIdForGroup(String groupId) {
        return folderIdByGroupId.get(groupId);
    }

    public List<String> groupIdsInFolder(String folderId) {
        if (!foldersById.containsKey(folderId)) return List.of();
        List<String> out = new ArrayList<>();
        for (String groupId : byId.keySet()) {
            if (folderId.equals(folderIdByGroupId.get(groupId))) out.add(groupId);
        }
        return List.copyOf(out);
    }

    public RouteFolder createFolder(String name, String zoneId, Collection<String> groupIds) {
        return createFolder(name, zoneId, groupIds, RouteFolder.DEFAULT_COLOR);
    }

    public RouteFolder createFolder(
            String name, String zoneId, Collection<String> groupIds, int color) {
        RouteFolder folder = new RouteFolder(
                UUID.randomUUID().toString(), name, zoneId, false, color);
        addFolder(folder, groupIds);
        return folder;
    }

    public void addFolder(RouteFolder folder, Collection<String> groupIds) {
        Objects.requireNonNull(folder, "folder");
        Objects.requireNonNull(groupIds, "groupIds");
        if (foldersById.containsKey(folder.id())) {
            throw new IllegalArgumentException("Duplicate route folder ID " + folder.id());
        }
        List<String> members = List.copyOf(groupIds);
        for (String groupId : members) validateFolderMember(folder, groupId);
        foldersById.put(folder.id(), folder);
        for (String groupId : members) folderIdByGroupId.put(groupId, folder.id());
        membershipChanged = true;
        fireDataChanged(isPersistent(folder));
    }

    public boolean renameFolder(String folderId, String name) {
        RouteFolder current = foldersById.get(folderId);
        if (current == null) return false;
        RouteFolder replacement = current.withName(name);
        if (replacement.equals(current)) return false;
        foldersById.put(folderId, replacement);
        fireDataChanged(isPersistent(current));
        return true;
    }

    public boolean setFolderCollapsed(String folderId, boolean collapsed) {
        RouteFolder current = foldersById.get(folderId);
        if (current == null || current.collapsed() == collapsed) return false;
        foldersById.put(folderId, current.withCollapsed(collapsed));
        fireDataChanged(isPersistent(current));
        return true;
    }

    public boolean setFolderColor(String folderId, int color) {
        RouteFolder current = foldersById.get(folderId);
        if (current == null) return false;
        RouteFolder replacement = current.withColor(color);
        if (replacement.equals(current)) return false;
        foldersById.put(folderId, replacement);
        fireDataChanged(isPersistent(current));
        return true;
    }

    public boolean toggleFolderCollapsed(String folderId) {
        RouteFolder current = foldersById.get(folderId);
        return current != null && setFolderCollapsed(folderId, !current.collapsed());
    }

    public boolean deleteFolder(String folderId) {
        RouteFolder removed = foldersById.remove(folderId);
        if (removed == null) return false;
        folderIdByGroupId.values().removeIf(folderId::equals);
        membershipChanged = true;
        fireDataChanged(isPersistent(removed));
        return true;
    }

    public boolean assignGroupToFolder(String groupId, String folderId) {
        RouteFolder folder = foldersById.get(folderId);
        if (folder == null) throw new IllegalArgumentException("Unknown route folder " + folderId);
        WaypointGroup group = byId.get(groupId);
        validateFolderMember(folder, group, groupId);
        if (folderId.equals(folderIdByGroupId.get(groupId))) return false;
        folderIdByGroupId.put(groupId, folderId);
        membershipChanged = true;
        fireDataChanged(isPersistent(folder) || isPersistent(group));
        return true;
    }

    public boolean removeGroupFromFolder(String groupId) {
        String folderId = folderIdByGroupId.get(groupId);
        if (folderId == null) return false;
        RouteFolder folder = foldersById.get(folderId);
        WaypointGroup group = byId.get(groupId);
        folderIdByGroupId.remove(groupId);
        membershipChanged = true;
        fireDataChanged(isPersistent(folder) || isPersistent(group));
        return true;
    }

    public boolean canMoveGroupToContainer(
            String groupId, String destinationFolderId, String beforeGroupId) {
        return dropDestination(groupId, destinationFolderId, beforeGroupId) != null;
    }

    public boolean moveGroupToContainer(
            String groupId, String destinationFolderId, String beforeGroupId) {
        DropDestination destination = dropDestination(
                groupId, destinationFolderId, beforeGroupId);
        if (destination == null) return false;

        List<WaypointGroup> original = new ArrayList<>(byId.values());
        int originalIndex = indexOfGroup(original, groupId);
        List<WaypointGroup> reordered = new ArrayList<>(original);
        reordered.remove(originalIndex);

        int insertIndex;
        if (beforeGroupId != null) {
            insertIndex = indexOfGroup(reordered, beforeGroupId);
            if (insertIndex < 0) return false;
        } else {
            insertIndex = insertionIndexAtContainerEnd(
                    reordered, destination.source(), destinationFolderId, originalIndex);
        }
        reordered.add(insertIndex, destination.source());

        boolean folderChanged = destination.source().routeKind()
                == WaypointGroup.RouteKind.REGULAR
                && !Objects.equals(folderIdByGroupId.get(groupId), destinationFolderId);
        boolean orderChanged = !sameGroupOrder(original, reordered);
        if (!folderChanged && !orderChanged) return false;

        byId.clear();
        for (WaypointGroup group : reordered) byId.put(group.id(), group);
        if (destination.source().routeKind() == WaypointGroup.RouteKind.REGULAR) {
            if (destinationFolderId == null) {
                folderIdByGroupId.remove(groupId);
            } else {
                folderIdByGroupId.put(groupId, destinationFolderId);
            }
        }
        membershipChanged = true;
        fireDataChanged(true);
        return true;
    }

    private DropDestination dropDestination(
            String groupId, String destinationFolderId, String beforeGroupId) {
        WaypointGroup source = byId.get(groupId);
        if (!isReorderEligible(source)) return null;

        if (source.routeKind() == WaypointGroup.RouteKind.REGULAR) {
            if (destinationFolderId != null) {
                RouteFolder folder = foldersById.get(destinationFolderId);
                if (folder == null
                        || !folder.zoneId().equals(source.zoneId())
                        || folder.runtimeOnly() != source.runtimeOnly()) return null;
            }
        } else if (destinationFolderId != null) {
            return null;
        }

        if (beforeGroupId != null) {
            if (beforeGroupId.equals(groupId)) return null;
            WaypointGroup before = byId.get(beforeGroupId);
            if (!isReorderEligible(before)
                    || before.routeKind() != source.routeKind()
                    || !before.zoneId().equals(source.zoneId())) {
                return null;
            }
            if (source.routeKind() == WaypointGroup.RouteKind.REGULAR
                    && !Objects.equals(
                    destinationFolderId, folderIdByGroupId.get(beforeGroupId))) {
                return null;
            }
        }
        return new DropDestination(source);
    }

    private int insertionIndexAtContainerEnd(
            List<WaypointGroup> groups, WaypointGroup source,
            String destinationFolderId, int originalIndex) {
        int last = -1;
        for (int index = 0; index < groups.size(); index++) {
            WaypointGroup candidate = groups.get(index);
            if (!isReorderEligible(candidate)
                    || candidate.routeKind() != source.routeKind()
                    || !candidate.zoneId().equals(source.zoneId())) {
                continue;
            }
            if (source.routeKind() == WaypointGroup.RouteKind.REGULAR
                    && !Objects.equals(
                    destinationFolderId, folderIdByGroupId.get(candidate.id()))) {
                continue;
            }
            last = index;
        }
        return last >= 0 ? last + 1 : Math.min(originalIndex, groups.size());
    }

    private static boolean sameGroupOrder(
            List<WaypointGroup> left, List<WaypointGroup> right) {
        if (left.size() != right.size()) return false;
        for (int index = 0; index < left.size(); index++) {
            if (!left.get(index).id().equals(right.get(index).id())) return false;
        }
        return true;
    }

    private record DropDestination(WaypointGroup source) {
    }

    public boolean canMoveGroupBy(String groupId, int delta) {
        return adjacentReorderPeer(groupId, delta) != null;
    }

    public boolean moveGroupBy(String groupId, int delta) {
        if (delta == 0) return false;
        String peerId = adjacentReorderPeer(groupId, delta);
        if (peerId == null) return false;
        List<WaypointGroup> ordered = new ArrayList<>(byId.values());
        int from = indexOfGroup(ordered, groupId);
        int to = indexOfGroup(ordered, peerId);
        Collections.swap(ordered, from, to);
        byId.clear();
        for (WaypointGroup group : ordered) byId.put(group.id(), group);
        membershipChanged = true;
        fireDataChanged(true);
        return true;
    }

    private String adjacentReorderPeer(String groupId, int delta) {
        WaypointGroup group = byId.get(groupId);
        if (!isReorderEligible(group)) return null;
        String folderId = folderIdByGroupId.get(groupId);
        List<String> peers = new ArrayList<>();
        for (WaypointGroup candidate : byId.values()) {
            if (!sameReorderContainer(group, folderId, candidate)) continue;
            peers.add(candidate.id());
        }
        int from = peers.indexOf(groupId);
        int to = from + Integer.signum(delta);
        return from >= 0 && to >= 0 && to < peers.size() ? peers.get(to) : null;
    }

    private boolean sameReorderContainer(
            WaypointGroup group, String folderId, WaypointGroup candidate) {
        if (!isReorderEligible(candidate)
                || group.routeKind() != candidate.routeKind()
                || !group.zoneId().equals(candidate.zoneId())) {
            return false;
        }
        return group.routeKind() == WaypointGroup.RouteKind.DUNGEON
                || Objects.equals(folderId, folderIdByGroupId.get(candidate.id()));
    }

    private static int indexOfGroup(List<WaypointGroup> groups, String id) {
        for (int i = 0; i < groups.size(); i++) {
            if (groups.get(i).id().equals(id)) return i;
        }
        return -1;
    }

    private void validateFolderMember(RouteFolder folder, String groupId) {
        WaypointGroup group = byId.get(Objects.requireNonNull(groupId, "groupId"));
        validateFolderMember(folder, group, groupId);
    }

    private static void validateFolderMember(
            RouteFolder folder, WaypointGroup group, String groupId) {
        if (!isFolderEligible(group, folder)) {
            throw new IllegalArgumentException(
                    "Route folder member is not a matching regular route " + groupId);
        }
        if (!folder.zoneId().equals(group.zoneId())) {
            throw new IllegalArgumentException("Route folder member belongs to another zone " + groupId);
        }
    }

    private static boolean isFolderEligible(WaypointGroup group, RouteFolder folder) {
        return group != null
                && !group.temp()
                && group.routeKind() == WaypointGroup.RouteKind.REGULAR
                && group.runtimeOnly() == folder.runtimeOnly();
    }

    private static boolean isReorderEligible(WaypointGroup group) {
        return group != null && !group.temp() && !group.runtimeOnly();
    }

    public void focusRouteForAuthoring(WaypointGroup group) {
        String nextId = group != null
                && byId.get(group.id()) == group
                && !group.temp()
                && !group.runtimeOnly()
                && shouldSurfaceActiveGroup(group)
                ? group.id()
                : null;
        if (Objects.equals(nextId, focusedAuthoringGroupId)) return;
        focusedAuthoringGroupId = nextId;
        cachedActive = null;
    }

    public void isolateRouteForEditing(WaypointGroup group) {
        String nextId = group != null && byId.get(group.id()) == group ? group.id() : null;
        if (Objects.equals(nextId, isolatedEditingGroupId)) return;
        isolatedEditingGroupId = nextId;
        cachedActive = null;
        if (group != null && isStoredDungeonRoomGroup(group)) {
            noteRouteEdited(group);
            fireTransientDataChanged();
        }
    }

    private WaypointGroup isolatedEditingGroup() {
        WaypointGroup selected = byId.get(isolatedEditingGroupId);
        if (selected == null) return null;
        if (!isStoredDungeonRoomGroup(selected)) return selected;
        for (WaypointGroup candidate : byId.values()) {
            if (candidate.runtimeOnly()
                    && selected.id().equals(candidate.runtimeSourceGroupId())) {
                return candidate;
            }
        }
        return null;
    }

    private WaypointGroup focusedAuthoringGroup() {
        WaypointGroup group = focusedAuthoringGroupId == null ? null : byId.get(focusedAuthoringGroupId);
        return group == null || group.temp() || group.runtimeOnly() || !shouldSurfaceActiveGroup(group)
                ? null : group;
    }

    public WaypointGroup getOrCreateActiveGroup() {
        return getOrCreateActiveGroup(true);
    }

    public WaypointGroup getOrCreateActiveGroup(boolean skipAheadDefault) {
        WaypointGroup existing = firstActiveRouteGroup();
        if (existing != null) return existing;
        Zone zone = currentZone == null ? Zone.UNKNOWN : currentZone;
        WaypointGroup g = WaypointGroup.create(routeNamer.newRoute(zone), zone.id(), skipAheadDefault);

        if (dungeonRoomZone.test(zone.id())) {
            g.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        }
        add(g);
        noteRouteEdited(g);
        return g;
    }

    public void noteRouteEdited(WaypointGroup group) {
        if (group != null && group.runtimeOnly() && group.runtimeSourceGroupId() != null) {
            group = byId.get(group.runtimeSourceGroupId());
        }
        if (group == null || group.temp() || group.runtimeOnly() || byId.get(group.id()) != group) return;
        lastEditedGroupIdByZone.put(group.zoneId(), group.id());
    }

    public WaypointGroup lastEditedRoute(String zoneId) {
        if (zoneId == null) return null;
        String id = lastEditedGroupIdByZone.get(zoneId);
        WaypointGroup group = id == null ? null : byId.get(id);
        return isLiveEditedRoute(group, zoneId) ? group : null;
    }

    private static boolean isLiveEditedRoute(WaypointGroup group, String zoneId) {
        return group != null && !group.temp() && !group.runtimeOnly() && zoneId.equals(group.zoneId());
    }

    public WaypointGroup targetRoute() {
        return firstActiveRouteGroup();
    }

    public void setRecordingTarget(WaypointGroup group) {
        recordingTargetGroupId = group != null && byId.get(group.id()) == group
                && !group.temp() && !group.runtimeOnly() ? group.id() : null;
    }

    public WaypointGroup recordingTarget() {
        WaypointGroup group = recordingTargetGroupId == null ? null : byId.get(recordingTargetGroupId);
        return group == null || group.temp() || group.runtimeOnly() ? null : group;
    }

    private WaypointGroup firstActiveRouteGroup() {
        WaypointGroup recording = recordingTarget();
        if (recording != null && recording.enabled()
                && (currentZone == null
                    || Zone.sharesRoutes(recording.zoneId(), currentZone.id()))) {
            return recording;
        }
        if (currentZone == null) {
            WaypointGroup focused = focusedAuthoringGroup();
            return focused != null && focused.enabled() ? focused : null;
        }

        String zoneId = currentZone.id();
        if ("crystal_hollows".equals(zoneId)) {
            String structure = structureZone.get();
            if (structure != null) {
                if (recording != null && recording.enabled() && structure.equals(recording.zoneId())) {
                    return recording;
                }
                WaypointGroup local = lastEditedRoute(structure);
                if (local != null && local.enabled()) return local;
            }
        }
        WaypointGroup edited = lastEditedRoute(zoneId);
        if (edited != null && edited.enabled()) return edited;

        for (WaypointGroup g : byId.values()) {
            if (!g.runtimeOnly() || g.runtimeSourceGroupId() == null || !zoneId.equals(g.zoneId())) continue;
            WaypointGroup source = byId.get(g.runtimeSourceGroupId());
            if (source != null && !source.temp() && !source.runtimeOnly() && source.enabled()
                    && zoneId.equals(source.zoneId())) {
                return source;
            }
        }

        for (WaypointGroup g : byId.values()) {
            if (!g.temp() && !g.runtimeOnly() && g.enabled() && Zone.sharesRoutes(g.zoneId(), zoneId)) {
                return g;
            }
        }
        return null;
    }

    private static boolean isTempBucket(WaypointGroup group) {
        return group.temp() && group.id().startsWith(TEMP_GROUP_PREFIX);
    }

    public WaypointGroup getOrCreateTempGroup() {
        Zone zone = currentZone == null ? Zone.UNKNOWN : currentZone;
        String tempId = TEMP_GROUP_PREFIX + zone.id();
        WaypointGroup existing = byId.get(tempId);
        if (existing != null && existing.temp()) {
            // The name follows the language, which can change while the group lives.
            existing.setName(routeNamer.temporary());
            return existing;
        }

        WaypointGroup g = new WaypointGroup(tempId, routeNamer.temporary(), zone.id());
        g.setLoadMode(WaypointGroup.LoadMode.STATIC);
        g.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        g.setTemp(true);
        add(g);
        return g;
    }

    public WaypointGroup addTempWaypoint(int x, int y, int z) {
        return addTempWaypoint(x, y, z, "");
    }

    public WaypointGroup addTempWaypoint(int x, int y, int z, String label) {
        return addTempWaypoint(x, y, z, label, "", TempMode.UNTIL_LEAVE, 0L, Waypoint.DEFAULT_COLOR);
    }

    /**
     * Adds a temporary waypoint labelled {@code label}; {@code senderName} is the player it came
     * from in chat (empty when none), which blocking that player and finding it again match on.
     */
    public WaypointGroup addTempWaypoint(int x, int y, int z, String label, String senderName,
                                         TempMode tempMode, long expiresAtMillis, int color) {
        String source = sanitizeTempSourceName(label);
        WaypointGroup target = getOrCreateTempGroup();
        TempMode mode = TempMode.temporaryOrDefault(tempMode);
        long expiresAt = mode == TempMode.TIME ? Math.max(0L, expiresAtMillis) : 0L;
        Waypoint waypoint = Waypoint.at(x, y, z)
                .withColor(color & 0xFFFFFF)
                .withName(source)
                .withTemp(mode, expiresAt)
                .withSender(normalizeSenderName(senderName));
        target.add(waypoint);
        fireTransientDataChanged();
        return target;
    }

    public void focusTempWaypoint(WaypointGroup group, int waypointIndex) {
        if (group == null || !group.temp()) return;
        if (waypointIndex < 0 || waypointIndex >= group.size()) return;
        if (!group.get(waypointIndex).isTemp()) return;

        clearTempWaypointFocus();
        focusedTempGroupId = group.id();
        group.focusNewWaypoint(waypointIndex);
        group.focusOnlyVisibleIndex(waypointIndex);
        cachedActive = null;
    }

    public boolean tempWaypointFocusActive() {
        if (currentZone == null) return false;
        return focusedTempGroupForZone(currentZone.id()) != null;
    }

    public void clearTempWaypointFocus() {
        if (focusedTempGroupId == null) return;

        WaypointGroup group = byId.get(focusedTempGroupId);
        if (group != null) group.clearFocusedVisibleIndex();
        focusedTempGroupId = null;
        cachedActive = null;
    }

    /**
     * Empties the temporary routes this manager keeps per zone. A temporary route somebody else
     * added (an API overlay) belongs to whoever holds its handle, and stays until they remove it.
     */
    public int clearTemporaryWaypoints() {
        clearTempWaypointFocus();

        int removed = 0;
        for (WaypointGroup group : byId.values()) {
            if (isTempBucket(group)) removed += group.removeAllTemp();
        }
        if (removed > 0) fireTransientDataChanged();
        return removed;
    }

    public TempWaypointSelection findTempWaypoint(int x, int y, int z, String senderName) {
        String wantedSender = normalizeSenderName(senderName);
        String zoneId = currentZone == null ? Zone.UNKNOWN.id() : currentZone.id();
        TempWaypointSelection fallback = null;
        for (WaypointGroup group : byId.values()) {
            if (!group.temp() || !zoneId.equals(group.zoneId())) continue;
            for (int i = 0; i < group.size(); i++) {
                Waypoint waypoint = group.get(i);
                if (!waypoint.isTemp()
                        || waypoint.x() != x
                        || waypoint.y() != y
                        || waypoint.z() != z) {
                    continue;
                }
                TempWaypointSelection selection = new TempWaypointSelection(group, i);
                if (fallback == null) fallback = selection;
                if (!wantedSender.isEmpty()
                        && wantedSender.equalsIgnoreCase(waypoint.sender())) {
                    return selection;
                }
            }
        }
        return fallback;
    }

    public int removeTempWaypointsFromSender(String senderName) {
        String wantedSender = normalizeSenderName(senderName);
        if (wantedSender.isEmpty()) return 0;

        clearTempWaypointFocus();
        int removed = 0;
        for (WaypointGroup group : byId.values()) {
            if (!group.temp()) continue;
            for (int i = group.size() - 1; i >= 0; i--) {
                if (wantedSender.equalsIgnoreCase(group.get(i).sender())) {
                    group.remove(i);
                    removed++;
                }
            }
        }
        if (removed > 0) fireTransientDataChanged();
        return removed;
    }

    private static String sanitizeTempSourceName(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        StringBuilder out = new StringBuilder(Math.min(trimmed.length(), 128));
        for (int i = 0; i < trimmed.length() && out.length() < 128; i++) {
            char c = trimmed.charAt(i);
            if ((c == '\u00A7' && i + 1 < trimmed.length()) || !Character.isISOControl(c)) {
                out.append(c);
            }
        }
        int len = out.length();
        if (len > 0 && out.charAt(len - 1) == '\u00A7') out.setLength(len - 1);
        return out.toString().trim();
    }

    private static String normalizeSenderName(String senderName) {
        return senderName == null ? "" : senderName.trim();
    }

    public List<WaypointGroup> groupsForZone(String zoneId) {
        String canonicalZoneId = Zone.canonicalId(Objects.requireNonNull(zoneId, "zoneId"));
        List<WaypointGroup> out = new ArrayList<>();
        for (WaypointGroup g : byId.values()) {
            if (canonicalZoneId.equals(g.zoneId())) out.add(g);
        }
        return out;
    }

    public List<String> knownZoneIds() {
        Set<String> out = new LinkedHashSet<>();
        for (WaypointGroup g : byId.values()) {
            out.add(g.zoneId());
        }
        return List.copyOf(out);
    }

    public WaypointGroup get(String id) {
        return byId.get(id);
    }

    public void add(WaypointGroup group) {
        WaypointGroup previous = byId.put(group.id(), group);
        membershipChanged = true;
        fireDataChanged(isPersistent(previous) || isPersistent(group));
    }

    public void addAll(Collection<WaypointGroup> groups) {
        if (groups.isEmpty()) return;
        boolean persistent = false;
        for (WaypointGroup group : groups) {
            WaypointGroup previous = byId.put(group.id(), group);
            persistent |= isPersistent(previous) || isPersistent(group);
        }
        membershipChanged = true;
        fireDataChanged(persistent);
    }

    public void replaceGroupsAtomically(
            Collection<String> removeIds, Collection<WaypointGroup> replacements) {
        replaceGroupsAtomically(removeIds, replacements, Map.of());
    }

    public void replaceGroupsAtomically(
            Collection<String> removeIds, Collection<WaypointGroup> replacements,
            Map<String, String> replacementFolderIds) {
        replaceGroupsAtomically(
                removeIds, replacements, replacementFolderIds, Map.of());
    }

    public void replaceGroupsAtomically(
            Collection<String> removeIds, Collection<WaypointGroup> replacements,
            Map<String, String> replacementFolderIds,
            Map<String, String> replacementIdByRemovedId) {
        Objects.requireNonNull(removeIds, "removeIds");
        Objects.requireNonNull(replacements, "replacements");
        Objects.requireNonNull(replacementFolderIds, "replacementFolderIds");
        Objects.requireNonNull(replacementIdByRemovedId, "replacementIdByRemovedId");

        Set<String> removals = new LinkedHashSet<>();
        for (String id : removeIds) removals.add(Objects.requireNonNull(id, "removeId"));

        List<WaypointGroup> additions = List.copyOf(replacements);
        Set<String> additionIds = new LinkedHashSet<>();
        Map<String, WaypointGroup> additionsById = new LinkedHashMap<>();
        for (WaypointGroup group : additions) {
            Objects.requireNonNull(group, "replacement");
            if (!additionIds.add(group.id())) {
                throw new IllegalArgumentException("Duplicate replacement group ID " + group.id());
            }
            additionsById.put(group.id(), group);
            if (byId.containsKey(group.id()) && !removals.contains(group.id())) {
                throw new IllegalArgumentException(
                        "Replacement group ID already exists " + group.id());
            }
        }
        Map<String, String> folderTransfers = Map.copyOf(replacementFolderIds);
        for (Map.Entry<String, String> transfer : folderTransfers.entrySet()) {
            String groupId = Objects.requireNonNull(transfer.getKey(), "replacementGroupId");
            String folderId = Objects.requireNonNull(transfer.getValue(), "replacementFolderId");
            WaypointGroup group = additionsById.get(groupId);
            if (group == null) {
                throw new IllegalArgumentException(
                        "Folder transfer does not name a replacement group " + groupId);
            }
            RouteFolder folder = foldersById.get(folderId);
            if (folder == null) {
                throw new IllegalArgumentException("Unknown route folder " + folderId);
            }
            validateFolderMember(folder, group, groupId);
        }
        Map<String, String> replacementAnchors = Map.copyOf(replacementIdByRemovedId);
        Set<String> anchoredReplacementIds = new LinkedHashSet<>();
        for (Map.Entry<String, String> anchor : replacementAnchors.entrySet()) {
            String removedId = Objects.requireNonNull(anchor.getKey(), "removedGroupId");
            String replacementId = Objects.requireNonNull(
                    anchor.getValue(), "anchoredReplacementId");
            if (!removals.contains(removedId) || !byId.containsKey(removedId)) {
                throw new IllegalArgumentException(
                        "Replacement anchor does not name a live removed group " + removedId);
            }
            if (!additionIds.contains(replacementId)) {
                throw new IllegalArgumentException(
                        "Replacement anchor does not name a replacement group " + replacementId);
            }
            if (!anchoredReplacementIds.add(replacementId)) {
                throw new IllegalArgumentException(
                        "Replacement group has more than one list anchor " + replacementId);
            }
        }

        boolean changed = !additions.isEmpty();
        boolean persistent = false;
        for (String id : removals) {
            WaypointGroup current = byId.get(id);
            if (current == null) continue;
            changed = true;
            persistent |= isPersistent(current);
        }
        for (WaypointGroup group : additions) persistent |= isPersistent(group);
        if (!changed) return;

        // A catalog update replaces the stored object but keeps the user's local route reference.
        for (Map.Entry<String, String> anchor : replacementAnchors.entrySet()) {
            WaypointGroup previous = byId.get(anchor.getKey());
            WaypointGroup replacement = additionsById.get(anchor.getValue());
            if (isPersistent(previous) && isPersistent(replacement) && previous.routeNumberMatchesZone()
                    && previous.zoneId().equals(replacement.zoneId())) {
                replacement.setRouteNumber(previous.routeNumber());
            }
        }
        for (String id : removals) folderIdByGroupId.remove(id);
        if (replacementAnchors.isEmpty()) {
            for (String id : removals) byId.remove(id);
            for (WaypointGroup group : additions) byId.put(group.id(), group);
        } else {
            Map<String, WaypointGroup> nextGroups = new LinkedHashMap<>();
            for (WaypointGroup current : byId.values()) {
                if (!removals.contains(current.id())) {
                    nextGroups.put(current.id(), current);
                    continue;
                }
                String replacementId = replacementAnchors.get(current.id());
                if (replacementId != null) {
                    nextGroups.put(replacementId, additionsById.get(replacementId));
                }
            }
            for (WaypointGroup group : additions) {
                nextGroups.putIfAbsent(group.id(), group);
            }
            byId.clear();
            byId.putAll(nextGroups);
        }
        folderIdByGroupId.putAll(folderTransfers);
        membershipChanged = true;
        fireDataChanged(persistent);
    }

    public void replaceAll(Collection<WaypointGroup> groups) {
        replaceAll(groups, List.of(), Map.of());
    }

    public void replaceAll(Collection<WaypointGroup> groups, Collection<RouteFolder> folders,
                           Map<String, String> folderMemberships) {
        Objects.requireNonNull(groups, "groups");
        Objects.requireNonNull(folders, "folders");
        Objects.requireNonNull(folderMemberships, "folderMemberships");
        boolean persistent = false;
        for (WaypointGroup group : byId.values()) persistent |= isPersistent(group);
        for (RouteFolder folder : foldersById.values()) persistent |= isPersistent(folder);
        // Everything is checked against the incoming data first, so a rejected call changes nothing.
        Map<String, WaypointGroup> nextGroups = new LinkedHashMap<>();
        for (WaypointGroup group : groups) {
            nextGroups.put(group.id(), group);
            persistent |= isPersistent(group);
        }
        Map<String, RouteFolder> nextFolders = new LinkedHashMap<>();
        for (RouteFolder folder : folders) {
            if (nextFolders.putIfAbsent(folder.id(), folder) != null) {
                throw new IllegalArgumentException("Duplicate route folder ID " + folder.id());
            }
            persistent |= isPersistent(folder);
        }
        Map<String, String> nextMemberships = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : folderMemberships.entrySet()) {
            RouteFolder folder = nextFolders.get(entry.getValue());
            if (folder == null) throw new IllegalArgumentException("Unknown route folder " + entry.getValue());
            String groupId = Objects.requireNonNull(entry.getKey(), "groupId");
            validateFolderMember(folder, nextGroups.get(groupId), groupId);
            nextMemberships.put(groupId, entry.getValue());
        }
        byId.clear();
        byId.putAll(nextGroups);
        foldersById.clear();
        foldersById.putAll(nextFolders);
        folderIdByGroupId.clear();
        folderIdByGroupId.putAll(nextMemberships);
        membershipChanged = true;
        fireDataChanged(persistent);
    }

    public void remove(String id) {
        WaypointGroup removed = byId.remove(id);
        folderIdByGroupId.remove(id);
        if (removed == null) return;
        membershipChanged = true;
        fireDataChanged(isPersistent(removed));
    }

    public void removeAll(Collection<String> ids) {
        boolean changed = false;
        boolean persistent = false;
        for (String id : ids) {
            WaypointGroup removed = byId.remove(id);
            if (removed == null) continue;
            folderIdByGroupId.remove(id);
            changed = true;
            persistent |= isPersistent(removed);
        }
        if (!changed) return;
        membershipChanged = true;
        fireDataChanged(persistent);
    }

    public void clear() {
        boolean persistent = false;
        for (WaypointGroup group : byId.values()) persistent |= isPersistent(group);
        for (RouteFolder folder : foldersById.values()) persistent |= isPersistent(folder);
        byId.clear();
        foldersById.clear();
        folderIdByGroupId.clear();
        membershipChanged = true;
        fireDataChanged(persistent);
    }

    public void fireDataChanged() {
        fireDataChanged(true);
    }

    public void fireDataChangedFor(WaypointGroup group) {
        fireDataChanged(isPersistent(group));
    }

    public void fireDataChangedFor(Collection<? extends WaypointGroup> groups) {
        Objects.requireNonNull(groups, "groups");
        boolean persistent = false;
        for (WaypointGroup group : groups) persistent |= isPersistent(group);
        fireDataChanged(persistent);
    }

    public void fireTransientDataChanged() {
        fireDataChanged(false);
    }

    private void fireDataChanged(boolean persistent) {
        long structure = structureVersions();
        if (membershipChanged || structure != checkedStructureVersions) {
            if (assignRouteNumbers()) persistent = true;
            reconcileFolderMemberships();
            membershipChanged = false;
            checkedStructureVersions = structureVersions();
        }
        forgetStaleReferences();
        cachedActive = null;
        for (Runnable l : List.copyOf(dataListeners)) l.run();
        if (persistent) {
            for (Runnable l : List.copyOf(persistentDataListeners)) l.run();
        }
    }

    /** Sum of every group's structure version, and settles colours an append left for later. */
    private long structureVersions() {
        long sum = 0;
        for (WaypointGroup group : byId.values()) {
            group.settleColors();
            sum += group.structureVersion();
        }
        return sum;
    }

    /** Drops focus, recording and last-edited references to routes that are gone or no longer eligible. */
    private void forgetStaleReferences() {
        // A route edited alone that was deleted or replaced would otherwise hide every other route.
        if (isolatedEditingGroupId != null && !byId.containsKey(isolatedEditingGroupId)) {
            isolatedEditingGroupId = null;
        }
        if (focusedAuthoringGroupId != null && focusedAuthoringGroup() == null) focusedAuthoringGroupId = null;
        if (recordingTargetGroupId != null && recordingTarget() == null) recordingTargetGroupId = null;
        lastEditedGroupIdByZone.entrySet().removeIf(
                entry -> !isLiveEditedRoute(byId.get(entry.getValue()), entry.getKey()));
        if (focusedTempGroupId != null && !isFocusableTempGroup(byId.get(focusedTempGroupId))) {
            clearTempWaypointFocus();
        }
    }

    /** Gives saved routes without a number, or with one already taken in their zone, the next free number. */
    private boolean assignRouteNumbers() {
        Map<String, Set<Integer>> used = new HashMap<>();
        List<WaypointGroup> unnumbered = new ArrayList<>();
        for (WaypointGroup group : byId.values()) {
            if (!isPersistent(group)) continue;
            int number = group.routeNumber();
            if (!group.routeNumberMatchesZone()
                    || !used.computeIfAbsent(group.zoneId(), zone -> new HashSet<>()).add(number)) {
                unnumbered.add(group);
            } else {
                routeNumberHighWatermarks.merge(group.zoneId(), number, Math::max);
            }
        }
        for (WaypointGroup group : unnumbered) {
            int next = routeNumberHighWatermarks.getOrDefault(group.zoneId(), 0) + 1;
            if (next > RouteIds.MAX_ROUTE_NUMBER) {
                Set<Integer> taken = used.computeIfAbsent(group.zoneId(), zone -> new HashSet<>());
                next = 1;
                while (taken.contains(next)) next++;
            } else {
                routeNumberHighWatermarks.put(group.zoneId(), next);
            }
            used.computeIfAbsent(group.zoneId(), zone -> new HashSet<>()).add(next);
            group.setRouteNumber(next);
        }
        return !unnumbered.isEmpty();
    }

    /** The saved route an ID names. An ID without a zone ({@code @1}) means the zone the player is in. */
    public WaypointGroup findRoute(RouteIds.Reference reference) {
        return RouteIds.find(byId.values(), resolveReference(reference));
    }

    /** Fills in the current zone for an ID that left its zone out. */
    public RouteIds.Reference resolveReference(RouteIds.Reference reference) {
        if (reference == null || !reference.currentZone()) return reference;
        Zone zone = currentZone();
        return zone == null ? reference : reference.inZone(zone.id());
    }

    public RouteIds.Miss explainMissingRoute(RouteIds.Reference reference) {
        return RouteIds.explainMiss(byId.values(), resolveReference(reference));
    }

    public Map<String, Integer> routeNumberHighWatermarks() {
        return Collections.unmodifiableMap(routeNumberHighWatermarks);
    }

    public void restoreRouteNumberHighWatermarks(Map<String, Integer> saved) {
        saved.forEach((zone, number) -> {
            if (number < 0) throw new IllegalArgumentException("Negative route number for " + zone);
            if (number > RouteIds.MAX_ROUTE_NUMBER) return;
            routeNumberHighWatermarks.merge(Zone.canonicalId(zone), number, Math::max);
        });
    }

    private void reconcileFolderMemberships() {
        folderIdByGroupId.entrySet().removeIf(entry -> {
            RouteFolder folder = foldersById.get(entry.getValue());
            WaypointGroup group = byId.get(entry.getKey());
            return folder == null || !isFolderEligible(group, folder)
                    || !folder.zoneId().equals(group.zoneId());
        });
    }

    private static boolean isPersistent(WaypointGroup group) {
        return group != null && !group.temp() && !group.runtimeOnly();
    }

    private static boolean isPersistent(RouteFolder folder) {
        return folder != null && !folder.runtimeOnly();
    }

    private WaypointGroup focusedTempGroupForZone(String zoneId) {
        WaypointGroup group = focusedTempGroupId == null ? null : byId.get(focusedTempGroupId);
        return isFocusableTempGroup(group) && zoneId.equals(group.zoneId()) ? group : null;
    }

    private static boolean isFocusableTempGroup(WaypointGroup group) {
        if (group == null || !group.temp() || !group.enabled()) return false;
        int index = group.focusedVisibleIndex();
        return index >= 0 && index < group.size() && group.get(index).isTemp();
    }

    public void addZoneListener(Consumer<Zone> listener) { zoneListeners.add(listener); }
    public void removeZoneListener(Consumer<Zone> listener) { zoneListeners.remove(listener); }
    public void addDungeonRoomListener(Consumer<Zone> listener) { dungeonRoomListeners.add(listener); }
    public void removeDungeonRoomListener(Consumer<Zone> listener) { dungeonRoomListeners.remove(listener); }

    public void addDataListener(Runnable listener)        { dataListeners.add(listener); }
    public void removeDataListener(Runnable listener)     { dataListeners.remove(listener); }
    public void addPersistentDataListener(Runnable listener) { persistentDataListeners.add(listener); }

    public record TempWaypointSelection(WaypointGroup group, int index) {}

}
