package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server → client: the server's rules for wind packs (shared winds, banned winds, density cap), sent on login. */
public record WindRulesPayload(boolean shared, List<String> blacklist, double maxDensity)
        implements CustomPacketPayload {
    public static final Type<WindRulesPayload> TYPE = new Type<>(GuidingWind.id("wind_rules"));
    public static final StreamCodec<ByteBuf, WindRulesPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL,
            WindRulesPayload::shared,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list(256)),
            WindRulesPayload::blacklist,
            ByteBufCodecs.DOUBLE,
            WindRulesPayload::maxDensity,
            WindRulesPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
