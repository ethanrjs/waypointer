package com.babbur.waypointer.render.gpu;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.texture.AbstractTexture;

/** The overlay pass calls whose signatures differ between Minecraft versions (the rest: OverlayGpu). */
final class OverlayPassCompat {

    private OverlayPassCompat() {}

    static void setPipeline(RenderPass pass, RenderPipeline pipeline) {
        pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
    }

    static void bindTextureUniform(RenderPass pass, String sampler, AbstractTexture texture) {
        pass.setUniform(sampler, texture.getTextureView(), texture.getSampler());
    }
}
