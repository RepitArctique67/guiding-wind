package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.target.CompassTarget;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: the player picked a target in the compass screen. */
public record SelectTargetPayload(CompassTarget target) implements CustomPacketPayload {
    public static final Type<SelectTargetPayload> TYPE = new Type<>(GuidingWind.id("select_target"));
    public static final StreamCodec<ByteBuf, SelectTargetPayload> STREAM_CODEC =
            CompassTarget.STREAM_CODEC.map(SelectTargetPayload::new, SelectTargetPayload::target);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
