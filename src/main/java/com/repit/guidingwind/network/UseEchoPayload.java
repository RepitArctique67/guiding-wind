package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: spend an echo fragment; the wind then leads to a valuable place. */
public record UseEchoPayload() implements CustomPacketPayload {
    public static final Type<UseEchoPayload> TYPE = new Type<>(GuidingWind.id("use_echo"));
    public static final StreamCodec<ByteBuf, UseEchoPayload> STREAM_CODEC = StreamCodec.unit(new UseEchoPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
