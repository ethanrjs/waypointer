package com.babbur.waypointer.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.babbur.waypointer.Waypointer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.feature.CustomFeatureRenderer;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;
import org.joml.Vector4fc;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Consumer;

public final class WorldOverlayCompat {
    private static final int WORLD_OVERLAY_ORDER = Integer.MAX_VALUE;

    /** This frame's top layer; only frames that draw into it allocate one. */
    private static SubmitNodeStorage top;

    private static boolean topRegistered;
    private static FeatureRenderDispatcher topDispatcher;
    private static RenderBuffers topBuffers;

    private WorldOverlayCompat() {}

    public static void register(Consumer<LevelRenderContext> callback) {
        Objects.requireNonNull(callback, "callback");
        LevelRenderEvents.COLLECT_SUBMITS.register(callback::accept);
    }

    public static boolean submit(LevelRenderContext context, PoseStack poseStack,
                                 RenderType renderType, RenderSubmission.Geometry geometry) {
        SubmitNodeCollection nodes = (SubmitNodeCollection)
                context.submitNodeCollector().order(WORLD_OVERLAY_ORDER);
        nodes.afterTerrain.submit(new CustomFeatureRenderer.Submit(
                poseStack.last().copy(), renderType, (submittedPose, vertices) -> {
                    PoseStack snapshot = new PoseStack();
                    snapshot.last().set(submittedPose);
                    geometry.emit(vertices, snapshot);
                }));
        return true;
    }

    /** World-space text, like a nametag: {@code pose} already faces the camera at the right scale. */
    public static void submitText(LevelRenderContext context, PoseStack pose, float x, float y,
                                  FormattedCharSequence text, int color, int background, boolean seeThrough) {
        submitText(context, pose, x, y, text, color, background, seeThrough, false);
    }

    public static void submitText(LevelRenderContext context, PoseStack pose, float x, float y,
                                  FormattedCharSequence text, int color, int background, boolean seeThrough,
                                  boolean shadow) {
        context.submitNodeCollector().order(WORLD_OVERLAY_ORDER).submitText(pose, x, y, text, shadow,
                seeThrough ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL,
                RenderHelpers.FULL_BRIGHT_LIGHT, color, background, 0);
    }

    /** World-space text in front of everything, the overlay's own boxes included. */
    public static void submitTopText(LevelRenderContext context, PoseStack pose, float x, float y,
                                     FormattedCharSequence text, int color, int background, boolean shadow) {
        topLayer().order(0).texts.submit(new TextFeatureRenderer.Submit(new Matrix4f(pose.last().pose()),
                Font.DisplayMode.SEE_THROUGH, RenderHelpers.FULL_BRIGHT_LIGHT,
                new TextFeatureRenderer.Content.Text(x, y, text, shadow, color, background, 0)));
    }

    public static void submitTopGeometry(LevelRenderContext context, PoseStack pose, RenderType renderType,
                                         RenderSubmission.Geometry geometry) {
        topLayer().order(0).afterTerrain.submit(new CustomFeatureRenderer.Submit(
                pose.last().copy(), renderType, (submittedPose, vertices) -> {
                    PoseStack snapshot = new PoseStack();
                    snapshot.last().set(submittedPose);
                    geometry.emit(vertices, snapshot);
                }));
    }

    private static SubmitNodeStorage topLayer() {
        if (top == null) top = new SubmitNodeStorage();
        return top;
    }

    /**
     * Starts this frame's top layer. Vanilla's always-on-top pass here only runs for gizmos and all
     * its others come before the overlay's boxes, so the layer is a pass of its own after them.
     */
    public static void beginTop() {
        top = null;
        if (topRegistered) return;
        topRegistered = true;
        LevelRenderEvents.END_MAIN.register(context -> drawTop());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> closeTop());
    }

    private static void drawTop() {
        SubmitNodeStorage layer = top;
        top = null;
        if (layer == null) return;
        try {
            var renderer = Minecraft.getInstance().gameRenderer;
            // The level's own dispatcher and vertex buffers are still in use here.
            if (topDispatcher == null) {
                Minecraft mc = Minecraft.getInstance();
                topBuffers = new RenderBuffers(1);
                topDispatcher = new FeatureRenderDispatcher(topBuffers, mc.getModelManager(),
                        mc.getAtlasManager(), mc.font, renderer.gameRenderState());
            }
            try (var frame = topDispatcher.prepareFrame(layer)) {
                if (frame.isEmpty()) return;
                var target = renderer.mainRenderTarget();
                Optional<Vector4fc> keepColor = Optional.empty();
                try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                        () -> "Waypointer labels", target.getColorTextureView(), keepColor,
                        target.getDepthTextureView(), OptionalDouble.empty())) {
                    RenderSystem.bindDefaultUniforms(pass);
                    FeatureRenderDispatcher.renderAllFeatures(pass, frame);
                }
            } finally {
                topBuffers.endFrame();
            }
        } catch (RuntimeException | LinkageError failure) {
            HudCaching.abandon(failure);
            closeTop();
        }
    }

    private static void closeTop() {
        top = null;
        FeatureRenderDispatcher dispatcher = topDispatcher;
        topDispatcher = null;
        RenderBuffers buffers = topBuffers;
        topBuffers = null;
        if (dispatcher != null) {
            try {
                dispatcher.close();
            } catch (RuntimeException failure) {
                Waypointer.LOGGER.warn("Could not free the label layer's feature renderers", failure);
            }
        }
        if (buffers != null) {
            try {
                buffers.close();
            } catch (RuntimeException failure) {
                Waypointer.LOGGER.warn("Could not free the label layer's vertex buffers", failure);
            }
        }
    }

    /** Nothing to flush: submitted text is drawn with the rest of the frame. */
    public static void flushText(LevelRenderContext context) {
    }

}
