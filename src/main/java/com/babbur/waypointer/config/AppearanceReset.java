package com.babbur.waypointer.config;

import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointStyle;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * "Reset look everywhere": clears the look set on every zone, Crystal Hollows structure, saved
 * route (its paint design included) and waypoint, so everything follows Global again. Global itself is left as it is. Like
 * a single level's reset, only appearance settings are cleared; anything else a style holds stays.
 */
public final class AppearanceReset {

    /** How many of each level had a look set (and were cleared, once {@link #apply} has run). */
    public record Counts(int zones, int routes, int waypoints, List<WaypointGroup> changedRoutes) {
        public boolean any() {
            return zones + routes + waypoints > 0;
        }
    }

    private AppearanceReset() {}

    /** What {@link #apply} would clear, without changing anything. */
    public static Counts count(WaypointerConfig config, Iterable<WaypointGroup> groups) {
        return run(config, groups, false, null);
    }

    public static Counts apply(WaypointerConfig config, Iterable<WaypointGroup> groups) {
        return applied(config, run(config, groups, true, null));
    }

    /**
     * What {@link #applyInZone} would clear: the look of {@code zoneKey}, of the zones inside it
     * (a family such as "dungeon" holds every room and floor) and of every route and waypoint there.
     */
    public static Counts countInZone(WaypointerConfig config, Iterable<WaypointGroup> groups, String zoneKey) {
        return run(config, groups, false, zoneKey);
    }

    /** Clears a zone's look and everything set below it, so all of it follows Global again. */
    public static Counts applyInZone(WaypointerConfig config, Iterable<WaypointGroup> groups, String zoneKey) {
        return applied(config, run(config, groups, true, zoneKey));
    }

    private static Counts applied(WaypointerConfig config, Counts counts) {
        if (counts.any()) {
            config.invalidateResolvedStyles();
            config.save();
        }
        return counts;
    }

    private static boolean inZone(String zoneId, String zoneKey) {
        return zoneKey == null || WaypointStyles.zoneKeys(zoneId).contains(zoneKey);
    }

    private static Counts run(WaypointerConfig config, Iterable<WaypointGroup> groups, boolean write,
                              String zoneKey) {
        int zones = 0;
        for (Map.Entry<String, WaypointStyle> entry : List.copyOf(config.zoneStyles().entrySet())) {
            if (!inZone(entry.getKey(), zoneKey)) continue;
            WaypointStyle kept = withoutLook(entry.getValue());
            if (kept == entry.getValue()) continue;
            zones++;
            if (write) config.setZoneStyle(entry.getKey(), kept);
        }
        if (zoneKey == null || zoneKey.equals("crystal_hollows")) {
            for (Map.Entry<String, WaypointStyle> entry : List.copyOf(config.crystalHollowsStyles().entrySet())) {
                WaypointStyle kept = withoutLook(entry.getValue());
                if (kept == entry.getValue()) continue;
                zones++;
                if (write) config.setCrystalHollowsStyle(entry.getKey(), kept);
            }
        }
        int routes = 0;
        int waypoints = 0;
        List<WaypointGroup> changed = new ArrayList<>();
        for (WaypointGroup group : groups) {
            // Generated and temporary groups carry looks set by code (corpse spots, overlays).
            if (group.temp() || group.runtimeOnly() || !inZone(group.zoneId(), zoneKey)) continue;
            boolean touched = false;
            WaypointStyle route = withoutLook(group.styleOverride());
            boolean ownPaint = AppearanceScope.hasOwnPaint(group);
            if (route != group.styleOverride() || ownPaint) {
                routes++;
                touched = true;
                if (write) {
                    group.setStyleOverride(route);
                    // A route's own paint design is part of its look.
                    if (ownPaint) group.setPaint(null);
                }
            }
            for (int i = 0; i < group.size(); i++) {
                WaypointStyle point = withoutLook(group.get(i).styleOverride());
                if (point == group.get(i).styleOverride()) continue;
                waypoints++;
                touched = true;
                if (write) group.setWaypointStyle(i, point);
            }
            if (touched) changed.add(group);
        }
        return new Counts(zones, routes, waypoints, List.copyOf(changed));
    }

    /** The style without its appearance settings; the same instance when it had none. */
    static WaypointStyle withoutLook(WaypointStyle style) {
        if (style == null || style.isEmpty()) return style;
        Map<String, String> kept = new LinkedHashMap<>(style.values());
        if (!kept.keySet().removeAll(WaypointStyles.supportedProperties())) return style;
        return kept.isEmpty() ? WaypointStyle.EMPTY : new WaypointStyle(kept);
    }
}
