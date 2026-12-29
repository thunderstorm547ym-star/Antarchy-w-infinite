package com.craisinlord.antarchy.content.entity.glimmer;

import com.craisinlord.antarchy.content.hitbox.GeoHitboxMultipartOwner;
import com.craisinlord.anthology.multipart.MultipartEntityOwner;
import net.minecraft.world.entity.LivingEntity;

// The original boss marker stays meaningful; only newly auto-managed normal mobs
// are exempted from the old MultipartEntityOwner exclusion.
public final class GeoHitboxGlimmerCompatibility {
    private GeoHitboxGlimmerCompatibility() {
    }

    public static boolean excludesMultipartTarget(LivingEntity target) {
        return target instanceof MultipartEntityOwner && !(target instanceof GeoHitboxMultipartOwner);
    }
}
