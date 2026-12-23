package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client → server: the book opens the section of this dimension, what is there? */
public record DimensionRequestPayload(ResourceLocation dimension) implements CustomPacketPayload {
    public static final Type<DimensionRequestPayload> TYPE = new Type<>(GuidingWind.id("dimension_request"));
    public static final StreamCodec<ByteBuf, DimensionRequestPayload> STREAM_CODEC =
            ResourceLocation.STREAM_CODEC.map(DimensionRequestPayload::new, DimensionRequestPayload::dimension);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
