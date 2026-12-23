package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: slip this chapter's bookmark, found in the inventory, into the open book. */
public record InsertBookmarkPayload(String chapter) implements CustomPacketPayload {
    public static final Type<InsertBookmarkPayload> TYPE = new Type<>(GuidingWind.id("insert_bookmark"));
    public static final StreamCodec<ByteBuf, InsertBookmarkPayload> STREAM_CODEC =
            ByteBufCodecs.stringUtf8(256).map(InsertBookmarkPayload::new, InsertBookmarkPayload::chapter);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
