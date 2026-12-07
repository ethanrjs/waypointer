package com.babbur.waypointer.render;

import com.babbur.waypointer.Waypointer;
import com.babbur.waypointer.compat.MinecraftCompat;
import com.babbur.waypointer.config.WaypointerConfig;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Whether the HUD is being cached, such as by Lunar Client's HUD caching, and so whether tracers and
 * labels should draw in the world, which is still redrawn every frame (issue #195). It measures
 * the HUD rather than asking which client this is, so any HUD cache is found and one that is
 * switched off is not.
 */
public final class HudCaching {

    /** A HUD this long without a redraw is hidden (F1), so what replaces it hides as well. */
    private static final long HUD_HIDDEN_NANOS = 1_500_000_000L;

    private static final HudCacheDetector EXTRACTION = new HudCacheDetector();
    private static final HudCacheDetector DRAWING = new HudCacheDetector();
    private static boolean worldDrawn;
    private static boolean hudExtracted;
    private static boolean guiDrawn;
    private static long lastHudNanos;
    private static boolean detected;
    private static boolean replacing;
    private static boolean abandoned;
    /**
     * Frames seen without each of the two optional mixin hooks (GameRendererMixin's frame start,
     * GuiRendererMixin's GUI draw). They are optional so a renamed method cannot crash the game,
     * but a hook that never runs is logged once, since detection is then off.
     */
    private static final int MISSING_HOOK_FRAMES = 600;
    private static int framesWithoutBeginFrame;
    private static int hudFramesWithoutGuiDrawn;
    private static boolean guiHookSeen;
    private static boolean missingHookLogged;

    private HudCaching() {}

    /** Before a frame is prepared. The answer only changes here, so a frame never draws both ways. */
    public static void beginFrame() {
        framesWithoutBeginFrame = 0;
        long now = System.nanoTime();
        // Caches stop while a screen is open, which says nothing about the HUD without one.
        if (worldDrawn && MinecraftCompat.screen(Minecraft.getInstance()) == null) {
            EXTRACTION.frame(now, hudExtracted);
            DRAWING.frame(now, guiDrawn);
        }
        worldDrawn = false;
        hudExtracted = false;
        guiDrawn = false;
        boolean found = EXTRACTION.detected() || DRAWING.detected();
        if (found != detected) {
            detected = found;
            Waypointer.LOGGER.info(found ? "HUD caching detected: {} extracted, {} drawn"
                    : "HUD caching no longer detected: {} extracted, {} drawn",
                    EXTRACTION.lastWindow(), DRAWING.lastWindow());
        }
        replacing = detected && lastHudNanos != 0 && now - lastHudNanos < HUD_HIDDEN_NANOS;
    }

    static void worldDrawn() {
        worldDrawn = true;
        if (++framesWithoutBeginFrame == MISSING_HOOK_FRAMES) {
            logMissingHook("GameRenderer.extract (GameRendererMixin)");
        }
    }

    static void hudExtracted() {
        hudExtracted = true;
        lastHudNanos = System.nanoTime();
        if (!guiHookSeen && ++hudFramesWithoutGuiDrawn == MISSING_HOOK_FRAMES) {
            logMissingHook("GuiRenderer.render (GuiRendererMixin)");
        }
    }

    public static void guiDrawn() {
        guiDrawn = true;
        guiHookSeen = true;
    }

    private static void logMissingHook(String target) {
        if (missingHookLogged) return;
        missingHookLogged = true;
        Waypointer.LOGGER.warn("Waypointer's hook into {} never ran; HUD caching detection is off. "
                + "This Minecraft version probably renamed the method.", target);
    }

    public static boolean detected() {
        return detected;
    }

    /** Tracers and labels replace their HUD versions this frame, looking the same. */
    static boolean replacesHud(WaypointerConfig config) {
        return replacing && !abandoned && config.detectHudCaching();
    }

    /** Goes back to the HUD for the session: choppy labels are better than none. */
    static void abandon(Throwable failure) {
        if (abandoned) return;
        abandoned = true;
        Waypointer.LOGGER.error("Could not draw labels in the world; using the cached HUD instead", failure);
    }

    /** Redraws counted in a window of frames; {@code frames} is negative before the first window ends. */
    public record Window(int redraws, int frames) {
        public boolean measured() {
            return frames >= 0;
        }
    }

    /** For the debug report: the detection, both measured windows, and clients known to cache the HUD. */
    public record DebugSnapshot(boolean detected, boolean abandoned, Window extraction, Window drawing,
                                List<String> knownSources) {}

    public static DebugSnapshot debugSnapshot() {
        return new DebugSnapshot(detected, abandoned, EXTRACTION.lastWindowCounts(),
                DRAWING.lastWindowCounts(), knownSources());
    }

    /** Only reported. Which client this is never decides how anything draws. */
    private static List<String> knownSources() {
        List<String> found = new ArrayList<>();
        for (var mod : FabricLoader.getInstance().getAllMods()) {
            String id = mod.getMetadata().getId().toLowerCase(Locale.ROOT);
            if (id.contains("lunar") || id.equals("ichor") || id.equals("exordium")
                    || id.equals("gnetum")
                    || id.equals("immediatelyfast") || id.contains("feather")) found.add(id);
        }
        return List.copyOf(found);
    }
}
