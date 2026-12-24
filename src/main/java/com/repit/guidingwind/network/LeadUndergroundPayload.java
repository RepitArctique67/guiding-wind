package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: whether this player wants to be led down to buried structures, or only above them. */
public record LeadUndergroundPayload(boolean yes) implements CustomPacketPayload {
    public static final Type<LeadUndergroundPayload> TYPE = new Type<>(GuidingWind.id("lead_underground"));
    public static final StreamCodec<ByteBuf, LeadUndergroundPayload> STREAM_CODEC =
            ByteBufCodecs.BOOL.map(LeadUndergroundPayload::new, LeadUndergroundPayload::yes);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
