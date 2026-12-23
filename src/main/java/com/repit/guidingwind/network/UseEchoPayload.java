package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: spend an echo fragment, the one of this constellation (empty: one without a name); the wind then leads to a valuable place. */
public record UseEchoPayload(String name) implements CustomPacketPayload {
    public static final Type<UseEchoPayload> TYPE = new Type<>(GuidingWind.id("use_echo"));
    public static final StreamCodec<ByteBuf, UseEchoPayload> STREAM_CODEC =
            ByteBufCodecs.stringUtf8(256).map(UseEchoPayload::new, UseEchoPayload::name);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
