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
ANTHOLOGY = ROOT / "anthology"
PATCHES = ROOT / "patches"
ANTHOLOGY = ROOT / "anthology"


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


def prepare_local_dependencies() -> None:
    """
    Stage the local compile-only JARs expected by the two Forge 1.20.1 builds.
    The upstream Antarchy checkout keeps these binaries in sibling folders,
    while ForgeGradle's flatDir lookup is most reliable from the module libs folder.
    """
    antarchy_libs = UPSTREAM / "forge-1.20.1/libs"
    antarchy_libs.mkdir(parents=True, exist_ok=True)

    local_jars = [
        UPSTREAM / "infinite_dimensions_jars/embeddium-0.3.31+mc1.20.1.jar",
        UPSTREAM / "infinite_dimensions_jars/antos-forge-1.20.1-1.6.5.jar",
        UPSTREAM / "infinite_dimensions_jars/infinity-2.7.2+1.20.1-forge.jar",
        UPSTREAM / "integrated_api_jars/integrated_api-forge-1.20.1-1.9.2.jar",
    ]
    for source in local_jars:
        if not source.is_file():
            raise RuntimeError(f"Missing Antarchy local dependency: {source}")
        shutil.copy2(source, antarchy_libs / source.name)

    embeddium = UPSTREAM / "infinite_dimensions_jars/embeddium-0.3.31+mc1.20.1.jar"
    anthology_compile = ANTHOLOGY / "compile_jars"
    anthology_compile.mkdir(parents=True, exist_ok=True)
    shutil.copy2(embeddium, anthology_compile / embeddium.name)
    print("Staged local Forge compile dependencies.")



def patch_anthology_build() -> None:
    path = ANTHOLOGY / "forge-1.20.1/build.gradle"
    source = path.read_text(encoding="utf-8")
    # Embeddium is only an optional compatibility target in this source set;
    # no Java source imports its classes. Removing the compile-only/runtime-only
    # local dependency avoids an unnecessary artifact transform in CI.
    source = source.replace(
        '    compileOnly fg.deobf("anthology.compile_jars:embeddium:0.3.31+mc1.20.1")\\n',
        ""
    )
    source = source.replace(
        "    runtimeOnly fg.deobf('anthology.compile_jars:embeddium:0.3.31+mc1.20.1')\\n",
        ""
    )
    path.write_text(source, encoding="utf-8")


def stage_antarchy_local_jars() -> None:
    module = UPSTREAM / "forge-1.20.1"
    library_dir = module / "libs"
    library_dir.mkdir(parents=True, exist_ok=True)
    inputs = [
        UPSTREAM / "infinite_dimensions_jars/embeddium-0.3.31+mc1.20.1.jar",
        UPSTREAM / "infinite_dimensions_jars/antos-forge-1.20.1-1.6.5.jar",
        UPSTREAM / "integrated_api_jars/integrated_api-forge-1.20.1-1.9.2.jar",
    ]
    for source in inputs:
        if not source.is_file():
            raise RuntimeError(f"Missing Antarchy local compile/runtime JAR: {source}")
        shutil.copy2(source, library_dir / source.name)

    anthology_output = ANTHOLOGY / "forge-1.20.1/build/libs/anthology-1.2.1+1.20.1-forge.jar"
    if not anthology_output.is_file():
        raise RuntimeError(f"Missing built Anthology artifact: {anthology_output}")
    destination = UPSTREAM / "anthology_jars/anthology-1.2.1+1.20.1-forge.jar"
    destination.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(anthology_output, destination)


def apply_source_patches() -> None:
    patch_anthology_build()
    copy_overlay("common-1.20.1/src/main/java", "common-1.20.1/src/main/java")
    copy_overlay("common-1.x-shared/src/main/java", "common-1.x-shared/src/main/java")
    copy_overlay("forge-1.20.1/src/main/java", "forge-1.20.1/src/main/java")
    patch_glimmer_frog_behavior()

    common_mixins = UPSTREAM / "common-1.20.1/src/main/resources/antarchy-common.mixins.json"
    add_mixin(common_mixins, "mixins", "GeoMultipartEntityMixin")
    add_mixin(common_mixins, "mixins", "GeoHitboxEntityMixin")
    add_mixin(common_mixins, "mixins", "CustomBossHitboxSyncMixin")
    add_mixin(common_mixins, "client", "client.GeoEntityRendererHitboxMixin")
    add_mixin(common_mixins, "client", "client.GeoEntityRendererFrameMixin")

    forge_mixins = UPSTREAM / "forge-1.20.1/src/main/resources/antarchy-forge.mixins.json"
    add_mixin(forge_mixins, "mixins", "multipart.MultipartPartNoPlayerCollisionMixin")

    patch_payload_handlers()


def overlay_custom_ported_anthology() -> None:
    artifact_dir = ANTHOLOGY / "forge-1.20.1/build/libs"
    candidates = [
        p for p in artifact_dir.glob("*.jar")
        if "sources" not in p.name.lower() and "slim" not in p.name.lower()
        and "javadoc" not in p.name.lower()
    ]
    if not candidates:
        raise RuntimeError(f"No Anthology Forge JAR found in {artifact_dir}")
    main = next((p for p in candidates if p.name.startswith("anthology-1.2.1+1.20.1-forge")), candidates[0])

    overlay_dir = PATCHES / "ported-binaries"
    class_data = gzip.decompress(base64.b64decode(
        (overlay_dir / "MultipartPartEntity.class.gz.b64").read_text(encoding="ascii").strip()
    ))
    resource_data = (overlay_dir / "turning_slab_collision.json").read_bytes()
    overlays = {
        "com/craisinlord/anthology/forge/multipart/MultipartPartEntity.class": class_data,
        "assets/anthology/blockstates/turning_slab_collision.json": resource_data,
    }

    temporary = main.with_suffix(".custom-port.jar")
    with zipfile.ZipFile(main, "r") as source, zipfile.ZipFile(temporary, "w", zipfile.ZIP_DEFLATED) as output:
        for info in source.infolist():
            if info.filename in overlays:
                continue
            output.writestr(info, source.read(info.filename))
        for name, data in overlays.items():
            output.writestr(name, data)
    temporary.replace(main)

    destination_dir = UPSTREAM / "anthology_jars"
    destination_dir.mkdir(parents=True, exist_ok=True)
    destination = destination_dir / "anthology-1.2.1+1.20.1-forge.jar"
    shutil.copy2(main, destination)
    print(f"Restored custom MultipartPartEntity in {destination}")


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
    if mode in ("prepare", "all"):
        prepare_local_dependencies()
    if mode in ("apply", "all"):
        apply_source_patches()
    if mode == "stage-antarchy":
        stage_antarchy_local_jars()
    if mode in ("overlay-anthology", "all"):
        overlay_custom_ported_anthology()
    if mode in ("overlay", "all"):
        overlay_custom_ported_rainbow_ant(UPSTREAM / "forge-1.20.1/build/libs")
