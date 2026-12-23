package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server → client: the passage captured by a soul lantern (0 or 1 in the list): who (entity type, uuid,
 * name for a player's skin) and the ghost frames from entry to exit.
 */
public record SoulTrailsPayload(BlockPos lantern, List<Passage> passages) implements CustomPacketPayload {

    public record Frame(float x, float y, float z, float yaw) {
        public static final StreamCodec<ByteBuf, Frame> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT,
                Frame::x,
                ByteBufCodecs.FLOAT,
                Frame::y,
                ByteBufCodecs.FLOAT,
                Frame::z,
                ByteBufCodecs.FLOAT,
                Frame::yaw,
                Frame::new);
    }

    public record Passage(String type, UUID uuid, String name, List<Frame> frames) {
        public static final StreamCodec<ByteBuf, Passage> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                Passage::type,
                UUIDUtil.STREAM_CODEC,
                Passage::uuid,
                ByteBufCodecs.STRING_UTF8,
                Passage::name,
                Frame.STREAM_CODEC.apply(ByteBufCodecs.list()),
                Passage::frames,
                Passage::new);
    }

    public static final Type<SoulTrailsPayload> TYPE = new Type<>(GuidingWind.id("soul_trails"));
    public static final StreamCodec<ByteBuf, SoulTrailsPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            SoulTrailsPayload::lantern,
            Passage.STREAM_CODEC.apply(ByteBufCodecs.list()),
            SoulTrailsPayload::passages,
            SoulTrailsPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
