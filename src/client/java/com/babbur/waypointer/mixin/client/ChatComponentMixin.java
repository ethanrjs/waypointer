package com.babbur.waypointer.mixin.client;

import com.babbur.waypointer.ClientServices;
import com.babbur.waypointer.WaypointerClient;
import com.babbur.waypointer.chat.WaypointerContributorBadge;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {
    @ModifyVariable(method = "addServerSystemMessage", at = @At("HEAD"), argsOnly = true)
    private Component waypointer$badgeServerSystemMessage(Component message) {
        ClientServices services = WaypointerClient.services();
        return WaypointerContributorBadge.apply(message, services == null ? null : services.config());
    }

    @ModifyVariable(method = "addPlayerMessage", at = @At("HEAD"), argsOnly = true)
    private Component waypointer$badgePlayerMessage(Component message) {
        ClientServices services = WaypointerClient.services();
        if (services == null) return WaypointerContributorBadge.apply(message, null);
        Component badged = WaypointerContributorBadge.apply(message, services.config());
        return services.chatImportDetector().decorate(badged);
    }
}
