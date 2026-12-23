package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server, no data. */
public record BoardRequestPayload() implements CustomPacketPayload {
    public static final Type<BoardRequestPayload> TYPE = new Type<>(GuidingWind.id("board_request"));
    public static final StreamCodec<ByteBuf, BoardRequestPayload> STREAM_CODEC =
            StreamCodec.unit(new BoardRequestPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
