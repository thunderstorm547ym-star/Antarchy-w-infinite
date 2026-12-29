package com.craisinlord.antarchy.forge.mixins.multipart;

import com.craisinlord.antarchy.content.hitbox.GeoHitboxRegistry;
import com.craisinlord.anthology.forge.multipart.MultipartPartEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Multipart parts remain selectable for attacks but do not act as physical
 * platforms. Hidden model bones have no current AABB and are not selectable.
 */
@Mixin(targets = "com.craisinlord.anthology.forge.multipart.MultipartPartEntity", remap = false)
public abstract class MultipartPartNoPlayerCollisionMixin {
    @Inject(method = "canCollideWith", at = @At("HEAD"), cancellable = true, remap = false)
    private void antarchy$playersDoNotStandOnBossParts(Entity other, CallbackInfoReturnable<Boolean> cir) {
        if (other instanceof Player) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "canBeCollidedWith", at = @At("HEAD"), cancellable = true, remap = false)
    private void antarchy$hideAbsentModelBones(CallbackInfoReturnable<Boolean> cir) {
        MultipartPartEntity part = (MultipartPartEntity) (Object) this;
        Entity parent = part.getParent();
        if (parent != null && GeoHitboxRegistry.hasModelHitboxes(parent)
                && GeoHitboxRegistry.dynamicBox(part) == null) {
            cir.setReturnValue(false);
        }
    }
}
