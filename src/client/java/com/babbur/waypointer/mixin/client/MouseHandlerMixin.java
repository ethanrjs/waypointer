package com.babbur.waypointer.mixin.client;

import com.babbur.waypointer.WaypointerClient;
import com.babbur.waypointer.ClientServices;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void waypointer$editModeScroll(long window, double xOffset, double yOffset, CallbackInfo ci) {
        ClientServices services = WaypointerClient.services();
        if (services != null && services.repositionMode().handleScroll(Minecraft.getInstance(), yOffset)) ci.cancel();
    }
}
