package com.craisinlord.antarchy.mixins.client;

import com.craisinlord.antarchy.content.hitbox.GeoHitboxRegistry;
import com.craisinlord.anthology.multipart.MultipartEntityOwner;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * EntityRenderer declares render(); GeoEntityRenderer inherits it. Hook the
 * declaring superclass and restrict the work to multipart hitbox entities.
 */
@Mixin(EntityRenderer.class)
public abstract class GeoEntityRendererFrameMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void antarchy$beginHitboxFrame(Entity entity, float entityYaw, float partialTick,
                                           PoseStack poseStack, MultiBufferSource bufferSource,
                                           int packedLight, CallbackInfo ci) {
        if (entity instanceof MultipartEntityOwner) {
            GeoHitboxRegistry.beginFrame(entity);
        }
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void antarchy$finishHitboxFrame(Entity entity, float entityYaw, float partialTick,
                                            PoseStack poseStack, MultiBufferSource bufferSource,
                                            int packedLight, CallbackInfo ci) {
        if (entity instanceof MultipartEntityOwner) {
            GeoHitboxRegistry.finishFrame(entity);
        }
    }
}
