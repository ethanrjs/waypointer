package com.babbur.waypointer.catalog;

import com.babbur.waypointer.api.ImportSource;
import com.babbur.waypointer.api.ImportSummary;
import com.babbur.waypointer.codec.WaypointImporter;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.CatalogRouteProvenance;
import com.babbur.waypointer.core.RoutePack;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointStyle;
import com.babbur.waypointer.dungeon.DungeonRoomRouteSync;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

public final class CatalogRouteInstaller {
    private CatalogRouteInstaller() {
    }

    public static PreparedRoute prepare(CatalogRouteDetails details) {
        Objects.requireNonNull(details, "details");
        try {
            return prepareChecked(details);
        } catch (RuntimeException failure) {
            CatalogFailures.attachPayload(failure, details);
            throw failure;
        }
    }

    private static PreparedRoute prepareChecked(CatalogRouteDetails details) {
        CatalogRouteSummary expected = details.summary();
        CatalogProtocol.requireInstallable(expected);

        CatalogProtocol.PayloadManifest manifest = CatalogProtocol.inspectPayload(details.payload());
        WaypointImporter.ImportResult result = WaypointImporter.validatePreparedImport(
                WaypointImporter.Source.WAYPOINTER, manifest.groups(), manifest.label());

        CatalogProtocol.validateSummaryAgainstPayload(expected, manifest);
        return new PreparedRoute(expected, result, manifest.payloadSha256());
    }

    public static List<WaypointGroup> decodeForPreview(CatalogRouteDetails details) {
        return prepare(details).previewGroups();
    }

    public static ImportSummary install(
            ActiveGroupManager manager, String apiRoot, CatalogRouteDetails details) {
        return install(manager, apiRoot, prepare(details));
    }

    public static ImportSummary install(
            ActiveGroupManager manager, String apiRoot, PreparedRoute prepared) {
        Objects.requireNonNull(manager, "manager");
        Objects.requireNonNull(prepared, "prepared");
        String normalizedApiRoot = CatalogRouteProvenance.normalizeApiRoot(apiRoot);

        CatalogInstallState prior = CatalogInstallState.inspect(
                normalizedApiRoot, prepared.summary, manager.allGroups());
        if (!prior.canInstall()) {
            throw new IllegalStateException(
                    "Catalog route cannot replace the installed version: " + prior.action());
        }
        Map<Integer, WaypointGroup> byIndex = priorGroupsByIndex(
                manager, prior.matchingGroupIds(), prepared.summary, prepared.payloadSha256);
        boolean repair = prior.action() == CatalogInstallState.Action.REPAIR;
        // A repair uses the same published slots, even if the player moved a route to another zone.
        Map<Integer, WaypointGroup> priorGroups = repair ? byIndex
                : alignPriorGroups(byIndex, prepared.importResult.groups());
        List<WaypointGroup> groups = new ArrayList<>(prepared.detachedGroups(normalizedApiRoot, priorGroups));
        if (repair) {
            byIndex.forEach((index, local) -> {
                if (!local.isEmpty() && matchesExpectedInstall(
                        local.catalogProvenance(), prepared.summary, prepared.payloadSha256)) {
                    groups.set(index, local);
                }
            });
        }
        Set<String> enabledRooms = groups.stream()
                .filter(group -> group.routeKind() == WaypointGroup.RouteKind.DUNGEON && group.enabled())
                .map(WaypointGroup::zoneId).collect(Collectors.toSet());
        List<WaypointGroup> overlapping = manager.allGroups().stream()
                .filter(group -> group.routeKind() == WaypointGroup.RouteKind.DUNGEON
                        && !group.temp() && !group.runtimeOnly() && group.enabled()
                        && enabledRooms.contains(group.zoneId())
                        && !prior.matchingGroupIds().contains(group.id()))
                .toList();
        DungeonRoomRouteSync.batched(() -> {
            overlapping.forEach(group -> group.setEnabled(false));
            try {
                manager.replaceGroupsAtomically(
                        prior.matchingGroupIds(), groups,
                        transferredFolderMemberships(manager, priorGroups, groups),
                        replacementAnchors(priorGroups, groups));
            } catch (RuntimeException failure) {
                overlapping.forEach(group -> group.setEnabled(true));
                throw failure;
            }
        });

        int waypointCount = groups.stream().mapToInt(WaypointGroup::size).sum();
        return new ImportSummary(
                ImportSource.WAYPOINTER, prepared.importResult.label(), groups.size(),
                waypointCount, groups.stream().map(WaypointGroup::id).toList());
    }

    private static Map<Integer, WaypointGroup> priorGroupsByIndex(
            ActiveGroupManager manager, List<String> matchingGroupIds,
            CatalogRouteSummary expected, String expectedPayloadSha256) {
        Map<Integer, WaypointGroup> groups = new LinkedHashMap<>();
        for (String groupId : matchingGroupIds) {
            WaypointGroup group = manager.get(groupId);
            CatalogRouteProvenance provenance = group == null
                    ? null : group.catalogProvenance();
            if (provenance != null) {
                WaypointGroup selected = groups.get(provenance.groupIndex());
                if (selected == null || preferPriorGroup(
                        group, selected, expected, expectedPayloadSha256)) {
                    groups.put(provenance.groupIndex(), group);
                }
            }
        }
        return Map.copyOf(groups);
    }

    /**
     * Pairs each group of the new version with the installed group it replaces, keyed by the new
     * group's index. A publisher can reorder a pack or add a room in the middle, so the installed
     * group at the same index is only taken when it is for the same place; failing that, one for
     * the same place from elsewhere in the pack is. A new group whose place has no counterpart
     * keeps the installed group at its index if nothing else claimed it, which is how a route
     * that moved to another zone keeps its settings.
     */
    static Map<Integer, WaypointGroup> alignPriorGroups(
            Map<Integer, WaypointGroup> priorByIndex, List<WaypointGroup> replacements) {
        Map<Integer, WaypointGroup> aligned = new LinkedHashMap<>();
        Set<WaypointGroup> taken = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int index = 0; index < replacements.size(); index++) {
            WaypointGroup previous = priorByIndex.get(index);
            if (previous != null && samePlace(previous, replacements.get(index))) {
                aligned.put(index, previous);
                taken.add(previous);
            }
        }
        if (aligned.size() == replacements.size() || taken.size() == priorByIndex.size()) {
            return Map.copyOf(aligned);
        }
        List<WaypointGroup> inOrder = List.copyOf(new TreeMap<>(priorByIndex).values());
        for (int index = 0; index < replacements.size(); index++) {
            if (aligned.containsKey(index)) continue;
            WaypointGroup replacement = replacements.get(index);
            WaypointGroup found = null;
            for (WaypointGroup candidate : inOrder) {
                if (taken.contains(candidate) || !samePlace(candidate, replacement)) continue;
                boolean sameName = candidate.name().equals(replacement.name());
                if (found == null || sameName) found = candidate;
                if (sameName) break;
            }
            if (found != null) {
                aligned.put(index, found);
                taken.add(found);
            }
        }
        for (int index = 0; index < replacements.size(); index++) {
            if (aligned.containsKey(index)) continue;
            WaypointGroup previous = priorByIndex.get(index);
            if (previous != null && taken.add(previous)) aligned.put(index, previous);
        }
        return Map.copyOf(aligned);
    }

    private static boolean samePlace(WaypointGroup previous, WaypointGroup replacement) {
        return previous.zoneId().equals(replacement.zoneId())
                && previous.routeKind() == replacement.routeKind();
    }

    private static boolean preferPriorGroup(
            WaypointGroup candidate, WaypointGroup selected,
            CatalogRouteSummary expected, String expectedPayloadSha256) {
        CatalogRouteProvenance candidateSource = candidate.catalogProvenance();
        CatalogRouteProvenance selectedSource = selected.catalogProvenance();
        boolean candidateExact = matchesExpectedInstall(
                candidateSource, expected, expectedPayloadSha256);
        boolean selectedExact = matchesExpectedInstall(
                selectedSource, expected, expectedPayloadSha256);
        if (candidateExact != selectedExact) return candidateExact;
        if (candidateSource.routeVersion() != selectedSource.routeVersion()) {
            return candidateSource.routeVersion() > selectedSource.routeVersion();
        }
        boolean candidateHash = candidateSource.payloadSha256()
                .equals(expectedPayloadSha256);
        boolean selectedHash = selectedSource.payloadSha256()
                .equals(expectedPayloadSha256);
        if (candidateHash != selectedHash) return candidateHash;
        return candidateSource.codecVersion() == expected.codecVersion()
                && selectedSource.codecVersion() != expected.codecVersion();
    }

    private static boolean matchesExpectedInstall(
            CatalogRouteProvenance source, CatalogRouteSummary expected,
            String expectedPayloadSha256) {
        return source.routeVersion() == expected.version()
                && source.codecVersion() == expected.codecVersion()
                && source.groupCount() == expected.groupCount()
                && source.payloadSha256().equals(expectedPayloadSha256);
    }

    private static Map<String, String> transferredFolderMemberships(
            ActiveGroupManager manager, Map<Integer, WaypointGroup> priorGroups,
            List<WaypointGroup> replacements) {
        Map<String, String> transfers = new LinkedHashMap<>();
        for (int index = 0; index < replacements.size(); index++) {
            WaypointGroup previous = priorGroups.get(index);
            WaypointGroup replacement = replacements.get(index);
            if (previous == null || !previous.zoneId().equals(replacement.zoneId())) continue;
            String folderId = manager.folderIdForGroup(previous.id());
            if (folderId != null) transfers.put(replacement.id(), folderId);
        }
        return Map.copyOf(transfers);
    }

    private static Map<String, String> replacementAnchors(
            Map<Integer, WaypointGroup> priorGroups,
            List<WaypointGroup> replacements) {
        Map<String, String> anchors = new LinkedHashMap<>();
        for (int index = 0; index < replacements.size(); index++) {
            WaypointGroup previous = priorGroups.get(index);
            if (previous != null) {
                anchors.put(previous.id(), replacements.get(index).id());
            }
        }
        return Map.copyOf(anchors);
    }

    private static void preservePersonalStyles(WaypointGroup previous, WaypointGroup replacement) {
        replacement.setStylePresetId(previous.stylePresetId());
        replacement.setStyleOverride(previous.styleOverride());
        // Paint is never published, so what the route had is the user's own.
        if (previous.paint() != null) replacement.setPaint(previous.paint());
        replacement.setPaintEnabled(previous.paintEnabled());
        if (!previous.zoneId().equals(replacement.zoneId())
                || previous.routeKind() != replacement.routeKind()) return;
        Map<Waypoint, List<Waypoint>> oldPoints = previous.waypoints().stream().collect(
                Collectors.groupingBy(point -> point.withStyleOverride(WaypointStyle.EMPTY)));
        Map<Waypoint, Long> newCounts = replacement.waypoints().stream().collect(
                Collectors.groupingBy(point -> point.withStyleOverride(WaypointStyle.EMPTY),
                        Collectors.counting()));
        for (int index = 0; index < replacement.size(); index++) {
            Waypoint key = replacement.get(index).withStyleOverride(WaypointStyle.EMPTY);
            List<Waypoint> matches = oldPoints.get(key);
            if (matches != null && matches.size() == 1 && newCounts.get(key) == 1L) {
                replacement.setWaypointStyle(index, matches.getFirst().styleOverride());
            }
        }
    }

    public static final class PreparedRoute {
        private final CatalogRouteSummary summary;
        private final WaypointImporter.ImportResult importResult;
        private final String payloadSha256;

        private PreparedRoute(
                CatalogRouteSummary summary,
                WaypointImporter.ImportResult importResult,
                String payloadSha256) {
            this.summary = summary;
            this.importResult = importResult;
            this.payloadSha256 = payloadSha256;
        }

        public List<WaypointGroup> previewGroups() {
            return importResult.groups().stream()
                    .map(WaypointGroup::exportSnapshot)
                    .toList();
        }

        public CatalogRouteSummary summary() {
            return summary;
        }

        private List<WaypointGroup> detachedGroups(
                String apiRoot, Map<Integer, WaypointGroup> priorGroups) {
            List<WaypointGroup> detached = new ArrayList<>(importResult.groups().size());
            int groupCount = importResult.groups().size();
            boolean dungeonPack = importResult.groups().stream()
                    .anyMatch(group -> group.routeKind() == WaypointGroup.RouteKind.DUNGEON);
            for (int index = 0; index < groupCount; index++) {
                WaypointGroup group = importResult.groups().get(index).exportSnapshot();
                group.setCatalogProvenance(new CatalogRouteProvenance(
                        apiRoot, summary.id(), summary.version(), summary.codecVersion(),
                        payloadSha256, index, groupCount));
                if (dungeonPack) group.setRoutePack(RoutePack.catalog(summary.id(), summary.title()));
                if (group.icon().isEmpty()) group.setIcon(summary.icon());
                WaypointGroup previous = priorGroups.get(index);
                if (previous != null) {
                    group.setEnabled(previous.enabled());
                    if (!previous.icon().isEmpty()) group.setIcon(previous.icon());
                    preservePersonalStyles(previous, group);
                }
                detached.add(group);
            }
            WaypointImporter.ImportResult validated = WaypointImporter.validatePreparedImport(
                    importResult.source(), detached, importResult.label());
            return List.copyOf(validated.groups());
        }
    }
}
