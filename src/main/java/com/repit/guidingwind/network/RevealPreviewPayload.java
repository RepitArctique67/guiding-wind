package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client to server: pay emeralds to see the 3D preview of a structure not visited yet. */
public record RevealPreviewPayload(String structure) implements CustomPacketPayload {
    public static final Type<RevealPreviewPayload> TYPE = new Type<>(GuidingWind.id("reveal_preview"));
    public static final StreamCodec<ByteBuf, RevealPreviewPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(256), RevealPreviewPayload::structure, RevealPreviewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
