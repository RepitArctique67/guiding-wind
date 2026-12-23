package com.repit.guidingwind.value;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/** What grows on an island: each feature of the biome is tried alone first, then placed where it shows best. */
final class IslandPlants {
    enum Kind {
        TREE,
        FLORA,
        DECO
    }

    private record Candidate(
            ConfiguredFeature<?, ?> feature, PlacedFeature placed, Kind kind, boolean wet, boolean ceiling) {}

    /** What each vegetation feature makes (tree, plants, ground), tried once on the island's land. */
    static Map<PlacedFeature, Kind> kinds(BiomePreview.Island is, RandomSource rnd) {
        Map<PlacedFeature, Kind> out = new HashMap<>();
        if (is.land.isEmpty()) return out;
        BlockPos at = nearest(is.land, 0, 0);
        var all = is.biome.value().getGenerationSettings().features();
        int veg = GenerationStep.Decoration.VEGETAL_DECORATION.ordinal();
        if (veg >= all.size()) return out;
        for (Holder<PlacedFeature> feature : all.get(veg)) {
            if (StructurePreview.late()) break;
            Kind kind = classify(trial(
                    is.server,
                    is.level,
                    is.gen,
                    is.biome,
                    is,
                    feature.value().feature().value(),
                    at,
                    rnd.nextLong()));
            if (kind != null) out.put(feature.value(), kind);
        }
        return out;
    }

    /**
     * Tufts of the biome's own flowers and plants on top of the real pass: their placement follows a world noise that may
     * leave the island's few chunks bare (no flowers in plains, no cactus in the desert), so each kind gets a few small
     * tufts anyway, in turn.
     */
    static void tufts(BiomePreview.Island is, RandomSource rnd, Map<PlacedFeature, Kind> kinds) {
        List<PlacedFeature> flora = new ArrayList<>();
        kinds.forEach((f, k) -> {
            if (k == Kind.FLORA) flora.add(f);
        });
        if (flora.isEmpty() || is.land.isEmpty()) return;
        flora.sort(Comparator.comparing(Object::toString));
        Collections.shuffle(flora, new Random(rnd.nextLong()));
        int want = 12 + 2 * flora.size(), done = 0;
        for (int i = 0; i < want * 4 && done < want && !StructurePreview.late(); i++) {
            BlockPos at = is.land.get(rnd.nextInt(is.land.size()));
            if (!is.at(at).isAir() || !is.at(at.below()).getFluidState().isEmpty()) continue;
            Candidate c =
                    new Candidate(flora.get(done % flora.size()).feature().value(), null, Kind.FLORA, false, false);
            if (commit(is.gen, is, c, at, rnd.nextLong(), 2, 5)) done++;
        }
    }

    /** A biome with trees, but too rare to fall on the island (plains): one or two anyway, to show their kind. */
    static void ensureTrees(BiomePreview.Island is, RandomSource rnd, Map<PlacedFeature, Kind> kinds) {
        List<PlacedFeature> trees = new ArrayList<>();
        kinds.forEach((f, k) -> {
            if (k == Kind.TREE) trees.add(f);
        });
        if (trees.isEmpty() || is.land.isEmpty()) return;
        for (BlockPos p : is.land) if (is.at(p).is(BlockTags.LOGS)) return; // the real pass already grew some
        int want = 1 + rnd.nextInt(2);
        for (int i = 0; i < 30 && want > 0; i++) {
            BlockPos at = is.land.get(rnd.nextInt(is.land.size()));
            if (Math.sqrt(at.getX() * at.getX() + at.getZ() * at.getZ()) > BiomePreview.R * 0.62
                    || !is.at(at).isAir()) continue;
            Candidate c = new Candidate(
                    trees.get(rnd.nextInt(trees.size())).feature().value(), null, Kind.TREE, false, false);
            if (commit(is.gen, is, c, at, rnd.nextLong(), BiomePreview.R, Integer.MAX_VALUE)) want--;
        }
    }

    private static BlockPos nearest(List<BlockPos> cells, int x, int z) {
        BlockPos best = cells.get(0);
        for (BlockPos p : cells)
            if (Math.abs(p.getX() - x) + Math.abs(p.getZ() - z) < Math.abs(best.getX() - x) + Math.abs(best.getZ() - z))
                best = p;
        return best;
    }

    /** Places a feature in a copy of the island: the blocks it set (empty if it failed or broke). */
    private static Map<BlockPos, BlockState> trial(
            MinecraftServer server,
            ServerLevel level,
            ChunkGenerator gen,
            Holder<Biome> biome,
            BiomePreview.Island is,
            ConfiguredFeature<?, ?> f,
            BlockPos at,
            long seed) {
        Map<BlockPos, BlockState> set = new HashMap<>();
        WorldGenLevel sandbox = PreviewLevel.fakeLevel(
                server, level, set, biome, p -> set.containsKey(p) ? set.get(p) : is.at(p), is::height);
        try {
            if (!f.place(sandbox, gen, RandomSource.create(seed), at)) return Map.of();
        } catch (RuntimeException | LinkageError e) {
            // a plant that needs a real world: left out of the preview
            return Map.of();
        }
        set.entrySet().removeIf(e -> e.getValue().equals(is.at(e.getKey())));
        return set;
    }

    /** A tree (logs, or a huge mushroom), plants only, or something on the ground; null if nothing or too big. */
    private static Kind classify(Map<BlockPos, BlockState> placed) {
        if (placed.isEmpty() || placed.size() > 600) return null;
        int minX = Integer.MAX_VALUE,
                maxX = Integer.MIN_VALUE,
                minY = Integer.MAX_VALUE,
                maxY = Integer.MIN_VALUE,
                minZ = Integer.MAX_VALUE,
                maxZ = Integer.MIN_VALUE;
        int logs = 0, crowns = 0, solid = 0;
        for (var entry : placed.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState st = entry.getValue();
            minX = Math.min(minX, pos.getX());
            maxX = Math.max(maxX, pos.getX());
            minY = Math.min(minY, pos.getY());
            maxY = Math.max(maxY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxZ = Math.max(maxZ, pos.getZ());
            if (st.is(BlockTags.LOGS)) logs++;
            if (st.is(BlockTags.LEAVES)
                    || st.is(BlockTags.WART_BLOCKS)
                    || st.is(Blocks.RED_MUSHROOM_BLOCK)
                    || st.is(Blocks.BROWN_MUSHROOM_BLOCK)
                    || st.is(Blocks.MUSHROOM_STEM)) crowns++;
            if (!st.isAir() && st.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) solid++;
        }
        if (maxX - minX > 15 || maxZ - minZ > 15 || maxY - minY > 28) return null;
        if (logs + crowns > 4 && (logs > 0 || crowns > 8)) return Kind.TREE;
        return solid == 0 ? Kind.FLORA : Kind.DECO;
    }

    /**
     * Tries a feature at {@code at} in a sandbox; keeps it if it stays on the island and off taken columns. Plants are
     * clipped to {@code radius} around the spot and to {@code maxColumns} columns, so a flower patch stays a small tuft.
     */
    private static boolean commit(
            ChunkGenerator gen,
            BiomePreview.Island is,
            Candidate candidate,
            BlockPos at,
            long seed,
            int radius,
            int maxColumns) {
        Map<BlockPos, BlockState> set = new HashMap<>();
        WorldGenLevel sandbox = PreviewLevel.fakeLevel(
                is.server, is.level, set, is.biome, p -> set.containsKey(p) ? set.get(p) : is.at(p), is::height);
        try {
            if (!candidate.feature().place(sandbox, gen, RandomSource.create(seed), at)) return false;
        } catch (RuntimeException | LinkageError e) {
            // a plant that needs a real world: not a candidate
            return false;
        }
        set.entrySet().removeIf(e -> e.getValue().equals(is.at(e.getKey())));
        if (set.isEmpty()) return false;
        Map<Long, List<BlockPos>> columns = new LinkedHashMap<>();
        for (BlockPos pos : set.keySet()) {
            if (Math.max(Math.abs(pos.getX() - at.getX()), Math.abs(pos.getZ() - at.getZ())) > radius) continue;
            // hangs off the island
            if (Math.sqrt(pos.getX() * pos.getX() + pos.getZ() * pos.getZ()) > BiomePreview.R + 2) return false;
            if (is.taken.contains(BiomePreview.col(pos.getX(), pos.getZ()))) {
                if (candidate.kind() == Kind.TREE) return false;
                continue;
            }
            columns.computeIfAbsent(BiomePreview.col(pos.getX(), pos.getZ()), k -> new ArrayList<>())
                    .add(pos);
        }
        if (columns.isEmpty()) return false;
        int kept = 0;
        for (var e : columns.entrySet()) {
            if (kept++ >= maxColumns) break;
            for (BlockPos p : e.getValue()) is.blocks.put(p, set.get(p));
            if (candidate.kind() != Kind.FLORA) is.taken.add(e.getKey());
        }
        return true;
    }

    private IslandPlants() {}
}
