package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Shared winds (server option, off by default). Client → server: "my wind is this style, toward this point" (once a
 * second while guided; the player field is ignored). Server → nearby clients: the same, with the player's id.
 */
public record WindSharePayload(UUID player, String style, double x, double y, double z) implements CustomPacketPayload {
    public static final Type<WindSharePayload> TYPE = new Type<>(GuidingWind.id("wind_share"));
    public static final StreamCodec<ByteBuf, WindSharePayload> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC,
            WindSharePayload::player,
            ByteBufCodecs.stringUtf8(64),
            WindSharePayload::style,
            ByteBufCodecs.DOUBLE,
            WindSharePayload::x,
            ByteBufCodecs.DOUBLE,
            WindSharePayload::y,
            ByteBufCodecs.DOUBLE,
            WindSharePayload::z,
            WindSharePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
