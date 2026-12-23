package com.repit.guidingwind.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** What a Captured Guide holds: the creature's entity id, its own name (empty if none), its look (colour, variant, age), and its whole poster once packaged from the book. */
public record Captured(String entity, String name, CompoundTag look, CompoundTag poster) {
    public static final Codec<Captured> CODEC = RecordCodecBuilder.create(i -> i.group(
                    Codec.STRING.fieldOf("entity").forGetter(Captured::entity),
                    Codec.STRING.optionalFieldOf("name", "").forGetter(Captured::name),
                    CompoundTag.CODEC.optionalFieldOf("look", new CompoundTag()).forGetter(Captured::look),
                    CompoundTag.CODEC
                            .optionalFieldOf("poster", new CompoundTag())
                            .forGetter(Captured::poster))
            .apply(i, Captured::new));
    public static final StreamCodec<ByteBuf, Captured> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            Captured::entity,
            ByteBufCodecs.STRING_UTF8,
            Captured::name,
            ByteBufCodecs.COMPOUND_TAG,
            Captured::look,
            ByteBufCodecs.COMPOUND_TAG,
            Captured::poster,
            Captured::new);
}
