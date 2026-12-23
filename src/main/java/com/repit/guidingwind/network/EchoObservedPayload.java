package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: the guiding constellation was watched through a spyglass (the server checks the night and the rate). */
public record EchoObservedPayload() implements CustomPacketPayload {
    public static final Type<EchoObservedPayload> TYPE = new Type<>(GuidingWind.id("echo_observed"));
    public static final StreamCodec<ByteBuf, EchoObservedPayload> STREAM_CODEC =
            StreamCodec.unit(new EchoObservedPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
