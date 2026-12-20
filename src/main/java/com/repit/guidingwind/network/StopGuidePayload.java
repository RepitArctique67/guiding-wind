package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: the player ends the journey from the book. */
public record StopGuidePayload() implements CustomPacketPayload {
    public static final StopGuidePayload INSTANCE = new StopGuidePayload();
    public static final Type<StopGuidePayload> TYPE = new Type<>(GuidingWind.id("stop_guide"));
    public static final StreamCodec<ByteBuf, StopGuidePayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
