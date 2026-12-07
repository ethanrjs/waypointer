package com.babbur.waypointer.render;

import com.babbur.waypointer.core.TempMode;
import com.babbur.waypointer.config.WaypointStyles;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import com.babbur.waypointer.core.WaypointStyle;
import com.babbur.waypointer.core.Zone;
import com.babbur.waypointer.core.SequenceVisibility;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaypointRendererTest {

    @Test
    void waypointPaintOutranksTheRouteWhichOutranksItsStyle() {
        WaypointGroup route = WaypointGroup.create("Route", "hub");
        Waypoint plain = Waypoint.at(0, 70, 0);
        Waypoint own = Waypoint.at(1, 70, 1).withStyleOverride(new WaypointStyle(
                Map.of(WaypointStyles.PAINT,
                        WaypointPaint.solid(0x444444).toCode())));
        route.add(plain);
        route.add(own);
        WaypointPaint styled = WaypointPaint.solid(0x222222);

        assertNull(WaypointWorldRenderer.effectivePaint(route, plain, styled, false),
                "the default design does not paint a route whose box style is not Paint");
        assertEquals(styled, WaypointWorldRenderer.effectivePaint(route, plain, styled, true));
        route.setPaint(WaypointPaint.solid(0x333333));
        assertEquals(route.paint(), WaypointWorldRenderer.effectivePaint(route, plain, styled, false));
        WaypointPaint ownResolved = WaypointPaint.solid(0x444444);
        assertEquals(ownResolved, WaypointWorldRenderer.effectivePaint(route, own, ownResolved, false));
        route.setPaintEnabled(false);
        assertNull(WaypointWorldRenderer.effectivePaint(route, plain, styled, false));
        assertEquals(ownResolved, WaypointWorldRenderer.effectivePaint(route, own, ownResolved, false),
                "a waypoint's own paint shows even when the route's is off");
    }

    @Test
    void labelRowCheckAgreesWithTheRowsItSkipsBuilding() {
        WaypointGroup route = new WaypointGroup("route", "Route", "hub");
        route.add(new Waypoint(0, 64, 0, "Named", 0xFFFFFF, 0, 0));
        route.add(Waypoint.at(4, 64, 0));
        WaypointGroup temp = new WaypointGroup("temp", "Temp", "hub");
        temp.setTemp(true);
        temp.add(Waypoint.at(8, 64, 0));
        for (int mask = 0; mask < 64; mask++) {
            WaypointerConfig appearance = new WaypointerConfig();
            appearance.setShowWaypointNames((mask & 1) != 0);
            appearance.setShowWaypointRoleBadge((mask & 2) != 0);
            appearance.setLabelShowRouteName((mask & 4) != 0);
            appearance.setShowRouteProgress((mask & 8) != 0);
            appearance.setShowWaypointDistances((mask & 16) != 0);
            appearance.setLabelShowCoordinates((mask & 32) != 0);
            for (WaypointGroup group : List.of(route, temp)) {
                for (int index = 0; index < group.size(); index++) {
                    for (boolean detail : new boolean[]{false, true}) {
                        Waypoint waypoint = group.get(index);
                        String progress = appearance.showRouteProgress() && !group.temp() ? "50%" : null;
                        boolean built = !WaypointRenderer.labelRows(appearance, group, index, waypoint, detail,
                                "current", 12, progress).isEmpty();
                        assertEquals(built, WaypointRenderer.hasLabelRows(appearance, group, waypoint, detail),
                                "mask " + mask + " " + group.id() + " #" + index + " detail " + detail);
                    }
                }
            }
        }
    }

    @Test
    void nearlyTransparentFadeLabelsAreNotSubmittedToTheFontRenderer() {
        assertFalse(WaypointRenderer.labelAlphaVisible(0));
        assertFalse(WaypointRenderer.labelAlphaVisible(3.0f / 255.0f));
        assertTrue(WaypointRenderer.labelAlphaVisible(4.0f / 255.0f));
        assertTrue(WaypointRenderer.labelAlphaVisible(1));
    }

    @Test
    void focusedTempWaypointGetsABeaconAndInvalidatesRetainedGeometry() {
        ActiveGroupManager manager = new ActiveGroupManager();
        manager.onZoneChanged(Zone.fromId("crystal_hollows"));
        WaypointerConfig config = new WaypointerConfig();
        config.setBeaconBeamMode(WaypointerConfig.BeaconBeamMode.OFF);
        WaypointWorldRenderer renderer = new WaypointWorldRenderer(manager, config);
        WaypointGroup group = manager.addTempWaypoint(695, 87, 421, "Mines of Divan");
        var position = Vec3.ZERO;
        long unfocused = renderer.worldVisibilityFingerprint(List.of(group), position, position);
        assertEquals(WaypointerConfig.BeaconBeamMode.OFF, renderer.effectiveBeaconBeamMode());

        manager.focusTempWaypoint(group, 0);
        assertEquals(WaypointerConfig.BeaconBeamMode.CURRENT, renderer.effectiveBeaconBeamMode());
        assertTrue(unfocused != renderer.worldVisibilityFingerprint(List.of(group), position, position));
        assertEquals(WaypointerConfig.BeaconBeamMode.OFF, config.beaconBeamMode());

        manager.clearTempWaypointFocus();
        assertEquals(WaypointerConfig.BeaconBeamMode.OFF, renderer.effectiveBeaconBeamMode());
        assertEquals(unfocused, renderer.worldVisibilityFingerprint(List.of(group), position, position));
    }

    @Test
    void markerScaleKeepsTheBoxCenteredAndClampsToVisualLimits() {
        double[] bounds = {2.0, 4.0, 6.0, 4.0, 8.0, 10.0};

        WaypointWorldRenderer.scaleBoundsAroundCenter(bounds, 0.5);

        assertEquals(2.5, bounds[0]);
        assertEquals(5.0, bounds[1]);
        assertEquals(7.0, bounds[2]);
        assertEquals(3.5, bounds[3]);
        assertEquals(7.0, bounds[4]);
        assertEquals(9.0, bounds[5]);
    }

    @Test
    void painterPaintsAreRetainedAndRendered() {
        WaypointerConfig config = new WaypointerConfig();
        config.setColorSequenceWaypointsByRole(false);
        WaypointGroup painted = groupWith(waypoint(0));
        painted.setPaint(WaypointPaint.solid(0x123456));
        WaypointWorldRenderer renderer = new WaypointWorldRenderer(new ActiveGroupManager(), config);
        try {
            renderer.reserveActivePaints(List.of(painted));
            assertTrue(WaypointPaintTextureCache.isReserved(painted.paint()));
            assertTrue(painted.paint() != null);
            config.setBoxStyle(WaypointerConfig.BoxStyle.PAINT);
            assertTrue(renderer.staticBoxGeometryEnabledFor(List.of(painted)));
            config.setBeaconOpacity(0.0);
            renderer.reserveActivePaints(List.of(painted));
            assertFalse(WaypointPaintTextureCache.isReserved(painted.paint()));
        } finally {
            WaypointPaintTextureCache.resetReservation();
        }
    }

    @Test
    void roleColorsReserveStaticPaintButNotReplacedSequentialPaint() {
        WaypointerConfig config = new WaypointerConfig();
        config.setColorSequenceWaypointsByRole(true);
        WaypointPaint sequentialPaint = WaypointPaint.solid(0x123456);
        WaypointGroup sequential = groupWith(waypoint(0));
        sequential.setPaint(sequentialPaint);
        WaypointPaint staticPaint = WaypointPaint.solid(0x654321);
        WaypointGroup staticGroup = groupWith(waypoint(0));
        staticGroup.setPaint(staticPaint);
        staticGroup.setLoadMode(WaypointGroup.LoadMode.STATIC);
        WaypointWorldRenderer renderer = new WaypointWorldRenderer(new ActiveGroupManager(), config);

        WaypointPaintTextureCache.resetReservation();
        try {
            assertEquals(0, renderer.reserveActivePaints(List.of(sequential, staticGroup)));
            assertFalse(WaypointPaintTextureCache.isReserved(sequentialPaint));
            assertTrue(WaypointPaintTextureCache.isReserved(staticPaint));
        } finally {
            WaypointPaintTextureCache.resetReservation();
        }
    }

    @Test
    void perRoutePaintParticipatesInRetainedVisibilityInvalidation() {
        WaypointerConfig config = new WaypointerConfig();
        config.setWaypointOutlineOpacity(0.0);
        WaypointWorldRenderer renderer = new WaypointWorldRenderer(new ActiveGroupManager(), config);
        WaypointGroup painted = groupWith(waypoint(0));
        painted.setPaint(WaypointPaint.solid(0x123456));
        for (WaypointerConfig.BoxStyle style : WaypointerConfig.BoxStyle.values()) {
            config.setBoxStyle(style);
            assertTrue(renderer.staticBoxGeometryEnabledFor(List.of(painted)), style.name());
            WaypointPaintTextureCache.resetReservation();
            try {
                renderer.reserveActivePaints(List.of(painted));
                assertTrue(WaypointPaintTextureCache.isReserved(painted.paint()), style.name());
            } finally {
                WaypointPaintTextureCache.resetReservation();
            }
        }
        config.setBoxStyle(WaypointerConfig.BoxStyle.OUTLINED);
        painted.setPaintEnabled(false);
        assertFalse(renderer.staticBoxGeometryEnabledFor(List.of(painted)));
    }

    @Test
    void routeSegmentsWithAnyDepthCheckedEndpointUseDepthCheckedPass() {
        Waypoint normal = waypoint(0);
        Waypoint depthChecked = waypoint(Waypoint.FLAG_DEPTH_CHECKED);

        assertTrue(WaypointWorldRenderer.routeSegmentMatchesDepthPass(normal, normal, false));
        assertFalse(WaypointWorldRenderer.routeSegmentMatchesDepthPass(normal, normal, true));

        assertFalse(WaypointWorldRenderer.routeSegmentMatchesDepthPass(normal, depthChecked, false));
        assertTrue(WaypointWorldRenderer.routeSegmentMatchesDepthPass(normal, depthChecked, true));
        assertFalse(WaypointWorldRenderer.routeSegmentMatchesDepthPass(depthChecked, normal, false));
        assertTrue(WaypointWorldRenderer.routeSegmentMatchesDepthPass(depthChecked, normal, true));
        assertTrue(WaypointWorldRenderer.routeSegmentMatchesDepthPass(depthChecked, depthChecked, true));
    }

    @Test
    void routeLineCollectorKeepsMixedDepthSegmentsInDepthPass() {
        WaypointGroup group = groupWith(waypoint(0), waypoint(Waypoint.FLAG_DEPTH_CHECKED));

        assertEquals(List.of(), routeLineSegments(group, false));
        assertEquals(List.of("0-1"), routeLineSegments(group, true));
    }

    @Test
    void anyEtherwarpRouteLineStartsAtCrouchingEyeHeightAboveWaypointBlock() {
        Waypoint waypoint = waypointAt(10, 64, -5, 0);

        assertEquals(new Vec3(10.5, 64.5, -4.5),
                WaypointWorldRenderer.routeLineStart(waypoint, false, 1.27f));
        Vec3 etherwarpStart =
                WaypointWorldRenderer.routeLineStart(waypoint, true, 1.27f);
        assertEquals(10.5, etherwarpStart.x);
        assertEquals(66.27, etherwarpStart.y, 0.00001);
        assertEquals(-4.5, etherwarpStart.z);
    }

    @Test
    void routeLineStartAtCameraClipsForwardAndOffsetsScreenDown() {
        var camera = new Vec3(10.5, 66.27, -4.5);
        var target = new Vec3(14.5, 66.27, -4.5);
        var screenDown = new Vec3(0.0, -1.0, 0.0);

        var clipped = WaypointWorldRenderer.clipLineStartOutsideCamera(
                camera, target, camera, screenDown, 0.25, 0.12);

        var displacement = clipped.subtract(camera);
        var direction = target.subtract(camera).normalize();
        var perpendicular = displacement.subtract(direction.scale(displacement.dot(direction)));
        assertEquals(0.25, displacement.dot(direction), 0.00001);
        assertEquals(0.12, perpendicular.length(), 0.00001);
        assertTrue(perpendicular.dot(screenDown) > 0.0);
        assertTrue(displacement.cross(direction).length() > 0.0);
    }

    @Test
    void routeLineStartOutsideCameraClearanceRemainsUnchanged() {
        var camera = new Vec3(0.0, 64.0, 0.0);
        var start = new Vec3(0.0, 64.26, 0.0);

        assertEquals(start, WaypointWorldRenderer.clipLineStartOutsideCamera(
                start, new Vec3(5.0, 64.0, 0.0), camera,
                new Vec3(0.0, -1.0, 0.0), 0.25, 0.12));
    }

    @Test
    void routeLineFullyInsideCameraClearanceCollapsesAtItsTarget() {
        var camera = new Vec3(0.0, 64.0, 0.0);
        var target = new Vec3(0.1, 64.0, 0.0);

        assertEquals(target, WaypointWorldRenderer.clipLineStartOutsideCamera(
                camera, target, camera, new Vec3(0.0, -1.0, 0.0),
                0.25, 0.12));
    }

    @Test
    void routeLineCollectorSkipsSubwaypointsWithoutBreakingMainConnector() {
        WaypointGroup group = groupWith(
                waypoint(0),
                waypoint(0),
                waypoint(Waypoint.FLAG_DEPTH_CHECKED));
        assertTrue(group.toggleSubwaypoint(1));

        assertEquals(List.of("0-2"), routeLineSegments(group, true));
        assertEquals(List.of(), routeLineSegments(group, false));
    }

    @Test
    void focusedDungeonConnectorFollowsMineChildrenOneSegmentAtATime() {
        int mineFlags = Waypoint.FLAG_SKIP_ON_MINE;
        WaypointGroup group = groupWith(
                waypointAt(0, 64, 0, mineFlags),
                waypointAt(1, 64, 0, mineFlags | Waypoint.FLAG_SUBWAYPOINT),
                waypointAt(2, 64, 0, mineFlags | Waypoint.FLAG_SUBWAYPOINT),
                waypointAt(3, 64, 0, 0));

        assertEquals(List.of(), focusedDungeonRouteLineSegments(group, false));
        group.advancePast(0);
        assertEquals(List.of("0-1"), focusedDungeonRouteLineSegments(group, false));
        group.advancePast(1);
        assertEquals(List.of("1-2"), focusedDungeonRouteLineSegments(group, false));
        group.advancePast(2);
        assertEquals(List.of("2-3"), focusedDungeonRouteLineSegments(group, false));
    }

    @Test
    void focusedDungeonConnectorIgnoresPassiveSubwaypointBeforeNextMainWaypoint() {
        WaypointGroup group = groupWith(
                waypointAt(0, 64, 0, 0),
                waypointAt(9, 70, 4, Waypoint.FLAG_SUBWAYPOINT),
                waypointAt(3, 64, 0, 0));

        group.advancePast(0);

        assertEquals(List.of("0-2"), focusedDungeonRouteLineSegments(group, false));
    }

    @Test
    void focusedDungeonConnectorsSkipGuidesBetweenActionsAndAfterTheSecret() {
        int action = Waypoint.FLAG_SKIP_ON_MINE;
        WaypointGroup group = groupWith(
                waypointAt(0, 64, 0, action),
                waypointAt(9, 70, 4, Waypoint.FLAG_SUBWAYPOINT),
                waypointAt(1, 64, 0, action | Waypoint.FLAG_SUBWAYPOINT),
                waypointAt(8, 70, 4, Waypoint.FLAG_SUBWAYPOINT),
                waypointAt(2, 64, 0, action));
        group.advancePast(0);
        assertEquals(List.of("0-2"), focusedDungeonRouteLineSegments(group, false));
        group.advancePast(2);
        assertEquals(List.of("2-4"), focusedDungeonRouteLineSegments(group, false));
    }

    @Test
    void anImportedStepPathIsDrawnInsteadOfTheStraightConnector() {
        int action = Waypoint.FLAG_SKIP_ON_INTERACT;
        int guide = Waypoint.FLAG_SUBWAYPOINT | Waypoint.FLAG_SMALL_SUBWAYPOINT;
        WaypointGroup group = groupWith(
                waypointAt(0, 64, 0, action),
                waypointAt(1, 64, 0, action | Waypoint.FLAG_SUBWAYPOINT),
                waypointAt(2, 64, 0, guide),
                waypointAt(3, 64, 0, guide | Waypoint.FLAG_DISABLED),
                waypointAt(4, 64, 0, guide),
                waypointAt(5, 64, 0, guide),
                waypointAt(9, 64, 0, action));
        assertEquals(List.of("2-4", "4-5"), focusedDungeonRouteLineSegments(group, false));
        group.advancePast(0);
        assertEquals(List.of("2-4", "4-5"), focusedDungeonRouteLineSegments(group, false));
        group.advancePast(1);
        assertEquals(List.of("1-6"), focusedDungeonRouteLineSegments(group, false),
                "a step without a path keeps the plain connector");
    }

    @Test
    void namedMembersOfTheOpenStepKeepTheirLabels() {
        int sub = Waypoint.FLAG_SUBWAYPOINT;
        WaypointGroup group = groupWith(
                waypoint(Waypoint.FLAG_SKIP_ON_INTERACT | Waypoint.FLAG_DUNGEON_SUPERBOOM),
                waypoint(sub | Waypoint.FLAG_SKIP_ON_STAND | Waypoint.FLAG_DUNGEON_ETHERWARP),
                new Waypoint(1, 64, 1, "Item", Waypoint.DEFAULT_COLOR,
                        sub | Waypoint.FLAG_SKIP_ON_STAND | Waypoint.FLAG_DUNGEON_ITEM
                                | Waypoint.FLAG_DUNGEON_SECRET, 0.0),
                new Waypoint(1, 64, 1, "Chest", Waypoint.DEFAULT_COLOR,
                        Waypoint.FLAG_SKIP_ON_INTERACT | Waypoint.FLAG_DUNGEON_SECRET, 0.0));
        group.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        group.setVisibleMainSteps(1);

        assertTrue(WaypointWorldRenderer.isFocusedDungeonRouteLabel(group, 2), "Item in the open step");
        assertFalse(WaypointWorldRenderer.isFocusedDungeonRouteLabel(group, 1), "unnamed etherwarp stays quiet");
        assertFalse(WaypointWorldRenderer.isFocusedDungeonRouteLabel(group, 3), "next step is not open yet");
    }

    @Test
    void dungeonLabelsOnlySurfaceTheFocusedPairAndNeverInventNumericNames() {
        WaypointGroup group = groupWith(waypoint(0), waypoint(0), waypoint(0));

        assertTrue(WaypointWorldRenderer.isFocusedDungeonRouteLabel(group, 0));
        assertFalse(WaypointWorldRenderer.isFocusedDungeonRouteLabel(group, 1));
        group.advancePast(0);
        assertTrue(WaypointWorldRenderer.isFocusedDungeonRouteLabel(group, 0));
        assertTrue(WaypointWorldRenderer.isFocusedDungeonRouteLabel(group, 1));
        assertFalse(WaypointWorldRenderer.isFocusedDungeonRouteLabel(group, 2));

        assertFalse(WaypointRenderer.shouldShowDungeonWaypointName(waypoint(0)));
        assertTrue(WaypointRenderer.shouldShowDungeonWaypointName(
                new Waypoint(1, 64, 1, "TP", Waypoint.DEFAULT_COLOR, 0, 0.0)));
    }

    @Test
    void routeLineTraversalStreamsDenseRoutesInOrder() {
        WaypointGroup group = WaypointGroup.create("Dense Render Test", "hub");
        group.setLoadMode(WaypointGroup.LoadMode.STATIC);
        for (int i = 0; i < 2_048; i++) {
            group.add(waypointAt(i, 64, 0, 0));
        }

        int[] segmentCount = { 0 };
        int[] lastFrom = { -1 };
        int[] lastTo = { -1 };
        WaypointWorldRenderer.forEachRouteLineSegment(group, false, i -> true, (from, to) -> {
            segmentCount[0]++;
            lastFrom[0] = from;
            lastTo[0] = to;
        });

        assertEquals(2_047, segmentCount[0]);
        assertEquals(2_046, lastFrom[0]);
        assertEquals(2_047, lastTo[0]);
    }

    @Test
    void unlimitedPreviousRouteLineVisibilityDoesNotStopAtThirtyTwoSteps() {
        WaypointGroup group = WaypointGroup.create("Long Sequence", "hub");
        for (int i = 0; i < 80; i++) {
            group.add(waypointAt(i, 64, 0, 0));
        }
        group.setCurrentIndex(79);
        List<Integer> endpoints = new ArrayList<>();

        WaypointWorldRenderer.forEachRouteLineSegment(
                group, false,
                new SequenceVisibility(
                        SequenceVisibility.ALL, true, 32),
                false, i -> true, (from, to) -> endpoints.add(to));

        assertEquals(79, endpoints.size());
        assertEquals(1, endpoints.get(0));
        assertEquals(79, endpoints.get(endpoints.size() - 1));
    }

    @Test
    void subwaypointShapeBoundsConvertsAcceptedLocalShapeToWorldBounds() {
        Waypoint subwaypoint = waypointAt(10, 64, -5, Waypoint.FLAG_SUBWAYPOINT);

        AABB actual = WaypointWorldRenderer.blockShapeWaypointBounds(subwaypoint,
                new AABB(0.25, 0.0, 0.125, 0.75, 0.5, 0.875));

        assertAabbEquals(new AABB(10.25, 64.0, -4.875, 10.75, 64.5, -4.125), actual);
    }

    @Test
    void tinySubwaypointShapeBoundsRejectsPartialBlockShape() {
        Waypoint tinySubwaypoint = waypointAt(10, 64, -5,
                Waypoint.FLAG_SUBWAYPOINT | Waypoint.FLAG_SMALL_SUBWAYPOINT);
        Waypoint tinyInteractSubwaypoint = waypointAt(10, 64, -5,
                Waypoint.FLAG_SUBWAYPOINT
                        | Waypoint.FLAG_SMALL_SUBWAYPOINT
                        | Waypoint.FLAG_SKIP_ON_INTERACT);
        AABB partialShape = new AABB(0.25, 0.0, 0.125, 0.75, 0.5, 0.875);

        assertFalse(WaypointWorldRenderer.usesBlockShapeBounds(tinySubwaypoint));
        assertNull(WaypointWorldRenderer.blockShapeWaypointBounds(tinySubwaypoint, partialShape));
        assertFalse(WaypointWorldRenderer.usesBlockShapeBounds(tinyInteractSubwaypoint));
        assertNull(WaypointWorldRenderer.blockShapeWaypointBounds(tinyInteractSubwaypoint, partialShape));
    }

    @Test
    void subwaypointShapeBoundsRejectsFullInvalidAndMainWaypointShapes() {
        Waypoint subwaypoint = waypointAt(10, 64, -5, Waypoint.FLAG_SUBWAYPOINT);
        Waypoint mainWaypointWithStyleFlags = waypointAt(10, 64, -5,
                Waypoint.FLAG_SMALL_SUBWAYPOINT | Waypoint.FLAG_FILLED_SUBWAYPOINT);
        AABB partialShape = new AABB(0.25, 0.0, 0.25, 0.75, 0.5, 0.75);

        assertNull(WaypointWorldRenderer.blockShapeWaypointBounds(mainWaypointWithStyleFlags, partialShape));
        assertNull(WaypointWorldRenderer.blockShapeWaypointBounds(subwaypoint,
                new AABB(0.0, 0.0, 0.0, 1.0, 1.0, 1.0)));
        assertNull(WaypointWorldRenderer.blockShapeWaypointBounds(subwaypoint,
                new AABB(0.0, 0.0, 0.0, 0.0, 1.0, 1.0)));
        assertNull(WaypointWorldRenderer.blockShapeWaypointBounds(subwaypoint,
                new AABB(0.0, 0.0, 0.0, Double.NaN, 1.0, 1.0)));
    }

    @Test
    void blockShapeWaypointBoundsAcceptsBlockTriggerWaypointShapes() {
        Waypoint interactWaypoint = waypointAt(10, 64, -5, Waypoint.FLAG_SKIP_ON_INTERACT);
        Waypoint mineWaypoint = waypointAt(10, 64, -5, Waypoint.FLAG_SKIP_ON_MINE);
        AABB localBounds = new AABB(0.375, 0.125, 0.25, 0.625, 0.875, 0.75);

        AABB interactBounds = WaypointWorldRenderer.blockShapeWaypointBounds(
                interactWaypoint, localBounds);
        AABB mineBounds = WaypointWorldRenderer.blockShapeWaypointBounds(mineWaypoint, localBounds);

        AABB expected = new AABB(10.375, 64.125, -4.75, 10.625, 64.875, -4.25);
        assertAabbEquals(expected, interactBounds);
        assertAabbEquals(expected, mineBounds);
    }

    @Test
    void lineOfSightSamplePointCoversCenterAndAllCorners() {
        AABB bounds = new AABB(1.0, 2.0, 3.0, 5.0, 8.0, 13.0);

        assertEquals("3.0,5.0,8.0", vecKey(WaypointWorldRenderer.lineOfSightSamplePoint(bounds, 0)));

        Set<String> corners = new HashSet<>();
        for (int i = 1; i <= 8; i++) {
            corners.add(vecKey(WaypointWorldRenderer.lineOfSightSamplePoint(bounds, i)));
        }

        assertEquals(8, corners.size());
        assertTrue(corners.contains("1.0,2.0,3.0"));
        assertTrue(corners.contains("5.0,2.0,3.0"));
        assertTrue(corners.contains("1.0,8.0,3.0"));
        assertTrue(corners.contains("5.0,8.0,3.0"));
        assertTrue(corners.contains("1.0,2.0,13.0"));
        assertTrue(corners.contains("5.0,2.0,13.0"));
        assertTrue(corners.contains("1.0,8.0,13.0"));
        assertTrue(corners.contains("5.0,8.0,13.0"));
    }

    @Test
    void lineOfSightAcceptsAHitAtTheSampleIndependentOfCameraDistance() {
        var sample = new Vec3(10.5, 64.0, -4.5);

        assertTrue(WaypointWorldRenderer.lineOfSightHitReachesSample(
                new Vec3(10.5, 63.995, -4.5), sample));
        assertFalse(WaypointWorldRenderer.lineOfSightHitReachesSample(
                new Vec3(10.5, 63.98, -4.5), sample));
    }

    @Test
    void waypointBoxBoundsAlignsTinyFallbackToSixteenthTextureCell() {
        int flags = Waypoint.FLAG_SUBWAYPOINT | Waypoint.FLAG_SMALL_SUBWAYPOINT;
        Waypoint smallSubwaypoint = new Waypoint(10, 64, -5,
                "", Waypoint.DEFAULT_COLOR, flags, 0.0,
                TempMode.NONE, 0L,
                10 * Waypoint.PRECISE_SCALE,
                64 * Waypoint.PRECISE_SCALE,
                -5 * Waypoint.PRECISE_SCALE);

        AABB actual = WaypointRenderer.waypointBoxBounds(null, smallSubwaypoint);

        assertAabbEquals(new AABB(10.0, 64.0, -5.0, 10.0625, 64.0625, -4.9375), actual);
    }

    @Test
    void waypointBoxBoundsIgnoresSubwaypointStyleFlagsOnMainWaypoints() {
        Waypoint mainWaypointWithStyleFlags = waypointAt(10, 64, -5,
                Waypoint.FLAG_SMALL_SUBWAYPOINT | Waypoint.FLAG_FILLED_SUBWAYPOINT);

        AABB actual = WaypointRenderer.waypointBoxBounds(null, mainWaypointWithStyleFlags);

        assertAabbEquals(new AABB(10.0, 64.0, -5.0, 11.0, 65.0, -4.0), actual);
    }

    @Test
    void renderAnchorUsesBoxCenterAfterSubwaypointBecomesMainWaypoint() {
        Waypoint promotedWaypoint = new Waypoint(39, 98, 54,
                "e", Waypoint.DEFAULT_COLOR, 0, 0.0,
                TempMode.NONE, 0L,
                39 * Waypoint.PRECISE_SCALE + 14,
                98 * Waypoint.PRECISE_SCALE,
                54 * Waypoint.PRECISE_SCALE + 1);
        double[] anchor = new double[6];

        WaypointWorldRenderer.populateWaypointRenderAnchor(null, promotedWaypoint, anchor);

        assertEquals(39.5, anchor[0]);
        assertEquals(98.5, anchor[1]);
        assertEquals(54.5, anchor[2]);
    }

    @Test
    void onScreenCheckAcceptsInclusiveScreenEdgesOnlyForFiniteCoordinates() {
        assertTrue(WaypointWorldRenderer.isOnScreen(0.0, 0.0, 800, 600));
        assertTrue(WaypointWorldRenderer.isOnScreen(800.0, 600.0, 800, 600));

        assertFalse(WaypointWorldRenderer.isOnScreen(-0.1, 100.0, 800, 600));
        assertFalse(WaypointWorldRenderer.isOnScreen(100.0, -0.1, 800, 600));
        assertFalse(WaypointWorldRenderer.isOnScreen(800.1, 100.0, 800, 600));
        assertFalse(WaypointWorldRenderer.isOnScreen(100.0, 600.1, 800, 600));
        assertFalse(WaypointWorldRenderer.isOnScreen(Double.NaN, 100.0, 800, 600));
        assertFalse(WaypointWorldRenderer.isOnScreen(100.0, Double.POSITIVE_INFINITY, 800, 600));
        assertFalse(WaypointWorldRenderer.isOnScreen(0.0, 0.0, 0, 600));
        assertFalse(WaypointWorldRenderer.isOnScreen(0.0, 0.0, 800, 0));
    }

    @Test
    void labelScaleUsesUserScaleWhenDistanceScalingIsDisabled() {
        assertFloatEquals(1.25f,
                WaypointRenderer.labelScaleForDepth(12.0, 70.0f, false, 1.25));
        assertFloatEquals(4.0f,
                WaypointRenderer.labelScaleForDepth(12.0, 70.0f, false, 12.0));
        assertFloatEquals(1.0f,
                WaypointRenderer.labelScaleForDepth(12.0, 70.0f, false, Double.NaN));
    }

    @Test
    void labelScaleTracksDepthAndFovWhenDistanceScalingIsEnabled() {
        assertFloatEquals(1.0f,
                WaypointRenderer.labelScaleForDepth(24.0, 70.0f, true, 1.0));
        assertFloatEquals(1.0f,
                WaypointRenderer.labelScaleForDepth(12.0, 70.0f, true, 1.0));
        assertFloatEquals(0.5f,
                WaypointRenderer.labelScaleForDepth(48.0, 70.0f, true, 1.0));
        assertFloatEquals(1.0f,
                WaypointRenderer.labelScaleForDepth(0.0, 70.0f, true, 1.0));
    }

    @Test
    void distanceScaledLabelsNeverExceedConfiguredSizeAtCloseRange() {
        assertFloatEquals(2.0f,
                WaypointRenderer.labelScaleForDepth(1.0, 70.0f, true, 2.0));
        assertFloatEquals(1.0f,
                WaypointRenderer.labelScaleForDepth(48.0, 70.0f, true, 2.0));
    }

    @Test
    void staticTracerTargetsNearestVisibleWaypoint() {
        Waypoint nearestHidden = waypointAt(1, 64, 0, 0);
        Waypoint nearestVisible = waypointAt(4, 64, 0, 0);
        Waypoint far = waypointAt(20, 64, 0, 0);
        WaypointGroup group = groupWith(far, nearestHidden, nearestVisible);
        group.setLoadMode(WaypointGroup.LoadMode.STATIC);

        assertEquals(group.get(1), TracerRenderer.nearestStaticTracerTarget(
                group, 0.5, 64.5, 0.5, 0.0, false, 0.0));
        group.setWaypointDisabled(1, true);
        assertEquals(group.get(2), TracerRenderer.nearestStaticTracerTarget(
                group, 0.5, 64.5, 0.5, 0.0, false, 0.0));
        assertEquals(group.get(2), TracerRenderer.nearestStaticTracerTarget(
                group, 0.5, 64.5, 0.5, 4.0, false, 0.0));

        group.markStaticWaypointReached(2);
        assertEquals(group.get(0), TracerRenderer.nearestStaticTracerTarget(
                group, 0.5, 64.5, 0.5, 4.0, true, 0.0));
        assertNull(TracerRenderer.nearestStaticTracerTarget(
                group, 0.5, 64.5, 0.5, 4.0, true, 100.0));
    }

    @Test
    void contextProgressFollowsEachEnabledMainStageAndSubwaypointsShareTheirParent() {
        var group = groupWith(waypointAt(0, 64, 0, 0),
                waypointAt(1, 64, 0, Waypoint.FLAG_DISABLED),
                waypointAt(2, 64, 0, 0),
                waypointAt(3, 64, 0, Waypoint.FLAG_SUBWAYPOINT),
                waypointAt(4, 64, 0, 0));
        group.setLoadMode(WaypointGroup.LoadMode.SEQUENCE);
        group.setCurrentIndex(2);
        assertEquals("0.0%", WaypointRenderer.routeProgressText(group, 0));
        assertEquals("33.3%", WaypointRenderer.routeProgressText(group, 2));
        assertEquals("33.3%", WaypointRenderer.routeProgressText(group, 3));
        assertEquals("66.7%", WaypointRenderer.routeProgressText(group, 4));
        group.setLoadMode(WaypointGroup.LoadMode.STATIC);
        assertEquals(WaypointRenderer.routeProgressText(group), WaypointRenderer.routeProgressText(group, 0));
        assertEquals(WaypointRenderer.routeProgressText(group), WaypointRenderer.routeProgressText(group, 4));
    }

    @Test
    void waypointNamePlaceholdersUseLiveLabelContextAndPreserveUnknownTokens() {
        var point = new Waypoint(0, 64, 0, "{route}: {index}/{total} {distance} {unknown}", 0, 0, 0);
        var group = groupWith(waypointAt(0, 64, 0, 0), point,
                waypointAt(2, 64, 0, Waypoint.FLAG_SUBWAYPOINT));
        var config = new WaypointerConfig();
        config.setShowWaypointNames(true);
        assertEquals(List.of(group.name() + ": 2/2 12m {unknown}"),
                WaypointRenderer.labelRows(config, group, 1, point, false, "current", 12.9, null));
        assertEquals("{route}: {index}/{total} {distance} {unknown}", point.name());
    }

    @Test
    void unnamedWaypointsCanDropTheirNumberWhileNamedOnesKeepTheirName() {
        var named = new Waypoint(1, 64, 0, "Chest", 0, 0, 0);
        var unnamed = waypointAt(0, 64, 0, 0);
        var group = groupWith(unnamed, named);
        var config = new WaypointerConfig();
        config.setShowWaypointDistances(false);
        assertEquals(List.of("#1"),
                WaypointRenderer.labelRows(config, group, 0, unnamed, true, "current", 4, null));

        config.setNumberUnnamedWaypoints(false);
        assertEquals(List.of(),
                WaypointRenderer.labelRows(config, group, 0, unnamed, true, "current", 4, null));
        assertEquals(List.of("Chest"),
                WaypointRenderer.labelRows(config, group, 1, named, true, "next", 4, null));
    }

    @Test
    void irisFallbackMovesWaypointOutlinesToTheHudWithoutSuppressingFills() {
        assertTrue(WaypointWorldRenderer.worldBoxOutlinesEnabled(
                WaypointerConfig.BoxStyle.OUTLINED, false));
        assertFalse(WaypointWorldRenderer.worldBoxOutlinesEnabled(
                WaypointerConfig.BoxStyle.OUTLINED, true));
        assertFalse(WaypointWorldRenderer.worldBoxOutlinesEnabled(
                WaypointerConfig.BoxStyle.FILLED, false));
        assertEquals(WaypointerConfig.BoxStyle.OUTLINED,
                WaypointWorldRenderer.hudFallbackBoxStyle(WaypointerConfig.BoxStyle.FILLED));
        assertEquals(WaypointerConfig.BoxStyle.FILLED_OUTLINED,
                WaypointWorldRenderer.hudFallbackBoxStyle(
                        WaypointerConfig.BoxStyle.FILLED_OUTLINED));
        assertEquals(WaypointerConfig.BoxStyle.OUTLINED,
                WaypointWorldRenderer.hudFallbackBoxStyle(WaypointerConfig.BoxStyle.PAINT));
    }

    @Test
    void boxStylesSelectOnlyTheirNamedWorldPasses() {
        assertTrue(WaypointWorldRenderer.boxStyleDrawsOutline(WaypointerConfig.BoxStyle.OUTLINED));
        assertFalse(WaypointWorldRenderer.boxStyleDrawsRgbFill(WaypointerConfig.BoxStyle.OUTLINED));

        assertFalse(WaypointWorldRenderer.boxStyleDrawsOutline(WaypointerConfig.BoxStyle.FILLED));
        assertTrue(WaypointWorldRenderer.boxStyleDrawsRgbFill(WaypointerConfig.BoxStyle.FILLED));

        assertTrue(WaypointWorldRenderer.boxStyleDrawsOutline(
                WaypointerConfig.BoxStyle.FILLED_OUTLINED));
        assertTrue(WaypointWorldRenderer.boxStyleDrawsRgbFill(
                WaypointerConfig.BoxStyle.FILLED_OUTLINED));

        assertFalse(WaypointWorldRenderer.boxStyleDrawsOutline(WaypointerConfig.BoxStyle.PAINT));
        assertFalse(WaypointWorldRenderer.boxStyleDrawsRgbFill(WaypointerConfig.BoxStyle.PAINT));
    }

    @Test
    void hideBeaconWaypointsDisappearAsSoonAsProgressMovesPastThem() {
        Waypoint hidden = waypoint(Waypoint.FLAG_HIDE_BEACON);

        assertFalse(WaypointWorldRenderer.shouldForceHideReachedWaypoint(1, 1, hidden));
        assertTrue(WaypointWorldRenderer.shouldForceHideReachedWaypoint(1, 2, hidden));
        assertFalse(WaypointWorldRenderer.shouldForceHideReachedWaypoint(1, 2, waypoint(0)));
    }

    @Test
    void dungeonLinesAndTracersUseDungeonDefaultsIndependently() {
        WaypointerConfig config = new WaypointerConfig();
        DungeonConfig dungeonConfig = new DungeonConfig();
        WaypointGroup normal = groupWith(waypoint(0));
        WaypointGroup dungeon = groupWith(waypoint(0));
        dungeon.setZoneId("altar");
        dungeon.setRouteKind(WaypointGroup.RouteKind.DUNGEON);

        config.setShowRouteLines(false);
        config.setShowTracer(true);
        assertFalse(WaypointWorldRenderer.routeLinesEnabled(normal, config, dungeonConfig));
        assertTrue(WaypointWorldRenderer.routeLinesEnabled(dungeon, config, dungeonConfig));
        assertTrue(TracerRenderer.tracersEnabled(normal, config, dungeonConfig));
        assertFalse(TracerRenderer.tracersEnabled(dungeon, config, dungeonConfig));

        config.setShowRouteLines(true);
        config.setShowTracer(false);
        dungeonConfig.setShowDungeonRouteLines(false);
        dungeonConfig.setShowDungeonTracers(true);
        assertTrue(WaypointWorldRenderer.routeLinesEnabled(normal, config, dungeonConfig));
        assertFalse(WaypointWorldRenderer.routeLinesEnabled(dungeon, config, dungeonConfig));
        assertFalse(TracerRenderer.tracersEnabled(normal, config, dungeonConfig));
        assertTrue(TracerRenderer.tracersEnabled(dungeon, config, dungeonConfig));
    }

    @Test
    void zoneStyleRouteLinesOutrankTheDungeonSetting() {
        WaypointerConfig config = new WaypointerConfig();
        DungeonConfig dungeonConfig = new DungeonConfig();
        WaypointGroup dungeon = groupWith(waypoint(0));
        dungeon.setZoneId("altar");
        dungeon.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        config.setShowRouteLines(false);
        dungeonConfig.setShowDungeonRouteLines(false);
        assertFalse(WaypointWorldRenderer.routeLinesEnabled(dungeon, config, dungeonConfig));

        config.setZoneStyle(com.babbur.waypointer.config.WaypointStyles.zoneKeys("altar").getFirst(),
                com.babbur.waypointer.core.WaypointStyle.EMPTY.with("showRouteLines", true));
        assertTrue(WaypointWorldRenderer.routeLinesEnabled(dungeon, config, dungeonConfig));
    }

    @Test
    void pathfindingFallsBackToTheTracerWhenNoWalkingRouteIsDrawn() {
        WaypointerConfig config = new WaypointerConfig();
        DungeonConfig dungeonConfig = new DungeonConfig();
        dungeonConfig.setShowDungeonTracers(false);
        WaypointGroup dungeon = groupWith(waypoint(0), waypoint(1));
        dungeon.setZoneId("altar");
        dungeon.setRouteKind(WaypointGroup.RouteKind.DUNGEON);
        assertFalse(TracerRenderer.tracersEnabled(dungeon, config, dungeonConfig));

        config.setShowDungeonEntryPathToFirstWaypoint(true);
        assertTrue(TracerRenderer.tracersEnabled(dungeon, config, dungeonConfig));
        dungeon.setCurrentIndex(1);
        assertFalse(TracerRenderer.tracersEnabled(dungeon, config, dungeonConfig),
                "only the first waypoint is pathfound unless all of them are");
        config.setShowDungeonEntryPathToFollowingWaypoints(true);
        assertTrue(TracerRenderer.tracersEnabled(dungeon, config, dungeonConfig));

        assertFalse(TracerRenderer.dungeonTracersChosen(dungeon, dungeonConfig),
                "a stand-in tracer gives way to the path");
        dungeonConfig.setShowDungeonTracers(true);
        assertTrue(TracerRenderer.dungeonTracersChosen(dungeon, dungeonConfig),
                "tracers switched on keep drawing next to the path");
    }

    @Test
    void beaconAnimationMatchesVanillaPartialTickTiming() {
        assertFloatEquals(39.75f,
                WaypointWorldRenderer.beaconAnimationTime(39L, 0.75f));
        assertFloatEquals(0.25f,
                WaypointWorldRenderer.beaconAnimationTime(40L, 0.25f));
        assertFloatEquals(39.5f,
                WaypointWorldRenderer.beaconAnimationTime(-1L, 0.5f));
        assertFloatEquals(-45.0f, WaypointWorldRenderer.beaconRotationDegrees(0.0f));
        assertFloatEquals(0.0f, WaypointWorldRenderer.beaconRotationDegrees(20.0f));
    }

    @Test
    void beaconRadiusMatchesVanillaDistanceAndSpyglassRules() {
        Waypoint waypoint = waypointAt(0, 64, 0, 0);
        var near = new Vec3(1.5, 64, 1.5);
        var far = new Vec3(192.5, 64, 0.5);

        assertFloatEquals(1.0f,
                WaypointWorldRenderer.beaconTextureRadiusScale(waypoint, near, false));
        assertFloatEquals(2.0f,
                WaypointWorldRenderer.beaconTextureRadiusScale(waypoint, far, false));
        assertFloatEquals(1.0f,
                WaypointWorldRenderer.beaconTextureRadiusScale(waypoint, far, true));
        assertFloatEquals(1.0f,
                WaypointWorldRenderer.beaconTextureRadiusScale(waypoint, null, false));
    }

    @Test
    void beaconTopUsesVanillaTwoThousandFortyEightBlockReach() {
        assertFloatEquals(2112.0f,
                WaypointWorldRenderer.beaconBeamTop(64.0f, 64.0f, 320));
        assertFloatEquals(2304.0f,
                WaypointWorldRenderer.beaconBeamTop(256.0f, -64.0f, 320));
        assertFloatEquals(321.0f,
                WaypointWorldRenderer.beaconBeamTop(-4096.0f, 320.0f, 320));
    }

    private static WaypointGroup groupWith(Waypoint... waypoints) {
        WaypointGroup group = WaypointGroup.create("Render Test", "hub");
        for (Waypoint waypoint : waypoints) {
            group.add(waypoint);
        }
        return group;
    }

    private static Waypoint waypoint(int flags) {
        return new Waypoint(1, 64, 1, "", Waypoint.DEFAULT_COLOR, flags, 0.0);
    }

    private static Waypoint waypointAt(int x, int y, int z, int flags) {
        return new Waypoint(x, y, z, "", Waypoint.DEFAULT_COLOR, flags, 0.0);
    }

    private static List<String> routeLineSegments(WaypointGroup group, boolean depthCheckedPass) {
        List<String> segments = new ArrayList<>();
        WaypointWorldRenderer.forEachRouteLineSegment(group, depthCheckedPass, i -> true,
                (from, to) -> segments.add(from + "-" + to));
        return segments;
    }

    private static List<String> focusedDungeonRouteLineSegments(
            WaypointGroup group, boolean depthCheckedPass) {
        List<String> segments = new ArrayList<>();
        WaypointWorldRenderer.forEachFocusedDungeonRouteLineSegment(
                group, depthCheckedPass, i -> true,
                (from, to) -> segments.add(from + "-" + to));
        return segments;
    }

    private static void assertAabbEquals(AABB expected, AABB actual) {
        assertEquals(expected.minX, actual.minX, 0.0001);
        assertEquals(expected.minY, actual.minY, 0.0001);
        assertEquals(expected.minZ, actual.minZ, 0.0001);
        assertEquals(expected.maxX, actual.maxX, 0.0001);
        assertEquals(expected.maxY, actual.maxY, 0.0001);
        assertEquals(expected.maxZ, actual.maxZ, 0.0001);
    }

    private static void assertFloatEquals(float expected, float actual) {
        assertTrue(Math.abs(expected - actual) < 0.0001f,
                "expected " + expected + " but was " + actual);
    }

    @Test
    void boxEdgePassingBehindTheCameraIsCutAtTheNearDepth() {
        double fraction = WaypointRenderer.nearClipFraction(2.0, -0.6, 0.05);
        assertEquals(0.75, fraction, 1.0e-9);
        assertEquals(0.05, 2.0 + (-0.6 - 2.0) * fraction, 1.0e-9, "the cut point lies at the near depth");
        assertTrue(Double.isNaN(WaypointRenderer.nearClipFraction(0.04, -1.0, 0.05)),
                "an edge whose nearer end is inside the near depth is not drawn");
        assertTrue(Double.isNaN(WaypointRenderer.nearClipFraction(2.0, 0.5, 0.05)),
                "an edge that does not pass behind the camera has no cut point");
        assertTrue(Double.isNaN(WaypointRenderer.nearClipFraction(Double.NaN, -1.0, 0.05)));
    }

    private static String vecKey(Vec3 vec) {
        return vec.x + "," + vec.y + "," + vec.z;
    }
}
