package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: divine where this player (or test pig) is. The server checks and spends the soul. */
public record DivinePayload(UUID target) implements CustomPacketPayload {
    public static final Type<DivinePayload> TYPE = new Type<>(GuidingWind.id("divine"));
    public static final StreamCodec<ByteBuf, DivinePayload> STREAM_CODEC =
            UUIDUtil.STREAM_CODEC.map(DivinePayload::new, DivinePayload::target);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
