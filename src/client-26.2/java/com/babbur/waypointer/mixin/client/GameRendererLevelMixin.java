package com.babbur.waypointer.mixin.client;

import com.babbur.waypointer.render.gpu.OverlayRenderer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The after-level hook post-world compositing draws from. {@code renderLevel}'s signature differs
 * between Minecraft versions, so each has its own copy of this class. Optional
 * ({@code require = 0}) like the hooks in {@link GameRendererMixin}: OverlayRenderer logs and drops
 * post-world compositing when it never fires.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererLevelMixin {

    @Inject(
            method = "render",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/GameRenderer;renderLevel(Lnet/minecraft/client/DeltaTracker;)V",
                    shift = At.Shift.AFTER),
            require = 0)
    private void waypointer$afterLevelRendered(CallbackInfo ci) {
        OverlayRenderer renderer = OverlayRenderer.activeOrNull();
        if (renderer != null) renderer.onAfterLevelRendered();
    }
}
