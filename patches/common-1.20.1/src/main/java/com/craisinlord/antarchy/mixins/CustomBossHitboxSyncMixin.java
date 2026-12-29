package com.craisinlord.antarchy.mixins;

import com.craisinlord.antarchy.content.hitbox.GeoHitboxRegistry;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * King, Queen and Antzilla have custom multipart placement code after calling
 * MultipartEntityOwner's default synchronizer. Re-apply model-derived bounds last.
 */
@Mixin(targets = {
        "com.craisinlord.antarchy.content.entity.royal.KingEntity",
        "com.craisinlord.antarchy.content.entity.royal.QueenEntity",
        "com.craisinlord.antarchy.content.entity.antzilla.AntzillaEntity",
        "com.craisinlord.antarchy.content.entity.kraken.KrakenEntity"
})
public abstract class CustomBossHitboxSyncMixin {
    @Inject(method = "anthology$syncMultipartParts", at = @At("TAIL"), remap = false)
    private void antarchy$syncRenderedBossHitboxes(CallbackInfo ci) {
        GeoHitboxRegistry.syncPartPositions((Entity) (Object) this);
    }
}
