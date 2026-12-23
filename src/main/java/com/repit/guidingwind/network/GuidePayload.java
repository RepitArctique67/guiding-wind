package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.quest.JourneyLook;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server → client: start, stop or finish (arrival) the guide. The server only sends a position, and
 * whether the guide is drawn as wind, as red footprints (a mob tracked from the Bestiary), or as black wind (divination). {@code look}:
 * who shows the way on this journey and which wind, when a quest chose them.
 */
public record GuidePayload(Action action, GlobalPos pos, boolean tracks, boolean dark, JourneyLook look)
        implements CustomPacketPayload {

    public enum Action {
        START,
        STOP,
        ARRIVED,
        GUST,
        UPDATE
    }

    public GuidePayload(Action action, GlobalPos pos) {
        this(action, pos, false, false, JourneyLook.NONE);
    }

    public static final Type<GuidePayload> TYPE = new Type<>(GuidingWind.id("guide"));
    private static final StreamCodec<ByteBuf, Action> ACTION =
            ByteBufCodecs.VAR_INT.map(i -> Action.values()[i], Action::ordinal);
    public static final StreamCodec<ByteBuf, GuidePayload> STREAM_CODEC = StreamCodec.composite(
            ACTION,
            GuidePayload::action,
            GlobalPos.STREAM_CODEC,
            GuidePayload::pos,
            ByteBufCodecs.BOOL,
            GuidePayload::tracks,
            ByteBufCodecs.BOOL,
            GuidePayload::dark,
            JourneyLook.STREAM_CODEC,
            GuidePayload::look,
            GuidePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
