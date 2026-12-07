package com.babbur.waypointer.screen;

import com.babbur.waypointer.config.AppearanceScope;
import com.babbur.waypointer.config.ResolvedStyle;
import com.babbur.waypointer.config.WaypointStyles;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;

/** Where the painter reads and writes a paint: the global default, a zone, a route or one waypoint. */
sealed interface PaintScope {

    PaintScope GLOBAL = new Global();

    record Global() implements PaintScope {}

    record ZoneScope(String zoneKey) implements PaintScope {}

    record RouteScope(WaypointGroup group) implements PaintScope {}

    record WaypointScope(WaypointGroup group, int index) implements PaintScope {
        Waypoint waypoint() {
            return group.get(index);
        }

        AppearanceScope appearance(WaypointerConfig config) {
            return AppearanceScope.waypoint(config, group, index, style -> group.setWaypointStyle(index, style));
        }
    }

    static PaintScope zone(String zoneKey) {
        return new ZoneScope(zoneKey);
    }

    static PaintScope route(WaypointGroup group) {
        return new RouteScope(group);
    }

    static PaintScope waypoint(WaypointGroup group, int index) {
        return new WaypointScope(group, index);
    }

    /**
     * The paint scope for an appearance editor target; falls back to global when there is no target
     * or its waypoint no longer exists.
     */
    static PaintScope of(AppearanceTarget target, ActiveGroupManager manager) {
        if (target == null || manager == null) return GLOBAL;
        return switch (target.paint()) {
            case WaypointScope point -> point.index() >= 0 && point.index() < point.group().size() ? point : GLOBAL;
            case PaintScope scope -> scope;
        };
    }

    default ResolvedStyle style(WaypointerConfig config) {
        return switch (this) {
            case ZoneScope zone -> AppearanceScope.zone(config, zone.zoneKey()).effective();
            case RouteScope route -> WaypointStyles.resolve(config, route.group(), null);
            case WaypointScope point -> WaypointStyles.resolve(config, point.group(), point.waypoint());
            case Global global -> config;
        };
    }

    default WaypointPaint ownPaint(WaypointerConfig config) {
        return switch (this) {
            case ZoneScope zone -> WaypointPaint.fromCode(
                    config.zoneStyle(zone.zoneKey()).values().get(WaypointStyles.PAINT));
            case RouteScope route -> route.group().paint();
            case WaypointScope point -> WaypointPaint.fromCode(
                    point.waypoint().styleOverride().values().get(WaypointStyles.PAINT));
            case Global global -> config.waypointPainterDefaultPaint();
        };
    }

    /** The paint the painter opens with: this level's own paint, else what it inherits. */
    default WaypointPaint shownPaint(WaypointerConfig config) {
        WaypointPaint own = ownPaint(config);
        if (own != null) return own;
        if (this instanceof WaypointScope point && point.group().paint() != null) return point.group().paint();
        return style(config).waypointPainterDefaultPaint();
    }

    default void apply(WaypointerConfig config, ActiveGroupManager manager, WaypointPaint paint) {
        switch (this) {
            case ZoneScope zone -> writeStyle(AppearanceScope.zone(config, zone.zoneKey()), paint);
            case RouteScope route -> {
                route.group().setPaint(paint);
                route.group().setPaintEnabled(true);
                manager.fireDataChangedFor(route.group());
            }
            case WaypointScope point -> {
                writeStyle(point.appearance(config), paint);
                manager.fireDataChangedFor(point.group());
            }
            case Global global -> {
                config.setWaypointPainterDefaultPaint(paint);
                manager.fireDataChanged();
            }
        }
    }

    default void clear(WaypointerConfig config, ActiveGroupManager manager) {
        switch (this) {
            case ZoneScope zone -> {
                AppearanceScope.zone(config, zone.zoneKey()).inherit(WaypointStyles.PAINT);
                manager.fireDataChanged();
            }
            case RouteScope route -> {
                route.group().setPaint(null);
                manager.fireDataChangedFor(route.group());
            }
            case WaypointScope point -> {
                point.appearance(config).inherit(WaypointStyles.PAINT);
                manager.fireDataChangedFor(point.group());
            }
            case Global global -> {
                config.setWaypointPainterDefaultPaint(null);
                manager.fireDataChanged();
            }
        }
    }

    /** The waypoint colour the preview outline follows. */
    default int previewColor() {
        return switch (this) {
            case WaypointScope point -> point.waypoint().color();
            case RouteScope route -> route.group().isEmpty()
                    ? route.group().staticColor() : route.group().get(0).color();
            case ZoneScope zone -> Waypoint.DEFAULT_COLOR;
            case Global global -> Waypoint.DEFAULT_COLOR;
        };
    }

    private static void writeStyle(AppearanceScope scope, WaypointPaint paint) {
        WaypointerConfig draft = scope.effective();
        draft.setWaypointPaint(paint == null ? "" : paint.toCode());
        scope.capture(draft, WaypointStyles.PAINT);
    }

}
