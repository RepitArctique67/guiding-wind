package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.quest.Journey;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client → server: how far quests may lead this player by themselves. */
public record QuestChoicePayload(Journey.Mode most, boolean takeover) implements CustomPacketPayload {
    public static final Type<QuestChoicePayload> TYPE = new Type<>(GuidingWind.id("quest_choice"));
    public static final StreamCodec<ByteBuf, QuestChoicePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT.map(
                    i -> Journey.Mode.values()[Math.floorMod(i, Journey.Mode.values().length)], Journey.Mode::ordinal),
            QuestChoicePayload::most,
            ByteBufCodecs.BOOL,
            QuestChoicePayload::takeover,
            QuestChoicePayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
