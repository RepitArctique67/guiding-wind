package com.repit.guidingwind.quest;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * How one journey looks on the player's side, instead of the player's own choice.
 *
 * @param who         who shows the way: wind, a creature, a model, a guide of a pack, or a whole guide written as JSON; empty: the player's choice
 * @param wind        the wind: a style, a wind of a pack, or a whole wind written as JSON; empty: the player's
 * @param withoutBook shown even when the compass is not held
 */
public record JourneyLook(String who, String wind, boolean withoutBook) {
    public static final JourneyLook NONE = new JourneyLook("", "", false);

    public static final StreamCodec<ByteBuf, JourneyLook> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            JourneyLook::who,
            ByteBufCodecs.STRING_UTF8,
            JourneyLook::wind,
            ByteBufCodecs.BOOL,
            JourneyLook::withoutBook,
            JourneyLook::new);
}
