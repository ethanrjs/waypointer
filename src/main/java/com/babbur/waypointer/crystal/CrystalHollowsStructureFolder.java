package com.babbur.waypointer.crystal;

import java.util.ArrayList;
import java.util.List;

/**
 * Plans the generated "Structures" folder: one group per sighting plus the optional nucleus
 * group. Plans carry ids and positions only; the client names them in the player's language.
 */
public final class CrystalHollowsStructureFolder {

    public static final String FOLDER_ID = "crystal_hollows:structures";
    public static final String GROUP_PREFIX = "crystal_hollows:structure:";
    public static final String ZONE_ID = "crystal_hollows";
    public static final int FOLDER_COLOR = 0x55FFFF;
    private static final String NUCLEUS_GROUP_SUFFIX = "nucleus";

    public record PlannedWaypoint(CrystalHollowsPosition position, int color) {}
    public record PlannedGroup(String id, String structureId,
                               List<PlannedWaypoint> waypoints, int instance,
                               boolean approximate,
                               List<CrystalHollowsStructure> candidates,
                               boolean nucleus) {
        public PlannedGroup {
            waypoints = List.copyOf(waypoints);
            candidates = List.copyOf(candidates);
        }
    }

    private CrystalHollowsStructureFolder() {}

    /** Plans with instances numbered by their order in {@code sightings}. */
    public static List<PlannedGroup> plan(List<StructureSighting> sightings,
                                          boolean showRough, boolean includeNucleus) {
        return plan(sightings, showRough, includeNucleus, new CrystalHollowsInstanceNumbers());
    }

    /** Plans with instance numbers that stay with their instance across calls. */
    public static List<PlannedGroup> plan(List<StructureSighting> sightings,
                                          boolean showRough, boolean includeNucleus,
                                          CrystalHollowsInstanceNumbers numbering) {
        int[] instances = numbering.assign(sightings);
        List<PlannedGroup> groups = new ArrayList<>();
        for (int index = 0; index < sightings.size(); index++) {
            StructureSighting sighting = sightings.get(index);
            if (!showRough && sighting.approximate()) continue;
            CrystalHollowsStructure structure = sighting.structure();
            int instance = instances[index];
            groups.add(new PlannedGroup(groupId(structure, instance), structure.id(),
                    List.of(new PlannedWaypoint(sighting.position(), structure.rgb())),
                    instance, sighting.approximate(), sighting.candidates(), false));
        }
        if (includeNucleus) groups.add(nucleusGroup());
        return List.copyOf(groups);
    }

    /** The group id of one instance; {@link #referenceForGroup} reads it back. */
    public static String groupId(CrystalHollowsStructure structure, int instance) {
        return GROUP_PREFIX + new CrystalHollowsSightingSelector.Selection(structure, instance).reference();
    }

    /** The structure reference ("fairy_grotto:2") a generated group stands for, or null. */
    public static String referenceForGroup(String groupId) {
        if (groupId == null || !groupId.startsWith(GROUP_PREFIX)) return null;
        String suffix = groupId.substring(GROUP_PREFIX.length());
        return NUCLEUS_GROUP_SUFFIX.equals(suffix) ? CrystalHollowsStructure.CRYSTAL_NUCLEUS.id() : suffix;
    }

    private static PlannedGroup nucleusGroup() {
        int color = CrystalHollowsStructure.CRYSTAL_NUCLEUS.rgb();
        List<PlannedWaypoint> waypoints = new ArrayList<>();
        waypoints.add(new PlannedWaypoint(CrystalHollowsGeometry.NUCLEUS_CENTRE_BLOCK, color));
        for (CrystalHollowsGeometry.Entrance entrance : CrystalHollowsGeometry.NUCLEUS_ENTRANCES) {
            waypoints.add(new PlannedWaypoint(entrance.position(), color));
        }
        return new PlannedGroup(GROUP_PREFIX + NUCLEUS_GROUP_SUFFIX,
                CrystalHollowsStructure.CRYSTAL_NUCLEUS.id(), waypoints, 1, false, List.of(), true);
    }
}
