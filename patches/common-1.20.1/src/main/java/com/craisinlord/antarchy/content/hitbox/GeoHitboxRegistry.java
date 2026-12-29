package com.craisinlord.antarchy.content.hitbox;

import com.craisinlord.antarchy.content.network.GeoHitboxSyncPayload;
import com.craisinlord.anthology.forge.multipart.MultipartPartEntity;
import com.craisinlord.anthology.multipart.MultipartEntityOwner;
import com.craisinlord.anthology.multipart.MultipartLayout;
import com.craisinlord.anthology.multipart.MultipartPartDefinition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.WeakHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Builds stable per-bone multipart layouts and stores current model-space hitboxes.
 *
 * The client renderer computes bounds from the exact vertices that GeckoLib renders.
 * It sends only bounded, parent-relative AABBs to the server. Existing Antarchy boss
 * layouts are retained so their part indexes and damage semantics stay unchanged.
 */
public final class GeoHitboxRegistry {
    public static final int MAX_PARTS = GeoHitboxSyncPayload.MAX_PARTS;

    private static final MultipartPartDefinition[] NO_PARTS = new MultipartPartDefinition[0];
    public static final MultipartLayout EMPTY_LAYOUT = () -> NO_PARTS;

    private static final Map<Entity, AutoLayout> AUTO_LAYOUTS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Entity, List<String>> BONE_NAMES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Entity, Map<Integer, AABB>> RELATIVE_BOXES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Entity, Frame> FRAMES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Entity, Integer> LAST_CLIENT_SEND_TICK =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Entity, Boolean> CLIENT_LAYOUT_SENT =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Entity, Integer> LAST_SERVER_UPDATE_TICK =
            Collections.synchronizedMap(new WeakHashMap<>());

    private GeoHitboxRegistry() {
    }

    public static MultipartLayout layout(Entity entity) {
        AutoLayout layout = AUTO_LAYOUTS.get(entity);
        return layout == null ? EMPTY_LAYOUT : layout;
    }

    public static boolean hasModelHitboxes(Entity entity) {
        return BONE_NAMES.containsKey(entity);
    }

    public static List<String> boneNames(Entity entity) {
        List<String> names = BONE_NAMES.get(entity);
        return names == null ? List.of() : names;
    }

    public static void beginFrame(Entity entity) {
        if (entity != null && entity.level().isClientSide() && entity instanceof MultipartEntityOwner) {
            FRAMES.put(entity, new Frame());
        }
    }

    public static void captureBone(Entity entity, String boneName,
                                   List<GeoHitboxSyncPayload.Box> cubeBounds) {
        if (entity == null || boneName == null || cubeBounds == null || cubeBounds.isEmpty()) {
            return;
        }

        Frame frame = FRAMES.get(entity);
        if (frame == null || frame.bounds.size() >= MAX_PARTS && !frame.bounds.containsKey(boneName)) {
            return;
        }

        AABB combined = null;
        for (GeoHitboxSyncPayload.Box box : cubeBounds) {
            if (box == null) {
                continue;
            }
            AABB next = padThinAxes(new AABB(
                    box.minX(), box.minY(), box.minZ(),
                    box.maxX(), box.maxY(), box.maxZ()
            ));
            GeoHitboxSyncPayload.Box padded = new GeoHitboxSyncPayload.Box(
                    (float) next.minX, (float) next.minY, (float) next.minZ,
                    (float) next.maxX, (float) next.maxY, (float) next.maxZ
            );
            if (!validBox(padded)) {
                continue;
            }
            combined = combined == null ? next : combined.minmax(next);
        }
        if (combined != null) {
            frame.bounds.put(boneName, combined);
        }
    }

    /**
     * Called once after GeckoLib has rendered the complete entity model.
     */
    public static void finishFrame(Entity entity) {
        Frame frame = FRAMES.remove(entity);
        if (frame == null || frame.bounds.isEmpty() || !(entity instanceof MultipartEntityOwner owner)) {
            return;
        }

        registerBoneNames(entity, new ArrayList<>(frame.bounds.keySet()));
        List<String> names = boneNames(entity);
        if (names.isEmpty()) {
            return;
        }

        // Keep the part indexes stable even when an animated bone becomes hidden.
        // A zero-size placeholder causes that part to lose its dynamic collision box.
        List<GeoHitboxSyncPayload.Box> boxes = new ArrayList<>(names.size());
        for (String name : names) {
            AABB current = frame.bounds.get(name);
            if (current == null) {
                boxes.add(new GeoHitboxSyncPayload.Box(0, 0, 0, 0, 0, 0));
                continue;
            }
            AABB box = padThinAxes(current);
            boxes.add(new GeoHitboxSyncPayload.Box(
                    (float) box.minX, (float) box.minY, (float) box.minZ,
                    (float) box.maxX, (float) box.maxY, (float) box.maxZ
            ));
        }

        applyRelativeBoxes(entity, names, boxes);
        syncPartPositions(entity);

        if (!entity.level().isClientSide() || !shouldSendClientUpdate(entity)) {
            return;
        }

        boolean sendLayout = !CLIENT_LAYOUT_SENT.containsKey(entity);
        com.craisinlord.antarchy.content.network.AntarchyNetwork.sendToServer(
                new GeoHitboxSyncPayload(entity.getId(), sendLayout ? names : List.of(), boxes)
        );
        LAST_CLIENT_SEND_TICK.put(entity, entity.tickCount);
        if (sendLayout) {
            CLIENT_LAYOUT_SENT.put(entity, Boolean.TRUE);
        }
    }

    /**
     * Registers the stable bone order sent by the rendering client. Entities that
     * already have a non-empty Antarchy layout keep it; entities without a layout
     * receive one non-colliding part per visible animated bone.
     */
    public static boolean registerBoneNames(Entity entity, List<String> requestedNames) {
        if (!(entity instanceof MultipartEntityOwner owner)
                || requestedNames == null
                || requestedNames.isEmpty()
                || requestedNames.size() > MAX_PARTS) {
            return false;
        }

        Set<String> unique = new LinkedHashSet<>();
        for (String name : requestedNames) {
            if (name == null || name.isBlank() || name.length() > 64) {
                continue;
            }
            unique.add(name);
            if (unique.size() >= MAX_PARTS) {
                break;
            }
        }
        if (unique.isEmpty()) {
            return false;
        }

        if (BONE_NAMES.containsKey(entity)) {
            return false;
        }
        List<String> names = List.copyOf(unique);
        BONE_NAMES.put(entity, names);
        MultipartLayout authoredLayout = owner.anthology$getMultipartLayout();
        MultipartPartDefinition[] authoredParts = authoredLayout == null
                ? NO_PARTS
                : authoredLayout.parts();

        // Boss parts have gameplay meaning and must retain their exact order.
        if (authoredParts != null && authoredParts.length > 0) {
            return true;
        }

        MultipartPartDefinition[] definitions = new MultipartPartDefinition[names.size()];
        for (int i = 0; i < names.size(); i++) {
            definitions[i] = new MultipartPartDefinition(
                    names.get(i), 0.1F, 0.1F, 1.0F,
                    0.0D, 0.0D, 0.0D, false
            );
        }

        AutoLayout oldLayout = AUTO_LAYOUTS.put(entity, new AutoLayout(names, definitions));
        Entity[] current = owner.anthology$getMultipartParts();
        if (current == null || current.length != definitions.length) {
            owner.anthology$discardMultipartParts();
            owner.anthology$spawnMultipartParts();
        }
        return oldLayout == null;
    }

    public static boolean shouldSendClientUpdate(Entity entity) {
        Integer last = LAST_CLIENT_SEND_TICK.get(entity);
        return last == null || entity.tickCount - last >= 2;
    }

    /**
     * Server-side replay/rate guard. A client cannot submit multiple different
     * layouts for the same entity tick.
     */
    public static boolean acceptServerUpdate(Entity entity) {
        Integer last = LAST_SERVER_UPDATE_TICK.get(entity);
        if (last != null && entity.tickCount - last < 2) {
            return false;
        }
        LAST_SERVER_UPDATE_TICK.put(entity, entity.tickCount);
        return true;
    }

    public static void applyRelativeBoxes(Entity parent, List<String> names,
                                          List<GeoHitboxSyncPayload.Box> boxes) {
        if (!(parent instanceof MultipartEntityOwner owner)
                || names == null || boxes == null
                || names.size() != boxes.size()
                || names.size() > MAX_PARTS) {
            return;
        }

        Map<String, AABB> byBone = new LinkedHashMap<>();
        for (int i = 0; i < names.size(); i++) {
            GeoHitboxSyncPayload.Box box = boxes.get(i);
            if (!validBox(box)) {
                continue;
            }
            AABB next = new AABB(box.minX(), box.minY(), box.minZ(),
                    box.maxX(), box.maxY(), box.maxZ());
            byBone.put(names.get(i), next);
        }

        Entity[] parts = owner.anthology$getMultipartParts();
        if (parts == null) {
            return;
        }

        Map<Integer, AABB> mapped = new LinkedHashMap<>();
        for (Entity partEntity : parts) {
            if (!(partEntity instanceof MultipartPartEntity part)) {
                continue;
            }
            AABB matched = findPartBox(parent, part.getPartName(), byBone);
            if (matched != null) {
                mapped.put(part.getPartIndex(), matched);
            }
        }
        RELATIVE_BOXES.put(parent, mapped);
    }

    private static AABB findPartBox(Entity parent, String partName, Map<String, AABB> byBone) {
        ResourceLocation typeKey = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(parent.getType());
        if (typeKey != null && typeKey.getPath().equals("kraken")) {
            AABB kraken = findKrakenPartBox(partName, byBone);
            if (kraken != null) {
                return kraken;
            }
        }
        AABB exact = byBone.get(partName);
        if (exact != null) {
            return exact;
        }

        AABB union = null;
        for (String alias : aliases(parent, partName)) {
            boolean prefix = alias.endsWith("*");
            String key = prefix ? alias.substring(0, alias.length() - 1) : alias;
            for (Map.Entry<String, AABB> entry : byBone.entrySet()) {
                String normalizedKey = normalize(key);
                String normalizedCandidate = normalize(entry.getKey());
                boolean match = prefix
                        ? normalizedCandidate.startsWith(normalizedKey)
                            || normalizedCandidate.contains(normalizedKey)
                        : normalizedCandidate.equals(normalizedKey);
                if (match) {
                    union = union == null ? entry.getValue() : union.minmax(entry.getValue());
                }
            }
        }
        if (union != null) {
            return union;
        }

        String normalized = normalize(partName);
        for (Map.Entry<String, AABB> entry : byBone.entrySet()) {
            String candidate = normalize(entry.getKey());
            if (!normalized.isEmpty()
                    && (candidate.equals(normalized)
                    || candidate.startsWith(normalized)
                    || normalized.startsWith(candidate))) {
                union = union == null ? entry.getValue() : union.minmax(entry.getValue());
            }
        }
        return union;
    }

    /**
     * Kraken already owns a carefully authored 91-part multipart layout. Its
     * tentacles are split into consecutive collision segments, so mapping every
     * segment to a wildcard union makes the entire limb one oversized hitbox.
     * Match each segment to the corresponding animated model bone instead.
     */
    private static AABB findKrakenPartBox(String partName, Map<String, AABB> byBone) {
        String name = normalize(partName);
        String[] arm = {"l_shoulder", "l_arm", "l_arm2", "l_arm3", "l_arm4",
                "l_hand", "l_hand2", "l_hand_tip", "Grab"};
        String[] rightArm = {"r_shoulder", "r_arm", "r_arm2", "r_arm3", "r_arm4",
                "r_hand", "r_hand2", "r_hand_tip", "Grab"};
        String[] center = {"center_tentacule", "center_tentacule2", "center_tentacule3",
                "center_tentacule4", "center_tentacule5", "center_tentacule6", "center_tentacule6"};
        String[] centerBack = {"center_tentacule_back", "center_tentacule_back2",
                "center_tentacule_back3", "center_tentacule_back4",
                "center_tentacule_back5", "center_tentacule_back6", "center_tentacule_back6"};
        String[] leftBack = {"l_back_tentacule", "l_back_tentacule2", "l_back_tentacule3",
                "l_back_tentacule4", "l_back_tentacule5", "l_back_tentacule6", "l_back_tentacule6"};
        String[] rightBack = {"r_back_tentacule", "r_back_tentacule2", "r_back_tentacule3",
                "r_back_tentacule4", "r_back_tentacule5", "r_back_tentacule6", "r_back_tentacule6"};
        String[] left = {"l_tentacule", "l_tentacule2", "l_tentacule3",
                "l_tentacule4", "l_tentacule5", "l_tentacule6", "l_tentacule6"};
        String[] right = {"r_tentacule", "r_tentacule2", "r_tentacule3",
                "r_tentacule4", "r_tentacule5", "r_tentacule6", "r_tentacule6"};

        String[] chain = null;
        int segment = -1;
        int split = partName.lastIndexOf('_');
        if (split > 0 && split < partName.length() - 1) {
            try {
                segment = Integer.parseInt(partName.substring(split + 1));
                String limb = normalize(partName.substring(0, split));
                chain = switch (limb) {
                    case "leftarm" -> arm;
                    case "rightarm" -> rightArm;
                    case "front" -> center;
                    case "back" -> centerBack;
                    case "leftback" -> leftBack;
                    case "rightback" -> rightBack;
                    case "left" -> left;
                    case "right" -> right;
                    default -> null;
                };
            } catch (NumberFormatException ignored) {
                segment = -1;
            }
        }
        if (chain != null && segment >= 0 && segment < chain.length) {
            AABB selected = byBone.get(chain[segment]);
            if (selected != null) {
                return selected;
            }
        }

        // Head, body, facial details and fins have dedicated authored parts.
        String exactBone = switch (name) {
            case "snout", "crest" -> "head_top";
            case "beak" -> "jaw";
            case "lefteye" -> "left_eye";
            case "righteye" -> "right_eye";
            case "bodybackleft", "bodyfrontleft", "bodybackright", "bodyfrontright",
                 "finlowleft", "finmiddleleft", "finhighleft",
                 "finlowright", "finmiddleright", "finhighright" -> "body";
            case "headlowbackleft", "headlowfrontleft", "headhighbackleft", "headhighfrontleft",
                 "headlowbackright", "headlowfrontright", "headhighbackright", "headhighfrontright" -> "head_top";
            default -> null;
        };
        return exactBone == null ? null : byBone.get(exactBone);
    }

    private static List<String> aliases(Entity parent, String partName) {
        String name = normalize(partName);
        List<String> result = new ArrayList<>();
        String id = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                .getKey(parent.getType()).getPath().toLowerCase(Locale.ROOT);

        if (id.contains("king")) {
            switch (name) {
                case "body" -> result.add("Torso");
                case "firehead" -> result.add("L_head");
                case "crownhead" -> result.add("head");
                case "icehead" -> result.add("R_head");
                case "leftwing", "leftwinginner" -> result.add("L_wing*");
                case "rightwing", "rightwinginner" -> result.add("R_wing*");
                case "necks" -> result.addAll(List.of("L_neck*", "R_neck*", "neck*"));
                case "tail", "tail01" -> result.add("Tail*");
                default -> {
                }
            }
        } else if (id.contains("queen")) {
            switch (name) {
                case "body" -> result.add("Torso");
                case "lefthead" -> result.add("L_head");
                case "centerhead" -> result.add("head");
                case "righthead" -> result.add("R_head");
                case "leftneck" -> result.add("L_neck*");
                case "centerneck" -> result.add("neck*");
                case "rightneck" -> result.add("R_neck*");
                case "leftwing", "leftwinginner" -> result.add("L_wing*");
                case "rightwing", "rightwinginner" -> result.add("R_wing*");
                case "tail", "tail01" -> result.add("Tail*");
                default -> {
                }
            }
        } else if (id.contains("antzilla")) {
            switch (name) {
                case "chest" -> result.addAll(List.of("upper_torso", "torso"));
                case "rightarm" -> result.addAll(List.of("right_arm", "right_arm2", "right_arm3"));
                case "leftarm" -> result.addAll(List.of("left_arm", "left_arm2", "left_arm3"));
                case "rightclaw" -> result.addAll(List.of("bottom_pincer_right*", "right_razor*"));
                case "leftclaw" -> result.addAll(List.of("bottom_pincer_left*", "left_razor*"));
                case "rightlegs" -> result.addAll(List.of("right_front_leg*", "right_leg*", "right_leg_back*"));
                case "leftlegs" -> result.addAll(List.of("left_front_leg*", "left_leg*", "left_leg_back*"));
                default -> {
                }
            }
        } else if (id.contains("kraken")) {
            if (name.startsWith("head")) {
                result.addAll(List.of("head_top*", "jaw*", "mouth"));
            } else if (name.startsWith("body")) {
                result.add("body");
            } else if (name.equals("snout") || name.equals("crest")) {
                result.addAll(List.of("head_top*", "mouth"));
            } else if (name.equals("beak")) {
                result.addAll(List.of("jaw*", "mouth"));
            } else if (name.equals("lefteye")) {
                result.add("left_eye");
            } else if (name.equals("righteye")) {
                result.add("right_eye");
            } else if (name.contains("arm") && name.contains("left")) {
                result.addAll(List.of("l_arm*", "l_hand*"));
            } else if (name.contains("arm") && name.contains("right")) {
                result.addAll(List.of("r_arm*", "r_hand*"));
            } else if (name.contains("back") && name.contains("left")) {
                result.add("l_back_tentacule*");
            } else if (name.contains("back") && name.contains("right")) {
                result.add("r_back_tentacule*");
            } else if (name.contains("back")) {
                result.addAll(List.of("center_tentacule_back*", "l_back_tentacule*", "r_back_tentacule*"));
            } else if (name.contains("left")) {
                result.addAll(List.of("l_tentacule*", "l_back_tentacule*"));
            } else if (name.contains("right")) {
                result.addAll(List.of("r_tentacule*", "r_back_tentacule*"));
            } else {
                result.addAll(List.of("center_tentacule*", "center_tentacule_back*"));
            }
        } else if (id.contains("basilisk")) {
            switch (name) {
                case "body1" -> result.add("upper_body");
                case "body2", "body3", "body4", "neck" -> result.add("neck*");
                case "tail" -> result.add("tail*");
                default -> {
                }
            }
        }
        return result;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    public static void syncPartPositions(Entity parent) {
        if (!(parent instanceof MultipartEntityOwner owner)) {
            return;
        }
        Map<Integer, AABB> boxes = RELATIVE_BOXES.get(parent);
        Entity[] parts = owner.anthology$getMultipartParts();
        if (boxes == null || parts == null) {
            return;
        }

        Vec3 origin = parent.position();
        for (Entity partEntity : parts) {
            if (!(partEntity instanceof MultipartPartEntity part)) {
                continue;
            }
            AABB relative = boxes.get(part.getPartIndex());
            if (relative == null) {
                continue;
            }
            Vec3 center = relative.getCenter().add(origin);
            part.setPos(center.x, center.y, center.z);
        }
    }

    @Nullable
    public static AABB dynamicBox(Entity partEntity) {
        if (!(partEntity instanceof MultipartPartEntity part)) {
            return null;
        }
        Entity parent = part.getParent();
        if (parent == null || parent.isRemoved()) {
            return null;
        }
        Map<Integer, AABB> boxes = RELATIVE_BOXES.get(parent);
        AABB relative = boxes == null ? null : boxes.get(part.getPartIndex());
        return relative == null ? null : relative.move(parent.getX(), parent.getY(), parent.getZ());
    }

    private static boolean validBox(GeoHitboxSyncPayload.Box box) {
        if (box == null) {
            return false;
        }
        float[] values = {box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()};
        for (float value : values) {
            if (!Float.isFinite(value) || Math.abs(value) > 64.0F) {
                return false;
            }
        }
        return box.maxX() > box.minX() && box.maxY() > box.minY() && box.maxZ() > box.minZ();
    }

    private static AABB padThinAxes(AABB input) {
        double minX = input.minX, minY = input.minY, minZ = input.minZ;
        double maxX = input.maxX, maxY = input.maxY, maxZ = input.maxZ;
        if (maxX - minX < 0.08D) { minX -= 0.04D; maxX += 0.04D; }
        if (maxY - minY < 0.08D) { minY -= 0.04D; maxY += 0.04D; }
        if (maxZ - minZ < 0.08D) { minZ -= 0.04D; maxZ += 0.04D; }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(0.015D);
    }

    private static final class Frame {
        private final Map<String, AABB> bounds = new TreeMap<>();
    }

    private record AutoLayout(List<String> names, MultipartPartDefinition[] definitions)
            implements MultipartLayout {
        private AutoLayout {
            names = List.copyOf(names);
        }

        @Override
        public MultipartPartDefinition[] parts() {
            return definitions;
        }
    }
}
