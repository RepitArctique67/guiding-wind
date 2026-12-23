package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server, no data. */
public record ExitRequestPayload() implements CustomPacketPayload {
    public static final Type<ExitRequestPayload> TYPE = new Type<>(GuidingWind.id("exit_request"));
    public static final StreamCodec<ByteBuf, ExitRequestPayload> STREAM_CODEC =
            StreamCodec.unit(new ExitRequestPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
