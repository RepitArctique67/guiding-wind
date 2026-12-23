package com.repit.guidingwind.search;

import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.guide.StructureVisits;
import com.repit.guidingwind.guide.Tiers;
import com.repit.guidingwind.guide.XpEconomy;
import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.network.DimensionPlacesPayload;
import com.repit.guidingwind.network.OpenCompassPayload.Dim;
import com.repit.guidingwind.network.OpenCompassPayload.Entry;
import com.repit.guidingwind.target.CompassTarget;
import com.repit.guidingwind.target.CompassTarget.Kind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.neoforged.neoforge.network.PacketDistributor;

/** Every dimension of the server, of any mod or data pack, as the book shows them: all is read from the game, nothing is listed by hand. */
public final class Dimensions {
    private static final Map<ResourceKey<Level>, Integer> COLORS = new ConcurrentHashMap<>();

    public static void clear() {
        COLORS.clear();
    }

    /** A dimension with something to look for: a structure, or several biomes. Not a pocket world or a technical one. */
    public static boolean offered(ServerLevel level) {
        if (TargetCatalog.listed(
                ServerConfig.DIMENSION_BLACKLIST.get(), level.dimension().location())) return false;
        var all = TargetCatalog.get(level).all();
        return count(all, Kind.STRUCTURE) > 0 || count(all, Kind.BIOME) > 1;
    }

    private static int count(List<CompassTarget> all, Kind kind) {
        return (int) all.stream().filter(t -> t.kind() == kind).count();
    }

    /** What this player may know of them. One never visited only says that it is there. */
    public static List<Dim> of(ServerPlayer player) {
        if (!CompassFeature.NETHER.allowedFor(player)) return List.of();
        List<Dim> out = new ArrayList<>();
        int unknown = 0;
        for (ServerLevel level : player.server.getAllLevels()) {
            if (!offered(level)) continue;
            if (StructureVisits.visited(player, level)) out.add(describe(level));
            else out.add(Dim.unknown(unknown++));
        }
        return out;
    }

    private static Dim describe(ServerLevel level) {
        var type = level.dimensionType();
        var all = TargetCatalog.get(level).all();
        int flags = Dim.KNOWN
                | (type.hasCeiling() ? Dim.CEILING : 0)
                | (type.hasSkyLight() ? Dim.SKY : 0)
                | (type.ultraWarm() ? Dim.HOT : 0)
                | (type.hasFixedTime() ? Dim.STILL : 0)
                | (type.bedWorks() ? Dim.BED : 0);
        var ground = level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator g
                ? g.generatorSettings().value().defaultBlock().getBlock().asItem()
                : Items.AIR;
        return new Dim(
                level.dimension().location(),
                flags,
                count(all, Kind.STRUCTURE),
                count(all, Kind.BIOME),
                COLORS.computeIfAbsent(level.dimension(), k -> color(level)),
                level.getMinBuildHeight(),
                level.getMinBuildHeight() + type.logicalHeight(),
                BuiltInRegistries.ITEM.getKey(ground));
    }

    /** Its colour: the fog met most often there, or the sky when the fog is grey. */
    private static int color(ServerLevel level) {
        var source = level.getChunkSource().getGenerator().getBiomeSource();
        var sampler = level.getChunkSource().randomState().sampler();
        Map<Biome, Integer> met = new HashMap<>();
        for (int x = -8; x < 8; x++)
            for (int z = -8; z < 8; z++)
                met.merge(source.getNoiseBiome(x * 40, 16, z * 40, sampler).value(), 1, Integer::sum);
        Biome most = met.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .orElseThrow()
                .getKey();
        return grey(most.getFogColor()) && !grey(most.getSkyColor()) ? most.getSkyColor() : most.getFogColor();
    }

    private static boolean grey(int rgb) {
        int r = rgb >> 16 & 255,
                g = rgb >> 8 & 255,
                b = rgb & 255,
                max = Math.max(r, Math.max(g, b)),
                min = Math.min(r, Math.min(g, b));
        return max - min < Mth.ceil(max * 0.18f);
    }

    /** The structures and biomes of a dimension this player knows; empty otherwise. */
    public static List<Entry> places(ServerPlayer player, ResourceLocation id) {
        ServerLevel level = player.server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        if (level == null
                || !CompassFeature.NETHER.allowedFor(player)
                || !offered(level)
                || !StructureVisits.visited(player, level)) return List.of();
        var all = TargetCatalog.get(level).all().stream()
                .filter(t -> !t.kind().isTag())
                .toList();
        var tiers = Tiers.targetTiers(level, all);
        return all.stream()
                .map(t -> new Entry(t, XpEconomy.cost(level, t), tiers.getOrDefault(t, 1)))
                .toList();
    }

    public static void send(ServerPlayer player, ResourceLocation id) {
        PacketDistributor.sendToPlayer(player, new DimensionPlacesPayload(id, places(player, id)));
    }

    private Dimensions() {}
}
