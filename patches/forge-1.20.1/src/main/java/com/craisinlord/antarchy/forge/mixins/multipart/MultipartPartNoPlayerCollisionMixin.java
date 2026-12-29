package com.craisinlord.antarchy.forge.mixins.multipart;

import com.craisinlord.anthology.forge.multipart.MultipartPartEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Prevents players from using Anthology multipart hitbox entities as physical
 * platforms. The injection targets the Minecraft superclass because the
 * Anthology implementation inherits canCollideWith rather than declaring it.
 */
@Mixin(Entity.class)
public abstract class MultipartPartNoPlayerCollisionMixin {
    @Inject(method = "canCollideWith", at = @At("HEAD"), cancellable = true)
    private void antarchy$playersDoNotStandOnBossParts(Entity other, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof MultipartPartEntity && other instanceof Player) {
            cir.setReturnValue(false);
        }
    }
}
