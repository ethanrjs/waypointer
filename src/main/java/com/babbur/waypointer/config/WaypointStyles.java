package com.babbur.waypointer.config;

import com.babbur.waypointer.core.GroupAttachment;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointStyle;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.crystal.CrystalHollowsStructureZones;
import com.babbur.waypointer.dungeon.data.DungeonRoomData;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class WaypointStyles {

    public static final String PAINT = WaypointStyle.PAINT_KEY;
    private static final int MAX_CACHED_ZONE_KEYS = 512;
    private static final int MAX_CACHED_GROUPS = 4096;
    private static final int MAX_CACHED_POINT_STYLES = 256;
    private static final int NO_COLOR = -1;
    private static final String COLOR_PROPERTY = "defaultWaypointColor";

    /** The settings a style can set, by name; see {@link WaypointerConfig#SETTINGS}. */
    private static final Map<String, ConfigSetting<?>> PROPERTIES = styleProperties();
    /** Every setting name, so imported data cannot pass one off as an unknown future style key. */
    private static final Set<String> SETTING_NAMES = settingNames();
    private static final Map<String, List<String>> ZONE_KEYS = new ConcurrentHashMap<>();

    /** The last styles resolved for a route, kept on the route for the next frame. */
    private static final GroupAttachment<GroupStyles> RESOLVED_STYLES = new GroupAttachment<>(GroupStyles.class);

    private WaypointStyles() {}

    private static Map<String, ConfigSetting<?>> styleProperties() {
        Map<String, ConfigSetting<?>> properties = new LinkedHashMap<>();
        for (ConfigSetting<?> setting : WaypointerConfig.SETTINGS) {
            if (setting.styled()) properties.put(setting.name, setting);
        }
        return Collections.unmodifiableMap(properties);
    }

    private static Set<String> settingNames() {
        Set<String> names = new HashSet<>();
        for (ConfigSetting<?> setting : WaypointerConfig.SETTINGS) names.add(setting.name);
        return Set.copyOf(names);
    }

    public static Set<String> supportedProperties() { return PROPERTIES.keySet(); }

    public static WaypointStyle capture(WaypointerConfig config) {
        Map<String, String> values = new LinkedHashMap<>();
        PROPERTIES.forEach((name, property) -> values.put(name, formatted(property, config)));
        return new WaypointStyle(values);
    }

    public static String valueOf(WaypointerConfig config, String name) {
        ConfigSetting<?> property = PROPERTIES.get(name);
        if (property == null || config == null) return null;
        return formatted(property, config);
    }

    private static <T> String formatted(ConfigSetting<T> property, WaypointerConfig config) {
        return property.format(property.get(config));
    }

    public static List<String> zoneKeys(String zoneId) {
        if (zoneId == null || zoneId.isBlank()) return List.of();
        List<String> cached = ZONE_KEYS.get(zoneId);
        if (cached != null) return cached;
        List<String> keys = computeZoneKeys(zoneId);
        if (ZONE_KEYS.size() >= MAX_CACHED_ZONE_KEYS) ZONE_KEYS.clear();
        ZONE_KEYS.put(zoneId, keys);
        return keys;
    }
    private static List<String> computeZoneKeys(String zoneId) {
        String id = Zone.canonicalId(zoneId);
        String family = zoneFamily(id);
        return family == null || family.equals(id) ? List.of(id) : List.of(family, id);
    }
    static String zoneFamily(String id) {
        if (Zone.isSpecificMineshaftZone(id) || id.startsWith("mineshaft")) return "mineshaft";
        if (Zone.isCatacombsFloor(id) || DungeonRoomData.entry(id) != null) return "dungeon";
        if (CrystalHollowsStructureZones.isStructureZone(id)) return "crystal_hollows";
        return null;
    }

    public static WaypointStyle zoneStyle(WaypointerConfig base, String zoneId) {
        List<String> keys = zoneKeys(zoneId);
        if (keys.isEmpty()) return WaypointStyle.EMPTY;
        WaypointStyle family = base.zoneStyle(keys.getFirst());
        if (keys.size() == 1) return family;
        WaypointStyle exact = base.zoneStyle(keys.getLast());
        if (family.isEmpty()) return exact;
        if (exact.isEmpty()) return family;
        Map<String, String> merged = new LinkedHashMap<>(family.values());
        merged.putAll(exact.values());
        return new WaypointStyle(merged);
    }

    /** The style {@code waypoint} of {@code group} is drawn with; either may be null for the outer layers only. */
    public static ResolvedStyle resolve(WaypointerConfig base, WaypointGroup group, Waypoint waypoint) {
        if (base.resolvedStyleSnapshot) return base;
        if (group == null) return resolveLayers(base, null, waypoint);
        GroupStyles styles = groupStyles(base, group);
        WaypointStyle point = waypoint == null ? WaypointStyle.EMPTY : waypoint.styleOverride();
        if (point.isEmpty()) return styles.resolved;
        WaypointerConfig cached = styles.points.get(point);
        if (cached != null) return cached;
        WaypointerConfig resolved = resolveLayers(base, group, waypoint);
        if (styles.points.size() < MAX_CACHED_POINT_STYLES) styles.points.put(point, resolved);
        return resolved;
    }

    static final class GroupStyles {
        private final WaypointerConfig base;
        private final int generation;
        private final WaypointStyle route;
        private final String presetId;
        private final String zoneId;
        private final WaypointerConfig resolved;
        private final int color;
        private final Map<WaypointStyle, WaypointerConfig> points = new ConcurrentHashMap<>();

        private GroupStyles(WaypointerConfig base, WaypointGroup group) {
            this.base = base;
            generation = base.styleGeneration;
            route = group.styleOverride();
            presetId = group.stylePresetId();
            zoneId = group.zoneId();
            resolved = resolveLayers(base, group, null);
            int layered = styleColor(base.namedStyle(base.preferredStyleId()), NO_COLOR);
            layered = styleColor(zoneStyle(base, zoneId), layered);
            layered = styleColor(base.namedStyle(presetId), layered);
            color = styleColor(route, layered);
        }

        private boolean matches(WaypointerConfig base, WaypointGroup group) {
            return this.base == base && generation == base.styleGeneration
                    && route == group.styleOverride() && presetId.equals(group.stylePresetId())
                    && zoneId.equals(group.zoneId());
        }
    }

    private static GroupStyles groupStyles(WaypointerConfig base, WaypointGroup group) {
        GroupStyles attached = RESOLVED_STYLES.get(group);
        if (attached != null && attached.matches(base, group)) {
            return attached;
        }
        GroupStyles styles = base.groupStyles.get(group);
        if (styles == null || !styles.matches(base, group)) {
            styles = new GroupStyles(base, group);
            if (base.groupStyles.size() >= MAX_CACHED_GROUPS) base.groupStyles.clear();
            base.groupStyles.put(group, styles);
        }
        RESOLVED_STYLES.set(group, styles);
        return styles;
    }

    public static int routeColorOverride(WaypointerConfig base, WaypointGroup group) {
        return groupStyles(base, group).color;
    }

    private static WaypointerConfig resolveLayers(WaypointerConfig base, WaypointGroup group, Waypoint waypoint) {
        WaypointStyle preferred = base.namedStyle(base.preferredStyleId());
        WaypointStyle zone = group == null ? WaypointStyle.EMPTY : zoneStyle(base, group.zoneId());
        WaypointStyle routePreset = group == null ? WaypointStyle.EMPTY : base.namedStyle(group.stylePresetId());
        WaypointStyle route = group == null ? WaypointStyle.EMPTY : group.styleOverride();
        WaypointStyle point = waypoint == null ? WaypointStyle.EMPTY : waypoint.styleOverride();
        if (preferred.isEmpty() && zone.isEmpty() && routePreset.isEmpty() && route.isEmpty() && point.isEmpty()) {
            return base;
        }
        List<WaypointStyle> key = List.of(preferred, zone, routePreset, route, point);
        WaypointerConfig cached = base.resolvedStyles.get(key);
        if (cached != null) return cached;
        WaypointerConfig resolved = base.unsavedStyleCopy();
        for (WaypointStyle style : key) applyTo(resolved, style);
        base.resolvedStyles.put(key, resolved);
        return resolved;
    }

    public static int waypointColor(WaypointerConfig base, WaypointGroup group, Waypoint waypoint) {
        if (waypoint == null) return base.defaultWaypointColor();
        int color = waypoint.color();
        if (group == null) {
            color = styleColor(base.namedStyle(base.preferredStyleId()), color);
        } else {
            int layered = groupStyles(base, group).color;
            if (layered != NO_COLOR) color = layered;
        }
        return styleColor(waypoint.styleOverride(), color);
    }

    private static int styleColor(WaypointStyle style, int fallback) {
        String value = style.values().get(COLOR_PROPERTY);
        if (value == null) return fallback;
        try { return Integer.parseInt(value) & 0xFFFFFF; }
        catch (NumberFormatException ignored) { return fallback; }
    }

    public static WaypointerConfig preview(WaypointerConfig base, WaypointStyle style) {
        WaypointerConfig draft = base.unsavedStyleCopy();
        applyTo(draft, style);
        return draft;
    }

    public static void applyTo(WaypointerConfig config, WaypointStyle style) {
        if (style == null) return;
        style.values().forEach((name, value) -> applyProperty(config, name, value));
    }

    /** Keeps the properties that apply, each in its canonical text ({@code 0.5}, never {@code 0.50}). */
    public static WaypointStyle normalize(WaypointStyle style) {
        if (style == null || style.isEmpty()) return WaypointStyle.EMPTY;
        Map<String, String> values = new LinkedHashMap<>();
        style.values().forEach((name, value) -> {
            String canonical = canonicalValue(name, value);
            if (canonical != null) values.put(name, canonical);
        });
        return new WaypointStyle(values);
    }

    /**
     * Like {@link #normalize}, but keys this build does not know (a newer version's properties)
     * are kept as they are; keys naming settings that are not style properties are dropped.
     */
    public static WaypointStyle normalizeKeepingUnknown(WaypointStyle style) {
        if (style == null || style.isEmpty()) return WaypointStyle.EMPTY;
        Map<String, String> values = new LinkedHashMap<>();
        style.values().forEach((name, value) -> {
            if (PROPERTIES.containsKey(name)) {
                String canonical = canonicalValue(name, value);
                if (canonical != null) values.put(name, canonical);
            } else if (!SETTING_NAMES.contains(name)) {
                values.put(name, value);
            }
        });
        return values.isEmpty() ? WaypointStyle.EMPTY : new WaypointStyle(values);
    }

    public static int setCount(WaypointStyle style) {
        if (style == null) return 0;
        int count = 0;
        for (String name : style.values().keySet()) if (PROPERTIES.containsKey(name)) count++;
        return count;
    }

    /** The canonical text of a style value, or null when the property is unknown or the value invalid. */
    private static String canonicalValue(String name, String value) {
        ConfigSetting<?> property = PROPERTIES.get(name);
        return property == null ? null : canonical(property, value);
    }

    private static <T> String canonical(ConfigSetting<T> property, String value) {
        try {
            return property.format(property.parse(value));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static boolean applyProperty(WaypointerConfig config, String name, String value) {
        ConfigSetting<?> property = PROPERTIES.get(name);
        return property != null && apply(property, config, value);
    }

    private static <T> boolean apply(ConfigSetting<T> property, WaypointerConfig config, String value) {
        T parsed;
        try {
            parsed = property.parse(value);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
        property.set(config, parsed);
        return true;
    }
}
