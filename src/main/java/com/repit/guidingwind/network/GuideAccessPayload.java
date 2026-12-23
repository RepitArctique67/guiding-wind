package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server → client: the player's posters (guides), the creatures free for all, and the pack guides the server locks. */
public record GuideAccessPayload(List<CompoundTag> posters, List<String> free, List<String> locked, boolean tweaks)
        implements CustomPacketPayload {
    public static final Type<GuideAccessPayload> TYPE = new Type<>(GuidingWind.id("guide_access"));
    public static final StreamCodec<ByteBuf, GuideAccessPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.COMPOUND_TAG.apply(ByteBufCodecs.list()),
            GuideAccessPayload::posters,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()),
            GuideAccessPayload::free,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()),
            GuideAccessPayload::locked,
            ByteBufCodecs.BOOL,
            GuideAccessPayload::tweaks,
            GuideAccessPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
