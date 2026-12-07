package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogInstallState;
import com.babbur.waypointer.catalog.CatalogRouteSummary;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.crystal.CrystalHollowsStructureZones;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

final class CatalogRecommendation {
    /** Install-state tiers, in list order. */
    enum InstallTier { UPDATE_FIRST, NOT_INSTALLED, INSTALLED_LAST }

    /** How close a route's zone is to where the player is, nearest first. */
    enum Place { HERE, AROUND, NEARBY, ELSEWHERE }

    private CatalogRecommendation() {}

    static List<String> here(Zone current, String structureZoneId) {
        List<String> zones = new ArrayList<>();
        if (structureZoneId != null) zones.add(structureZoneId);
        if (current != null && !Zone.UNKNOWN.equals(current)) {
            String id = Zone.canonicalId(current.id());
            if (!zones.contains(id)) zones.add(id);
            String parent = parent(id);
            if (parent != null && !zones.contains(parent)) zones.add(parent);
        }
        return List.copyOf(zones);
    }

    static String parent(String zoneId) {
        if (zoneId == null) return null;
        if (CrystalHollowsStructureZones.isStructureZone(zoneId)) return "crystal_hollows";
        if (zoneId.startsWith("mineshaft_")) return "dwarven_mines";
        return null;
    }

    static Place place(String routeZoneId, List<String> here) {
        if (here.isEmpty() || routeZoneId == null) return Place.ELSEWHERE;
        String zone = Zone.canonicalId(routeZoneId);
        if (zone.equals(here.getFirst())) return Place.HERE;
        if (here.contains(zone)) return Place.AROUND;
        String parent = parent(zone);
        if (parent != null && here.contains(parent)) return Place.NEARBY;
        return Place.ELSEWHERE;
    }

    static InstallTier installTier(CatalogInstallState.Action action, boolean recommended) {
        if (action == CatalogInstallState.Action.INSTALLED || action == CatalogInstallState.Action.LOCAL_NEWER) {
            return InstallTier.INSTALLED_LAST;
        }
        if (recommended && (action == CatalogInstallState.Action.UPDATE
                || action == CatalogInstallState.Action.REPAIR)) {
            return InstallTier.UPDATE_FIRST;
        }
        return InstallTier.NOT_INSTALLED;
    }

    static double popularity(CatalogRouteSummary route, Instant now) {
        double score = Math.log1p(Math.max(0, route.downloads())) / Math.log(2);
        if (route.publisherVerified()) score += 0.75;
        if (route.hasTag(CatalogRouteSummary.TAG_MINING_CULT)) score += 0.75;
        Instant updated = parse(route.updatedAt());
        if (updated != null && now != null) {
            double days = Math.max(0, Duration.between(updated, now).toHours() / 24.0);
            if (days < 30) score += days <= 7 ? 1.0 : 1.0 * (30 - days) / 23.0;
        }
        return score;
    }

    static List<CatalogRouteSummary> recommended(List<CatalogRouteSummary> routes,
                                                 Function<CatalogRouteSummary, CatalogInstallState.Action> actions,
                                                 List<String> here, boolean byRelevance, Instant now) {
        Comparator<CatalogRouteSummary> order = Comparator.comparing(
                route -> installTier(actions.apply(route), true));
        if (!byRelevance) {
            order = order.thenComparing(route -> place(route.zoneId(), here))
                    .thenComparing(Comparator.comparingDouble(
                            (CatalogRouteSummary route) -> popularity(route, now)).reversed())
                    .thenComparing(route -> route.title().toLowerCase(Locale.ROOT));
        }
        return routes.stream().sorted(order).toList();
    }

    static List<CatalogRouteSummary> installedLast(List<CatalogRouteSummary> sorted,
                                                   Function<CatalogRouteSummary, CatalogInstallState.Action> actions) {
        return sorted.stream().sorted(Comparator.comparing(
                (CatalogRouteSummary route) -> installTier(actions.apply(route), false))).toList();
    }

    private static Instant parse(String timestamp) {
        if (timestamp == null || timestamp.isBlank()) return null;
        try {
            return Instant.parse(timestamp);
        } catch (RuntimeException invalid) {
            return null;
        }
    }
}
