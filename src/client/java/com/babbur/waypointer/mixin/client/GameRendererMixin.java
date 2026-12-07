package com.babbur.waypointer.mixin.client;

import com.babbur.waypointer.render.HudCaching;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An optional hook ({@code require = 0}): a renamed method must not stop the game from starting.
 * It reports itself missing instead: HudCaching logs a frame start that never comes. The
 * after-level hook is in the per-version {@code GameRendererLevelMixin}.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @Inject(method = "extract", at = @At("HEAD"), require = 0)
    private void waypointer$beginFrame(CallbackInfo ci) {
        HudCaching.beginFrame();
    }
}
