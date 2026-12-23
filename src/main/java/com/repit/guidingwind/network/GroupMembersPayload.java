package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.target.CompassTarget;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Both ways: the book asks what a group holds (empty list), the server answers with the members' preview ids. */
public record GroupMembersPayload(CompassTarget group, List<String> members) implements CustomPacketPayload {
    public static final Type<GroupMembersPayload> TYPE = new Type<>(GuidingWind.id("group_members"));
    public static final StreamCodec<ByteBuf, GroupMembersPayload> STREAM_CODEC = StreamCodec.composite(
            CompassTarget.STREAM_CODEC,
            GroupMembersPayload::group,
            ByteBufCodecs.stringUtf8(256).apply(ByteBufCodecs.list()),
            GroupMembersPayload::members,
            GroupMembersPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
