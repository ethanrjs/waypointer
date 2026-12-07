package com.babbur.waypointer.render.gpu;

import com.babbur.waypointer.config.ResolvedStyle;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.crystal.CompassMarkerState;
import com.babbur.waypointer.config.WaypointStyles;
import com.babbur.waypointer.render.PointStyleIndex;
import com.babbur.waypointer.render.WaypointSkipFade;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;
import java.util.Map;

public final class SceneKeyFactory {

    static final double REBASE_DISTANCE_BLOCKS = 128.0;

    private final OverlayRendererOptions options;
    private Object originLevelIdentity;
    private int originX;
    private int originY;
    private int originZ;
    private boolean hasOrigin;

    public SceneKeyFactory(OverlayRendererOptions options) {
        this.options = Objects.requireNonNull(options, "options");
    }

    /**
     * Everything every route's static geometry depends on: mesh origin, level, base settings,
     * which geometry passes run at all ({@code staticGates}), runtime paint and compass state.
     * A change here rebuilds every route.
     */
    public SceneKey buildGlobal(WaypointerConfig config, Vec3 camera, Object levelIdentity,
                                int levelMinY, int levelMaxY, long staticGates,
                                WaypointPaint runtimePaintOverride) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(camera, "camera");
        updateOrigin(camera, levelIdentity);
        SceneKey.Builder key = SceneKey.builder()
                .origin(originX, originY, originZ)
                .levelIdentity(levelIdentity)
                .mix(levelMinY)
                .mix(levelMaxY)
                .mix(staticGates);
        mixPaint(key, runtimePaintOverride);
        key.mixEnum(options.occlusion());
        mixGlobal(key, config);
        mixStyle(key, config);
        key.mix(CompassMarkerState.version());
        return key.finish();
    }

    /**
     * One route's part of the scene: its content and progress, styles, skip fade and its own
     * visibility fingerprints. Only routes whose value changes rebuild their static geometry.
     * Observes the route's skip fade, so call it once per route per frame.
     */
    public long groupKey(WaypointGroup group, WaypointerConfig config, Map<ResolvedStyle, Long> styleHashes,
                         long occlusionFingerprint, long worldVisibilityFingerprint,
                         long blockShapeFingerprint) {
        return groupKey(groupState(group, config, styleHashes),
                occlusionFingerprint, worldVisibilityFingerprint, blockShapeFingerprint);
    }

    /**
     * The part of a route's key that needs no walk of the route: its content and progress, display
     * settings, styles and skip fade. The visibility fingerprints read all of these, so they are
     * also what a kept fingerprint is good for. Observes the route's skip fade, so call it once per
     * route per frame.
     */
    public long groupState(WaypointGroup group, WaypointerConfig config, Map<ResolvedStyle, Long> styleHashes) {
        SceneKey.Builder key = SceneKey.builder();
        WaypointSkipFade fade = WaypointSkipFade.observe(group, config);
        key.mix(fade != null && fade.active());
        mixGroup(key, group);
        key.mix(styleHash(styleHashes, WaypointStyles.resolve(config, group, null)));
        key.mix(WaypointStyles.routeColorOverride(config, group));
        if (group.hasWaypointStyleOverrides()) key.mix(pointStylesHash(styleHashes, config, group));
        return key.finish().hash();
    }

    /** A route's key from its {@link #groupState} and its visibility fingerprints. */
    public static long groupKey(long groupState, long occlusionFingerprint, long worldVisibilityFingerprint,
                                long blockShapeFingerprint) {
        return SceneKey.builder().mix(groupState)
                .mix(occlusionFingerprint).mix(worldVisibilityFingerprint).mix(blockShapeFingerprint)
                .finish().hash();
    }

    /** The whole scene's key, for drawing and equality, from the global key and every route's key. */
    public static SceneKey combine(SceneKey global, long[] groupKeys) {
        return combine(global, groupKeys, groupKeys.length);
    }

    /** As above, from the first {@code count} keys. */
    public static SceneKey combine(SceneKey global, long[] groupKeys, int count) {
        SceneKey.Builder key = SceneKey.builder()
                .origin(global.originX(), global.originY(), global.originZ())
                .levelIdentity(global.levelIdentity())
                .mix(global.hash())
                .mix(count);
        for (int i = 0; i < count; i++) key.mix(groupKeys[i]);
        return key.finish();
    }

    public void reset() {
        hasOrigin = false;
        originLevelIdentity = null;
        originX = 0;
        originY = 0;
        originZ = 0;
    }

    private void updateOrigin(Vec3 camera, Object levelIdentity) {
        if (!hasOrigin
                || levelIdentity != originLevelIdentity
                || outsideRebaseDistance(camera.x, originX)
                || outsideRebaseDistance(camera.y, originY)
                || outsideRebaseDistance(camera.z, originZ)) {
            originX = SceneKey.originFor(camera.x);
            originY = SceneKey.originFor(camera.y);
            originZ = SceneKey.originFor(camera.z);
            originLevelIdentity = levelIdentity;
            hasOrigin = true;
        }
    }

    private static boolean outsideRebaseDistance(double cameraCoordinate, int originCoordinate) {
        return Math.abs(cameraCoordinate - originCoordinate) >= REBASE_DISTANCE_BLOCKS;
    }

    /** The settings every route's geometry reads that no style layer can change. */
    static void mixGlobal(SceneKey.Builder key, WaypointerConfig config) {
        key.mix(config.sequenceVisibility().previous())
                .mix(config.sequenceVisibility().current())
                .mix(config.sequenceVisibility().next())
                .mix(config.keepSubwaypointsVisibleUntilNextWaypoint())
                .mix(config.hideReachedStaticWaypointsUntilCycleComplete())
                .mix(config.showCompleted());
    }

    /** The style properties geometry reads. */
    static void mixStyle(SceneKey.Builder key, ResolvedStyle style) {
        key.mixEnum(style.effectiveBoxStyle());
        mixPaint(key, style.waypointPainterDefaultPaint());
        key.mixEnum(style.beaconBeamMode())
                .mix(style.useBeaconBeamTextures())
                .mix(style.beaconBeamExtendsBelowWaypoint())
                .mix(style.beaconOpacity())
                .mix(style.waypointOutlineOpacity())
                .mix(style.waypointOutlineThickness())
                .mix(style.waypointOutlineColor())
                .mix(style.matchWaypointOutlineToWaypointColor())
                .mix(style.waypointMarkerScale());
        key.mix(style.waypointSkipFadeMs());
        key.mix(style.colorSequenceWaypointsByRole())
                .mix(style.sequencePreviousWaypointColor())
                .mix(style.sequenceCurrentWaypointColor())
                .mix(style.sequenceNextWaypointColor())
                .mix(style.dimSequenceContextWaypoints())
                .mix(style.hideWaypointsNearPlayer())
                .mix(style.hideWaypointsNearRadius())
                .mix(style.maxStaticWaypointRenderDistance());
        key.mix(style.routeMinRenderDistance()).mix(style.routeMaxRenderDistance())
                .mix(style.showRouteLines()).mix(style.routeLineWidth()).mix(style.routeLineOpacity())
                .mix(style.routeLineDashed()).mix(style.routeLineColor()).mix(style.useEtherwarpHeight()).mix(style.lineOfSightOnly())
                .mix(style.beaconWidthScale()).mix(style.beaconMotionSpeed())
                .mix(style.completedWaypointOpacity()).mix(style.currentWaypointOpacity())
                .mix(style.upcomingWaypointOpacity()).mix(style.sequenceContextOpacity())
                .mix(style.sequencePreviousOpacity());
    }

    /**
     * Every distinct point style the route resolves, folded into one value. Points with the same
     * style override resolve alike and their own colours are part of the route's content version,
     * so one point per style is enough.
     */
    private static long pointStylesHash(Map<ResolvedStyle, Long> styleHashes, WaypointerConfig config,
                                        WaypointGroup group) {
        SceneKey.Builder points = SceneKey.builder();
        for (Waypoint waypoint : PointStyleIndex.representatives(group)) {
            points.mix(styleHash(styleHashes, WaypointStyles.resolve(config, group, waypoint)));
        }
        return points.finish().hash();
    }

    private static long styleHash(Map<ResolvedStyle, Long> hashes, ResolvedStyle style) {
        return hashes.computeIfAbsent(style, c -> {
            SceneKey.Builder key = SceneKey.builder();
            mixStyle(key, c);
            return key.finish().hash();
        });
    }

    static void mixGroup(SceneKey.Builder key, WaypointGroup group) {
        key.mix(System.identityHashCode(group))
                .mix(group.contentVersion())
                .mix(group.currentIndex())
                .mix(group.activeSubwaypointParentIndex())
                .mix(group.paintEnabled())
                .mix(group.visibleMainSteps())
                .mix(group.showAllWaypoints())
                .mix(group.focusedVisibleIndex())
                .mix(group.size());
        key.mixEnum(group.loadMode());
        mixPaint(key, group.paint());
    }

    static void mixPaint(SceneKey.Builder key, WaypointPaint paint) {
        key.mix(paint == null ? 0L : paint.contentFingerprint());
    }
}
