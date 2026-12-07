package com.babbur.waypointer.debug;

import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteIds;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The route ID state for the debug report (/wp debug): which zone an ID without a zone means,
 * every zone's numbers in use and its next one, and each saved route that has no usable ID with
 * the reason. Routes are named by ID or a short internal ID only, never by their names. The report
 * builder words it.
 */
public final class RouteIdDiagnostics {

    static final int IDS_PER_ZONE = 24;

    private RouteIdDiagnostics() {}

    public record Report(Summary summary, List<ZoneIds> zones, List<Problem> problems) {}

    /**
     * @param zoneId      the current zone, or null
     * @param sharedZone  the zone whose routes the current one also finds, or null when only its own
     * @param defaultId   what {@code @1} means here, or null without a zone
     * @param target      the route commands act on, or null
     */
    public record Summary(String zoneId, String shortName, String sharedZone, String defaultId,
                          RouteRef target, boolean targetPinned, int savedRoutes, int routesWithId) {}

    /** One zone's numbers: {@code usedIds} lists at most {@link #IDS_PER_ZONE} of {@code usedCount}. */
    public record ZoneIds(String zoneId, int usedCount, List<String> usedIds, String nextId, int retired) {}

    /** A route as the report may name it: its ID, or else a short internal ID (or temporary waypoints). */
    public record RouteRef(String routeId, String shortInternalId, boolean temporary) {}

    public enum ProblemKind {
        /** The route has no usable ID; {@link Problem#reason} says why. */
        NO_ID,
        /** Two routes claim {@link Problem#routeId}. */
        DUPLICATE,
        /** Typing {@link Problem#routeId} finds {@link Problem#other} instead of the route. */
        UNREACHABLE
    }

    public enum NoIdReason { NOT_NUMBERED, NUMBER_FROM_PREVIOUS_ZONE, ZONE_NOT_TYPABLE }

    /**
     * @param route   the route with the problem
     * @param other   the other route a duplicate or unreachable ID names, or null for nothing
     * @param number  the route's number, for {@link NoIdReason#NUMBER_FROM_PREVIOUS_ZONE}
     */
    public record Problem(ProblemKind kind, String routeId, RouteRef route, String zoneId,
                          NoIdReason reason, int number, RouteRef other) {}

    public static Report report(ActiveGroupManager manager) {
        return new Report(summary(manager), zones(manager), problems(manager));
    }

    static Summary summary(ActiveGroupManager manager) {
        Zone zone = manager.currentZone();
        String zoneId = zone == null ? null : zone.id();
        String shared = zone == null ? null : Zone.routeZoneKey(zone.id());
        WaypointGroup target = manager.targetRoute();
        int saved = 0;
        int withId = 0;
        for (WaypointGroup group : manager.allGroups()) {
            if (group.temp() || group.runtimeOnly()) continue;
            saved++;
            if (RouteIds.routeId(group) != null) withId++;
        }
        return new Summary(zoneId, zone == null ? null : RouteIds.shortName(zoneId),
                shared == null || shared.equals(zoneId) ? null : shared,
                zone == null ? null : RouteIds.routePrefixForZone(zoneId) + "1",
                ref(target), target != null && target == manager.recordingTarget(), saved, withId);
    }

    /** One entry per zone that has saved routes or has ever handed out a number. */
    static List<ZoneIds> zones(ActiveGroupManager manager) {
        Map<String, List<Integer>> numbers = new TreeMap<>();
        for (WaypointGroup group : manager.allGroups()) {
            if (group.temp() || group.runtimeOnly()) continue;
            List<Integer> zone = numbers.computeIfAbsent(group.zoneId(), id -> new ArrayList<>());
            if (group.routeNumberMatchesZone()) zone.add(group.routeNumber());
        }
        Map<String, Integer> watermarks = manager.routeNumberHighWatermarks();
        for (String zone : watermarks.keySet()) numbers.computeIfAbsent(zone, id -> new ArrayList<>());

        List<ZoneIds> out = new ArrayList<>();
        for (Map.Entry<String, List<Integer>> entry : numbers.entrySet()) {
            String zone = entry.getKey();
            List<Integer> used = new ArrayList<>(entry.getValue());
            used.sort(null);
            int highest = Math.max(watermarks.getOrDefault(zone, 0), used.isEmpty() ? 0 : used.getLast());
            String prefix = RouteIds.routePrefixForZone(zone);
            List<String> shown = new ArrayList<>();
            for (int i = 0; i < Math.min(used.size(), IDS_PER_ZONE); i++) shown.add(prefix + used.get(i));
            out.add(new ZoneIds(zone, used.size(), List.copyOf(shown), prefix + (highest + 1),
                    highest - used.size()));
        }
        return out;
    }

    /** Saved routes with no usable ID, and numbers two routes of one zone both claim. */
    static List<Problem> problems(ActiveGroupManager manager) {
        List<Problem> out = new ArrayList<>();
        Map<String, WaypointGroup> owners = new LinkedHashMap<>();
        for (WaypointGroup group : manager.allGroups()) {
            if (group.temp() || group.runtimeOnly()) continue;
            String id = RouteIds.routeId(group);
            if (id == null) {
                out.add(new Problem(ProblemKind.NO_ID, null, ref(group), group.zoneId(), reason(group),
                        group.routeNumber(), null));
                continue;
            }
            WaypointGroup other = owners.putIfAbsent(id, group);
            if (other != null) {
                out.add(new Problem(ProblemKind.DUPLICATE, id, internalRef(group), group.zoneId(), null, 0,
                        internalRef(other)));
            }
            RouteIds.Reference parsed = RouteIds.parse(id);
            WaypointGroup found = parsed == null ? null : RouteIds.find(manager.allGroups(), parsed);
            if (found != group) {
                out.add(new Problem(ProblemKind.UNREACHABLE, id, ref(group), group.zoneId(), null, 0, ref(found)));
            }
        }
        return out;
    }

    private static NoIdReason reason(WaypointGroup group) {
        if (group.routeNumber() <= 0) return NoIdReason.NOT_NUMBERED;
        if (!group.routeNumberMatchesZone()) return NoIdReason.NUMBER_FROM_PREVIOUS_ZONE;
        return NoIdReason.ZONE_NOT_TYPABLE;
    }

    private static RouteRef ref(WaypointGroup group) {
        if (group == null) return null;
        return new RouteRef(RouteIds.routeId(group), shortInternalId(group), group.temp());
    }

    /** Names the route by its internal ID even when it has a route ID (duplicates share that). */
    private static RouteRef internalRef(WaypointGroup group) {
        return new RouteRef(null, shortInternalId(group), group.temp());
    }

    private static String shortInternalId(WaypointGroup group) {
        String id = group.id();
        return id.length() <= 8 ? id : id.substring(0, 8);
    }
}
