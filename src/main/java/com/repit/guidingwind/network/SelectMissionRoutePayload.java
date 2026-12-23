package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: the player picked a route of a mission (the server rebuilds and checks everything). */
public record SelectMissionRoutePayload(String mission, int route) implements CustomPacketPayload {
    public static final Type<SelectMissionRoutePayload> TYPE = new Type<>(GuidingWind.id("select_mission_route"));
    public static final StreamCodec<ByteBuf, SelectMissionRoutePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(512),
            SelectMissionRoutePayload::mission,
            ByteBufCodecs.VAR_INT,
            SelectMissionRoutePayload::route,
            SelectMissionRoutePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
