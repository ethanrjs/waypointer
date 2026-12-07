package com.babbur.waypointer.render.gpu;

import com.babbur.waypointer.render.WaypointerRenderPipelines;
import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.ResolvedStyle;
import com.babbur.waypointer.config.WaypointerConfig;
import com.babbur.waypointer.core.ActiveGroupManager;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.render.HappySnowmanSession;
import com.babbur.waypointer.render.RenderCost;
import com.babbur.waypointer.render.WaypointPaintTextureCache;
import com.babbur.waypointer.render.WaypointRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.systems.CommandEncoder;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class OverlayRenderer implements AutoCloseable {

    private static volatile OverlayRenderer active;

    private final WaypointRenderer worldRenderer;
    private final ActiveGroupManager manager;
    private final WaypointerConfig config;
    private final OverlayRendererOptions options;
    private final OverlayPipelines pipelines;
    private final SceneKeyFactory keyFactory;
    private final OverlayPass pass = new OverlayPass();
    private final DepthSnapshot depthSnapshot = new DepthSnapshot();
    private final Map<MeshBucket, OverlayPass.MeshSet> meshes = new LinkedHashMap<>();

    private MeshCaptureSink captureSink;
    private PoseStack capturePose;
    private SceneKey lastKey = SceneKey.NONE;
    private SceneKey lastGlobal = SceneKey.NONE;
    private Map<Object, Long> lastScopeKeys = new IdentityHashMap<>();
    private Map<Object, Long> spareScopeKeys = new IdentityHashMap<>();
    private final List<Object> scopes = new ArrayList<>();
    private final Set<Object> rebuild = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<ResolvedStyle, Long> styleHashes = new IdentityHashMap<>();
    private final Map<Object, Fingerprints> fingerprints = new IdentityHashMap<>();
    private long[] groupKeys = new long[0];
    /** Whether the scene is already torn down, so a frame without routes does nothing. */
    private boolean sceneEmpty = true;
    private boolean forceFullRebuild;
    private long routeRebuilds;
    private OverlayCompositing effectiveCompositing;
    private OverlayPass.FrameView pendingView;
    private SceneKey pendingKey;
    private boolean pendingPostDraw;
    private boolean postHookObserved;
    private int postHookMissedFrames;
    private long fullRebuilds;

    private OverlayRenderer(WaypointRenderer worldRenderer, ActiveGroupManager manager,
                            WaypointerConfig config,
                            OverlayRendererOptions options) {
        this.worldRenderer = Objects.requireNonNull(worldRenderer, "worldRenderer");
        this.manager = Objects.requireNonNull(manager, "manager");
        this.config = Objects.requireNonNull(config, "config");
        this.options = Objects.requireNonNull(options, "options");
        this.pipelines = OverlayPipelines.create();
        this.keyFactory = new SceneKeyFactory(options);
        this.effectiveCompositing = options.compositing();
    }

    public static OverlayRenderer install(WaypointRenderer worldRenderer, ActiveGroupManager manager,
                                          WaypointerConfig config) {
        OverlayRendererOptions options = OverlayRendererOptions.fromSystemProperties();
        OverlayRenderer renderer = new OverlayRenderer(worldRenderer, manager, config, options);
        if (options.compositing().usesGpuRenderer()) {
            OverlayGpu.registerEndMain(renderer::onEndMain);
        }
        active = renderer;
        Waypointer.LOGGER.info("Waypointer overlay renderer: {} (irisAssign={})",
                options.compositing(), options.assignIrisPrograms());
        return renderer;
    }

    public static boolean ownsWorldGeometry() {
        OverlayRenderer renderer = active;
        return renderer != null && renderer.effectiveCompositing.usesGpuRenderer();
    }

    public static OverlayRenderer activeOrNull() {
        return active;
    }

    public int lastDrawCalls() {
        return pass.lastDrawCalls();
    }

    /** Frames that rebuilt every route's static geometry. */
    public long fullRebuilds() {
        return fullRebuilds;
    }

    /** Frames that rebuilt only the routes whose own key changed. */
    public long routeRebuilds() {
        return routeRebuilds;
    }

    public OverlayRendererOptions options() {
        return options;
    }

    public OverlayCompositing effectiveCompositing() {
        return effectiveCompositing;
    }

    public static void onPaintTextureCreated(WaypointPaintTextureCache.Entry entry) {
        OverlayRenderer renderer = active;
        if (renderer != null && entry != null) {
            renderer.pipelines.registerPainted(entry.id(), entry.throughWalls(), entry.depthTested());
        }
    }

    public static void onPaintTextureEvicted(WaypointPaintTextureCache.Entry entry) {
        OverlayRenderer renderer = active;
        if (renderer != null && entry != null) {
            for (MeshBucket bucket : renderer.pipelines.unregisterPainted(
                    entry.throughWalls(), entry.depthTested())) {
                OverlayPass.MeshSet set = renderer.meshes.remove(bucket);
                renderer.forceFullRebuild = true;
                if (set != null) {
                    closeStep("static paint mesh", set.statics::close);
                    closeStep("dynamic paint mesh", set.dynamics::close);
                }
                if (renderer.captureSink != null) {
                    closeStep("paint capture buffers",
                            () -> renderer.captureSink.removeBucket(bucket));
                }
            }
        }
    }

    public void onEndMain(LevelRenderContext ctx) {
        if (!effectiveCompositing.usesGpuRenderer()) return;
        long started = RenderCost.start();
        try {
            renderFrame(ctx);
        } catch (RuntimeException | LinkageError failure) {
            tripCircuitBreaker("in-world pass", failure);
        } finally {
            RenderCost.stop(started);
        }
    }

    private void tripCircuitBreaker(String stage, Throwable failure) {
        Waypointer.LOGGER.error("Waypointer GPU overlay failed during {}; reverting to the "
                + "immediate-mode renderer for this session. Report this with the trace below.",
                stage, failure);
        effectiveCompositing = OverlayCompositing.LEGACY_SUBMIT;
        pendingPostDraw = false;
        try {
            close();
        } catch (RuntimeException | LinkageError ignored) {
        }
        active = this;
    }

    private void renderFrame(LevelRenderContext ctx) {
        depthSnapshot.invalidate();
        pendingPostDraw = false;
        reconcilePostHook();

        IrisBridge iris = IrisBridge.get();
        boolean inWorld = effectiveCompositing == OverlayCompositing.IN_WORLD;
        boolean shaderPack = inWorld && iris.isShaderPackInUse();
        if (inWorld && iris.apiFailed()) {
            throw new IllegalStateException("The installed Iris API could not be queried");
        }
        if (WaypointerRenderPipelines.setShapedBoxEdges(!shaderPack)) forceFullRebuild = true;
        boolean shadowPass = inWorld && iris.isRenderingShadowPass();
        if (inWorld && iris.apiFailed()) {
            throw new IllegalStateException("The installed Iris shadow-pass state could not be queried");
        }
        if (shadowPass) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            resetSceneOnce();
            return;
        }
        Camera camera = MinecraftCompat.mainCamera(mc.gameRenderer);
        if (camera == null || !camera.isInitialized()) return;
        if (pipelines.refreshVertexLayouts()) discardCapturedGeometry();
        List<WaypointGroup> groups = manager.activeGroups();
        int paintOverflow = worldRenderer.reserveActivePaintsFor(groups);
        if (paintOverflow > 0 && options.debugLogging()) {
            Waypointer.LOGGER.warn("Retained renderer used RGB fallback for {} paint(s)",
                    paintOverflow);
        }
        if (groups.isEmpty()) {
            resetSceneOnce();
            return;
        }
        sceneEmpty = false;

        Vec3 cameraPos = camera.position();
        Vec3 playerPos = mc.player == null ? null : mc.player.position();
        // A temporary waypoint in focus turns on beams a style has off, which no style records.
        long staticGates = SceneKey.builder().mix(worldRenderer.staticGatesFingerprintFor(groups))
                .mix(manager.tempWaypointFocusActive()).finish().hash();
        SceneKey global = keyFactory.buildGlobal(config, cameraPos, level,
                level.getMinY(), level.getMaxY(), staticGates, HappySnowmanSession.facePaint());
        // Each route's static geometry depends on its own key; only changed routes re-emit.
        if (groupKeys.length < groups.size()) groupKeys = new long[Math.max(groups.size(), groupKeys.length * 2)];
        styleHashes.clear();
        long gameTime = level.getGameTime();
        for (int i = 0; i < groups.size(); i++) {
            WaypointGroup group = groups.get(i);
            long state = SceneKey.builder().mix(keyFactory.groupState(group, config, styleHashes))
                    .mix(worldRenderer.dungeonRouteLinesEnabledFor(group)).finish().hash();
            Fingerprints prints = fingerprints(group, global.hash(), state, level, gameTime, cameraPos, playerPos);
            groupKeys[i] = SceneKeyFactory.groupKey(state, prints.occlusion, prints.worldVisibility,
                    prints.blockShape);
        }
        SceneKey key = SceneKeyFactory.combine(global, groupKeys, groups.size());
        boolean rebuildAll = forceFullRebuild || !global.equals(lastGlobal);
        forceFullRebuild = false;
        // Static scopes: each route, and each route's far connector lines (which also follow the
        // camera's cell near the route, see WaypointRenderer.routeLineCellKeyFor).
        scopes.clear();
        rebuild.clear();
        Map<Object, Long> keysNow = spareScopeKeys;
        keysNow.clear();
        for (int i = 0; i < groups.size(); i++) {
            WaypointGroup group = groups.get(i);
            Object lines = worldRenderer.routeLineScope(group);
            long linesKey = SceneKey.builder().mix(groupKeys[i])
                    .mix(worldRenderer.routeLineCellKeyFor(group, cameraPos)).finish().hash();
            scopes.add(group);
            scopes.add(lines);
            noteScope(group, groupKeys[i], keysNow, rebuild);
            noteScope(lines, linesKey, keysNow, rebuild);
        }
        if (rebuildAll) fullRebuilds++;
        else if (!rebuild.isEmpty()) routeRebuilds++;
        if ((rebuildAll || !rebuild.isEmpty()) && options.debugLogging()) {
            Waypointer.LOGGER.info("[overlay] rebuild: {}", lastKey == SceneKey.NONE ? "first frame"
                    : rebuildAll ? "whole scene" : rebuild.size() + " of " + scopes.size() + " static scopes");
        }
        fingerprints.keySet().retainAll(keysNow.keySet());

        capture(ctx, key, rebuildAll ? null : rebuild, scopes);
        upload(scopes);
        lastKey = key;
        lastGlobal = global;
        spareScopeKeys = lastScopeKeys;
        lastScopeKeys = keysNow;

        OverlayPass.FrameView view = new OverlayPass.FrameView(
                OverlayGpu.projectionBuffer(), OverlayGpu.positionMatrix(ctx),
                cameraPos.x, cameraPos.y, cameraPos.z);
        // Before Iris is given the pipelines: one first built while drawing would have no program.
        pipelines.prepare(meshes.keySet());
        ensureIrisAssignment(shaderPack);

        if (effectiveCompositing == OverlayCompositing.POST_WORLD) {
            depthSnapshot.capture();
            pendingView = view;
            pendingKey = key;
            pendingPostDraw = true;
            return;
        }
        pass.draw(effectiveCompositing, view, key, meshes, pipelines, null);
    }

    public void onAfterLevelRendered() {
        postHookObserved = true;
        if (!pendingPostDraw || pendingView == null || pendingKey == null) return;
        pendingPostDraw = false;
        long started = RenderCost.start();
        try {
            pass.draw(OverlayCompositing.POST_WORLD, pendingView, pendingKey, meshes, pipelines,
                    depthSnapshot.isValid() ? depthSnapshot.view() : null);
        } catch (RuntimeException | LinkageError failure) {
            tripCircuitBreaker("post-world pass", failure);
        } finally {
            RenderCost.stop(started);
        }
    }

    /**
     * A route's visibility fingerprints. Recomputing them walks the route (raycasts, block
     * shapes), so they are kept while nothing they read can have changed: the same level tick
     * (block and route state only change on ticks), the route's content, progress, display
     * settings and styles, and the global key. A route with a distance rule or line of sight also
     * follows the camera and the player; it is walked again once either has moved as far as a
     * line-of-sight result is kept for, so a distance rule takes effect at most that far late.
     */
    private Fingerprints fingerprints(WaypointGroup group, long globalHash, long state, ClientLevel level,
                                      long gameTime, Vec3 cameraPos, Vec3 playerPos) {
        Fingerprints prints = fingerprints.get(group);
        if (prints == null) {
            prints = new Fingerprints(group);
            fingerprints.put(group, prints);
        } else if (prints.level == level && prints.gameTime == gameTime
                && prints.globalHash == globalHash && prints.state == state
                && prints.content == group.contentVersion() && prints.currentIndex == group.currentIndex()
                && (!prints.followsPosition || prints.takenNear(cameraPos, playerPos))) {
            return prints;
        }
        // Nothing is kept from a walk that failed part way.
        prints.level = null;
        prints.occlusion = options.occlusion().usesRaycast()
                ? worldRenderer.depthVisibilityFingerprintFor(prints.route, cameraPos) : 0L;
        prints.worldVisibility = worldRenderer.worldVisibilityFingerprintFor(prints.route, cameraPos, playerPos);
        prints.blockShape = worldRenderer.blockShapeFingerprintFor(prints.route);
        prints.followsPosition = worldRenderer.visibilityFollowsPositionFor(group);
        prints.takenAt(cameraPos, playerPos);
        prints.gameTime = gameTime;
        prints.globalHash = globalHash;
        prints.state = state;
        prints.content = group.contentVersion();
        prints.currentIndex = group.currentIndex();
        prints.level = level;
        return prints;
    }

    /** One route's fingerprints and what they were taken from. */
    private static final class Fingerprints {
        private static final double TOLERANCE_SQUARED =
                WaypointRenderer.visibilityCameraTolerance() * WaypointRenderer.visibilityCameraTolerance();

        final List<WaypointGroup> route;
        ClientLevel level;
        long gameTime;
        long globalHash;
        long state;
        long content;
        int currentIndex;
        boolean followsPosition;
        double cameraX, cameraY, cameraZ;
        boolean hasPlayer;
        double playerX, playerY, playerZ;
        long occlusion;
        long worldVisibility;
        long blockShape;

        Fingerprints(WaypointGroup group) {
            this.route = List.of(group);
        }

        void takenAt(Vec3 camera, Vec3 player) {
            cameraX = camera.x;
            cameraY = camera.y;
            cameraZ = camera.z;
            hasPlayer = player != null;
            if (player == null) return;
            playerX = player.x;
            playerY = player.y;
            playerZ = player.z;
        }

        boolean takenNear(Vec3 camera, Vec3 player) {
            if (hasPlayer != (player != null)
                    || !within(camera.x - cameraX, camera.y - cameraY, camera.z - cameraZ)) return false;
            return player == null || within(player.x - playerX, player.y - playerY, player.z - playerZ);
        }

        private static boolean within(double dx, double dy, double dz) {
            return dx * dx + dy * dy + dz * dz <= TOLERANCE_SQUARED;
        }
    }

    private void noteScope(Object scope, long key, Map<Object, Long> keysNow, Set<Object> rebuild) {
        keysNow.put(scope, key);
        Long previous = lastScopeKeys.get(scope);
        if (previous == null || previous != key) rebuild.add(scope);
    }

    private void capture(LevelRenderContext ctx, SceneKey key, Set<Object> rebuild,
                         List<Object> live) {
        if (captureSink == null) {
            capturePose = new PoseStack();
            captureSink = new MeshCaptureSink(pipelines, capturePose);
        }
        captureSink.beginCapture(rebuild, live);
        Vec3 origin = new Vec3(key.originX(), key.originY(), key.originZ());
        worldRenderer.emitWorldGeometryFor(ctx, capturePose, captureSink, origin,
                !options.occlusion().usesRaycast());
    }

    private void upload(List<Object> order) {
        CommandEncoder encoder = OverlayGpu.createCommandEncoder();
        for (Map.Entry<MeshBucket, MeshCaptureSink.Pair> entry : captureSink.buckets().entrySet()) {
            OverlayPass.MeshSet set = meshes.computeIfAbsent(entry.getKey(), OverlayPass.MeshSet::create);
            MeshCaptureSink.Pair pair = entry.getValue();
            if (captureSink.assembleStatics(pair, order)) {
                set.statics.upload(pair.statics, encoder);
            }
            set.dynamics.upload(pair.dynamics, encoder);
        }
    }

    private void discardCapturedGeometry() {
        for (OverlayPass.MeshSet set : meshes.values()) {
            closeStep("static overlay mesh", set.statics::close);
            closeStep("dynamic overlay mesh", set.dynamics::close);
        }
        meshes.clear();
        if (captureSink != null) closeStep("capture buffers", captureSink::close);
        captureSink = null;
        capturePose = null;
        lastKey = SceneKey.NONE;
        lastGlobal = SceneKey.NONE;
        lastScopeKeys = new IdentityHashMap<>();
        fingerprints.clear();
    }

    private void ensureIrisAssignment(boolean shaderPack) {
        if (!shaderPack || effectiveCompositing != OverlayCompositing.IN_WORLD) return;
        IrisBridge iris = IrisBridge.get();
        if (!options.assignIrisPrograms() || !iris.isIrisLoaded()) {
            throw new IllegalStateException(
                    "Iris shader pack is active but pipeline assignment is disabled");
        }
        if (!pipelines.assignIrisPrograms(iris)) {
            throw new IllegalStateException("Iris did not accept every active overlay pipeline");
        }
    }

    private void reconcilePostHook() {
        if (effectiveCompositing != OverlayCompositing.POST_WORLD) return;
        if (postHookObserved) {
            postHookMissedFrames = 0;
            postHookObserved = false;
            return;
        }
        if (++postHookMissedFrames > 30) {
            Waypointer.LOGGER.warn("Overlay post-world hook never fired; using in-world compositing");
            effectiveCompositing = OverlayCompositing.IN_WORLD;
            depthSnapshot.close();
        }
    }

    @Override
    public void close() {
        if (active == this) active = null;
        resetScene();
    }

    private void resetSceneOnce() {
        if (sceneEmpty) return;
        resetScene();
    }

    public void resetScene() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!minecraft.isSameThread()) {
            minecraft.execute(this::resetScene);
            return;
        }
        closeStep("paint reservation", WaypointPaintTextureCache::resetReservation);
        discardCapturedGeometry();
        closeStep("overlay pass", pass::close);
        closeStep("depth snapshot", depthSnapshot::close);
        keyFactory.reset();
        pendingView = null;
        pendingKey = null;
        pendingPostDraw = false;
        closeStep("paint textures", WaypointPaintTextureCache::clear);
        sceneEmpty = true;
    }

    private static void closeStep(String name, Runnable close) {
        try {
            close.run();
        } catch (RuntimeException | LinkageError failure) {
            Waypointer.LOGGER.warn("Could not close {}", name, failure);
        }
    }
}
