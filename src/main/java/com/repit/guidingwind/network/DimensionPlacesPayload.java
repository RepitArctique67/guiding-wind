package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server → client: the structures and biomes of one dimension, with their prices. */
public record DimensionPlacesPayload(ResourceLocation dimension, List<OpenCompassPayload.Entry> places)
        implements CustomPacketPayload {
    public static final Type<DimensionPlacesPayload> TYPE = new Type<>(GuidingWind.id("dimension_places"));
    public static final StreamCodec<ByteBuf, DimensionPlacesPayload> STREAM_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,
            DimensionPlacesPayload::dimension,
            OpenCompassPayload.Entry.STREAM_CODEC.apply(ByteBufCodecs.list()),
            DimensionPlacesPayload::places,
            DimensionPlacesPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
