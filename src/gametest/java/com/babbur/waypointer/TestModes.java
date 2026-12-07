package com.babbur.waypointer;

import java.nio.file.Path;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * The system properties build.gradle's runClientGameTest sets to choose what a game test run does.
 *
 * <p>The tool modes (perf probe, render bench, screen gallery) each have their own entrypoint that
 * does nothing unless its property is set; the smoke suite skips itself while any tool mode is
 * requested.
 */
@SuppressWarnings("UnstableApiUsage")
public final class TestModes {
    /** Directory for the perf probe's frame report. */
    public static final String PERF_PROBE = "waypointer.test.perfProbe";
    /** Directory for the render benchmark's results. */
    public static final String RENDER_BENCH = "waypointer.test.renderBench";
    /** Screenshots every screen at several GUI scales. */
    public static final String SCREEN_GALLERY = "waypointer.test.screenGallery";
    /** Not a tool mode: the smoke suite also checks the Iris shader path. */
    public static final String SHADERS = "waypointer.test.shaders";

    private TestModes() {}

    public static boolean requested(String property) {
        String value = System.getProperty(property);
        return value != null && !value.isBlank() && !value.equalsIgnoreCase("false");
    }

    public static boolean toolModeRequested() {
        return requested(PERF_PROBE) || requested(RENDER_BENCH) || requested(SCREEN_GALLERY);
    }

    public static Path reportDirectory(String property) {
        return Path.of(System.getProperty(property));
    }

    /** Waits until the test world has rendered, Waypointer sees it as the private world and no screen is open. */
    public static void awaitPrivateWorld(ClientGameTestContext context, TestSingleplayerContext world) {
        GameTestCompat.waitForChunksRender(world);
        context.waitFor(client -> client.player != null && client.level != null
                && GameTestServices.live().api() != null
                && GameTestServices.live().api().currentZone() != null
                && "private_world".equals(GameTestServices.live().api().currentZone().id()), 600);
        context.waitForScreen(null);
    }
}
