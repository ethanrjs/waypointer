package com.babbur.waypointer.crystal;

import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteFolder;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

public final class CrystalHollowsProjection {

    private static final int WAYPOINT_FLAGS =
            Waypoint.FLAG_THROUGH_WALL | Waypoint.FLAG_LOCKED_COLOR;

    private record InstanceVisibility(
            CrystalHollowsStructure structure, CrystalHollowsPosition position, boolean enabled) {}

    private final ActiveGroupManager manager;
    private final WaypointerConfig config;
    private final Map<String, Boolean> enabledByGroupId = new HashMap<>();
    // A removed instance that is seen again later takes the lowest free number, which may be
    // another instance's old one: its visibility is remembered by place instead.
    private final List<InstanceVisibility> enabledByInstance = new ArrayList<>();
    private final List<StructureSighting> arrivals = new ArrayList<>();
    private final CrystalHollowsInstanceNumbers numbering = new CrystalHollowsInstanceNumbers();
    private Map<String, StructureSighting> sightingsByReference = Map.of();
    private List<CrystalHollowsStructureFolder.PlannedGroup> builtPlans = List.of();
    private List<StructureSighting> builtArrivals = List.of();
    private List<WaypointGroup> builtGroups = List.of();
    private Language builtLanguage;
    private CrystalHollowsLobbyState arrivalLobby;

    public CrystalHollowsProjection(ActiveGroupManager manager, WaypointerConfig config) {
        this.manager = manager;
        this.config = config;
    }

    public boolean ensureFolder() {
        if (config.crystalHollowsHideStructuresFolder()) return false;
        if (manager.folder(CrystalHollowsStructureFolder.FOLDER_ID) != null) return false;
        manager.addFolder(new RouteFolder(
                CrystalHollowsStructureFolder.FOLDER_ID,
                Component.translatable("waypointer.crystal.folder.structures").getString(),
                CrystalHollowsStructureFolder.ZONE_ID,
                false,
                CrystalHollowsStructureFolder.FOLDER_COLOR,
                true), List.of());
        return true;
    }

    public void rebuild(CrystalHollowsLobbyState lobby) {
        arrivalSession(lobby);
        if (config.crystalHollowsHideStructuresFolder()) {
            clear();
            sightingsByReference = Map.of();
            enabledByGroupId.clear();
            enabledByInstance.clear();
            return;
        }
        boolean structureWaypoints = config.crystalHollowsStructureWaypoints();
        List<StructureSighting> sightings = structureWaypoints && lobby != null
                ? lobby.sightings().stream()
                        .filter(sighting -> CrystalHollowsDetectionPolicy.allows(config::crystalHollowsDetectionEnabled, sighting))
                        .toList()
                : List.of();
        List<CrystalHollowsStructureFolder.PlannedGroup> plans = CrystalHollowsStructureFolder.plan(
                sightings, structureWaypoints && config.crystalHollowsShowRoughMarkers(),
                config.crystalHollowsNucleusWaypoints(), numbering);
        rememberReferences(sightings, plans);
        if (unchanged(plans)) return;
        rememberVisibility();
        ensureFolder();
        List<String> removals = generatedGroupIds();
        forgetMarks(removals);
        List<WaypointGroup> replacements = new ArrayList<>(plans.size());
        Map<String, String> folders = new LinkedHashMap<>();
        for (CrystalHollowsStructureFolder.PlannedGroup plan : plans) {
            WaypointGroup group = toGroup(plan);
            replacements.add(group);
            folders.put(group.id(), CrystalHollowsStructureFolder.FOLDER_ID);
        }
        manager.replaceGroupsAtomically(removals, replacements, folders);
        builtPlans = plans;
        builtArrivals = List.copyOf(arrivals);
        builtGroups = List.copyOf(replacements);
        builtLanguage = Language.getInstance();
    }

    /** True when the last build drew these plans and its groups are all still in place. */
    private boolean unchanged(List<CrystalHollowsStructureFolder.PlannedGroup> plans) {
        if (!plans.equals(builtPlans) || !arrivals.equals(builtArrivals)
                || builtLanguage != Language.getInstance()
                || manager.folder(CrystalHollowsStructureFolder.FOLDER_ID) == null) return false;
        for (WaypointGroup group : builtGroups) {
            if (manager.get(group.id()) != group) return false;
        }
        return generatedGroupIds().size() == builtGroups.size();
    }

    /** The sighting behind a generated group's structure reference, as of the last rebuild. */
    StructureSighting sightingForReference(String reference) {
        return reference == null ? null : sightingsByReference.get(reference);
    }

    private void rememberReferences(List<StructureSighting> sightings,
                                    List<CrystalHollowsStructureFolder.PlannedGroup> plans) {
        Map<String, StructureSighting> byReference = new HashMap<>();
        int next = 0;
        for (CrystalHollowsStructureFolder.PlannedGroup plan : plans) {
            if (plan.nucleus()) continue;
            while (next < sightings.size() && !sameSighting(sightings.get(next), plan)) next++;
            if (next == sightings.size()) break;
            byReference.put(CrystalHollowsStructureFolder.referenceForGroup(plan.id()), sightings.get(next++));
        }
        sightingsByReference = Map.copyOf(byReference);
    }

    private static boolean sameSighting(StructureSighting sighting,
                                        CrystalHollowsStructureFolder.PlannedGroup plan) {
        return sighting.structure().id().equals(plan.structureId())
                && sighting.position().equals(plan.waypoints().getFirst().position());
    }

    public void clear() {
        forgetBuild();
        rememberVisibility();
        List<String> generated = generatedGroupIds();
        forgetMarks(generated);
        if (!generated.isEmpty()) manager.replaceGroupsAtomically(generated, List.of());
        deleteRuntimeFolder();
    }

    public void endSession() {
        clear();
        arrivalSession(null);
        numbering.clear();
        sightingsByReference = Map.of();
        enabledByGroupId.clear();
        enabledByInstance.clear();
        if (config.crystalHollowsHideStructuresFolder()) {
            config.setCrystalHollowsHideStructuresFolder(false);
        }
    }

    public boolean ownsGroup(String groupId) {
        return groupId != null && groupId.startsWith(CrystalHollowsStructureFolder.GROUP_PREFIX);
    }

    public static String structureReferenceForGroup(String groupId) {
        return CrystalHollowsStructureFolder.referenceForGroup(groupId);
    }

    public static String structureIdForGroup(WaypointGroup group) {
        if (group == null || !group.runtimeOnly()) return null;
        String reference = structureReferenceForGroup(group.id());
        return reference == null ? null : reference.split(":", 2)[0];
    }

    public static void refreshStyles(ActiveGroupManager manager, WaypointerConfig config) {
        if (manager == null) return;
        boolean changed = false;
        for (WaypointGroup group : manager.allGroups()) {
            String structureId = structureIdForGroup(group);
            if (structureId == null) continue;
            var style = config.crystalHollowsStyle(structureId);
            if (!style.equals(group.styleOverride())) {
                group.setStyleOverride(style);
                changed = true;
            }
        }
        if (changed) manager.fireDataChanged();
    }

    private WaypointGroup toGroup(CrystalHollowsStructureFolder.PlannedGroup plan) {
        String localizedName = localizedGroupName(plan).getString();
        WaypointGroup group = new WaypointGroup(
                plan.id(), localizedName, CrystalHollowsStructureFolder.ZONE_ID);
        group.setRuntimeOnly(true);
        group.setStyleOverride(config.crystalHollowsStyle(plan.structureId()));
        group.setRouteKind(WaypointGroup.RouteKind.REGULAR);
        group.setLoadMode(WaypointGroup.LoadMode.STATIC);
        group.setEnabled(rememberedEnabled(plan));
        List<Waypoint> waypoints = new ArrayList<>(plan.waypoints().size());
        for (int index = 0; index < plan.waypoints().size(); index++) {
            CrystalHollowsStructureFolder.PlannedWaypoint planned = plan.waypoints().get(index);
            CrystalHollowsPosition position = planned.position();
            Waypoint waypoint = Waypoint.at(position.x(), position.y(), position.z());
            if (plan.nucleus() && index == 0) {
                waypoint = waypoint.withPreciseSixteenths(
                        Waypoint.snapToPreciseSixteenths(CrystalHollowsGeometry.NUCLEUS_CENTRE_X),
                        Waypoint.snapToPreciseSixteenths(CrystalHollowsGeometry.NUCLEUS_CENTRE_Y),
                        Waypoint.snapToPreciseSixteenths(CrystalHollowsGeometry.NUCLEUS_CENTRE_Z));
            }
            waypoint = waypoint
                    .withName(localizedWaypointName(plan, index, localizedName))
                    .withColor(planned.color())
                    .withFlags(WAYPOINT_FLAGS);
            waypoints.add(waypoint);
        }
        group.addAll(waypoints);
        group.setGradientMode(WaypointGroup.GradientMode.MANUAL);
        for (int index = 0; index < group.size(); index++) {
            CrystalHollowsPosition position = plan.waypoints().get(index).position();
            for (StructureSighting arrival : arrivals) {
                if (arrival.structure().id().equals(plan.structureId())
                        && CrystalHollowsDetectionPolicy.sameInstance(
                                arrival.structure(), arrival.position(), position)) {
                    CompassMarkerState.markArrived(group.get(index));
                    break;
                }
            }
        }
        return group;
    }

    boolean markArrived(CrystalHollowsLobbyState lobby, StructureSighting sighting) {
        arrivalSession(lobby);
        for (StructureSighting arrival : arrivals) {
            if (arrival.structure() == sighting.structure()
                    && CrystalHollowsDetectionPolicy.sameInstance(
                            arrival.structure(), arrival.position(), sighting.position())) return false;
        }
        arrivals.add(sighting);
        return true;
    }

    private void forgetMarks(List<String> groupIds) {
        for (String id : groupIds) {
            WaypointGroup group = manager.get(id);
            if (group != null) group.waypoints().forEach(CompassMarkerState::forget);
        }
    }

    private void forgetBuild() {
        builtPlans = List.of();
        builtArrivals = List.of();
        builtGroups = List.of();
        builtLanguage = null;
    }

    private void arrivalSession(CrystalHollowsLobbyState lobby) {
        if (arrivalLobby == lobby) return;
        arrivalLobby = lobby;
        arrivals.clear();
    }

    private static Component localizedGroupName(
            CrystalHollowsStructureFolder.PlannedGroup plan) {
        Component base;
        if (CrystalHollowsStructure.WISHING_TARGET.id().equals(plan.structureId())) {
            MutableComponent candidates = Component.empty();
            if (plan.candidates().isEmpty()) {
                candidates.append(Component.translatable("waypointer.crystal.compass.unknown"));
            } else {
                boolean first = true;
                for (CrystalHollowsStructure candidate : plan.candidates()) {
                    if (!first) candidates.append(Component.literal(" / "));
                    candidates.append(structureName(candidate));
                    first = false;
                }
            }
            base = Component.translatable("waypointer.crystal.label.compass_target", candidates);
        } else {
            CrystalHollowsStructure structure = structureById(plan.structureId());
            base = structure == null ? Component.literal(plan.structureId()) : structureName(structure);
            if (plan.approximate()) {
                base = Component.translatable("waypointer.crystal.label.approximate", base);
            }
        }
        return plan.instance() > 1
                ? Component.translatable("waypointer.crystal.label.instance", base, plan.instance())
                : base;
    }

    private static String localizedWaypointName(
            CrystalHollowsStructureFolder.PlannedGroup plan, int index, String groupName) {
        if (!plan.nucleus() || index == 0) return groupName;
        String entranceId = CrystalHollowsGeometry.NUCLEUS_ENTRANCES.get(index - 1).id();
        return Component.translatable(
                "waypointer.crystal.nucleus_entrance." + entranceId).getString();
    }

    private static CrystalHollowsStructure structureById(String id) {
        for (CrystalHollowsStructure structure : CrystalHollowsStructure.values()) {
            if (structure.id().equals(id)) return structure;
        }
        return null;
    }

    private static Component structureName(CrystalHollowsStructure structure) {
        return Component.translatable("waypointer.crystal.structure." + structure.id());
    }

    private void rememberVisibility() {
        List<InstanceVisibility> instances = new ArrayList<>();
        for (String groupId : generatedGroupIds()) {
            WaypointGroup group = manager.get(groupId);
            if (group == null) continue;
            CrystalHollowsStructure structure = structureById(structureIdForGroup(group));
            if (structure != null && structure.multiInstance() && group.size() > 0) {
                Waypoint waypoint = group.get(0);
                instances.add(new InstanceVisibility(structure, new CrystalHollowsPosition(
                        waypoint.x(), waypoint.y(), waypoint.z()), group.enabled()));
            } else {
                enabledByGroupId.put(groupId, group.enabled());
            }
        }
        for (InstanceVisibility instance : instances) {
            enabledByInstance.removeIf(remembered -> sameInstance(remembered, instance.structure(),
                    instance.position()));
        }
        enabledByInstance.addAll(instances);
    }

    private boolean rememberedEnabled(CrystalHollowsStructureFolder.PlannedGroup plan) {
        CrystalHollowsStructure structure = structureById(plan.structureId());
        if (structure == null || !structure.multiInstance() || plan.waypoints().isEmpty()) {
            return enabledByGroupId.getOrDefault(plan.id(), true);
        }
        CrystalHollowsPosition position = plan.waypoints().getFirst().position();
        InstanceVisibility nearest = null;
        for (InstanceVisibility remembered : enabledByInstance) {
            if (!sameInstance(remembered, structure, position)) continue;
            if (nearest == null || remembered.position().distanceSquared(position)
                    < nearest.position().distanceSquared(position)) {
                nearest = remembered;
            }
        }
        return nearest == null || nearest.enabled();
    }

    private static boolean sameInstance(InstanceVisibility remembered,
                                        CrystalHollowsStructure structure,
                                        CrystalHollowsPosition position) {
        return remembered.structure() == structure
                && remembered.position().distanceSquared(position)
                        <= CrystalHollowsDetectionPolicy.INSTANCE_DISTANCE_SQUARED;
    }

    private List<String> generatedGroupIds() {
        List<String> ids = new ArrayList<>();
        for (WaypointGroup group : manager.allGroups()) {
            if (group.runtimeOnly() && ownsGroup(group.id())) ids.add(group.id());
        }
        return List.copyOf(ids);
    }

    private void deleteRuntimeFolder() {
        RouteFolder folder = manager.folder(CrystalHollowsStructureFolder.FOLDER_ID);
        if (folder != null && folder.runtimeOnly()) {
            manager.deleteFolder(folder.id());
        }
    }
}
