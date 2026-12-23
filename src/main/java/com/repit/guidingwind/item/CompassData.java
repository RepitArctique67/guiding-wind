package com.repit.guidingwind.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.repit.guidingwind.target.CompassTarget;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** State stored on the compass stack. */
public record CompassData(Optional<CompassTarget> target, State state, Optional<GlobalPos> found) {

    public enum State {
        IDLE,
        SEARCHING,
        FOUND,
        NOT_FOUND
    }

    public static final CompassData EMPTY = new CompassData(Optional.empty(), State.IDLE, Optional.empty());

    private static final Codec<State> STATE_CODEC = Codec.STRING.xmap(State::valueOf, State::name);
    private static final StreamCodec<ByteBuf, State> STATE_STREAM =
            ByteBufCodecs.VAR_INT.map(i -> State.values()[i], State::ordinal);

    public static final Codec<CompassData> CODEC = RecordCodecBuilder.create(i -> i.group(
                    CompassTarget.CODEC.optionalFieldOf("target").forGetter(CompassData::target),
                    STATE_CODEC.optionalFieldOf("state", State.IDLE).forGetter(CompassData::state),
                    GlobalPos.CODEC.optionalFieldOf("found").forGetter(CompassData::found))
            .apply(i, CompassData::new));

    public static final StreamCodec<ByteBuf, CompassData> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.optional(CompassTarget.STREAM_CODEC),
            CompassData::target,
            STATE_STREAM,
            CompassData::state,
            ByteBufCodecs.optional(GlobalPos.STREAM_CODEC),
            CompassData::found,
            CompassData::new);
}
