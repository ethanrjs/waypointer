package com.babbur.waypointer.mixin.client;

import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.WaypointerClient;
import com.babbur.waypointer.chat.WaypointerContributorBadge;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayMixin {
    /** Runs for every listed player every frame the tab list is open; the badge lookup is cached. */
    @ModifyReturnValue(method = "getNameForDisplay", at = @At("RETURN"))
    private Component waypointer$badgeContributor(Component name) {
        ClientServices services = WaypointerClient.services();
        return WaypointerContributorBadge.applyTabName(name, services == null ? null : services.config());
    }
}
