package com.craisinlord.antarchy.content.network;

import com.craisinlord.antarchy.Antarchy;
import com.craisinlord.anthology.network.CustomPacketPayload;
import com.craisinlord.anthology.network.StreamCodec;
import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Client-computed GeckoLib model-space bounds. The server validates the sender,
 * entity distance, update rate, and every coordinate before applying a hitbox.
 */
public record GeoHitboxSyncPayload(int entityId, List<String> boneNames, List<Box> boxes)
        implements CustomPacketPayload {
    public static final int MAX_PARTS = 1024;
    public static final Type<GeoHitboxSyncPayload> TYPE =
            new Type<>(Antarchy.id("geo_hitbox_sync"));

    public static final StreamCodec<ByteBuf, GeoHitboxSyncPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                FriendlyByteBuf friendly = new FriendlyByteBuf(buf);
                friendly.writeVarInt(payload.entityId());
                int nameCount = Math.min(payload.boneNames().size(), MAX_PARTS);
                friendly.writeVarInt(nameCount);
                for (int i = 0; i < nameCount; i++) {
                    friendly.writeUtf(payload.boneNames().get(i), 64);
                }

                int boxCount = Math.min(payload.boxes().size(), MAX_PARTS);
                friendly.writeVarInt(boxCount);
                for (int i = 0; i < boxCount; i++) {
                    Box box = payload.boxes().get(i);
                    friendly.writeFloat(box.minX());
                    friendly.writeFloat(box.minY());
                    friendly.writeFloat(box.minZ());
                    friendly.writeFloat(box.maxX());
                    friendly.writeFloat(box.maxY());
                    friendly.writeFloat(box.maxZ());
                }
            },
            buf -> {
                FriendlyByteBuf friendly = new FriendlyByteBuf(buf);
                int entityId = friendly.readVarInt();

                int nameCount = Math.max(0, Math.min(friendly.readVarInt(), MAX_PARTS));
                List<String> names = new ArrayList<>(nameCount);
                for (int i = 0; i < nameCount; i++) {
                    names.add(friendly.readUtf(64));
                }

                int boxCount = Math.max(0, Math.min(friendly.readVarInt(), MAX_PARTS));
                List<Box> boxes = new ArrayList<>(boxCount);
                for (int i = 0; i < boxCount; i++) {
                    boxes.add(new Box(
                            friendly.readFloat(), friendly.readFloat(), friendly.readFloat(),
                            friendly.readFloat(), friendly.readFloat(), friendly.readFloat()
                    ));
                }
                return new GeoHitboxSyncPayload(entityId, List.copyOf(names), List.copyOf(boxes));
            }
    );

    public GeoHitboxSyncPayload {
        boneNames = boneNames == null ? List.of() : List.copyOf(boneNames);
        boxes = boxes == null ? List.of() : List.copyOf(boxes);
    }

    @Override
    public Type<GeoHitboxSyncPayload> type() {
        return TYPE;
    }

    public record Box(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
    }
}
