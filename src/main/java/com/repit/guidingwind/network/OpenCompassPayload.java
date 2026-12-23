package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.compat.aeronautics.AeronauticsCompat;
import com.repit.guidingwind.compat.surveyor.SurveyorCompat;
import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.guide.Astronomy;
import com.repit.guidingwind.guide.Divination;
import com.repit.guidingwind.guide.Tiers;
import com.repit.guidingwind.guide.XpEconomy;
import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.mission.Missions;
import com.repit.guidingwind.search.Dimensions;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.target.CompassTarget;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Server → client: the hunting board, every target available in the dimension with its price in
 * levels, and the player's active missions with their deduced routes.
 */
public record OpenCompassPayload(
        List<Entry> entries,
        List<MissionEntry> missions,
        Progress progress,
        DivinationInfo divination,
        List<AtlasMark> atlas,
        Extra extra)
        implements CustomPacketPayload {

    /** A target with its price in levels and its tier in its chapter (1..3). */
    public record Entry(CompassTarget target, int cost, int tier) {
        public static final StreamCodec<ByteBuf, Entry> STREAM_CODEC = StreamCodec.composite(
                CompassTarget.STREAM_CODEC,
                Entry::target,
                ByteBufCodecs.VAR_INT,
                Entry::cost,
                ByteBufCodecs.VAR_INT,
                Entry::tier,
                Entry::new);
    }

    /**
     * What this player may do: allowed compass features (bit mask of CompassFeature), the tier opened
     * in each chapter (structures, biomes, groups, bestiary), and how tiers are unlocked.
     */
    public record Progress(int features, List<Integer> tiers, int flags, int tier2Cost, int tier3Cost, int echoes) {
        public static final StreamCodec<ByteBuf, Progress> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,
                Progress::features,
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()),
                Progress::tiers,
                ByteBufCodecs.VAR_INT,
                Progress::flags,
                ByteBufCodecs.VAR_INT,
                Progress::tier2Cost,
                ByteBufCodecs.VAR_INT,
                Progress::tier3Cost,
                ByteBufCodecs.VAR_INT,
                Progress::echoes,
                Progress::new);

        /** flags: bit 0 tiers enabled, bit 1 missions enabled, bits 2-3 tier mode (ServerConfig.TierMode ordinal). */
        public static Progress of(ServerPlayer player) {
            int flags = (Tiers.enabled() ? 1 : 0) | (CommonConfig.MISSIONS.get() ? 2 : 0) | (Tiers.MODE.ordinal() << 2);
            return new Progress(
                    CompassFeature.mask(player),
                    Tiers.unlockedAll(player),
                    flags,
                    Tiers.emeraldCost(2),
                    Tiers.emeraldCost(3),
                    Astronomy.echoes(player));
        }

        public boolean tiersEnabled() {
            return (flags & 1) != 0;
        }

        public boolean missionsEnabled() {
            return (flags & 2) != 0;
        }

        /** 0 = emeralds, 1 = quests only, 2 = both. */
        public int tierMode() {
            return (flags >> 2) & 3;
        }

        public int tier(int chapter) {
            return chapter >= 0 && chapter < tiers.size() ? tiers.get(chapter) : 3;
        }

        public int cost(int tier) {
            return tier <= 1 ? 0 : tier == 2 ? tier2Cost : tier3Cost;
        }
    }

    /** One way to a mission: label, price in levels (0 = free), and what the book draws: a preview id, "mob:<entity id>", or nothing. */
    /** {@code hearts}: the price is in health points (1 = half a heart) instead of XP levels (Bestiary). */
    public record RouteEntry(Component label, int cost, boolean hearts, String view) {
        public static final StreamCodec<RegistryFriendlyByteBuf, RouteEntry> STREAM_CODEC = StreamCodec.composite(
                ComponentSerialization.STREAM_CODEC,
                RouteEntry::label,
                ByteBufCodecs.VAR_INT,
                RouteEntry::cost,
                ByteBufCodecs.BOOL,
                RouteEntry::hearts,
                ByteBufCodecs.STRING_UTF8,
                RouteEntry::view,
                RouteEntry::new);
    }

    /** An active mission (key = how the server finds it again), its source mod and its routes. */
    /** An active mission (or Bestiary mob): key, title, icon, source, routes, and its tier (0 = not tiered). */
    public record MissionEntry(
            String key, Component title, ItemStack icon, Component source, List<RouteEntry> routes, int tier) {
        public static final StreamCodec<RegistryFriendlyByteBuf, MissionEntry> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                MissionEntry::key,
                ComponentSerialization.STREAM_CODEC,
                MissionEntry::title,
                ItemStack.OPTIONAL_STREAM_CODEC,
                MissionEntry::icon,
                ComponentSerialization.STREAM_CODEC,
                MissionEntry::source,
                RouteEntry.STREAM_CODEC.apply(ByteBufCodecs.list()),
                MissionEntry::routes,
                ByteBufCodecs.VAR_INT,
                MissionEntry::tier,
                MissionEntry::new);
    }

    /** Someone the book can sense (a player, or a pig in test mode). */
    public record DivinationTarget(UUID uuid, String name) {
        public static final StreamCodec<ByteBuf, DivinationTarget> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC,
                DivinationTarget::uuid,
                ByteBufCodecs.STRING_UTF8,
                DivinationTarget::name,
                DivinationTarget::new);
    }

    /** Soul carried (all flasks), the circle radius it buys, and who can be sensed. */
    public record DivinationInfo(int soul, int radius, List<DivinationTarget> targets) {
        public static final StreamCodec<ByteBuf, DivinationInfo> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT,
                DivinationInfo::soul,
                ByteBufCodecs.VAR_INT,
                DivinationInfo::radius,
                DivinationTarget.STREAM_CODEC.apply(ByteBufCodecs.list()),
                DivinationInfo::targets,
                DivinationInfo::new);
    }

    /** A landmark of the player's map (Antique Atlas / Surveyor), offered as a known place to go to. */
    public record AtlasMark(String id, String name, BlockPos pos) {
        public static final StreamCodec<ByteBuf, AtlasMark> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8,
                AtlasMark::id,
                ByteBufCodecs.STRING_UTF8,
                AtlasMark::name,
                BlockPos.STREAM_CODEC,
                AtlasMark::pos,
                AtlasMark::new);
    }

    /** A dimension of the server: what its page says of it. Its places come when its section is opened ({@link DimensionPlacesPayload}). */
    public record Dim(
            ResourceLocation id,
            int flags,
            int structures,
            int biomes,
            int color,
            int bottom,
            int top,
            ResourceLocation ground) {
        public static final int KNOWN = 1, CEILING = 2, SKY = 4, HOT = 8, STILL = 16, BED = 32;
        public static final StreamCodec<RegistryFriendlyByteBuf, Dim> STREAM_CODEC =
                StreamCodec.ofMember(Dim::write, Dim::read);

        /** Not visited yet: nothing is told, not even its name. */
        public static Dim unknown(int i) {
            return new Dim(
                    GuidingWind.id("unknown_" + i), 0, 0, 0, 0, 0, 0, ResourceLocation.withDefaultNamespace("air"));
        }

        public boolean is(int flag) {
            return (flags & flag) != 0;
        }

        private void write(RegistryFriendlyByteBuf b) {
            b.writeResourceLocation(id)
                    .writeVarInt(flags)
                    .writeVarInt(structures)
                    .writeVarInt(biomes)
                    .writeInt(color);
            b.writeVarInt(bottom).writeVarInt(top).writeResourceLocation(ground);
        }

        private static Dim read(RegistryFriendlyByteBuf b) {
            return new Dim(
                    b.readResourceLocation(),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readInt(),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readResourceLocation());
        }
    }

    /** The names of the echo fragments that have one; the dimensions; the bookmarks that can be had (bit mask). */
    public record Extra(List<String> echoNames, List<Dim> dimensions, int offered) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Extra> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()),
                Extra::echoNames,
                Dim.STREAM_CODEC.apply(ByteBufCodecs.list()),
                Extra::dimensions,
                ByteBufCodecs.VAR_INT,
                Extra::offered,
                Extra::new);
    }

    public static final Type<OpenCompassPayload> TYPE = new Type<>(GuidingWind.id("open_compass"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OpenCompassPayload> STREAM_CODEC = StreamCodec.composite(
            Entry.STREAM_CODEC.apply(ByteBufCodecs.list()),
            OpenCompassPayload::entries,
            MissionEntry.STREAM_CODEC.apply(ByteBufCodecs.list()),
            OpenCompassPayload::missions,
            Progress.STREAM_CODEC,
            OpenCompassPayload::progress,
            DivinationInfo.STREAM_CODEC,
            OpenCompassPayload::divination,
            AtlasMark.STREAM_CODEC.apply(ByteBufCodecs.list()),
            OpenCompassPayload::atlas,
            Extra.STREAM_CODEC,
            OpenCompassPayload::extra,
            OpenCompassPayload::new);

    public static OpenCompassPayload create(ServerPlayer player, ServerLevel level, TargetCatalog catalog) {
        var tiers = Tiers.targetTiers(level, catalog.all());
        return new OpenCompassPayload(
                catalog.all().stream()
                        .map(t -> new Entry(t, XpEconomy.cost(level, t), tiers.getOrDefault(t, 1)))
                        .toList(),
                Missions.entries(player),
                Progress.of(player),
                new DivinationInfo(
                        Divination.carried(player),
                        Divination.radius(Divination.carried(player)),
                        Divination.targets(player)),
                Stream.concat(
                                SurveyorCompat.marks(player).stream()
                                        .map(m -> new AtlasMark(m.id(), m.name(), m.pos())),
                                AeronauticsCompat.marks(player).stream())
                        .toList(),
                new Extra(Astronomy.names(player), Dimensions.of(player), CompassFeature.offeredMask()));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
