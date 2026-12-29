package com.craisinlord.antarchy.content.hitbox;

import com.craisinlord.anthology.forge.multipart.MultipartPartEntity;
import com.craisinlord.anthology.multipart.MultipartLayout;
import com.craisinlord.anthology.multipart.MultipartPartDefinition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Per-entity layout and live bounds for automatically generated GeckoLib hitboxes.
 *
 * The layout is created by the client from the actual registered GeoBones and sent
 * to the server. Existing Antarchy multipart layouts are deliberately left alone.
 */
public final class GeoHitboxRegistry {
    public static final int MAX_PARTS = 128;

    private static final MultipartPartDefinition[] NO_PARTS = new MultipartPartDefinition[0];

    public static final MultipartLayout EMPTY_LAYOUT = () -> NO_PARTS;

    private static final Map<Entity, Layout> LAYOUTS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Entity, Entity[]> PARTS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Entity, AABB> PART_BOXES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Entity, Integer> LAST_CLIENT_SYNC_TICK =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Entity, Boolean> CLIENT_LAYOUT_SENT =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Entity, Integer> LAST_SERVER_SYNC_TICK =
            Collections.synchronizedMap(new WeakHashMap<>());

    private GeoHitboxRegistry() {
    }

    public static MultipartLayout layout(Entity entity) {
        Layout layout = LAYOUTS.get(entity);
        return layout == null ? EMPTY_LAYOUT : layout;
    }

    public static Entity[] parts(Entity entity) {
        return PARTS.get(entity);
    }

    public static void setParts(Entity entity, Entity[] parts) {
        Entity[] previous;
        synchronized (PARTS) {
            previous = parts == null ? PARTS.remove(entity) : PARTS.put(entity, parts);
        }

        if (previous != null && previous != parts) {
            synchronized (PART_BOXES) {
                for (Entity part : previous) {
                    PART_BOXES.remove(part);
                }
            }
        }
    }

    public static boolean hasAutoLayout(Entity entity) {
        return LAYOUTS.containsKey(entity);
    }

    public static boolean registerLayout(Entity entity, List<String> requestedBoneNames) {
        if (entity == null || requestedBoneNames == null || requestedBoneNames.isEmpty()) {
            return false;
        }

        synchronized (LAYOUTS) {
            if (LAYOUTS.containsKey(entity)) {
                return false;
            }

            Set<String> unique = new LinkedHashSet<>();
            for (String name : requestedBoneNames) {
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

            List<String> boneNames = new ArrayList<>(unique);
            MultipartPartDefinition[] definitions = new MultipartPartDefinition[boneNames.size()];
            for (int i = 0; i < boneNames.size(); i++) {
                definitions[i] = new MultipartPartDefinition(
                        boneNames.get(i),
                        0.1F,
                        0.1F,
                        1.0F,
                        0.0D,
                        0.0D,
                        0.0D,
                        false
                );
            }

            LAYOUTS.put(entity, new Layout(boneNames, definitions));
            return true;
        }
    }

    public static List<String> boneNames(Entity entity) {
        Layout layout = LAYOUTS.get(entity);
        return layout == null ? List.of() : layout.boneNames();
    }

    /**
     * Stores a world-model-space AABB relative to the multipart owner.
     * The relative form means the box continues to follow the parent between updates.
     */
    public static void setPartBox(Entity part, AABB relativeBox) {
        if (part == null || relativeBox == null) {
            return;
        }

        PART_BOXES.put(part, relativeBox);

        if (part instanceof MultipartPartEntity multipartPart) {
            Entity parent = multipartPart.getParent();
            if (parent != null && !parent.isRemoved()) {
                Vec3 center = relativeBox.getCenter().add(parent.position());
                part.setPos(center.x, relativeBox.minY + parent.getY(), center.z);
            }
        }
    }

    /**
     * Returns the current world-space AABB for a dynamic part, or null when the
     * entity is not managed by the GeckoLib hitbox system.
     */
    public static AABB dynamicBox(Entity part) {
        if (!(part instanceof MultipartPartEntity multipartPart)) {
            return null;
        }

        AABB relative = PART_BOXES.get(part);
        Entity parent = multipartPart.getParent();
        if (relative == null || parent == null || parent.isRemoved()) {
            return null;
        }

        return relative.move(parent.getX(), parent.getY(), parent.getZ());
    }

    public static boolean shouldSendClientUpdate(Entity entity) {
        Integer last = LAST_CLIENT_SYNC_TICK.get(entity);
        return last == null || last.intValue() != entity.tickCount;
    }

    public static boolean shouldSendClientLayout(Entity entity) {
        return !CLIENT_LAYOUT_SENT.containsKey(entity);
    }

    public static void markClientUpdate(Entity entity, boolean sentLayout) {
        LAST_CLIENT_SYNC_TICK.put(entity, entity.tickCount);
        if (sentLayout) {
            CLIENT_LAYOUT_SENT.put(entity, Boolean.TRUE);
        }
    }

    public static boolean acceptServerUpdate(Entity entity) {
        synchronized (LAST_SERVER_SYNC_TICK) {
            Integer last = LAST_SERVER_SYNC_TICK.get(entity);
            if (last != null && last.intValue() == entity.tickCount) {
                return false;
            }
            LAST_SERVER_SYNC_TICK.put(entity, entity.tickCount);
            return true;
        }
    }

    private record Layout(List<String> boneNames, MultipartPartDefinition[] definitions)
            implements MultipartLayout {
        private Layout {
            boneNames = List.copyOf(boneNames);
        }

        @Override
        public MultipartPartDefinition[] parts() {
            return definitions;
        }
    }
}
