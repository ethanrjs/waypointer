package com.babbur.waypointer.mixin.client;

import com.babbur.waypointer.render.HudCaching;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Optional ({@code require = 0}); HudCaching logs when it never runs. */
@Mixin(GuiRenderer.class)
public abstract class GuiRendererMixin {

    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void waypointer$guiDrawn(CallbackInfo ci) {
        HudCaching.guiDrawn();
    }
}
