package com.babbur.waypointer;

import com.babbur.waypointer.api.RouteLoadMode;
import com.babbur.waypointer.api.RouteSpec;
import com.babbur.waypointer.api.WaypointFlags;
import com.babbur.waypointer.api.WaypointSpec;
import com.babbur.waypointer.render.gpu.OverlayRenderer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;

/**
 * A route created through the public API must reach the GPU overlay (a rebuild that includes it,
 * then frames with draw calls), and the overlay must keep drawing it after a resource reload.
 * The shader checks hang off the same route and reload, so they run here too.
 */
@SuppressWarnings("UnstableApiUsage")
final class WorldOverlaySmokeTest {
    /** Frames with overlay draw calls to wait for, so a check never passes on a stale frame. */
    private static final int FRESH_FRAMES = 3;
    private static final int TIMEOUT_TICKS = 200;
    private static volatile long drawnFrames;
    private static boolean counting;

    private WorldOverlaySmokeTest() {}

    static void run(ClientGameTestContext context) {
        context.runOnClient(client -> {
            if (counting) return;
            counting = true;
            LevelRenderEvents.END_MAIN.register(renderContext -> {
                OverlayRenderer renderer = OverlayRenderer.activeOrNull();
                if (renderer != null && renderer.lastDrawCalls() > 0) drawnFrames++;
            });
        });
        ShaderCompatibilitySmokeTest.prepare(context);
        long rebuildsBefore = context.computeOnClient(client -> {
            if (!OverlayRenderer.ownsWorldGeometry()) {
                throw new AssertionError("The default GPU overlay renderer is not active");
            }
            return rebuilds(OverlayRenderer.activeOrNull());
        });
        String routeId = context.computeOnClient(client -> {
            var position = client.player.blockPosition().offset(0, 1, 8);
            return GameTestServices.live().api().createRoute(RouteSpec.builder()
                    .name("Launch test")
                    .zoneId("private_world")
                    .loadMode(RouteLoadMode.STATIC)
                    .waypoint(WaypointSpec.at(position.getX(), position.getY(), position.getZ())
                            .name("Waypoint").flags(WaypointFlags.THROUGH_WALL))
                    .build());
        });
        context.waitFor(client -> routeActive(routeId), 100);
        context.getInput().lookAt(0.0F, 0.0F);
        awaitDrawn(context, routeId, rebuildsBefore, "the route was created");
        SmokeChecks.screenshot(context, "waypoint-rendered");
        ShaderCompatibilitySmokeTest.check(context, "before-resource-reload");

        var reload = context.computeOnClient(client -> client.reloadResourcePacks());
        context.waitFor(client -> reload.isDone(), 600);
        reload.join();
        // A reload need not rebuild the meshes, so only require fresh frames that still draw.
        awaitDrawn(context, routeId, Long.MIN_VALUE, "the resource reload");
        SmokeChecks.screenshot(context, "waypoint-after-resource-reload");
        ShaderCompatibilitySmokeTest.check(context, "after-resource-reload");
        ShaderCompatibilitySmokeTest.checkToggle(context);
    }

    private static void awaitDrawn(ClientGameTestContext context, String routeId, long rebuildsBefore, String after) {
        long framesBefore = context.computeOnClient(client -> drawnFrames);
        try {
            context.waitFor(client -> OverlayRenderer.ownsWorldGeometry() && routeActive(routeId)
                    && rebuilds(OverlayRenderer.activeOrNull()) > rebuildsBefore
                    && drawnFrames >= framesBefore + FRESH_FRAMES, TIMEOUT_TICKS);
        } catch (AssertionError timeout) {
            String state = context.computeOnClient(client -> {
                OverlayRenderer renderer = OverlayRenderer.activeOrNull();
                return "renderer " + (renderer == null ? "missing" : "present")
                        + ", owns world geometry " + OverlayRenderer.ownsWorldGeometry()
                        + ", route active " + routeActive(routeId)
                        + ", rebuilds " + rebuilds(renderer) + " (before " + rebuildsBefore + ")"
                        + ", last draw calls " + (renderer == null ? 0 : renderer.lastDrawCalls())
                        + ", frames with draws " + (drawnFrames - framesBefore);
            });
            throw new AssertionError("GPU overlay did not draw the route after " + after + ": " + state, timeout);
        }
    }

    private static boolean routeActive(String routeId) {
        return GameTestServices.live().api().activeGroups().stream()
                .anyMatch(group -> group.id().equals(routeId) && group.waypoints().size() == 1);
    }

    private static long rebuilds(OverlayRenderer renderer) {
        return renderer == null ? 0 : renderer.fullRebuilds() + renderer.routeRebuilds();
    }
}
