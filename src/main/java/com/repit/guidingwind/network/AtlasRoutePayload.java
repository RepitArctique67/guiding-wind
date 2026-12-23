package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: guide me to this map landmark (the server reads the landmarks again). */
public record AtlasRoutePayload(String mark) implements CustomPacketPayload {
    public static final Type<AtlasRoutePayload> TYPE = new Type<>(GuidingWind.id("atlas_route"));
    public static final StreamCodec<ByteBuf, AtlasRoutePayload> STREAM_CODEC =
            ByteBufCodecs.stringUtf8(512).map(AtlasRoutePayload::new, AtlasRoutePayload::mark);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
