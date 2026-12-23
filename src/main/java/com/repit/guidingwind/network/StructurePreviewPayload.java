package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Both ways: the client asks for a structure's preview (empty voxel list), the server answers with its
 * blocks, each packed as x | y << 8 | z << 16 (0..255) | global block-state id << 24. Locked: the player has
 * not visited it yet (drawn as a black silhouette with a lock).
 */
public record StructurePreviewPayload(String structure, List<Long> voxels, boolean locked, int revealCost)
        implements CustomPacketPayload {
    public static final Type<StructurePreviewPayload> TYPE = new Type<>(GuidingWind.id("structure_preview"));
    public static final StreamCodec<ByteBuf, StructurePreviewPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(256),
            StructurePreviewPayload::structure,
            ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list()),
            StructurePreviewPayload::voxels,
            ByteBufCodecs.BOOL,
            StructurePreviewPayload::locked,
            ByteBufCodecs.VAR_INT,
            StructurePreviewPayload::revealCost,
            StructurePreviewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
