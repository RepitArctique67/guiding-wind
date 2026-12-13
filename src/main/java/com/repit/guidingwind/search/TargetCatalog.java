package com.repit.guidingwind.search;

import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.target.CompassTarget;
import com.repit.guidingwind.target.CompassTarget.Kind;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.util.*;

/**
 * Every structure / biome (and their tags) that can generate in a dimension, vanilla or modded.
 * Computed once per dimension and cached: registries do not change while the server runs.
 */
public final class TargetCatalog {
    private static final Map<ResourceKey<Level>, TargetCatalog> CACHE = new HashMap<>();

    private final List<CompassTarget> all;
    private final Set<CompassTarget> lookup;

    private TargetCatalog(List<CompassTarget> all) {
        this.all = List.copyOf(all);
        this.lookup = new HashSet<>(all);
    }

    public List<CompassTarget> all() {
        return all;
    }

    public boolean contains(CompassTarget target) {
        return lookup.contains(target);
    }

    public static synchronized TargetCatalog get(ServerLevel level) {
        return CACHE.computeIfAbsent(level.dimension(), k -> build(level));
    }

    public static synchronized void clear() {
        CACHE.clear();
    }

    private static TargetCatalog build(ServerLevel level) {
        List<CompassTarget> out = new ArrayList<>();
        Set<Holder<Biome>> possible = level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes();
        var genState = level.getChunkSource().getGeneratorState();

        Registry<Structure> structures = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Set<Structure> available = new HashSet<>();
        structures.holders().forEach(h -> {
            ResourceLocation id = h.key().location();
            if (isBlacklisted(id)) return;
            if (genState.getPlacementsForStructure(h).isEmpty()) return;
            if (h.value().biomes().stream().noneMatch(possible::contains)) return;
            available.add(h.value());
            out.add(new CompassTarget(Kind.STRUCTURE, id));
        });
        structures.getTags().forEach(pair -> {
            HolderSet.Named<Structure> set = pair.getSecond();
            if (set.size() > 1 && set.stream().anyMatch(h -> available.contains(h.value()))) {
                out.add(new CompassTarget(Kind.STRUCTURE_TAG, pair.getFirst().location()));
            }
        });

        Registry<Biome> biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        // Some biome mods (TerraBlender, Biolith...) inject biomes the source does not list: add those met by sampling.
        Set<Holder<Biome>> all = new HashSet<>(possible);
        for (ResourceLocation id : com.repit.guidingwind.value.AutoPricing.sampledBiomes(level.dimension())) {
            biomes.getHolder(ResourceKey.create(Registries.BIOME, id)).ifPresent(all::add);
        }
        // And biomes their mods tag for this dimension (vanilla + NeoForge common tags): fully automatic, no per-mod list.
        String dim = level.dimension() == Level.OVERWORLD ? "is_overworld" : level.dimension() == Level.NETHER ? "is_nether"
                : level.dimension() == Level.END ? "is_end" : null;
        if (dim != null) {
            for (String ns : new String[]{"minecraft", "c"}) {
                biomes.getTag(net.minecraft.tags.TagKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath(ns, dim)))
                        .ifPresent(set -> set.forEach(all::add));
            }
        }
        for (Holder<Biome> h : all) {
            h.unwrapKey().ifPresent(key -> {
                if (!isBlacklisted(key.location())) out.add(new CompassTarget(Kind.BIOME, key.location()));
            });
        }
        biomes.getTags().forEach(pair -> {
            HolderSet.Named<Biome> set = pair.getSecond();
            if (set.size() > 1 && set.stream().anyMatch(all::contains)) {
                out.add(new CompassTarget(Kind.BIOME_TAG, pair.getFirst().location()));
            }
        });
        out.sort(Comparator.comparing((CompassTarget t) -> t.kind()).thenComparing(t -> t.id().toString()));
        return new TargetCatalog(out);
    }

    private static boolean isBlacklisted(ResourceLocation id) {
        for (String entry : ServerConfig.BLACKLIST.get()) {
            if (entry.equals(id.toString())) return true;
            if (entry.endsWith(":*") && entry.substring(0, entry.length() - 2).equals(id.getNamespace())) return true;
        }
        return false;
    }
}
