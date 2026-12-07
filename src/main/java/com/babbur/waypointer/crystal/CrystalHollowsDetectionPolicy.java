package com.babbur.waypointer.crystal;

import java.util.function.Predicate;

public final class CrystalHollowsDetectionPolicy {
    public static final int ARRIVAL_RADIUS = 5;
    /** Two sightings of a multi-instance structure closer than this are the same instance. */
    public static final double INSTANCE_DISTANCE = 60.0;
    public static final double INSTANCE_DISTANCE_SQUARED = INSTANCE_DISTANCE * INSTANCE_DISTANCE;
    /** How far a local sighting may be from a compass solution and still name or confirm it. */
    public static final double TARGET_CONFIRM_DISTANCE = 80.0;
    public static final double TARGET_CONFIRM_DISTANCE_SQUARED =
            TARGET_CONFIRM_DISTANCE * TARGET_CONFIRM_DISTANCE;

    private CrystalHollowsDetectionPolicy() {}

    /** True when two places of one structure are the same instance of it. */
    public static boolean sameInstance(CrystalHollowsStructure structure,
                                       CrystalHollowsPosition first, CrystalHollowsPosition second) {
        return !structure.multiInstance() || first.distanceSquared(second) <= INSTANCE_DISTANCE_SQUARED;
    }

    public static boolean shouldScanEntities(boolean detectionEnabled, int delayTicks) {
        return detectionEnabled && delayTicks <= 0;
    }

    public static boolean contradictsSkyblocker(StructureSighting sighting, String area,
                                                double x, double y, double z) {
        if (sighting.confidence() != SightingConfidence.SHARED_REMOTE
                || !SkyblockerStructureProtocol.SOURCE.equals(sighting.source())
                || sighting.structure().sidebarName() == null) return false;
        CrystalHollowsStructure actual = CrystalHollowsSidebar.structureForArea(area);
        if (actual == sighting.structure()
                || actual == null && CrystalHollowsSidebar.zoneForArea(area) == null) return false;
        double dx = x - sighting.x(), dy = y - sighting.y(), dz = z - sighting.z();
        return dx * dx + dy * dy + dz * dz <= ARRIVAL_RADIUS * ARRIVAL_RADIUS;
    }

    /** {@code detectionEnabled} answers whether automatic detection is on for a structure id. */
    public static boolean allows(Predicate<String> detectionEnabled, StructureSighting sighting) {
        return sighting.confidence() == SightingConfidence.MANUAL
                || sighting.confidence() == SightingConfidence.COMPASS
                || detectionEnabled.test(sighting.structure().id());
    }
}
