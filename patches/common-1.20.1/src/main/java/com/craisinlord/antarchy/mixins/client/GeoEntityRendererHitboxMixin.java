package com.craisinlord.antarchy.mixins.client;

import com.craisinlord.antarchy.content.hitbox.GeoHitboxRegistry;
import com.craisinlord.anthology.multipart.MultipartEntityOwner;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.cache.object.GeoCube;
import software.bernie.geckolib.cache.object.GeoQuad;
import software.bernie.geckolib.cache.object.GeoVertex;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.core.animatable.GeoAnimatable;

/**
 * Reads the exact animated bone and cube transforms GeckoLib is using for rendering.
 * The resulting model-space AABBs are collected once per frame and sent to the server.
 */
@Mixin(value = GeoEntityRenderer.class, remap = false)
public abstract class GeoEntityRendererHitboxMixin<T extends Entity & GeoAnimatable> {
    @Inject(method = "render", at = @At("HEAD"), remap = false)
    private void antarchy$beginHitboxFrame(T entity, float entityYaw, float partialTick,
                                           PoseStack poseStack, MultiBufferSource bufferSource,
                                           int packedLight, CallbackInfo ci) {
        if (entity instanceof MultipartEntityOwner) {
            GeoHitboxRegistry.beginFrame(entity);
        }
    }

    @Inject(method = "render", at = @At("RETURN"), remap = false)
    private void antarchy$finishHitboxFrame(T entity, float entityYaw, float partialTick,
                                            PoseStack poseStack, MultiBufferSource bufferSource,
                                            int packedLight, CallbackInfo ci) {
        if (entity instanceof MultipartEntityOwner) {
            GeoHitboxRegistry.finishFrame(entity);
        }
    }

    @Inject(method = "renderRecursively", at = @At("HEAD"), remap = false)
    private void antarchy$trackAnimatedBone(PoseStack poseStack, T animatable, GeoBone bone,
                                            RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                                            boolean isReRender, float partialTick, int packedLight,
                                            int packedOverlay, float red, float green, float blue,
                                            float alpha, CallbackInfo ci) {
        if (animatable instanceof MultipartEntityOwner) {
            bone.setTrackingMatrices(true);
        }
    }

    @Inject(
            method = "renderRecursively",
            remap = false,
            at = @At(
                    value = "INVOKE",
                    target = "Lsoftware/bernie/geckolib/util/RenderUtils;translateAwayFromPivotPoint(Lcom/mojang/blaze3d/vertex/PoseStack;Lsoftware/bernie/geckolib/cache/object/GeoBone;)V",
                    shift = At.Shift.AFTER
            )
    )
    private void antarchy$captureRenderedBone(PoseStack poseStack, T animatable, GeoBone bone,
                                              RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                                              boolean isReRender, float partialTick, int packedLight,
                                              int packedOverlay, float red, float green, float blue,
                                              float alpha, CallbackInfo ci) {
        if (!(animatable instanceof MultipartEntityOwner) || bone.isHidden()
                || Boolean.TRUE.equals(bone.shouldNeverRender()) || bone.getCubes().isEmpty()) {
            return;
        }

        Matrix4f boneToEntity = new Matrix4f(bone.getLocalSpaceMatrix());
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;
        boolean found = false;

        for (GeoCube cube : bone.getCubes()) {
            if (cube == null || cube.quads() == null) {
                continue;
            }

            Vec3 pivot = cube.pivot();
            Vec3 rotation = cube.rotation();
            float px = (float) pivot.x / 16.0F;
            float py = (float) pivot.y / 16.0F;
            float pz = (float) pivot.z / 16.0F;
            // GeckoLib stores the bone matrix before the renderer translates away
            // from the bone pivot; reproduce that final step before the cube transform.
            float bonePivotX = bone.getPivotX() / 16.0F;
            float bonePivotY = bone.getPivotY() / 16.0F;
            float bonePivotZ = bone.getPivotZ() / 16.0F;
            Matrix4f cubeToEntity = new Matrix4f(boneToEntity)
                    .translate(-bonePivotX, -bonePivotY, -bonePivotZ)
                    .translate(px, py, pz)
                    .rotateZ((float) rotation.z)
                    .rotateY((float) rotation.y)
                    .rotateX((float) rotation.x)
                    .translate(-px, -py, -pz);

            for (GeoQuad quad : cube.quads()) {
                if (quad == null || quad.vertices() == null) {
                    continue;
                }
                for (GeoVertex vertex : quad.vertices()) {
                    if (vertex == null || vertex.position() == null) {
                        continue;
                    }
                    Vector3f transformed = cubeToEntity.transformPosition(new Vector3f(vertex.position()));
                    minX = Math.min(minX, transformed.x);
                    minY = Math.min(minY, transformed.y);
                    minZ = Math.min(minZ, transformed.z);
                    maxX = Math.max(maxX, transformed.x);
                    maxY = Math.max(maxY, transformed.y);
                    maxZ = Math.max(maxZ, transformed.z);
                    found = true;
                }
            }
        }

        if (!found || !Double.isFinite(minX) || !Double.isFinite(minY) || !Double.isFinite(minZ)
                || !Double.isFinite(maxX) || !Double.isFinite(maxY) || !Double.isFinite(maxZ)) {
            return;
        }

        GeoHitboxRegistry.captureBone(animatable, bone.getName(), List.of(
                new com.craisinlord.antarchy.content.network.GeoHitboxSyncPayload.Box(
                        (float) minX, (float) minY, (float) minZ,
                        (float) maxX, (float) maxY, (float) maxZ
                )
        ));
    }
}
