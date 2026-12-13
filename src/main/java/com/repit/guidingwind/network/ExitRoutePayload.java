package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.List;

/** Server → client: coarse cave-exit route predicted from the world seed (empty = not available). */
public record ExitRoutePayload(List<BlockPos> route) implements CustomPacketPayload {
    public static final Type<ExitRoutePayload> TYPE = new Type<>(GuidingWind.id("exit_route"));
    public static final StreamCodec<ByteBuf, ExitRoutePayload> STREAM_CODEC =
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()).map(ExitRoutePayload::new, ExitRoutePayload::route);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
