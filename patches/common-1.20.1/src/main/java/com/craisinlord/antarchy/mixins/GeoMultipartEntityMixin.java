package com.craisinlord.antarchy.mixins;

import com.craisinlord.antarchy.content.hitbox.GeoHitboxRegistry;
import com.craisinlord.antarchy.content.hitbox.GeoHitboxMultipartOwner;
import com.craisinlord.antarchy.content.entity.AlphaMantisEntity;
import com.craisinlord.antarchy.content.entity.mantis.AlphaMantisPartEntity;
import com.craisinlord.anthology.forge.multipart.MultipartPartEntity;
import com.craisinlord.anthology.multipart.MultipartLayout;
import com.craisinlord.anthology.multipart.MultipartFramework;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.damagesource.DamageSource;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Gives GeckoLib living mobs a multipart owner when they do not already have a
 * hand-authored multipart implementation. Existing boss owners are not targeted.
 */
@Mixin(targets = {
        "com.craisinlord.antarchy.content.entity.BedBugEntity",
        "com.craisinlord.antarchy.content.entity.basilisk.BasiliskEntity",
        "com.craisinlord.antarchy.content.entity.BomberEntity",
        "com.craisinlord.antarchy.content.entity.ButterflyEntity",
        "com.craisinlord.antarchy.content.entity.CaterpillarEntity",
        "com.craisinlord.antarchy.content.entity.CheepEntity",
        "com.craisinlord.antarchy.content.entity.CrawlingBlightEntity",
        "com.craisinlord.antarchy.content.entity.DorrieEntity",
        "com.craisinlord.antarchy.content.entity.EasterBunnyEntity",
        "com.craisinlord.antarchy.content.entity.ElkaEntity",
        "com.craisinlord.antarchy.content.entity.EmperorScorpionEntity",
        "com.craisinlord.antarchy.content.entity.FlytrapEntity",
        "com.craisinlord.antarchy.content.entity.flying_squirrel.FlyingSquirrelEntity",
        "com.craisinlord.antarchy.content.entity.HerculesBeetleEntity",
        "com.craisinlord.antarchy.content.entity.HoverboardEntity",
        "com.craisinlord.antarchy.content.entity.glimmer.GlimmerEntity",
        "com.craisinlord.antarchy.content.entity.JerryEntity",
        "com.craisinlord.antarchy.content.entity.ManticoreEntity",
        "com.craisinlord.antarchy.content.entity.MantisEntity",
        "com.craisinlord.antarchy.content.entity.MissileSquidEntity",
        "com.craisinlord.antarchy.content.entity.MolevoreEntity",
        "com.craisinlord.antarchy.content.entity.MolewormEntity",
        "com.craisinlord.antarchy.content.entity.OctopusBombEntity",
        "com.craisinlord.antarchy.content.entity.OuranwoodDeerEntity",
        "com.craisinlord.antarchy.content.entity.ReverieEntity",
        "com.craisinlord.antarchy.content.entity.RollyPollyEntity",
        "com.craisinlord.antarchy.content.entity.ScorpionEntity",
        "com.craisinlord.antarchy.content.entity.SkulkingFrightEntity",
        "com.craisinlord.antarchy.content.entity.SpitBugEntity",
        "com.craisinlord.antarchy.content.entity.SpringbugEntity",
        "com.craisinlord.antarchy.content.entity.StinkBugEntity",
        "com.craisinlord.antarchy.content.entity.ToreterrorEntity",
        "com.craisinlord.antarchy.content.entity.WaspEntity",
        "com.craisinlord.antarchy.content.entity.WormEntity",
        "com.craisinlord.antarchy.content.entity.ant.BaseAntEntity",
        "com.craisinlord.antarchy.content.entity.brutalfly.BrutalflyEntity",
        "com.craisinlord.antarchy.content.entity.brutalfly.CaterkillerEntity",
        "com.craisinlord.antarchy.content.entity.kraken.TentacleEntity",
        "com.craisinlord.antarchy.content.entity.lucid.LucidEntity",
        "com.craisinlord.antarchy.content.entity.nightmare.NightmareEntity",
        "com.craisinlord.antarchy.content.entity.royal.RoyalMountEntity",
        "com.craisinlord.antarchy.content.entity.stratoshark.StratosharkEntity",
        "com.craisinlord.antarchy.content.entity.vortex.VortexEntity"
})
public abstract class GeoMultipartEntityMixin implements GeoHitboxMultipartOwner {
    @Unique
    @Nullable
    private Entity[] antarchy$geoMultipartParts;

    @Override
    public MultipartLayout anthology$getMultipartLayout() {
        return GeoHitboxRegistry.layout((Entity) (Object) this);
    }

    @Override
    @Nullable
    public Entity[] anthology$getMultipartParts() {
        return this.antarchy$geoMultipartParts;
    }

    @Override
    public void anthology$setMultipartParts(@Nullable Entity[] parts) {
        this.antarchy$geoMultipartParts = parts;
    }

    @Override
    public boolean anthology$hurtMultipartPart(Entity part, DamageSource source, float amount) {
        Entity self = (Entity) (Object) this;
        if (self instanceof AlphaMantisEntity mantis && part instanceof MultipartPartEntity geoPart) {
            String name = geoPart.getPartName().toLowerCase(java.util.Locale.ROOT);
            AlphaMantisPartEntity.Kind kind = name.contains("razor") || name.contains("arm")
                    ? AlphaMantisPartEntity.Kind.CLAW
                    : AlphaMantisPartEntity.Kind.FACE;
            return mantis.hurtPart(kind, source, amount);
        }
        return self.hurt(source, amount);
    }

    @Override
    public void anthology$syncMultipartParts() {
        MultipartFramework.syncMultipartParts((GeoHitboxMultipartOwner) (Object) this);
        GeoHitboxRegistry.syncPartPositions((Entity) (Object) this);
    }
}
