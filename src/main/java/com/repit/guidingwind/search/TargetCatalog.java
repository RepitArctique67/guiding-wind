package com.repit.guidingwind.search;

import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.target.CompassTarget;
import com.repit.guidingwind.target.CompassTarget.Kind;
import com.repit.guidingwind.value.AutoPricing;
import com.repit.guidingwind.value.BiomePreview;
import java.util.*;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;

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

    /** This place can be found here, and the server does not hide it. */
    public boolean contains(Kind kind, Holder<?> h) {
        return h.unwrapKey()
                .map(k -> contains(new CompassTarget(kind, k.location())))
                .orElse(false);
    }

    public static synchronized TargetCatalog get(ServerLevel level) {
        return CACHE.computeIfAbsent(level.dimension(), k -> build(level));
    }

    public static synchronized void clear() {
        CACHE.clear();
        Dimensions.clear();
    }

    private static TargetCatalog build(ServerLevel level) {
        List<CompassTarget> out = new ArrayList<>();
        Set<Holder<Biome>> possible =
                level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes();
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
        for (ResourceLocation id : AutoPricing.sampledBiomes(level.dimension())) {
            biomes.getHolder(ResourceKey.create(Registries.BIOME, id)).ifPresent(all::add);
        }
        // And biomes their mods tag for this dimension (vanilla + NeoForge common tags): fully automatic, no per-mod
        // list.
        String dim = level.dimension() == Level.OVERWORLD
                ? "is_overworld"
                : level.dimension() == Level.NETHER ? "is_nether" : level.dimension() == Level.END ? "is_end" : null;
        if (dim != null) {
            for (String ns : new String[] {"minecraft", "c"}) {
                biomes.getTag(TagKey.create(Registries.BIOME, ResourceLocation.fromNamespaceAndPath(ns, dim)))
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
            if (set.size() > 1
                    && set.stream()
                            .anyMatch(h -> all.contains(h)
                                    && h.unwrapKey()
                                            .map(k -> !isBlacklisted(k.location()))
                                            .orElse(false))) {
                out.add(new CompassTarget(Kind.BIOME_TAG, pair.getFirst().location()));
            }
        });
        out.sort(Comparator.comparing((CompassTarget t) -> t.kind()).thenComparing(t -> t.id().toString()));
        return new TargetCatalog(out);
    }

    /** What a group holds that can be found in this dimension, as the previews name them, by name. */
    public static List<String> members(ServerLevel level, CompassTarget group) {
        if (!group.kind().isTag() || !get(level).contains(group)) return List.of();
        return group.kind().isBiome()
                ? members(level, group, Registries.BIOME, Kind.BIOME, BiomePreview.PREFIX)
                : members(level, group, Registries.STRUCTURE, Kind.STRUCTURE, "");
    }

    private static <T> List<String> members(
            ServerLevel level, CompassTarget group, ResourceKey<Registry<T>> registry, Kind kind, String prefix) {
        TargetCatalog catalog = get(level);
        return level.registryAccess()
                .registryOrThrow(registry)
                .getTag(TagKey.create(registry, group.id()))
                .map(set -> set.stream()
                        .flatMap(h -> h.unwrapKey().stream())
                        .map(ResourceKey::location)
                        .filter(id -> catalog.contains(new CompassTarget(kind, id)))
                        .map(id -> prefix + id)
                        .sorted()
                        .toList())
                .orElse(List.of());
    }

    private static boolean isBlacklisted(ResourceLocation id) {
        return listed(ServerConfig.BLACKLIST.get(), id);
    }

    /** Named in this list, or its whole mod is. */
    public static boolean listed(List<? extends String> list, ResourceLocation id) {
        for (String entry : list) {
            if (entry.equals(id.toString())) return true;
            if (entry.endsWith(":*") && entry.substring(0, entry.length() - 2).equals(id.getNamespace())) return true;
        }
        return false;
    }
}
