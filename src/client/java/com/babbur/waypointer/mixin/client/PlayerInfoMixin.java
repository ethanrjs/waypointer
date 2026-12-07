package com.babbur.waypointer.mixin.client;

import com.babbur.waypointer.render.HappySnowmanSession;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PlayerInfo.class)
public abstract class PlayerInfoMixin {
    /** Runs for every player every frame; it returns the skin untouched unless the snowman easter egg is on. */
    @ModifyReturnValue(method = "getSkin", at = @At("RETURN"))
    private PlayerSkin waypointer$happySnowmanSkin(PlayerSkin skin) {
        return HappySnowmanSession.override(skin);
    }
}
