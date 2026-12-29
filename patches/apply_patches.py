#!/usr/bin/env python3
from __future__ import annotations

import base64
import gzip
import json
import shutil
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
UPSTREAM = ROOT / "antarchy"
PATCHES = ROOT / "patches"


def copy_overlay(source_relative: str, target_relative: str) -> None:
    source = PATCHES / source_relative
    target = UPSTREAM / target_relative
    if not source.exists():
        return
    for item in source.rglob("*"):
        if not item.is_file():
            continue
        relative = item.relative_to(source)
        destination = target / relative
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(item, destination)


def add_mixin(config_path: Path, section: str, mixin_name: str) -> None:
    data = json.loads(config_path.read_text(encoding="utf-8"))
    values = data.setdefault(section, [])
    if mixin_name not in values:
        values.append(mixin_name)
    config_path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


def patch_payload_handlers() -> None:
    path = UPSTREAM / "forge-1.20.1/src/main/java/com/craisinlord/antarchy/forge/registry/AntarchyForgePayloadHandlers.java"
    source = path.read_text(encoding="utf-8")

    imports = [
        "import com.craisinlord.antarchy.content.hitbox.GeoHitboxRegistry;",
        "import com.craisinlord.antarchy.content.network.GeoHitboxSyncPayload;",
        "import com.craisinlord.anthology.multipart.MultipartEntityOwner;",
        "import net.minecraft.world.entity.Entity;",
        "import software.bernie.geckolib.animatable.GeoEntity;",
    ]
    marker = "import com.craisinlord.antarchy.content.network.ElythiaEventPayload;"
    if marker not in source:
        raise RuntimeError("Could not find payload-handler import anchor")
    for line in imports:
        if line not in source:
            source = source.replace(marker, marker + "\n" + line, 1)

    block = """
        registrar.playToServer(
                GeoHitboxSyncPayload.TYPE,
                GeoHitboxSyncPayload.STREAM_CODEC,
                (payload, ctx) -> ctx.enqueueWork(() -> {
                    if (!(ctx.player() instanceof ServerPlayer player)) {
                        return;
                    }
                    Entity entity = player.serverLevel().getEntity(payload.entityId());
                    if (entity == null || entity.isRemoved()
                            || entity.level() != player.level()
                            || !(entity instanceof GeoEntity)
                            || !(entity instanceof MultipartEntityOwner owner)) {
                        return;
                    }
                    if (player.distanceToSqr(entity) > 128.0D * 128.0D
                            || !GeoHitboxRegistry.acceptServerUpdate(entity)) {
                        return;
                    }

                    if (!payload.boneNames().isEmpty()) {
                        GeoHitboxRegistry.registerBoneNames(entity, payload.boneNames());
                    }
                    java.util.List<String> registeredNames = GeoHitboxRegistry.boneNames(entity);
                    if (registeredNames.isEmpty()
                            || registeredNames.size() != payload.boxes().size()) {
                        return;
                    }

                    Entity[] parts = owner.anthology$getMultipartParts();
                    int expectedParts = owner.anthology$getMultipartLayout().parts().length;
                    if (parts == null || parts.length != expectedParts) {
                        owner.anthology$discardMultipartParts();
                        owner.anthology$spawnMultipartParts();
                    }

                    GeoHitboxRegistry.applyRelativeBoxes(entity, registeredNames, payload.boxes());
                    GeoHitboxRegistry.syncPartPositions(entity);
                })
        );
"""
    anchor = "    static void registerPayloadHandlers(AntarchyForgePayloadRegistrar registrar) {"
    if anchor not in source:
        raise RuntimeError("Could not find payload-handler registration anchor")
    if "GeoHitboxSyncPayload.TYPE" not in source:
        source = source.replace(anchor, anchor + block, 1)

    path.write_text(source, encoding="utf-8")


def patch_glimmer_frog_behavior() -> None:
    path = UPSTREAM / "common-1.x-shared/src/main/java/com/craisinlord/antarchy/content/entity/glimmer/GlimmerFrogBehavior.java"
    source = path.read_text(encoding="utf-8")
    import_marker = "import com.craisinlord.anthology.multipart.MultipartEntityOwner;"
    new_import = "import com.craisinlord.antarchy.content.hitbox.GeoHitboxMultipartOwner;"
    if new_import not in source:
        source = source.replace(import_marker, import_marker + chr(10) + new_import, 1)
    old_condition = "if (target instanceof MultipartEntityOwner || target instanceof EnderDragon || target instanceof WitherBoss) {"
    new_condition = "if ((target instanceof MultipartEntityOwner && !(target instanceof GeoHitboxMultipartOwner)) || target instanceof EnderDragon || target instanceof WitherBoss) {"
    if old_condition not in source and new_condition not in source:
        raise RuntimeError("Could not find Glimmer Frog multipart-exclusion anchor")
    source = source.replace(old_condition, new_condition, 1)
    path.write_text(source, encoding="utf-8")


def apply_source_patches() -> None:
    copy_overlay("common-1.20.1/src/main/java", "common-1.20.1/src/main/java")
    copy_overlay("common-1.x-shared/src/main/java", "common-1.x-shared/src/main/java")
    copy_overlay("forge-1.20.1/src/main/java", "forge-1.20.1/src/main/java")
    patch_glimmer_frog_behavior()

    common_mixins = UPSTREAM / "common-1.20.1/src/main/resources/antarchy-common.mixins.json"
    add_mixin(common_mixins, "mixins", "GeoMultipartEntityMixin")
    add_mixin(common_mixins, "mixins", "GeoHitboxEntityMixin")
    add_mixin(common_mixins, "mixins", "CustomBossHitboxSyncMixin")
    add_mixin(common_mixins, "client", "client.GeoEntityRendererHitboxMixin")

    forge_mixins = UPSTREAM / "forge-1.20.1/src/main/resources/antarchy-forge.mixins.json"
    add_mixin(forge_mixins, "mixins", "multipart.MultipartPartNoPlayerCollisionMixin")

    patch_payload_handlers()


def overlay_custom_ported_rainbow_ant(jars_root: Path) -> None:
    overlay_dir = PATCHES / "ported-binaries"
    overlays = {
        "com/craisinlord/antarchy/content/entity/ant/RainbowAntEntity.class": overlay_dir / "RainbowAntEntity.class.gz.b64",
        "com/craisinlord/antarchy/content/entity/ant/AntRespawnCheck.class": overlay_dir / "AntRespawnCheck.class.gz.b64",
    }
    decoded = {}
    for entry, path in overlays.items():
        if not path.exists():
            raise RuntimeError(f"Missing preserved custom-port binary: {path}")
        decoded[entry] = gzip.decompress(base64.b64decode(path.read_text(encoding="ascii").strip()))

    candidates = [
        p for p in jars_root.glob("*.jar")
        if "sources" not in p.name.lower() and "javadoc" not in p.name.lower()
    ]
    if not candidates:
        raise RuntimeError(f"No built Antarchy JAR found in {jars_root}")

    # The Forge build creates the main JAR and may also create source JARs.
    main = next((p for p in candidates if "antarchy-forge-1.20.1" in p.name), candidates[0])
    temporary = main.with_suffix(".overlay.jar")
    with zipfile.ZipFile(main, "r") as source, zipfile.ZipFile(temporary, "w", zipfile.ZIP_DEFLATED) as output:
        for info in source.infolist():
            if info.filename in decoded:
                continue
            output.writestr(info, source.read(info.filename))
        for name, data in decoded.items():
            output.writestr(name, data)
    temporary.replace(main)
    print(f"Preserved Rainbow Ant source-port bytecode in {main}")


if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else "all"
    if mode in ("apply", "all"):
        apply_source_patches()
    if mode in ("overlay", "all"):
        overlay_custom_ported_rainbow_ant(UPSTREAM / "forge-1.20.1/build/libs")
