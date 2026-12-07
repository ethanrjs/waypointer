package com.babbur.waypointer.api.internal;

import com.babbur.waypointer.api.ExportOptions;
import com.babbur.waypointer.api.ExportTarget;
import com.babbur.waypointer.api.ImportSource;
import com.babbur.waypointer.api.RouteLoadMode;
import com.babbur.waypointer.api.WaypointGroupSnapshot;
import com.babbur.waypointer.api.WaypointSnapshot;
import com.babbur.waypointer.api.WaypointSpec;
import com.babbur.waypointer.api.ZoneSnapshot;
import com.babbur.waypointer.codec.WaypointCodec;
import com.babbur.waypointer.codec.WaypointExportCodec;
import com.babbur.waypointer.codec.WaypointImporter;
import com.babbur.waypointer.core.TempMode;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.Zone;

/** Converts between the public API types and Waypointer's own, so the API types stay plain data. */
final class ApiConversions {

    private ApiConversions() {}

    static ZoneSnapshot zone(Zone zone) {
        return zone == null ? null : new ZoneSnapshot(zone.id(), zone.displayName());
    }

    static WaypointGroupSnapshot group(WaypointGroup group) {
        return new WaypointGroupSnapshot(
                group.id(),
                group.name(),
                group.zoneId(),
                group.currentIndex(),
                group.enabled(),
                group.temp(),
                loadMode(group.loadMode()),
                group.defaultRadius(),
                group.waypoints().stream().map(ApiConversions::waypoint).toList());
    }

    static WaypointSnapshot waypoint(Waypoint waypoint) {
        return new WaypointSnapshot(
                waypoint.x(),
                waypoint.y(),
                waypoint.z(),
                waypoint.name(),
                waypoint.color(),
                waypoint.flags(),
                waypoint.customRadius(),
                waypoint.isTemp(),
                waypoint.preciseX(),
                waypoint.preciseY(),
                waypoint.preciseZ());
    }

    /** A saved waypoint; the name must be one a route can store. */
    static Waypoint waypoint(WaypointSpec spec) {
        WaypointCodec.validateRouteDisplayName(spec.name(), "waypoint name");
        return new Waypoint(spec.x(), spec.y(), spec.z(), spec.name(), spec.color(), spec.flags(),
                spec.radius(), TempMode.NONE, 0L, spec.preciseX(), spec.preciseY(), spec.preciseZ());
    }

    /** A temporary waypoint, named after its source when the spec has no name. */
    static Waypoint tempWaypoint(WaypointSpec spec) {
        String label = spec.name().isBlank() ? WaypointCodec.Options.sanitizeLabel(spec.source()) : spec.name();
        return new Waypoint(spec.x(), spec.y(), spec.z(), label, spec.color(), spec.flags(),
                spec.radius(), TempMode.UNTIL_LEAVE, 0L, spec.preciseX(), spec.preciseY(), spec.preciseZ());
    }

    static RouteLoadMode loadMode(WaypointGroup.LoadMode mode) {
        return switch (mode) {
            case STATIC -> RouteLoadMode.STATIC;
            case SEQUENCE -> RouteLoadMode.SEQUENCE;
        };
    }

    static WaypointGroup.LoadMode loadMode(RouteLoadMode mode) {
        return switch (mode) {
            case STATIC -> WaypointGroup.LoadMode.STATIC;
            case SEQUENCE -> WaypointGroup.LoadMode.SEQUENCE;
        };
    }

    static ImportSource importSource(WaypointImporter.Source source) {
        return switch (source) {
            case WAYPOINTER -> ImportSource.WAYPOINTER;
            case SKYBLOCKER -> ImportSource.SKYBLOCKER;
            case SKYTILS -> ImportSource.SKYTILS;
            case SKYHANNI -> ImportSource.SKYHANNI;
            case SOOPY -> ImportSource.SOOPY;
            case FIRMAMENT -> ImportSource.FIRMAMENT;
            case COLEWEIGHT -> ImportSource.COLEWEIGHT;
            case ODIN -> ImportSource.ODIN;
            case JSON -> ImportSource.JSON;
            case CHUNKLOGGER -> ImportSource.CHUNKLOGGER;
            case SKYSOFT -> ImportSource.SKYSOFT;
        };
    }

    static WaypointExportCodec.Target exportTarget(ExportTarget target) {
        return switch (target) {
            case WAYPOINTER -> WaypointExportCodec.Target.WAYPOINTER;
            case SKYBLOCKER -> WaypointExportCodec.Target.SKYBLOCKER;
            case SKYTILS -> WaypointExportCodec.Target.SKYTILS;
            case SKYHANNI -> WaypointExportCodec.Target.SKYHANNI;
            case SKYSOFT -> WaypointExportCodec.Target.SKYSOFT;
            case ODIN -> WaypointExportCodec.Target.ODIN;
        };
    }

    static WaypointCodec.Options codecOptions(ExportOptions options) {
        return WaypointCodec.Options.builder()
                .includeNames(options.includeNames())
                .includeColors(options.includeColors())
                .includeRadii(options.includeRadii())
                .includeWaypointFlags(options.includeWaypointFlags())
                .includeGroupMeta(options.includeGroupMeta())
                .includeZone(options.includeZone())
                .label(options.label())
                .build();
    }
}
