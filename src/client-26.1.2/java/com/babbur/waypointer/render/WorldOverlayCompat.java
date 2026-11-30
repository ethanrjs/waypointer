package com.babbur.waypointer.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.util.FormattedCharSequence;

import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

public final class WorldOverlayCompat {
    private WorldOverlayCompat() {}

    public static void register(Consumer<LevelRenderContext> callback) {
        Objects.requireNonNull(callback, "callback");
        LevelRenderEvents.AFTER_TRANSLUCENT_TERRAIN.register(callback::accept);
    }

    public static boolean submit(LevelRenderContext context, PoseStack poseStack,
                                 RenderType renderType, RenderSubmission.Geometry geometry) {
        MultiBufferSource.BufferSource buffers = context.bufferSource();
        VertexConsumer vertices = buffers.getBuffer(renderType);
        try {
            geometry.emit(vertices, poseStack);
        } finally {
            buffers.endBatch(renderType);
        }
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
        Minecraft.getInstance().font.drawInBatch(text, x, y, color, shadow, pose.last().pose(),
                context.bufferSource(), seeThrough ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL,
                background, FULL_BRIGHT);
    }

    private static final List<Consumer<LevelRenderContext>> TOP = new ArrayList<>();
    private static boolean topRegistered;

    /** Drops what an unfinished frame left, and draws this frame's after the overlay's boxes. */
    public static void beginTop() {
        TOP.clear();
        if (topRegistered) return;
        topRegistered = true;
        LevelRenderEvents.END_MAIN.register(context -> {
            if (TOP.isEmpty()) return;
            try {
                for (Consumer<LevelRenderContext> draw : TOP) draw.accept(context);
                context.bufferSource().endBatch();
            } catch (RuntimeException | LinkageError failure) {
                HudCaching.abandon(failure);
            } finally {
                TOP.clear();
            }
        });
    }

    /** World-space text in front of everything, the overlay's own boxes included. */
    public static void submitTopText(LevelRenderContext context, PoseStack pose, float x, float y,
                                     FormattedCharSequence text, int color, int background, boolean shadow) {
        Matrix4f matrix = new Matrix4f(pose.last().pose());
        TOP.add(ctx -> Minecraft.getInstance().font.drawInBatch(text, x, y, color, shadow, matrix,
                ctx.bufferSource(), Font.DisplayMode.SEE_THROUGH, background, FULL_BRIGHT));
    }

    public static void submitTopGeometry(LevelRenderContext context, PoseStack pose, RenderType renderType,
                                         RenderSubmission.Geometry geometry) {
        PoseStack snapshot = new PoseStack();
        snapshot.last().set(pose.last());
        TOP.add(ctx -> geometry.emit(ctx.bufferSource().getBuffer(renderType), snapshot));
    }

    /** Draws the text batched by {@link #submitText} this pass. */
    public static void flushText(LevelRenderContext context) {
        context.bufferSource().endBatch();
    }

    private static final int FULL_BRIGHT = 0x00F000F0;
}
