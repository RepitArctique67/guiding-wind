package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: the player named a new constellation in Spyglass Astronomy (one echo fragment per name). */
public record ConstellationFoundPayload(String name) implements CustomPacketPayload {
    public static final Type<ConstellationFoundPayload> TYPE = new Type<>(GuidingWind.id("constellation_found"));
    public static final StreamCodec<ByteBuf, ConstellationFoundPayload> STREAM_CODEC =
            ByteBufCodecs.stringUtf8(128).map(ConstellationFoundPayload::new, ConstellationFoundPayload::name);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
