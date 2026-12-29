package com.craisinlord.antarchy.mixins;

import com.craisinlord.antarchy.content.hitbox.GeoHitboxRegistry;
import com.craisinlord.anthology.multipart.MultipartEntityOwner;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps multipart part positions in step with the latest model-space boxes and
 * prevents the oversized parent entity from being selected instead of its parts.
 */
@Mixin(value = Entity.class, priority = 900)
public abstract class GeoHitboxEntityMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void antarchy$syncModelHitboxes(CallbackInfo ci) {
        Entity entity = (Entity) (Object) this;
        if (entity instanceof MultipartEntityOwner) {
            GeoHitboxRegistry.syncPartPositions(entity);
        }
    }

    @Inject(method = "makeBoundingBox", at = @At("HEAD"), cancellable = true)
    private void antarchy$dynamicPartBounds(CallbackInfoReturnable<AABB> cir) {
        AABB current = GeoHitboxRegistry.dynamicBox((Entity) (Object) this);
        if (current != null) {
            cir.setReturnValue(current);
        }
    }

    @Inject(method = "canBeCollidedWith", at = @At("HEAD"), cancellable = true)
    private void antarchy$parentIsNotAPlayerPlatform(CallbackInfoReturnable<Boolean> cir) {
        Entity entity = (Entity) (Object) this;
        if (entity instanceof MultipartEntityOwner && GeoHitboxRegistry.hasModelHitboxes(entity)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isPickable", at = @At("HEAD"), cancellable = true)
    private void antarchy$selectModelPartsInsteadOfParent(CallbackInfoReturnable<Boolean> cir) {
        Entity entity = (Entity) (Object) this;
        if (entity instanceof MultipartEntityOwner && GeoHitboxRegistry.hasModelHitboxes(entity)) {
            cir.setReturnValue(false);
        }
    }
}
