package com.craisinlord.antarchy.forge.mixins.multipart;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Multipart parts remain pickable/attackable but do not act as physical platforms.
 */
@Mixin(targets = "com.craisinlord.anthology.forge.multipart.MultipartPartEntity")
public abstract class MultipartPartNoPlayerCollisionMixin {
    @Inject(method = "canCollideWith", at = @At("HEAD"), cancellable = true)
    private void antarchy$playersDoNotStandOnBossParts(Entity other, CallbackInfoReturnable<Boolean> cir) {
        if (other instanceof Player) {
            cir.setReturnValue(false);
        }
    }
}
