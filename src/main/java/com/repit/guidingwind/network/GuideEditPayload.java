package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: something done to a poster of the Guides tab (create, edit, hold, pack, delete). */
public record GuideEditPayload(String action, String key, CompoundTag data) implements CustomPacketPayload {
    public static final Type<GuideEditPayload> TYPE = new Type<>(GuidingWind.id("guide_edit"));
    public static final StreamCodec<ByteBuf, GuideEditPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            GuideEditPayload::action,
            ByteBufCodecs.STRING_UTF8,
            GuideEditPayload::key,
            ByteBufCodecs.COMPOUND_TAG,
            GuideEditPayload::data,
            GuideEditPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
