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
    @Inject(method = "renderRecursively", at = @At("HEAD"), remap = false)
    private void antarchy$trackAnimatedBone(PoseStack poseStack, T animatable, GeoBone bone,
                                            RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                                            boolean isReRender, float partialTick, int packedLight,
                                            int packedOverlay, float red, float green, float blue,
                                            float alpha, CallbackInfo ci) {
        if (animatable instanceof MultipartEntityOwner) {
            if (bone.getParent() == null) {
                GeoHitboxRegistry.beginFrame(animatable);
            }
            bone.setTrackingMatrices(true);
        }
    }

    @Inject(
            method = "renderRecursively",
            remap = false,
            at = @At(
                    value = "INVOKE",
                    target = "Lsoftware/bernie/geckolib/util/RenderUtils;translateAwayFromPivotPoint(Lcom/mojang/blaze3d/vertex/PoseStack;Lsoftware/bernie/geckolib/core/animatable/model/CoreGeoBone;)V",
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
        float bonePivotX = bone.getPivotX() / 16.0F;
        float bonePivotY = bone.getPivotY() / 16.0F;
        float bonePivotZ = bone.getPivotZ() / 16.0F;

        // One independent target volume per rendered GeoCube. Never merge cubes
        // belonging to the same bone: that creates large empty hitbox regions.
        List<GeoHitboxSyncPayload.Box> cubeBounds = new ArrayList<>();
        int cubeIndex = 0;
        for (GeoCube cube : bone.getCubes()) {
            int currentCube = cubeIndex++;
            if (cube == null || cube.quads() == null) {
                continue;
            }

            Vec3 pivot = cube.pivot();
            Vec3 rotation = cube.rotation();
            float px = (float) pivot.x / 16.0F;
            float py = (float) pivot.y / 16.0F;
            float pz = (float) pivot.z / 16.0F;
            Matrix4f cubeToEntity = new Matrix4f(boneToEntity)
                    .translate(-bonePivotX, -bonePivotY, -bonePivotZ)
                    .translate(px, py, pz)
                    .rotateZ((float) rotation.z)
                    .rotateY((float) rotation.y)
                    .rotateX((float) rotation.x)
                    .translate(-px, -py, -pz);

            float minX = Float.POSITIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float minZ = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            float maxZ = Float.NEGATIVE_INFINITY;
            boolean found = false;

            for (GeoQuad quad : cube.quads()) {
                if (quad == null || quad.vertices() == null) continue;
                for (GeoVertex vertex : quad.vertices()) {
                    if (vertex == null || vertex.position() == null) continue;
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

            if (found && Float.isFinite(minX) && Float.isFinite(minY) && Float.isFinite(minZ)
                    && Float.isFinite(maxX) && Float.isFinite(maxY) && Float.isFinite(maxZ)
                    && maxX > minX && maxY > minY && maxZ > minZ) {
                cubeBounds.add(new GeoHitboxSyncPayload.Box(minX, minY, minZ, maxX, maxY, maxZ));
            }
        }

        for (int i = 0; i < cubeBounds.size(); i++) {
            GeoHitboxRegistry.captureBone(animatable, bone.getName() + "#" + i, List.of(cubeBounds.get(i)));
        }
    }

    @Inject(method = "renderRecursively", at = @At("RETURN"), remap = false)
    private void antarchy$finishHitboxFrame(PoseStack poseStack, T animatable, GeoBone bone,
                                            RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                                            boolean isReRender, float partialTick, int packedLight,
                                            int packedOverlay, float red, float green, float blue,
                                            float alpha, CallbackInfo ci) {
        if (animatable instanceof MultipartEntityOwner && bone.getParent() == null) {
            GeoHitboxRegistry.finishFrame(animatable);
        }
    }
}
