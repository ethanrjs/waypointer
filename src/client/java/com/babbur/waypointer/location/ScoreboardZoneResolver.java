package com.babbur.waypointer.location;

import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.crystal.CrystalHollowsSidebar;

/** Reads a zone from the sidebar's text or the tab list's area name. */
public final class ScoreboardZoneResolver {

    /** Polls the tab list's area must agree for before it stands in for a missing sidebar. */
    static final int PLAYER_LIST_CONFIRM_POLLS = 10;

    private ScoreboardZoneResolver() {}

    static Zone resolveSidebarText(String blob) {
        if (blob == null || blob.isBlank()) return null;
        Zone mineshaftType = Zone.tryResolveMineshaftTypeFromSidebarBlob(blob);
        if (mineshaftType != null) return mineshaftType;
        String area = CrystalHollowsSidebar.areaName(blob);
        if (area == null || area.isBlank()) return null;
        area = area.replaceFirst(",\s*$", "");

        Zone mineshaftArea = Zone.tryResolveDwarvenSubAreaFromSidebarBlob(blob);
        if (mineshaftArea != null) return mineshaftArea;
        Zone catacombsFloor = CatacombsFloorRefiner.tryResolveFromSidebarBlob(blob);
        if (catacombsFloor != null) return catacombsFloor;
        return resolveAreaName(area);
    }

    static Zone resolveKnownAreaName(String area) {
        Zone zone = resolveAreaName(area);
        return zone != null && Zone.knownZones().contains(zone) ? zone : null;
    }

    static Zone resolveAreaName(String area) {
        if (area == null || area.isBlank()) return null;
        String cleaned = area.trim().replaceFirst(",\s*$", "");
        if (cleaned.isBlank()) return null;
        if (CrystalHollowsSidebar.zoneForArea(cleaned) != null
                || CrystalHollowsSidebar.structureForArea(cleaned) != null) {
            return Zone.fromId("crystal_hollows");
        }
        return Zone.resolveFromDisplayName(cleaned);
    }
}
