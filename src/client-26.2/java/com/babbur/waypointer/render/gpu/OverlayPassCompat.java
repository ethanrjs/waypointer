package com.babbur.waypointer.render.gpu;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderPass;
import net.minecraft.client.renderer.texture.AbstractTexture;

/** The overlay pass calls whose signatures differ between Minecraft versions (the rest: OverlayGpu). */
final class OverlayPassCompat {

    private OverlayPassCompat() {}

    static void setPipeline(RenderPass pass, RenderPipeline pipeline) {
        pass.setPipeline(pipeline);
    }

    static void bindTextureUniform(RenderPass pass, String sampler, AbstractTexture texture) {
        pass.bindTexture(sampler, texture.getTextureView(), texture.getSampler());
    }
}
