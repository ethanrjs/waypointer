package com.babbur.waypointer.render;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.progression.DungeonRoomRoutes;
import com.babbur.waypointer.crystal.CompassMarkerState;
import com.babbur.waypointer.crystal.CrystalHollowsStructureFolder;
import com.babbur.waypointer.crystal.MetalDetectorController;
import com.babbur.waypointer.config.ResolvedStyle;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.config.WaypointStyles;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.SequenceRoleColor;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointVisibility;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class TracerRenderer implements HudElement {

    private static final Identifier HUD_ID =
            Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, "tracers");

    private static final float TEMP_FOCUS_TRACER_ALPHA_FLOOR = 0.5f;

    private final ActiveGroupManager manager;
    private final WaypointerConfig config;
    private final DungeonConfig dungeonConfig;
    private final double[] waypointBoxBoundsScratch = new double[6];
    private final WorldScreenProjector projector = new WorldScreenProjector();
    private final double[] screenScratch = new double[2];
    private final double[] lineStartScratch = new double[2];

    /** How far in front of the camera an in-world tracer starts, in blocks. */
    private static final double WORLD_TRACER_START = 1.0;

    private static final double WORLD_TRACER_MAX_DEPTH = 32.0;
    private final Vector3f worldTracerEnd = new Vector3f();

    public TracerRenderer(ActiveGroupManager manager, WaypointerConfig config) {
        this(manager, config, null);
    }

    public TracerRenderer(ActiveGroupManager manager, WaypointerConfig config,
                          DungeonConfig dungeonConfig) {
        this.manager = manager;
        this.config = config;
        this.dungeonConfig = dungeonConfig;
    }

    public void install() {
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, HUD_ID, this);
        WorldOverlayCompat.register(context -> {
            long started = RenderCost.start();
            try {
                submitWorldTracers(context);
            } finally {
                RenderCost.stop(started);
            }
        });
    }

    /**
     * In-world tracers (issue #195): the same tracers, drawn as world lines from just in front of
     * the camera instead of on the HUD. Clients that cache the HUD at a lower frame rate (Lunar's
     * HUD caching) redraw the world every frame, so these stay smooth while the camera turns.
     * They have no off-screen edge arrow.
     */
    private void submitWorldTracers(LevelRenderContext context) {
        boolean replacesHud = !config.inWorldTracers() && HudCaching.replacesHud(config);
        if (!config.inWorldTracers() && !replacesHud) return;
        var groups = manager.activeGroups();
        if (groups.isEmpty() || context.poseStack() == null) return;
        boolean focusActive = manager.tempWaypointFocusActive();
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        Camera camera = MinecraftCompat.mainCamera(mc.gameRenderer);
        if (camera == null || !camera.isInitialized()) return;
        Vec3 camPos = camera.position();
        Vector3fc forward = camera.forwardVector();
        float startX = (float) (forward.x() * WORLD_TRACER_START);
        float startY = (float) (forward.y() * WORLD_TRACER_START);
        float startZ = (float) (forward.z() * WORLD_TRACER_START);
        RenderSubmission.submit(context, context.poseStack(),
                WaypointerRenderPipelines.linesThroughWalls(config.renderAntialiasing()), (lines, pose) -> {
                    for (WaypointGroup group : groups) {
                        boolean tempFocus = focusActive && group.temp() && group.focusedVisibleIndex() >= 0;
                        for (int pass = 0; pass < 2; pass++) {
                            Waypoint target = straightTracerTarget(
                                    group, tempFocus, player, camPos, pass == 0, pass == 1);
                            if (target == null) continue;
                            ResolvedStyle options = WaypointStyles.resolve(config, group, target);
                            float alpha = (float) options.tracerOpacity();
                            if (tempFocus) alpha = Math.max(alpha, TEMP_FOCUS_TRACER_ALPHA_FLOOR);
                            alpha *= tracerFadeAlpha(group, pass == 1);
                            if (alpha <= 0) continue;
                            WaypointWorldRenderer.populateWaypointRenderAnchor(
                                    mc.level, target, waypointBoxBoundsScratch);
                            int color = options.matchTracerToWaypointColor()
                                    ? resolvedTargetColor(group, target, options) : options.tracerColor();
                            worldTracerEnd(
                                    waypointBoxBoundsScratch[0] - camPos.x,
                                    waypointBoxBoundsScratch[1] - camPos.y,
                                    waypointBoxBoundsScratch[2] - camPos.z,
                                    forward, camera.upVector(), worldTracerEnd);
                            RenderHelpers.emitLine(lines, pose, startX, startY, startZ,
                                    worldTracerEnd.x, worldTracerEnd.y, worldTracerEnd.z,
                                    color & 0xFFFFFF, alpha, (float) options.tracerThickness());
                            RenderDiagnostics.recordStraightTracerSubmitted(group);
                        }
                    }
                });
    }

    /**
     * Where an in-world tracer ends, relative to the camera. A far target is drawn nearer along its
     * line of sight, the same on screen but inside the far plane. One beside or behind the camera
     * gets a line off the screen towards it, as the HUD tracer has.
     */
    static void worldTracerEnd(double x, double y, double z, Vector3fc forward, Vector3fc up,
                               Vector3f out) {
        double depth = x * forward.x() + y * forward.y() + z * forward.z();
        if (depth > WORLD_TRACER_START) {
            double nearer = Math.min(1.0, WORLD_TRACER_MAX_DEPTH / depth);
            out.set((float) (x * nearer), (float) (y * nearer), (float) (z * nearer));
            return;
        }
        double sideX = x - depth * forward.x(), sideY = y - depth * forward.y(), sideZ = z - depth * forward.z();
        double side = Math.sqrt(sideX * sideX + sideY * sideY + sideZ * sideZ);
        double distance = Math.sqrt(x * x + y * y + z * z);
        if (depth > 0.05 && side < depth * 4.0) {
            // Still in front, only nearer than the line's start.
            double scale = WORLD_TRACER_START / depth;
            out.set((float) (x * scale), (float) (y * scale), (float) (z * scale));
            return;
        }
        if (side <= distance * 1.0e-5) {
            sideX = -up.x();
            sideY = -up.y();
            sideZ = -up.z();
            side = 1.0;
        }
        double reach = 8.0 / side;
        out.set((float) (forward.x() * WORLD_TRACER_START + sideX * reach),
                (float) (forward.y() * WORLD_TRACER_START + sideY * reach),
                (float) (forward.z() * WORLD_TRACER_START + sideZ * reach));
    }

    Waypoint straightTracerTarget(WaypointGroup group, boolean tempFocus,
                                          LocalPlayer player, Vec3 cameraPosition,
                                          boolean recordDecision, boolean outgoing) {
        WaypointSkipFade fade = WaypointSkipFade.get(group);
        if (outgoing && (fade == null || !fade.active()
                || group.isWaypointDisabled(fade.outgoing())
                || WaypointWorldRenderer.shouldForceHideReachedWaypoint(
                        fade.outgoing(), group.currentIndex(), group.get(fade.outgoing())))) return null;
        if (DungeonPathTracerHandoff.suppressesStraightTracer(group)
                && !dungeonTracersChosen(group, dungeonConfig)) {
            if (recordDecision) RenderDiagnostics.recordStraightTracerSuppressed(group);
            return null;
        }
        Waypoint target = outgoing ? group.get(fade.outgoing()) : group.current();
        if (!tempFocus
                && !group.temp()
                && group.loadMode() == WaypointGroup.LoadMode.STATIC
                && !DungeonRoomRoutes.isDungeonRoomRoute(group)
                && player != null) {
            // Without per-point styles every point resolves to the route's style, and the check
            // after the search would drop the tracer anyway: skip scanning the whole route.
            if (!group.hasWaypointStyleOverrides()) {
                ResolvedStyle routeStyle = WaypointStyles.resolve(config, group, null);
                if (!tracersEnabled(group, config, routeStyle, dungeonConfig) || routeStyle.hideTracerOnStaticRoutes()) {
                    return null;
                }
            }
            // With per-point styles, the search only finds a point whose own style draws a static
            // tracer: when no style on the route does, don't walk the route to learn that.
            target = !anyPointDrawsStaticTracer(group) ? null : nearestStaticTracerTarget(
                    group, player.getX(), player.getY(), player.getZ(), 0,
                    config.hideReachedStaticWaypointsUntilCycleComplete(), 0,
                    (waypoint, distanceSq) -> {
                        ResolvedStyle style = WaypointStyles.resolve(config, group, waypoint);
                        double max = WaypointWorldRenderer.usesStaticDistanceLimit(group)
                                ? style.maxStaticWaypointRenderDistance() : 0.0;
                        return (max <= 0 || distanceSq <= max * max)
                                && tracersEnabled(group, config, style, dungeonConfig)
                                && !style.hideTracerOnStaticRoutes()
                                && !shouldHideNearPlayer(waypoint, player, nearHideDistanceSq(style))
                                && WaypointWorldRenderer.withinRouteDistance(style, waypoint, cameraPosition);
                    });
        }
        ResolvedStyle options = WaypointStyles.resolve(config, group, target);
        if (MetalDetectorController.isDetectorGroup(group) && !tracersEnabled(group, config, options, dungeonConfig)) return null;
        if (!tempFocus && (!tracersEnabled(group, config, options, dungeonConfig)
                || options.hideTracerOnStaticRoutes() && group.loadMode() == WaypointGroup.LoadMode.STATIC)) return null;
        if (target != null && ((CompassMarkerState.arrived(target) || CompassMarkerState.regionExited(target)
                        || !tempFocus && CompassMarkerState.defocused(target))
                || !crystalHollowsTracerAllowed(group, target, config))) return null;
        if (target == null) {
            if (recordDecision) RenderDiagnostics.recordNoStraightTracer(group, "no current target");
            return null;
        }
        if (!WaypointWorldRenderer.withinRouteDistance(options, target, cameraPosition)) return null;
        if (shouldHideNearPlayer(target, player, nearHideDistanceSq(options))) {
            if (recordDecision) {
                RenderDiagnostics.recordNoStraightTracer(group, "straight tracer hidden near player");
            }
            return null;
        }
        return target;
    }


    /** Whether any point of a static route has a style that draws tracers on static routes. */
    boolean anyPointDrawsStaticTracer(WaypointGroup group) {
        if (!group.hasWaypointStyleOverrides()) {
            ResolvedStyle style = WaypointStyles.resolve(config, group, null);
            return tracersEnabled(group, config, style, dungeonConfig) && !style.hideTracerOnStaticRoutes();
        }
        for (Waypoint representative : PointStyleIndex.representatives(group)) {
            ResolvedStyle style = WaypointStyles.resolve(config, group, representative);
            if (tracersEnabled(group, config, style, dungeonConfig) && !style.hideTracerOnStaticRoutes()) return true;
        }
        return false;
    }

    static Waypoint nearestStaticTracerTarget(WaypointGroup group,
                                              double playerX, double playerY, double playerZ,
                                              double nearHideDistanceSq,
                                              boolean hideReached,
                                              double maxDistanceSq) {
        return nearestStaticTracerTarget(group, playerX, playerY, playerZ,
                nearHideDistanceSq, hideReached, maxDistanceSq, (waypoint, distanceSq) -> true);
    }

    private static Waypoint nearestStaticTracerTarget(WaypointGroup group,
                                              double playerX, double playerY, double playerZ,
                                              double nearHideDistanceSq, boolean hideReached,
                                              double maxDistanceSq,
                                              TargetFilter eligible) {
        if (group == null || group.loadMode() != WaypointGroup.LoadMode.STATIC) return null;

        Waypoint nearest = null;
        double nearestDistanceSq = Double.POSITIVE_INFINITY;
        for (int index = 0; index < group.size(); index++) {
            if (group.isWaypointDisabled(index)) continue;
            if (hideReached && group.isStaticWaypointReached(index)) continue;
            Waypoint waypoint = group.get(index);
            double dx = waypoint.centerX() - playerX;
            double dy = waypoint.centerY() - playerY;
            double dz = waypoint.centerZ() - playerZ;
            double distanceSq = dx * dx + dy * dy + dz * dz;
            // The distance tests first: only a nearer candidate is worth the style checks.
            if (distanceSq >= nearestDistanceSq) continue;
            if (nearHideDistanceSq > 0.0 && distanceSq <= nearHideDistanceSq) continue;
            if (maxDistanceSq > 0.0 && distanceSq > maxDistanceSq) continue;
            if (CompassMarkerState.navigationStopped(waypoint) || !eligible.test(waypoint, distanceSq)) continue;
            nearest = waypoint;
            nearestDistanceSq = distanceSq;
        }
        return nearest;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, DeltaTracker tick) {
        long started = RenderCost.start();
        try {
            extractTracers(g);
        } finally {
            RenderCost.stop(started);
        }
    }

    private void extractTracers(GuiGraphicsExtractor g) {
        var groups = manager.activeGroups();
        for (WaypointGroup group : groups) WaypointSkipFade.observe(group, config);
        if (groups.isEmpty() || config.inWorldTracers() || HudCaching.replacesHud(config)) return;
        boolean focusActive = manager.tempWaypointFocusActive();
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        GameRenderer renderer = mc.gameRenderer;
        Camera camera = MinecraftCompat.mainCamera(renderer);
        if (!camera.isInitialized()) return;

        projector.prepare(renderer, camera);
        int screenW = g.guiWidth();
        int screenH = g.guiHeight();
        double fromX = screenW / 2.0;
        double fromY = screenH / 2.0;
        for (WaypointGroup group : groups) {
            boolean tempFocus = focusActive && group.temp() && group.focusedVisibleIndex() >= 0;
            for (int pass = 0; pass < 2; pass++) {
                Waypoint target = straightTracerTarget(
                        group, tempFocus, player, camera.position(), pass == 0, pass == 1);
                if (target == null) continue;
                ResolvedStyle options = WaypointStyles.resolve(config, group, target);
                float alpha = (float) options.tracerOpacity();
                if (tempFocus) alpha = Math.max(alpha, TEMP_FOCUS_TRACER_ALPHA_FLOOR);
                if (alpha <= 0) continue;
                WaypointWorldRenderer.populateWaypointRenderAnchor(
                        mc.level, target, waypointBoxBoundsScratch);
                double targetX = waypointBoxBoundsScratch[0];
                double targetY = waypointBoxBoundsScratch[1];
                double targetZ = waypointBoxBoundsScratch[2];
                boolean projected = projector.project(targetX, targetY, targetZ,
                        screenW, screenH, screenScratch);
                boolean offscreen = !projected || !insideViewport(screenScratch[0], screenScratch[1], screenW, screenH);
                if (projected && !insideViewport(screenScratch[0], screenScratch[1], screenW, screenH)) {
                    projectDirectionToEdge(screenScratch[0] - fromX, screenScratch[1] - fromY,
                            screenW, screenH, screenScratch);
                } else if (!projected) {
                    projectOffscreenTarget(
                            camera, targetX, targetY, targetZ,
                            screenW, screenH, screenScratch);
                }

                int color = options.matchTracerToWaypointColor() ? resolvedTargetColor(group, target, options) : options.tracerColor();
                int argb = RenderHelpers.withAlpha(0xFF000000 | (color & 0xFFFFFF),
                        alpha * tracerFadeAlpha(group, pass == 1));
                drawStyledTracer(g, fromX, fromY, screenScratch[0], screenScratch[1], argb, options,
                        config.renderAntialiasing(), offscreen, lineStartScratch);
                RenderDiagnostics.recordStraightTracerSubmitted(group);
            }
        }
    }

    public static void drawStyledTracer(GuiGraphicsExtractor g, double fromX, double fromY,
                                       double toX, double toY, int argb, ResolvedStyle options,
                                       boolean antialiasing, boolean offscreen, double[] scratch) {
        if (lineStart(fromX, fromY, toX, toY, options.tracerCenterGap(), scratch)) {
            RenderHelpers.drawScreenLine(g, scratch[0], scratch[1], toX, toY,
                    argb, options.tracerThickness(), antialiasing);
        }
        if (offscreen && options.tracerEdgeArrow()) {
            drawEdgeArrow(g, fromX, fromY, toX, toY, argb, options.tracerThickness(), antialiasing);
        }
    }

    @FunctionalInterface
    private interface TargetFilter {
        boolean test(Waypoint waypoint, double distanceSq);
    }

    static boolean lineStart(double fromX, double fromY, double toX, double toY,
                             double gap, double[] out) {
        double dx = toX - fromX, dy = toY - fromY;
        double length = Math.hypot(dx, dy);
        if (!Double.isFinite(length) || !Double.isFinite(gap) || length <= Math.max(0, gap)) return false;
        double fraction = Math.max(0, gap) / length;
        out[0] = fromX + dx * fraction;
        out[1] = fromY + dy * fraction;
        return true;
    }

    private static void drawEdgeArrow(GuiGraphicsExtractor g, double centerX, double centerY,
                                       double tipX, double tipY, int argb, double thickness,
                                       boolean antialiasing) {
        double dx = tipX - centerX, dy = tipY - centerY;
        double length = Math.hypot(dx, dy);
        if (!Double.isFinite(length) || length <= 0) return;
        dx /= length;
        dy /= length;
        double size = Math.min(7, length / 2);
        tipX -= dx * size;
        tipY -= dy * size;
        for (int side = -1; side <= 1; side += 2) {
            RenderHelpers.drawScreenLine(g, tipX, tipY,
                    tipX - dx * size + side * dy * size * 0.5,
                    tipY - dy * size - side * dx * size * 0.5,
                    argb, thickness, antialiasing);
        }
    }

    private static float tracerFadeAlpha(WaypointGroup group, boolean outgoing) {
        WaypointSkipFade fade = WaypointSkipFade.get(group);
        return fade == null ? 1 : fade.tracerAlpha(outgoing ? fade.outgoing() : group.currentIndex());
    }

    static boolean crystalHollowsTracerAllowed(WaypointGroup group, Waypoint target,
                                                WaypointerConfig config) {
        if (config == null) return true;
        if (CompassMarkerState.isTarget(target)) return config.crystalHollowsCompassTracers();
        return config.crystalHollowsTracers()
                || !(MetalDetectorController.isDetectorGroup(group)
                    || group != null && group.runtimeOnly()
                        && group.id().startsWith(CrystalHollowsStructureFolder.GROUP_PREFIX));
    }

    static boolean dungeonTracersChosen(WaypointGroup group, DungeonConfig dungeonConfig) {
        return group != null && !group.temp() && group.usesDungeonSteps()
                && dungeonConfig != null && dungeonConfig.showDungeonTracers();
    }

    static boolean pathfindsTo(WaypointGroup group, WaypointerConfig config) {
        return config != null && config.showDungeonEntryPathToFirstWaypoint()
                && DungeonEntryPathController.shouldPrepare(
                        group, config.showDungeonEntryPathToFollowingWaypoints());
    }

    public static boolean tracersEnabled(WaypointGroup group, WaypointerConfig config,
                                  DungeonConfig dungeonConfig) {
        return tracersEnabled(group, config, config, dungeonConfig);
    }

    /** Whether {@code group} draws a tracer: {@code config} holds the global switches, {@code style} the route's look. */
    static boolean tracersEnabled(WaypointGroup group, WaypointerConfig config, ResolvedStyle style,
                                  DungeonConfig dungeonConfig) {
        if (!crystalHollowsTracerAllowed(group, group == null ? null : group.current(), config)) return false;
        if (MetalDetectorController.isDetectorGroup(group)
                && (group.size() != 1 || group.loadMode() != WaypointGroup.LoadMode.SEQUENCE)) return false;
        if (group != null
                && !group.temp()
                && group.usesDungeonSteps()
                && dungeonConfig != null) {
            return dungeonConfig.showDungeonTracers() || pathfindsTo(group, config);
        }
        return config != null && style.showTracer();
    }

    private int resolvedTargetColor(WaypointGroup group, Waypoint target, ResolvedStyle options) {
        return SequenceRoleColor.resolve(
                group,
                group == null ? -1 : target == group.current() ? group.currentIndex()
                        : WaypointSkipFade.get(group) != null ? WaypointSkipFade.get(group).outgoing()
                        : group.currentIndex(),
                options.colorSequenceWaypointsByRole(),
                options.sequencePreviousWaypointColor(),
                options.sequenceCurrentWaypointColor(),
                options.sequenceNextWaypointColor(),
                target == null ? 0 : WaypointStyles.waypointColor(config, group, target));
    }

    private static void projectOffscreenTarget(Camera camera,
                                               double targetX, double targetY, double targetZ,
                                               int screenW, int screenH,
                                               double[] out) {
        Vec3 cameraPos = camera.position();
        Vector3fc left = camera.leftVector();
        Vector3fc up = camera.upVector();

        double dx = targetX - cameraPos.x;
        double dy = targetY - cameraPos.y;
        double dz = targetZ - cameraPos.z;

        double screenDirX = -(dx * left.x() + dy * left.y() + dz * left.z());
        double screenDirY = -(dx * up.x() + dy * up.y() + dz * up.z());
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        projectOffscreenDirection(screenDirX, screenDirY, distance, screenW, screenH, out);
    }

    public static void projectOffscreenDirection(double screenDirX, double screenDirY, double distance,
                                          int screenW, int screenH, double[] out) {
        if (Math.hypot(screenDirX, screenDirY) <= distance * 1.0e-5) {
            screenDirX = 0.0;
            screenDirY = 1.0;
        }
        projectDirectionToEdge(screenDirX, screenDirY, screenW, screenH, out);
    }

    static boolean insideViewport(double x, double y, int screenW, int screenH) {
        return x >= 0.0 && x <= screenW && y >= 0.0 && y <= screenH;
    }

    public static void projectDirectionToEdge(double screenDirX, double screenDirY,
                                       int screenW, int screenH, double[] out) {
        double centerX = screenW / 2.0;
        double centerY = screenH / 2.0;
        double magnitude = Math.max(Math.abs(screenDirX), Math.abs(screenDirY));
        if (!Double.isFinite(magnitude) || magnitude == 0.0 || screenW <= 0 || screenH <= 0) {
            out[0] = centerX;
            out[1] = screenH;
            return;
        }
        screenDirX /= magnitude;
        screenDirY /= magnitude;
        double scale = Math.max(Math.abs(screenDirX) / centerX, Math.abs(screenDirY) / centerY);
        out[0] = Mth.clamp(centerX + screenDirX / scale, 0.0, screenW);
        out[1] = Mth.clamp(centerY + screenDirY / scale, 0.0, screenH);
    }

    private static double nearHideDistanceSq(ResolvedStyle style) {
        return style.hideWaypointsNearPlayer()
                ? WaypointVisibility.squaredRadius(style.hideWaypointsNearRadius())
                : 0.0;
    }

    private static boolean shouldHideNearPlayer(Waypoint waypoint, LocalPlayer player,
                                                double nearHideDistanceSq) {
        return player != null
                && WaypointVisibility.isHiddenNearPlayer(
                        waypoint, player.getX(), player.getY(), player.getZ(), nearHideDistanceSq);
    }

}
