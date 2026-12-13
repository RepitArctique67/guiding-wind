package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: the player calls a gust (right-click or G). The server charges the XP and answers. */
public record GustPayload() implements CustomPacketPayload {
    public static final Type<GustPayload> TYPE = new Type<>(GuidingWind.id("gust"));
    public static final StreamCodec<ByteBuf, GustPayload> STREAM_CODEC = StreamCodec.unit(new GustPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
