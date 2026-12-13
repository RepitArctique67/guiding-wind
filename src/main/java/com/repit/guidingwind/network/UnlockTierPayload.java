package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: unlock the next tier of a grimoire chapter (Tiers.Chapter ordinal). The server checks and charges. */
public record UnlockTierPayload(int chapter) implements CustomPacketPayload {
    public static final Type<UnlockTierPayload> TYPE = new Type<>(GuidingWind.id("unlock_tier"));
    public static final StreamCodec<ByteBuf, UnlockTierPayload> STREAM_CODEC =
            ByteBufCodecs.VAR_INT.map(UnlockTierPayload::new, UnlockTierPayload::chapter);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
