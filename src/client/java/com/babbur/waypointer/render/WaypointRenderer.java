package com.babbur.waypointer.render;

import com.babbur.waypointer.util.MathUtil;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;

import com.babbur.waypointer.render.gpu.OverlayRenderer;
import com.babbur.waypointer.progression.DungeonRoomRoutes;
import com.mojang.blaze3d.vertex.PoseStack;
import com.babbur.waypointer.config.ResolvedStyle;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.config.WaypointStyles;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.RouteProgress;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointVisibility;
import com.babbur.waypointer.crystal.CompassMarkerState;
import com.babbur.waypointer.crystal.CrystalHollowsStructureFolder;
import com.babbur.waypointer.dungeon.config.DungeonConfig;
import com.babbur.waypointer.text.AmpersandFormatting;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.resources.Identifier;
import com.babbur.waypointer.Waypointer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import it.unimi.dsi.fastutil.Hash;
import org.joml.Matrix4f;
import it.unimi.dsi.fastutil.objects.Object2IntOpenCustomHashMap;

/**
 * Waypoint labels, on the HUD or in the world, and the entry point of waypoint rendering: it owns
 * the {@link WaypointWorldRenderer} that draws the world geometry and hands it to the GPU overlay.
 */
public final class WaypointRenderer implements HudElement {

    static final Identifier LABEL_HUD_ID = Identifier.fromNamespaceAndPath(Waypointer.MOD_ID, "waypoint_labels");
    static final double LABEL_ANCHOR_LIFT = 1.6;
    static final int DISTANCE_ARGB = 0xFFCCCCCC;
    static final int LABEL_BACKDROP_ARGB = 0xB0000000;
    static final int BACKDROP_PAD_X = 2;
    static final int BACKDROP_PAD_Y = 1;
    static final int DISTANCE_ROW_GAP = 1;
    static final double LABEL_SCALE_REFERENCE_DEPTH = 24.0;
    static final double LABEL_SCALE_BASELINE_FOV_DEGREES = 70.0;
    static final float LABEL_SCALE_MIN = 0.25f;
    static final float LABEL_SCALE_MAX = 4.0f;
    static final int EDIT_MODE_SUBTITLE_ARGB = 0xFF55FFFF;
    static final int[] BOX_EDGE_A = {0, 1, 3, 2, 4, 5, 7, 6, 0, 1, 2, 3};
    static final int[] BOX_EDGE_B = {1, 3, 2, 0, 5, 7, 6, 4, 4, 5, 6, 7};
    private static final int DISTANCE_CACHE_MAX = 4096;
    private static final String[] DISTANCE_CACHE = new String[DISTANCE_CACHE_MAX];
    static {
        for (int i = 0; i < DISTANCE_CACHE_MAX; i++) DISTANCE_CACHE[i] = i + "m";
    }
    private static final int INDEX_LABEL_CACHE_MAX = 256;

    private static final Comparator<LabelCandidate> LABEL_NEAREST_FIRST =
            Comparator.comparingDouble((LabelCandidate candidate) -> candidate.distanceSquared)
                    .thenComparingInt(candidate -> candidate.collectionOrder);

    private static final Comparator<LabelCandidate> LABEL_PRIORITY_THEN_NEAREST = Comparator
            .comparingInt((LabelCandidate c) -> WaypointLabelAppearance.priority(c.current, c.focused))
            .thenComparingDouble(c -> c.distanceSquared);

    private static final String[] INDEX_LABELS = new String[INDEX_LABEL_CACHE_MAX];
    /** Font pixels to blocks for in-world labels, the scale vanilla nametags use. */
    private static final float WORLD_LABEL_SCALE = 0.025f;
    /** How strongly an in-world label still shows through blocks, like a nametag behind a wall. */
    private static final float WORLD_LABEL_SEE_THROUGH_ALPHA = 0.3f;

    /** The depth at which a HUD-drawn box edge that passes behind the camera is cut (the near plane). */
    private static final double HUD_BOX_NEAR_DEPTH = 0.05;

    /** How near a HUD-style label is drawn, so that the far plane never cuts it off. */
    private static final double HUD_STYLE_LABEL_DEPTH = 32.0;

    private static final int MAX_CACHED_LABEL_TEXTS = 1024;
    /** Least recently used first, so a long walk (every distance string) evicts one at a time. */
    private static final Map<String, FormattedCharSequence> LABEL_TEXT =
            new LinkedHashMap<>(MAX_CACHED_LABEL_TEXTS, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, FormattedCharSequence> eldest) {
                    return size() > MAX_CACHED_LABEL_TEXTS;
                }
            };
    private static Language labelTextLanguage;


    private final WorldScreenProjector labelProjector = new WorldScreenProjector();
    /** The camera's rotation, which turns every in-world label to face it; set once per frame. */
    private final Matrix4f labelRotation = new Matrix4f();
    private final double[] labelScreenScratch = new double[2];
    private final double[] boxScreenScratch = new double[16];
    private final double[] boxWorldScratch = new double[24];
    private final boolean[] boxCornerVisible = new boolean[8];
    private double projectedBoxMinX;
    private double projectedBoxMinY;
    private double projectedBoxMaxX;
    private double projectedBoxMaxY;
    private final ArrayList<LabelCandidate> labelCandidates = new ArrayList<>();
    private final ArrayList<LabelCandidate> drawnLabelCandidates = new ArrayList<>();
    private final Object2IntOpenCustomHashMap<LabelCandidate> labelPositions = newLabelPositionIndex();
    private int labelCandidateCount;
    private int labelScreenW;
    private int labelScreenH;

    private final ActiveGroupManager manager;
    private final WaypointerConfig config;
    private final WaypointWorldRenderer world;
    private final BooleanSupplier editModeOn;
    private final double[] waypointBoxBoundsScratch = new double[6];

    public WaypointRenderer(ActiveGroupManager manager, WaypointerConfig config,
                            DungeonConfig dungeonConfig, BooleanSupplier editModeOn) {
        this.manager = manager;
        this.config = config;
        this.editModeOn = editModeOn;
        this.world = new WaypointWorldRenderer(manager, config, dungeonConfig);
    }

    /** The world geometry renderer behind these labels. */
    WaypointWorldRenderer world() {
        return world;
    }

    /** The block a waypoint's box covers (its block shape for interact, mine and sub waypoints). */
    public static AABB waypointBoxBounds(ClientLevel level, Waypoint waypoint) {
        return WaypointWorldRenderer.waypointBoxBounds(level, waypoint);
    }

    public boolean emitWorldGeometryFor(LevelRenderContext ctx, PoseStack poseStack,
                                        GeometrySink sink, Vec3 origin,
                                        boolean gpuDepthTestOwnsOcclusion) {
        return world.emitWorldGeometryTrustingGpuDepth(ctx, poseStack, sink, origin,
                gpuDepthTestOwnsOcclusion);
    }

    public long depthVisibilityFingerprintFor(List<WaypointGroup> groups,
                                              Vec3 cameraPosition) {
        Minecraft mc = Minecraft.getInstance();
        return world.depthVisibilityFingerprint(groups, mc, mc.level, cameraPosition);
    }

    public long blockShapeFingerprintFor(List<WaypointGroup> groups) {
        Minecraft mc = Minecraft.getInstance();
        Vec3 cameraPosition =
                MinecraftCompat.mainCamera(mc.gameRenderer).position();
        Vec3 playerPosition =
                mc.player == null ? null : mc.player.position();
        return world.blockShapeFingerprint(groups, mc.level, cameraPosition, playerPosition);
    }

    public long worldVisibilityFingerprintFor(List<WaypointGroup> groups,
                                              Vec3 cameraPosition,
                                              Vec3 playerPosition) {
        return world.worldVisibilityFingerprint(groups, cameraPosition, playerPosition);
    }

    /** What a route's retained connector lines depend on of the camera position (see ROUTE_LINE_CELL). */
    public long routeLineCellKeyFor(WaypointGroup group, Vec3 cameraPosition) {
        return world.routeLineCellKey(group, cameraPosition);
    }

    /** Whether a route's visibility fingerprints can change when only the camera or the player moves. */
    public boolean visibilityFollowsPositionFor(WaypointGroup group) {
        return world.visibilityFollowsPosition(group);
    }

    /** How far the camera may move within a tick before line of sight is taken again. */
    public static double visibilityCameraTolerance() {
        return WaypointVisibilityCache.CAMERA_TOLERANCE;
    }

    /** Whether a dungeon room route draws connector lines, which its styles alone do not say. */
    public boolean dungeonRouteLinesEnabledFor(WaypointGroup group) {
        return DungeonRoomRoutes.isDungeonRoomRoute(group)
                && WaypointWorldRenderer.routeLinesEnabled(group, config, world.dungeonConfig);
    }

    /** The retained-geometry scope holding a route's far connector lines (stable per route). */
    public Object routeLineScope(WaypointGroup group) {
        return world.routeLineScope(group);
    }

    /** Which geometry passes run (the retained renderer emits with the HUD fallback off). */
    public long staticGatesFingerprintFor(List<WaypointGroup> groups) {
        return world.gates(groups, false).fingerprint();
    }

    public int reserveActivePaintsFor(List<WaypointGroup> groups) {
        return world.reserveActivePaints(groups);
    }

    public void install() {
        WorldOverlayCompat.register(context -> {
            // The world is drawn every frame, unlike the HUD (F1, HUD caching), so a frame's
            // render cost is everything spent between two of these.
            RenderCost.endFrame();
            long started = RenderCost.start();
            try {
                HudCaching.worldDrawn();
                world.onWorldRender(context);
                submitWorldLabels(context);
            } finally {
                RenderCost.stop(started);
            }
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, LABEL_HUD_ID, this);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, DeltaTracker tick) {
        HudCaching.hudExtracted();
        long started = RenderCost.start();
        try {
            extractLabels(g);
        } finally {
            RenderCost.stop(started);
        }
    }

    private void extractLabels(GuiGraphicsExtractor g) {
        boolean drawIrisHudBoxes = IrisShaderFallback.shouldUse(config)
                && !OverlayRenderer.ownsWorldGeometry();
        boolean drawEditModeSubtitle = config.showEditModeSubtitle()
                && editModeOn.getAsBoolean();

        var groups = manager.activeGroups();
        world.prepareSkipFades(groups);

        Minecraft mc = Minecraft.getInstance();
        GameRenderer renderer = mc.gameRenderer;
        Camera camera = MinecraftCompat.mainCamera(renderer);
        if (!camera.isInitialized()) return;

        Font font = mc.font;
        ClientLevel level = mc.level;
        Vec3 camPos = camera.position();
        world.prepareDepthVisibilityCache(level, camPos);
        Vec3 playerPos = mc.player == null ? null : mc.player.position();
        labelProjector.prepare(renderer, camera, drawIrisHudBoxes || config.labelFollowCameraEffects());
        int screenW = g.guiWidth();
        int screenH = g.guiHeight();
        labelScreenW = screenW;
        labelScreenH = screenH;
        if (drawEditModeSubtitle) {
            drawEditModeSubtitle(g, font, screenW, screenH);
        }
        if (groups.isEmpty()) return;
        int labelBudget = config.maxWaypointLabels();
        clearLabelCandidates();

        if (drawIrisHudBoxes) {
            drawIrisHudBoxes(g, mc, level, camPos, playerPos, screenW, screenH, groups);
        }

        if (!config.inWorldLabels() && !HudCaching.replacesHud(config)) {
            if (drawIrisHudBoxes && !config.labelFollowCameraEffects()) {
                labelProjector.prepare(renderer, camera, false);
            }
            for (WaypointGroup group : groups) {
                drawGroupLabels(g, font, mc, level, camPos, playerPos, screenW, screenH, group);
            }
            if (labelCandidateCount > 0) {
                drawBudgetedLabels(g, font,
                        labelBudget > 0 ? Math.min(labelBudget, labelCandidateCount) : labelCandidateCount);
            }
        }
        clearLabelCandidates();
    }

    /**
     * In-world labels: the same labels the HUD would draw (selection, budget, rows, colors), drawn
     * in the world like nametags, facing the camera above the waypoint. They shrink with distance
     * and are hidden by blocks; labels of waypoints drawn through walls keep a faint see-through
     * layer, as nametags do, so a label never vanishes while its box is still visible.
     */
    private void submitWorldLabels(LevelRenderContext ctx) {
        boolean replacesHud = !config.inWorldLabels() && HudCaching.replacesHud(config);
        if (!config.inWorldLabels() && !replacesHud) return;
        var groups = manager.activeGroups();
        if (groups.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        GameRenderer renderer = mc.gameRenderer;
        Camera camera = MinecraftCompat.mainCamera(renderer);
        PoseStack base = ctx.poseStack();
        if (camera == null || !camera.isInitialized() || base == null) return;
        world.prepareSkipFades(groups);
        Font font = mc.font;
        ClientLevel level = mc.level;
        Vec3 camPos = camera.position();
        world.prepareDepthVisibilityCache(level, camPos);
        Vec3 playerPos = mc.player == null ? null : mc.player.position();
        labelProjector.prepare(renderer, camera, config.labelFollowCameraEffects());
        labelRotation.rotation(camera.rotation());
        int screenW = mc.getWindow().getGuiScaledWidth();
        int screenH = mc.getWindow().getGuiScaledHeight();
        labelScreenW = screenW;
        labelScreenH = screenH;
        clearLabelCandidates();
        try {
            for (WaypointGroup group : groups) {
                drawGroupLabels(null, font, mc, level, camPos, playerPos, screenW, screenH, group);
            }
            int budget = config.maxWaypointLabels();
            if (labelCandidateCount > 0) {
                selectBudgetedLabels(font,
                        budget > 0 ? Math.min(budget, labelCandidateCount) : labelCandidateCount);
            }
            for (LabelCandidate candidate : drawnLabelCandidates) prepareCandidateRows(candidate);
            if (replacesHud) {
                WorldOverlayCompat.beginTop();
                for (LabelCandidate candidate : drawnLabelCandidates) {
                    submitHudStyleLabel(ctx, base, font, camera, camPos, candidate, screenH);
                }
                return;
            }
            // All see-through text first, then all normal text, so the text mode changes once
            // instead of on every row.
            for (LabelCandidate candidate : drawnLabelCandidates) {
                if (!world.lineOfSight(candidate.group, candidate.waypoint)) {
                    submitWorldLabel(ctx, base, font, camera, camPos, candidate, true);
                }
            }
            for (LabelCandidate candidate : drawnLabelCandidates) {
                submitWorldLabel(ctx, base, font, camera, camPos, candidate, false);
            }
            WorldOverlayCompat.flushText(ctx);
        } finally {
            clearLabelCandidates();
        }
    }

    /**
     * The HUD's label as world text: the same size on screen at any distance, rows running down
     * from the anchor, in front of blocks and boxes. Moving it along its line of sight changes
     * nothing on screen, so distant ones are drawn nearer.
     */
    private void submitHudStyleLabel(LevelRenderContext ctx, PoseStack base, Font font, Camera camera,
                                     Vec3 camPos, LabelCandidate c, int screenH) {
        double depth = labelProjector.depth(c.worldX, c.worldY, c.worldZ);
        if (depth <= 0.05) return;
        ResolvedStyle a = c.appearance;
        double nearer = Math.min(1.0, HUD_STYLE_LABEL_DEPTH / depth);
        float scale = c.scale * hudPixelSize(depth * nearer, labelProjector.fovDegrees(), screenH);
        int advance = font.lineHeight + DISTANCE_ROW_GAP;
        base.pushPose();
        try {
            base.translate((c.worldX - camPos.x) * nearer, (c.worldY - camPos.y) * nearer,
                    (c.worldZ - camPos.z) * nearer);
            base.mulPose(labelRotation);
            base.scale(scale, -scale, scale);
            for (int i = 0; i < c.rows.size(); i++) {
                FormattedCharSequence text = labelText(c.rows.get(i));
                int color = RenderHelpers.withAlpha(labelRowColor(a,
                        i == 0 && hasNameRow(a, c.group, c.waypoint), c.nameColor), c.alpha);
                WorldOverlayCompat.submitTopText(ctx, base, -font.width(text) / 2.0f,
                        i * advance, text, color,
                        a.showLabelBackdrop() ? RenderHelpers.withAlpha(LABEL_BACKDROP_ARGB,
                                c.backgroundAlpha) : 0,
                        a.showLabelTextShadow());
            }
            submitHudStyleIcon(ctx, base, a.waypointIcon(), -8.0f,
                    RenderHelpers.withAlpha(c.nameColor, c.alpha));
        } finally {
            base.popPose();
        }
    }

    /** The waypoint's icon above its rows, as on the HUD, in the label's own pixels. */
    private static void submitHudStyleIcon(LevelRenderContext ctx, PoseStack pose, String icon,
                                           float centerY, int argb) {
        if (icon == null || "NONE".equals(icon) || (argb >>> 24) == 0) return;
        float alpha = (argb >>> 24) / 255.0f;
        WorldOverlayCompat.submitTopGeometry(ctx, pose, WaypointerRenderPipelines.quadsThroughWalls(),
                (quads, at) -> {
            WaypointLabelAppearance.forEachIconRun(icon, (left, right, y) -> {
                float top = centerY + y;
                RenderHelpers.emitFilledQuad(quads, at, left, top, 0, left, top + 1, 0,
                        right, top + 1, 0, right, top, 0, argb & 0xFFFFFF, alpha);
            });
        });
    }

    /** The world size of one GUI pixel at this depth. */
    static float hudPixelSize(double depth, float fovDegrees, int screenH) {
        double fov = Math.toRadians(MathUtil.clampLowWins(fovDegrees, 1.0, 179.0));
        return (float) (2.0 * depth * Math.tan(fov * 0.5) / Math.max(1, screenH));
    }

    private void submitWorldLabel(LevelRenderContext ctx, PoseStack base, Font font, Camera camera,
                                  Vec3 camPos, LabelCandidate c, boolean seeThroughLayer) {
        if (c.rows.isEmpty()) return;
        ResolvedStyle a = c.appearance;
        float scale = WORLD_LABEL_SCALE * (float) clampLabelScale(a.labelScale());
        int advance = font.lineHeight + DISTANCE_ROW_GAP;
        base.pushPose();
        try {
            base.translate(c.worldX - camPos.x, c.worldY - camPos.y, c.worldZ - camPos.z);
            base.mulPose(labelRotation);
            base.scale(scale, -scale, scale);
            // Rows stack upwards so the last one sits on the anchor above the waypoint.
            float y = -c.rows.size() * advance;
            for (int i = 0; i < c.rows.size(); i++) {
                FormattedCharSequence text = labelText(c.rows.get(i));
                float x = -font.width(text) / 2.0f;
                int color = labelRowColor(a, i == 0 && hasNameRow(a, c.group, c.waypoint), c.nameColor);
                int background = a.showLabelBackdrop()
                        ? RenderHelpers.withAlpha(LABEL_BACKDROP_ARGB, c.backgroundAlpha) : 0;
                if (seeThroughLayer) {
                    WorldOverlayCompat.submitText(ctx, base, x, y, text,
                            RenderHelpers.withAlpha(color, c.alpha * WORLD_LABEL_SEE_THROUGH_ALPHA),
                            a.showLabelBackdrop() ? RenderHelpers.withAlpha(LABEL_BACKDROP_ARGB,
                                    c.backgroundAlpha * WORLD_LABEL_SEE_THROUGH_ALPHA) : 0, true);
                } else {
                    WorldOverlayCompat.submitText(ctx, base, x, y, text,
                            RenderHelpers.withAlpha(color, c.alpha), background, false);
                }
                y += advance;
            }
        } finally {
            base.popPose();
        }
    }

    /** Static routes' labels can wait for their raycast; none of them decides another label's fate. */
    static boolean deferLabelVisibility(WaypointGroup group, Waypoint waypoint) {
        return group.loadMode() == WaypointGroup.LoadMode.STATIC
                && !CompassMarkerState.isTarget(waypoint)
                && !(group.runtimeOnly() && group.id().startsWith(CrystalHollowsStructureFolder.GROUP_PREFIX));
    }

    private static void drawEditModeSubtitle(GuiGraphicsExtractor g, Font font,
                                             int screenW, int screenH) {
        Component subtitle = Component.translatable("waypointer.render.edit_mode_subtitle");
        int x = Math.max(0, (screenW - font.width(subtitle)) / 2);
        int y = Math.max(0, screenH / 2 + 14);
        g.text(font, subtitle, x, y, EDIT_MODE_SUBTITLE_ARGB, true);
    }

    private void drawIrisHudBoxes(GuiGraphicsExtractor g, Minecraft mc, ClientLevel level, Vec3 camPos,
            Vec3 playerPos, int screenW, int screenH, Iterable<WaypointGroup> groups) {
        for (WaypointGroup group : groups) {
            drawIrisHudGroupBoxes(g, mc, level, camPos, playerPos, screenW, screenH, group);
        }
    }

    private void drawIrisHudGroupBoxes(GuiGraphicsExtractor g, Minecraft mc, ClientLevel level, Vec3 camPos,
            Vec3 playerPos, int screenW, int screenH, WaypointGroup group) {
        int currentIdx = group.currentIndex();

        world.forEachFadingVisibleIndex(group,
                i -> {
            Waypoint waypoint = group.get(i);
            ResolvedStyle appearance = WaypointStyles.resolve(config, group, waypoint);
            WaypointerConfig.BoxStyle style = WaypointWorldRenderer.hudFallbackBoxStyle(appearance.effectiveBoxStyle());
            if (style != WaypointerConfig.BoxStyle.OUTLINED && style != WaypointerConfig.BoxStyle.FILLED_OUTLINED) return;
            float outlineOpacity = (float) appearance.waypointOutlineOpacity();
            if (outlineOpacity <= 0) return;
            if (!WaypointWorldRenderer.withinRouteDistance(appearance, waypoint, camPos)) return;
            boolean depthChecked = world.lineOfSight(group, waypoint);
            if (!world.shouldRenderWaypointWorld(group, i, currentIdx, camPos, playerPos, depthChecked, mc, level)) {
                return;
            }
            WaypointWorldRenderer.State state = WaypointWorldRenderer.stateFor(group, i, currentIdx);
            float alpha = world.alphaFor(group, i, state) * outlineOpacity;
            int outlineColor = appearance.resolvedWaypointOutlineColor(
                    world.resolvedWaypointColor(group, i, waypoint.color()));
            int argb = RenderHelpers.withAlpha(0xFF000000 | outlineColor, alpha);
            if (!projectBoxCorners(level, group, waypoint, screenW, screenH)) return;

            double outlineThickness = appearance.waypointOutlineThickness();
            for (int edge = 0; edge < BOX_EDGE_A.length; edge++) {
                int a = BOX_EDGE_A[edge];
                int b = BOX_EDGE_B[edge];
                if (!boxCornerVisible[a] && !boxCornerVisible[b]) continue;
                double ax = boxScreenScratch[a * 2], ay = boxScreenScratch[a * 2 + 1];
                double bx = boxScreenScratch[b * 2], by = boxScreenScratch[b * 2 + 1];
                if (!boxCornerVisible[a] || !boxCornerVisible[b]) {
                    // One end is behind the camera: draw the part in front of it.
                    boolean aInFront = boxCornerVisible[a];
                    if (!projectClippedBoxCorner(aInFront ? a : b, aInFront ? b : a, screenW, screenH)) continue;
                    if (aInFront) {
                        bx = labelScreenScratch[0];
                        by = labelScreenScratch[1];
                    } else {
                        ax = labelScreenScratch[0];
                        ay = labelScreenScratch[1];
                    }
                }
                RenderHelpers.drawScreenLine(g, ax, ay, bx, by,
                        argb, outlineThickness, config.renderAntialiasing());
            }
        });
    }

    private boolean projectBoxCorners(ClientLevel level, WaypointGroup group, Waypoint waypoint, int screenW,
            int screenH) {
        projectedBoxMinX = Double.POSITIVE_INFINITY;
        projectedBoxMinY = Double.POSITIVE_INFINITY;
        projectedBoxMaxX = Double.NEGATIVE_INFINITY;
        projectedBoxMaxY = Double.NEGATIVE_INFINITY;

        world.populateVisualWaypointBoxBounds(level, group, waypoint, waypointBoxBoundsScratch);
        double x1 = waypointBoxBoundsScratch[WaypointWorldRenderer.BOX_MIN_X];
        double y1 = waypointBoxBoundsScratch[WaypointWorldRenderer.BOX_MIN_Y];
        double z1 = waypointBoxBoundsScratch[WaypointWorldRenderer.BOX_MIN_Z];
        double x2 = waypointBoxBoundsScratch[WaypointWorldRenderer.BOX_MAX_X];
        double y2 = waypointBoxBoundsScratch[WaypointWorldRenderer.BOX_MAX_Y];
        double z2 = waypointBoxBoundsScratch[WaypointWorldRenderer.BOX_MAX_Z];

        projectBoxCorner(0, x1, y1, z1, screenW, screenH);
        projectBoxCorner(1, x2, y1, z1, screenW, screenH);
        projectBoxCorner(2, x1, y1, z2, screenW, screenH);
        projectBoxCorner(3, x2, y1, z2, screenW, screenH);
        projectBoxCorner(4, x1, y2, z1, screenW, screenH);
        projectBoxCorner(5, x2, y2, z1, screenW, screenH);
        projectBoxCorner(6, x1, y2, z2, screenW, screenH);
        projectBoxCorner(7, x2, y2, z2, screenW, screenH);

        if (!Double.isFinite(projectedBoxMinX)) return false;
        double margin = RenderHelpers.SCREEN_CULL_MARGIN / Minecraft.getInstance().getWindow().getGuiScale();
        return projectedBoxMaxX >= -margin
                && projectedBoxMinX <= screenW + margin
                && projectedBoxMaxY >= -margin
                && projectedBoxMinY <= screenH + margin;
    }

    /**
     * Projects where the box edge from corner {@code front} (in front of the camera) to corner
     * {@code behind} (not projectable) meets the near depth, into {@code labelScreenScratch}.
     * Depth here is the projection's own, so the cut point always projects the right way round.
     */
    private boolean projectClippedBoxCorner(int front, int behind, int screenW, int screenH) {
        double fx = boxWorldScratch[front * 3], fy = boxWorldScratch[front * 3 + 1], fz = boxWorldScratch[front * 3 + 2];
        double bx = boxWorldScratch[behind * 3], by = boxWorldScratch[behind * 3 + 1], bz = boxWorldScratch[behind * 3 + 2];
        double t = nearClipFraction(labelProjector.clipDepth(fx, fy, fz), labelProjector.clipDepth(bx, by, bz),
                HUD_BOX_NEAR_DEPTH);
        if (Double.isNaN(t)) return false;
        return labelProjector.project(fx + (bx - fx) * t, fy + (by - fy) * t, fz + (bz - fz) * t,
                screenW, screenH, labelScreenScratch);
    }

    /**
     * How far along a segment, from an end at depth {@code frontDepth} towards one at
     * {@code behindDepth}, the depth falls to {@code near}; NaN when the segment does not cross it
     * that way.
     */
    static double nearClipFraction(double frontDepth, double behindDepth, double near) {
        if (!(frontDepth > near) || !(behindDepth < near)) return Double.NaN;
        return (frontDepth - near) / (frontDepth - behindDepth);
    }

    private void projectBoxCorner(int index, double x, double y, double z,
                                  int screenW, int screenH) {
        int offset = index * 2;
        boxWorldScratch[index * 3] = x;
        boxWorldScratch[index * 3 + 1] = y;
        boxWorldScratch[index * 3 + 2] = z;
        boxCornerVisible[index] = labelProjector.project(x, y, z, screenW, screenH, labelScreenScratch);
        if (!boxCornerVisible[index]) return;

        boxScreenScratch[offset] = labelScreenScratch[0];
        boxScreenScratch[offset + 1] = labelScreenScratch[1];
        projectedBoxMinX = Math.min(projectedBoxMinX, labelScreenScratch[0]);
        projectedBoxMinY = Math.min(projectedBoxMinY, labelScreenScratch[1]);
        projectedBoxMaxX = Math.max(projectedBoxMaxX, labelScreenScratch[0]);
        projectedBoxMaxY = Math.max(projectedBoxMaxY, labelScreenScratch[1]);
    }

    private void drawGroupLabels(GuiGraphicsExtractor g, Font font, Minecraft mc, ClientLevel level,
                                 Vec3 camPos, Vec3 playerPos, int screenW, int screenH,
                                 WaypointGroup group) {
        int currentIdx = group.currentIndex();
        boolean hasSubwaypoints = group.hasSubwaypoints();
        boolean dungeonRoomRoute = DungeonRoomRoutes.isDungeonRoomRoute(group);
        int firstCandidate = labelCandidateCount;

        world.forEachFadingVisibleIndex(group,
                i -> {
            if (dungeonRoomRoute && !WaypointWorldRenderer.isFocusedDungeonRouteLabel(group, i)
                    && (WaypointSkipFade.get(group) == null
                    || !WaypointSkipFade.get(group).isOutgoing(i))) return;
            if (world.shouldHideStaticReached(group, i)) return;

            Waypoint w = group.get(i);
            ResolvedStyle appearance = WaypointStyles.resolve(config, group, w);
            if (!appearance.showLabels()) return;
            if (!appearance.showWaypointNames() && !appearance.showWaypointDistances()
                    && !appearance.showRouteProgress() && !appearance.labelShowRouteName()
                    && !appearance.labelShowCoordinates() && !appearance.showWaypointRoleBadge()
                    && "NONE".equals(appearance.waypointIcon())) return;
            double labelLift = LABEL_ANCHOR_LIFT + appearance.labelHeightOffset();
            boolean colorizeNames = appearance.matchWaypointTextToWaypointColor();
            boolean scaleLabelsWithDistance = appearance.scaleWaypointTextWithDistance();
            double configuredLabelScale = appearance.labelScale();
            if (WaypointWorldRenderer.shouldHideNearPlayer(w, playerPos, appearance.hideWaypointsNearPlayer()
                    ? WaypointVisibility.squaredRadius(appearance.hideWaypointsNearRadius()) : 0)) return;
            if (WaypointWorldRenderer.shouldHideNearPlayer(w, playerPos, appearance.hideWaypointLabelsNearPlayer()
                    ? WaypointVisibility.squaredRadius(appearance.hideWaypointLabelsNearRadius()) : 0)) return;
            WaypointWorldRenderer.State state = WaypointWorldRenderer.stateFor(group, i, currentIdx);
            if (world.shouldHideCompletedSequenceWaypoint(group, i, currentIdx, state, config.showCompleted(), w)) return;
            if (w.hasFlag(Waypoint.FLAG_HIDE_NAME)) return;

            WaypointWorldRenderer.populateWaypointRenderAnchor(level, w, waypointBoxBoundsScratch);
            double ax = waypointBoxBoundsScratch[0];
            double ay = waypointBoxBoundsScratch[1] - 0.5 + labelLift;
            double az = waypointBoxBoundsScratch[2];
            double rx = ax - camPos.x, ry = ay - camPos.y, rz = az - camPos.z;
            double distanceSq = rx * rx + ry * ry + rz * rz;
            if (!WaypointWorldRenderer.withinRouteDistance(appearance, w, camPos)) return;
            double labelMax = appearance.labelMaxDistance();
            if (labelMax > 0 && distanceSq > labelMax * labelMax) return;
            if (WaypointWorldRenderer.isStaticBeyondDistanceLimit(group, distanceSq, WaypointWorldRenderer.squaredDistanceLimit(appearance.maxStaticWaypointRenderDistance()))) {
                return;
            }

            if (!labelProjector.project(ax, ay, az, screenW, screenH, labelScreenScratch)) {
                return;
            }
            double sx = labelScreenScratch[0];
            double sy = labelScreenScratch[1];
            if (!WaypointLabelAppearance.nearScreen(sx, sy, screenW, screenH)) return;
            // Static routes can offer far more labels than the budget draws, so their raycast
            // waits until selection reaches them (see drawBudgetedLabels). Labels whose presence
            // decides another's (sequence de-duplication, compass and structure pairs) check now.
            boolean losPending = false;
            if (world.lineOfSight(group, w)) {
                if (deferLabelVisibility(group, w)) {
                    losPending = true;
                } else if (!world.shouldRenderProjectedDepthCheckedWaypoint(
                        mc, level, w, sx, sy, screenW, screenH)) {
                    return;
                }
            }

            float labelScale = labelScaleForDepth(
                    labelProjector.depth(ax, ay, az),
                    labelProjector.fovDegrees(),
                    scaleLabelsWithDistance,
                    configuredLabelScale);
            float stateAlpha = world.alphaFor(group, i, state);
            float alpha = stateAlpha * (float) appearance.labelOpacity();
            if (!labelAlphaVisible(alpha) && (!appearance.showLabelBackdrop()
                    || !labelAlphaVisible(stateAlpha * (float) appearance.labelBackdropOpacity()))) return;
            int nameColor = colorizeNames && appearance.showWaypointNames()
                    ? 0xFF000000 | world.resolvedWaypointColor(group, i, w.color())
                    : 0xFF000000 | appearance.labelTextColor();
            LabelCandidate candidate = nextLabelCandidate();
            candidate.collectionOrder = labelCandidateCount - 1;
            candidate.set(group, i, w, null, hasSubwaypoints, sx, sy, distanceSq, nameColor, alpha, labelScale);
            candidate.appearance = appearance;
            candidate.backgroundAlpha = stateAlpha * (float) appearance.labelBackdropOpacity();
            candidate.focused = WaypointLabelAppearance.focused(sx, sy, screenW * .5, screenH * .5);
            candidate.current = state == WaypointWorldRenderer.State.CURRENT;
            candidate.detail = WaypointLabelAppearance.showDetail(appearance, distanceSq, candidate.focused);
            candidate.losPending = losPending;
            candidate.worldX = ax;
            candidate.worldY = ay;
            candidate.worldZ = az;
            if (!hasLabelRows(appearance, group, w, candidate.detail)
                    && ("NONE".equals(appearance.waypointIcon()) || !labelAlphaVisible(alpha))) {
                candidate.clear();
                labelCandidateCount--;
            }
        });
        if (group.loadMode() == WaypointGroup.LoadMode.SEQUENCE) {
            labelCandidateCount = retainDistinctSequenceLabels(labelCandidates, firstCandidate,
                    labelCandidateCount, labelPositions);
        }
    }

    static Object2IntOpenCustomHashMap<LabelCandidate> newLabelPositionIndex() {
        var positions = new Object2IntOpenCustomHashMap<LabelCandidate>(new Hash.Strategy<>() {
            @Override public int hashCode(LabelCandidate label) {
                if (label == null) return 0;
                int hash = System.identityHashCode(label.group);
                hash = 31 * hash + Double.hashCode(label.waypoint.centerX());
                hash = 31 * hash + Double.hashCode(label.waypoint.centerY());
                return 31 * hash + Double.hashCode(label.waypoint.centerZ());
            }

            @Override public boolean equals(LabelCandidate a, LabelCandidate b) {
                return a == b || a != null && b != null && a.group == b.group
                        && a.waypoint.centerX() == b.waypoint.centerX()
                        && a.waypoint.centerY() == b.waypoint.centerY()
                        && a.waypoint.centerZ() == b.waypoint.centerZ();
            }
        });
        positions.defaultReturnValue(-1);
        return positions;
    }

    static int retainDistinctSequenceLabels(List<LabelCandidate> labels, int start, int count,
                                           Object2IntOpenCustomHashMap<LabelCandidate> positions) {
        positions.clear();
        for (int i = start; i < count; i++) {
            LabelCandidate candidate = labels.get(i);
            int j = positions.getInt(candidate);
            if (j < 0) {
                positions.put(candidate, i);
            } else {
                LabelCandidate other = labels.get(j);
                int current = candidate.group.currentIndex();
                int distance = Math.abs(candidate.index - current);
                int otherDistance = Math.abs(other.index - current);
                if (distance < otherDistance || distance == otherDistance && candidate.index < other.index) {
                    positions.removeInt(other);
                    positions.put(candidate, j);
                    labels.set(j, candidate);
                    labels.set(i, other);
                }
                LabelCandidate removed = labels.get(i);
                labels.set(i, labels.get(--count));
                labels.set(count, removed);
                removed.clear();
                i--;
            }
        }
        positions.clear();
        return count;
    }

    static int retainDistinctCompassLabels(List<LabelCandidate> labels, int count) {
        for (int i = 0; i < count; i++) {
            LabelCandidate target = labels.get(i);
            if (!CompassMarkerState.isTarget(target.waypoint)) continue;
            for (int j = 0; j < count; j++) {
                LabelCandidate structure = labels.get(j);
                if (!structure.group.runtimeOnly()
                        || !structure.group.id().startsWith(CrystalHollowsStructureFolder.GROUP_PREFIX)
                        || target.waypoint.centerX() != structure.waypoint.centerX()
                        || target.waypoint.centerY() != structure.waypoint.centerY()
                        || target.waypoint.centerZ() != structure.waypoint.centerZ()) continue;
                structure.focused |= target.focused;
                labels.set(i, labels.get(--count));
                labels.set(count, target);
                target.clear();
                i--;
                break;
            }
        }
        return count;
    }

    private void drawBudgetedLabels(GuiGraphicsExtractor g, Font font, int count) {
        selectBudgetedLabels(font, count);
        for (LabelCandidate candidate : drawnLabelCandidates) {
            prepareCandidateRows(candidate);
            drawCandidateLabel(g, font, candidate);
        }
    }

    /** Picks the labels to draw this frame into {@code drawnLabelCandidates}, farthest first. */
    private void selectBudgetedLabels(Font font, int count) {
        drawnLabelCandidates.clear();
        labelCandidateCount = retainDistinctCompassLabels(labelCandidates, labelCandidateCount);
        count = Math.min(count, labelCandidateCount);
        if (count <= 0) return;
        boolean overlap = false;
        boolean losPending = false;
        for (int i = 0; i < labelCandidateCount; i++) {
            LabelCandidate candidate = labelCandidates.get(i);
            overlap |= candidate.appearance.preventLabelOverlap();
            losPending |= candidate.losPending;
        }
        if (overlap) {
            // Sorting needs only priority and distance; rows and bounds are built lazily for the
            // labels selection actually considers, not for every candidate.
            labelCandidates.subList(0, labelCandidateCount).sort(LABEL_PRIORITY_THEN_NEAREST);
        } else if (losPending) {
            labelCandidates.subList(0, labelCandidateCount).sort(LABEL_NEAREST_FIRST);
        } else {
            if (count < labelCandidateCount) selectNearestLabels(count);
            labelCandidates.subList(0, count).sort(LABEL_NEAREST_FIRST);
        }
        boolean layout = overlap;
        selectLabelsForDrawing(labelCandidates, labelCandidateCount, count, overlap, drawnLabelCandidates,
                candidate -> {
                    if (candidate.losPending) {
                        if (!world.shouldRenderProjectedDepthCheckedWaypoint(Minecraft.getInstance(),
                                Minecraft.getInstance().level, candidate.waypoint,
                                candidate.screenX, candidate.screenY, labelScreenW, labelScreenH)) return false;
                        candidate.losPending = false;
                    }
                    if (layout) {
                        prepareCandidateRows(candidate);
                        prepareCandidateBounds(font, candidate);
                    }
                    return true;
                });
    }

    static void selectLabelsForDrawing(List<LabelCandidate> candidates, int candidateCount, int budget,
                                       boolean preventOverlap, List<LabelCandidate> selected) {
        selectLabelsForDrawing(candidates, candidateCount, budget, preventOverlap, selected, candidate -> true);
    }

    /** Fills the budget in candidate order; {@code admit} drops a label (occluded) or prepares it first. */
    static void selectLabelsForDrawing(List<LabelCandidate> candidates, int candidateCount, int budget,
                                       boolean preventOverlap, List<LabelCandidate> selected,
                                       Predicate<LabelCandidate> admit) {
        selected.clear();
        for (int i = 0; i < candidateCount && selected.size() < budget; i++) {
            LabelCandidate candidate = candidates.get(i);
            if (!admit.test(candidate)) continue;
            if (preventOverlap) acceptLabel(candidate, selected);
            else selected.add(candidate);
        }
        selected.sort(LABEL_NEAREST_FIRST.reversed());
    }

    static boolean acceptLabel(LabelCandidate candidate, List<LabelCandidate> drawn) {
        if (candidate.appearance.preventLabelOverlap()) {
            for (int i = 0; i < drawn.size(); i++) {
                LabelCandidate other = drawn.get(i);
                if (WaypointLabelAppearance.overlaps(candidate.left, candidate.top, candidate.right, candidate.bottom,
                        other.left, other.top, other.right, other.bottom)) return false;
            }
        }
        drawn.add(candidate);
        return true;
    }

    private void prepareCandidateRows(LabelCandidate c) {
        if (c.rowsBuilt) return;
        c.rowsBuilt = true;
        ResolvedStyle a = c.appearance;
        if (a.showRouteProgress() && !c.group.temp()) c.routeProgressText = routeProgressText(c.group, c.index);
        String role = labelRole(c.group, c.index, c.waypoint,
                WaypointWorldRenderer.stateFor(c.group, c.index, c.group.currentIndex()));
        appendLabelRows(c.rows, a, c.group, c.index, c.waypoint, c.detail, role, Math.sqrt(c.distanceSquared),
                c.routeProgressText);
    }

    static boolean hasLabelRows(ResolvedStyle appearance, WaypointGroup group, Waypoint waypoint,
            boolean detail) {
        if (hasNameRow(appearance, group, waypoint) || appearance.showWaypointRoleBadge()) return true;
        return detail && (appearance.labelShowRouteName()
                || appearance.showRouteProgress() && !group.temp()
                || appearance.showWaypointDistances()
                || appearance.labelShowCoordinates());
    }

    private void prepareCandidateBounds(Font font, LabelCandidate c) {
        ResolvedStyle a = c.appearance;
        int textWidth = 0;
        for (String row : c.rows) textWidth = Math.max(textWidth, font.width(labelText(row)));
        double width = WaypointLabelAppearance.labelWidth(textWidth, !c.rows.isEmpty(),
                !"NONE".equals(a.waypointIcon()), c.scale);
        c.left = c.screenX - width / 2 - 2;
        c.right = c.screenX + width / 2 + 2;
        c.top = c.screenY - ("NONE".equals(a.waypointIcon()) ? 0 : 12 * c.scale) - 2;
        c.bottom = c.screenY + c.rows.size() * labelRowAdvance(font, c.scale) + 2;
    }

    private static void drawCandidateIcon(GuiGraphicsExtractor g, LabelCandidate c) {
        WaypointLabelAppearance.drawIcon(g, c.appearance.waypointIcon(), c.screenX, c.screenY - 8 * c.scale,
                c.scale, RenderHelpers.withAlpha(c.nameColor, c.alpha));
    }

    private void drawCandidateLabel(GuiGraphicsExtractor g, Font font, LabelCandidate c) {
        drawCandidateIcon(g, c);
        double rowY = c.screenY;
        for (int i = 0; i < c.rows.size(); i++) {
            drawCenteredLabel(g, font, c.rows.get(i), c.screenX, rowY,
                    RenderHelpers.withAlpha(labelRowColor(c.appearance,
                            i == 0 && hasNameRow(c.appearance, c.group, c.waypoint), c.nameColor), c.alpha),
                    c.backgroundAlpha, c.scale, c.appearance);
            rowY += labelRowAdvance(font, c.scale);
        }
    }

    private void clearLabelCandidates() {
        drawnLabelCandidates.clear();
        for (int i = 0; i < labelCandidateCount; i++) {
            labelCandidates.get(i).clear();
        }
        labelCandidateCount = 0;
    }

    private void selectNearestLabels(int count) {
        int target = count - 1;
        int left = 0;
        int right = labelCandidateCount - 1;
        while (left < right) {
            int pivot = partitionLabels(left, right, (left + right) >>> 1);
            if (pivot == target) return;
            if (pivot > target) right = pivot - 1;
            else left = pivot + 1;
        }
    }

    private int partitionLabels(int left, int right, int pivotIndex) {
        LabelCandidate pivot = labelCandidates.get(pivotIndex);
        swapLabelCandidates(pivotIndex, right);
        int store = left;
        for (int i = left; i < right; i++) {
            if (LABEL_NEAREST_FIRST.compare(labelCandidates.get(i), pivot) < 0) {
                swapLabelCandidates(store++, i);
            }
        }
        swapLabelCandidates(store, right);
        return store;
    }

    private void swapLabelCandidates(int a, int b) {
        if (a == b) return;
        LabelCandidate tmp = labelCandidates.get(a);
        labelCandidates.set(a, labelCandidates.get(b));
        labelCandidates.set(b, tmp);
    }

    private LabelCandidate nextLabelCandidate() {
        if (labelCandidateCount == labelCandidates.size()) {
            labelCandidates.add(new LabelCandidate());
        }
        return labelCandidates.get(labelCandidateCount++);
    }

    public static float labelScaleForDepth(double depth, float fovDegrees,
                                        boolean enabled, double userScale) {
        double baseScale = clampLabelScale(userScale);
        if (!enabled) return (float) baseScale;
        if (depth <= 0.0 || !Double.isFinite(depth)) return (float) baseScale;

        double currentFov = MathUtil.clampLowWins(fovDegrees, 1.0, 179.0);
        double fovScale = Math.tan(Math.toRadians(LABEL_SCALE_BASELINE_FOV_DEGREES) * 0.5)
                / Math.tan(Math.toRadians(currentFov) * 0.5);
        double scale = Math.min(1.0, fovScale * LABEL_SCALE_REFERENCE_DEPTH / depth);
        return (float) clampLabelScale(baseScale * scale);
    }

        private static double clampLabelScale(double scale) {
        double safe = Double.isFinite(scale) ? scale : 1.0;
        return MathUtil.clampLowWins(safe, LABEL_SCALE_MIN, LABEL_SCALE_MAX);
    }

    public static boolean labelAlphaVisible(float alpha) {
        return alpha >= 4.0f / 255.0f;
    }

    private static double labelRowAdvance(Font font, float scale) {
        return (font.lineHeight + DISTANCE_ROW_GAP) * scale;
    }

    private static FormattedCharSequence labelText(String text) {
        Language language = Language.getInstance();
        if (language != labelTextLanguage) {
            LABEL_TEXT.clear();
            labelTextLanguage = language;
        }
        FormattedCharSequence ordered = LABEL_TEXT.get(text);
        if (ordered == null) {
            ordered = language.getVisualOrder(LabelText.styled(text));
            LABEL_TEXT.put(text, ordered);
        }
        return ordered;
    }

    public static void drawCenteredLabel(GuiGraphicsExtractor g, Font font, String text,
                                   double cx, double top, int argb, float alpha,
                                   float scale, ResolvedStyle appearance) {
        FormattedCharSequence ordered = labelText(text);
        int width = font.width(ordered);
        double left = cx - (width * scale) / 2.0;
        int drawX = (int) Math.floor(left);
        int drawY = (int) Math.floor(top);
        float subpixelX = (float) (left - drawX);
        float subpixelY = (float) (top - drawY);

        g.pose().pushMatrix();
        g.pose().translate(drawX + subpixelX, drawY + subpixelY);
        if (scale != 1.0f) {
            g.pose().scale(scale, scale);
        }
        if (appearance.showLabelBackdrop()) {
            g.fill(-BACKDROP_PAD_X, -BACKDROP_PAD_Y,
                    width + BACKDROP_PAD_X, font.lineHeight - 1 + BACKDROP_PAD_Y,
                    RenderHelpers.withAlpha(LABEL_BACKDROP_ARGB, alpha));
        }
        if (labelAlphaVisible((argb >>> 24) / 255.0f)) g.text(font, ordered, 0, 0, argb,
                appearance.showLabelTextShadow());
        g.pose().popMatrix();
    }

    static int labelRowColor(ResolvedStyle appearance, boolean nameRow, int nameColor) {
        return nameRow || appearance.labelColorForAllText() ? nameColor : DISTANCE_ARGB;
    }

    public static String routeProgressText(WaypointGroup group) {
        return formatProgressPercent(RouteProgress.snapshot(group).percentComplete);
    }

    public static String routeProgressText(WaypointGroup group, int index) {
        if (group.loadMode() == WaypointGroup.LoadMode.STATIC || index == group.currentIndex()) {
            return routeProgressText(group);
        }
        int stage = group.isSubwaypoint(index) ? group.parentMainIndex(index) : index;
        int total = group.enabledMainWaypointCount();
        int preceding = group.enabledMainsBefore(stage);
        return formatProgressPercent(total == 0 ? 0 : preceding * 100.0 / total);
    }

    static String formatProgressPercent(double percent) {
        double safePercent = Double.isFinite(percent)
                ? MathUtil.clampLowWins(percent, 0.0, 100.0)
                : 0.0;
        long tenths = Math.round(safePercent * 10.0);
        return (tenths / 10) + "." + (tenths % 10) + "%";
    }

    public static String labelRole(WaypointGroup group, int index, Waypoint waypoint,
            WaypointWorldRenderer.State state) {
        if (waypoint.isSubwaypoint()) return "sub";
        if (state == WaypointWorldRenderer.State.CURRENT) return "current";
        if (state == WaypointWorldRenderer.State.COMPLETED) return "completed";
        return index == group.nextMainIndexAfter(group.currentIndex()) ? "next" : "upcoming";
    }

    public static List<String> labelRows(ResolvedStyle appearance, WaypointGroup group, int index,
                                         Waypoint waypoint, boolean detail, String role, double distance,
                                         String progressText) {
        List<String> rows = new ArrayList<>(6);
        appendLabelRows(rows, appearance, group, index, waypoint, detail, role, distance, progressText);
        return rows;
    }

    private static void appendLabelRows(List<String> rows, ResolvedStyle appearance, WaypointGroup group,
                                        int index, Waypoint waypoint, boolean detail, String role,
                                        double distance, String progressText) {
        if (hasNameRow(appearance, group, waypoint)) {
            String label = labelFor(group, index, waypoint, group.hasSubwaypoints());
            if (label.indexOf('{') >= 0) {
                label = label.replace("{distance}", distanceLabel((int) distance))
                        .replace("{index}", Integer.toString(group.mainOrdinal(index)))
                        .replace("{total}", Integer.toString(group.mainWaypointCount()))
                        .replace("{route}", AmpersandFormatting.translate(group.name()));
            }
            rows.add(label);
        }
        if (appearance.showWaypointRoleBadge()) rows.add(I18n.get("waypointer.label.role." + role));
        if (detail) {
            if (appearance.labelShowRouteName()) rows.add(group.name());
            if (appearance.showRouteProgress() && progressText != null) rows.add(progressText);
            if (appearance.showWaypointDistances()) rows.add(distanceLabel((int) distance));
            if (appearance.labelShowCoordinates()) rows.add(waypoint.coordinatesText());
        }
    }

    public static boolean hasNameRow(ResolvedStyle appearance, WaypointGroup group, Waypoint waypoint) {
        if (!appearance.showWaypointNames()) return false;
        if (DungeonRoomRoutes.isDungeonRoomRoute(group)) return shouldShowDungeonWaypointName(waypoint);
        return waypoint != null && waypoint.hasName() || appearance.numberUnnamedWaypoints();
    }

    public static String labelFor(WaypointGroup g, int i, Waypoint w, boolean hasSubwaypoints) {
        if (w.hasName()) return AmpersandFormatting.translate(w.name());
        if (g.isSubwaypoint(i) || (hasSubwaypoints && g.loadMode() == WaypointGroup.LoadMode.STATIC)) {
            return g.displayIndexLabel(i);
        }
        if (g.loadMode() == WaypointGroup.LoadMode.STATIC) return indexLabel(i + 1);
        return indexLabel(hasSubwaypoints ? g.mainOrdinal(i) : i + 1);
    }

    static String distanceLabel(int distance) {
        return distance >= 0 && distance < DISTANCE_CACHE_MAX ? DISTANCE_CACHE[distance] : distance + "m";
    }

    private static String indexLabel(int number) {
        if (number < 0 || number >= INDEX_LABELS.length) return "#" + number;
        String label = INDEX_LABELS[number];
        if (label == null) INDEX_LABELS[number] = label = "#" + number;
        return label;
    }

    static boolean shouldShowDungeonWaypointName(Waypoint waypoint) {
        return waypoint != null && waypoint.hasName();
    }

    static final class LabelCandidate {
        ResolvedStyle appearance;
        final ArrayList<String> rows = new ArrayList<>(6);
        boolean focused, current, detail;
        double left, top, right, bottom;
        float backgroundAlpha;
        WaypointGroup group;
        Waypoint waypoint;
        String routeProgressText;
        int index;
        int collectionOrder;
        boolean hasSubwaypoints;
        double screenX;
        double screenY;
        double distanceSquared;
        int nameColor;
        float alpha;
        float scale;
        boolean rowsBuilt;
        /** Line of sight still to be checked when selection reaches this label. */
        boolean losPending;
        /** Where the label sits in the world (in-world labels). */
        double worldX, worldY, worldZ;

        void set(WaypointGroup group, int index, Waypoint waypoint, String routeProgressText,
                 boolean hasSubwaypoints, double screenX,
                 double screenY, double distanceSquared, int nameColor, float alpha,
                 float scale) {
            this.group = group;
            this.index = index;
            this.waypoint = waypoint;
            this.routeProgressText = routeProgressText;
            this.hasSubwaypoints = hasSubwaypoints;
            this.screenX = screenX;
            this.screenY = screenY;
            this.distanceSquared = distanceSquared;
            this.nameColor = nameColor;
            this.alpha = alpha;
            this.scale = scale;
        }

        void clear() {
            appearance = null;
            rows.clear();
            rowsBuilt = false;
            losPending = false;
            group = null;
            waypoint = null;
            routeProgressText = null;
            index = 0;
            hasSubwaypoints = false;
            screenX = 0.0;
            screenY = 0.0;
            distanceSquared = 0.0;
            nameColor = 0;
            alpha = 0.0f;
            scale = 0.0f;
        }
    }
}
