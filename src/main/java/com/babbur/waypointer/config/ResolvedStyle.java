package com.babbur.waypointer.config;

import com.babbur.waypointer.core.WaypointPaint;

/**
 * The appearance a route or waypoint is drawn with once every style layer (preferred style, zone,
 * route preset, route, waypoint) has been applied over the global settings.
 *
 * <p>Renderers, tracers, labels and the painter read styles through this view only;
 * {@link WaypointStyles#resolve} produces them. {@link WaypointerConfig} implements it because the
 * global settings are the bottom layer, and a route with no style layers is drawn with them as they are.
 */
public interface ResolvedStyle {

    int defaultWaypointColor();
    int tracerColor();
    boolean matchTracerToWaypointColor();
    double tracerOpacity();
    double tracerThickness();
    double tracerCenterGap();
    boolean tracerEdgeArrow();
    boolean showTracer();
    boolean hideTracerOnStaticRoutes();

    double waypointOutlineThickness();
    double waypointMarkerScale();
    double waypointOutlineOpacity();
    boolean matchWaypointOutlineToWaypointColor();
    int waypointOutlineColor();
    /** The outline colour for a waypoint of {@code waypointColor}. */
    default int resolvedWaypointOutlineColor(int waypointColor) {
        return matchWaypointOutlineToWaypointColor() ? waypointColor & 0xFFFFFF : waypointOutlineColor();
    }
    WaypointerConfig.BoxStyle boxStyle();
    default WaypointerConfig.BoxStyle effectiveBoxStyle() { return boxStyle(); }
    String waypointIcon();
    String waypointPaint();
    /** {@link #waypointPaint()} decoded; null when there is none. */
    WaypointPaint waypointPainterDefaultPaint();
    int waypointSkipFadeMs();
    boolean lineOfSightOnly();
    boolean useEtherwarpHeight();
    double maxStaticWaypointRenderDistance();

    double beaconOpacity();
    WaypointerConfig.BeaconBeamMode beaconBeamMode();
    boolean beaconBeamExtendsBelowWaypoint();
    boolean useBeaconBeamTextures();
    double beaconWidthScale();
    double beaconMotionSpeed();

    boolean showLabels();
    boolean showWaypointNames();
    boolean showWaypointDistances();
    boolean showRouteProgress();
    boolean numberUnnamedWaypoints();
    boolean showWaypointRoleBadge();
    double labelScale();
    double labelOpacity();
    double labelHeightOffset();
    double labelMaxDistance();
    int labelTextColor();
    boolean labelColorForAllText();
    boolean scaleWaypointTextWithDistance();
    boolean matchWaypointTextToWaypointColor();
    boolean showLabelBackdrop();
    double labelBackdropOpacity();
    boolean showLabelTextShadow();
    boolean labelShowRouteName();
    boolean labelShowCoordinates();
    boolean labelDetailOnDemand();
    double labelDetailDistance();
    boolean preventLabelOverlap();

    boolean hideWaypointsNearPlayer();
    double hideWaypointsNearRadius();
    boolean hideWaypointLabelsNearPlayer();
    double hideWaypointLabelsNearRadius();

    boolean showRouteLines();
    int routeLineColor();
    double routeLineWidth();
    double routeLineOpacity();
    boolean routeLineDashed();
    double routeMinRenderDistance();
    double routeMaxRenderDistance();

    double completedWaypointOpacity();
    double currentWaypointOpacity();
    double upcomingWaypointOpacity();
    boolean dimSequenceContextWaypoints();
    double sequenceContextOpacity();
    double sequencePreviousOpacity();
    boolean colorSequenceWaypointsByRole();
    int sequencePreviousWaypointColor();
    int sequenceCurrentWaypointColor();
    int sequenceNextWaypointColor();
}
