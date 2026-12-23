package com.repit.guidingwind.value;

import com.repit.guidingwind.GuidingWind;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.CoralFeature;
import net.minecraft.world.level.levelgen.feature.KelpFeature;
import net.minecraft.world.level.levelgen.feature.SeaPickleFeature;
import net.minecraft.world.level.levelgen.feature.SeagrassFeature;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * 3D preview of any biome (automatic, every mod): a small floating island, a broken half-sphere made of the biome's real
 * ground (the game's own surface rules), with a few of the biome's trees, tufts of its plants, a rock or two, and at most
 * one tiny structure. Oceans and rivers get a pond with their water plants; cave biomes an open cave dug in the side.
 * Built in the same fake world as the structure previews; a fixed seed per biome, so the island never changes.
 */
public final class BiomePreview {
    public static final String PREFIX = "biome:";
    /** Values after a preview's voxels. FIXED_VIEW: a cave, seen through its window from the left, a little upward. */
    public static final long FIXED_VIEW = -1000L;
    /** SIDE_VIEW: a slice of sea seen flat from the side, filling the frame, over a water background. */
    public static final long SIDE_VIEW = -1001L;
    /** A creature: -(ENTITY + (type id << 24 | z << 16 | y << 8 | x)), in the same cells as the voxels. */
    public static final long ENTITY = 1L << 52;

    private static final int R = 11;
    private static final int MAX_VISIBLE = 6000;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final TagKey<Biome> UNDERGROUND =
            TagKey.create(Registries.BIOME, ResourceLocation.parse("c:is_underground"));
    private static final TagKey<Biome> CAVE = TagKey.create(Registries.BIOME, ResourceLocation.parse("c:is_cave"));
    private static final TagKey<Biome> AQUATIC =
            TagKey.create(Registries.BIOME, ResourceLocation.parse("c:is_aquatic"));
    /** The sea slice: x from -SLICE_W/2, z from 0 to 15 generated, the 3 layers around z 7 kept. */
    private static final int SLICE_W = 64, SLICE_Z = 6;

    private enum Kind {
        TREE,
        FLORA,
        DECO
    }

    private record Candidate(
            ConfiguredFeature<?, ?> feature, PlacedFeature placed, Kind kind, boolean wet, boolean ceiling) {}

    /** The preview's blocks, and what the generation reads. */
    private static final class Island {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();
        final List<BlockPos> land = new ArrayList<>(); // free top cells (the block above the ground)
        final List<BlockPos> caveFloor = new ArrayList<>(), caveRoof = new ArrayList<>();
        final Set<Long> taken = new HashSet<>(); // columns used by a structure
        final Set<BlockPos> inside = new HashSet<>(); // a cave bubble's rock and hollow: nothing grows outside
        final Set<BlockPos> hollow = new HashSet<>();
        int top, ox, oz; // ox, oz: where in the real world the surface rules are run
        MinecraftServer server;
        ServerLevel level;
        Holder<Biome> biome;
        NoiseBasedChunkGenerator gen;
        RandomState noise;

        BlockState at(BlockPos p) {
            return blocks.getOrDefault(p, AIR);
        }

        int height(int x, int z) {
            for (int y = top + 40; y > top - 40; y--)
                if (!at(new BlockPos(x, y, z)).isAir()) return y + 1;
            return top - 40;
        }
    }

    static List<Long> build(MinecraftServer server, String biomeId) {
        try {
            ResourceLocation id = ResourceLocation.tryParse(biomeId);
            if (id == null) return List.of();
            Registry<Biome> registry = server.registryAccess().registryOrThrow(Registries.BIOME);
            Holder<Biome> biome =
                    registry.getHolder(ResourceKey.create(Registries.BIOME, id)).orElse(null);
            if (biome == null) return List.of();
            long t0 = System.nanoTime();
            StructurePreview.deadline(t0 + 2 * StructurePreview.BUDGET_NS);
            Island is =
                    setup(server, levelOf(server, biome), biome, id.toString().hashCode() ^ 0x5EEDL);
            List<Long> out;
            if (isCave(biome)) {
                out = new ArrayList<>(pack(cave(is, rnd(is))));
                out.add(FIXED_VIEW);
            } else if (isWater(biome)) {
                List<long[]> creatures = new ArrayList<>();
                int[] min = new int[3];
                out = new ArrayList<>(pack(slice(is, rnd(is), creatures, min)));
                for (long[] c : creatures)
                    out.add(-(ENTITY + (c[0] << 24 | (c[3] - min[2]) << 16 | (c[2] - min[1]) << 8 | (c[1] - min[0]))));
                out.add(SIDE_VIEW);
            } else {
                out = pack(island(is, rnd(is)));
            }
            GuidingWind.LOGGER.debug(
                    "Biome preview {}: {} values in {} ms", biomeId, out.size(), (System.nanoTime() - t0) / 1_000_000);
            return out.size() <= 1 ? List.of() : out;
        } catch (RuntimeException | LinkageError e) {
            GuidingWind.LOGGER.debug("Biome preview {} failed", biomeId, e);
            return List.of();
        }
    }

    private static List<Long> pack(Map<BlockPos, BlockState> blocks) {
        return blocks.isEmpty() ? List.of() : StructurePreview.pack(blocks, MAX_VISIBLE, true);
    }

    private static RandomSource rnd(Island is) {
        return RandomSource.create(is.biome
                                .unwrapKey()
                                .map(k -> k.location().toString().hashCode())
                                .orElse(0)
                        * 31L
                + 7);
    }

    /** The dimension whose generator can make this biome (overworld otherwise). */
    private static ServerLevel levelOf(MinecraftServer server, Holder<Biome> biome) {
        for (ServerLevel l : server.getAllLevels())
            if (l.getChunkSource()
                    .getGenerator()
                    .getBiomeSource()
                    .possibleBiomes()
                    .contains(biome)) return l;
        return server.overworld();
    }

    /** Cave biomes (any mod): tagged underground or cave, or named so. */
    private static boolean isCave(Holder<Biome> b) {
        return is(b, UNDERGROUND) || is(b, CAVE) || biomeName(b).matches(".*(cave|cavern|deep_dark|underground).*");
    }

    /**
     * Water biomes (any mod): tagged ocean, river or aquatic; or, untagged, a biome whose creatures all live in water
     * (it spawns fish or squid and no land animal).
     */
    private static boolean isWater(Holder<Biome> b) {
        if (is(b, BiomeTags.IS_OCEAN) || is(b, BiomeTags.IS_RIVER) || is(b, AQUATIC)) return true;
        var mobs = b.value().getMobSettings();
        boolean water = !mobs.getMobs(MobCategory.WATER_CREATURE).isEmpty()
                || !mobs.getMobs(MobCategory.WATER_AMBIENT).isEmpty();
        if (!water
                || !mobs.getMobs(MobCategory.CREATURE).isEmpty()
                || is(b, BiomeTags.IS_NETHER)
                || is(b, BiomeTags.IS_END)) return false;
        // And it really is under water: it grows water plants (seagrass, kelp, coral, sea pickles), not only fish in a
        // marsh.
        var steps = b.value().getGenerationSettings().features();
        for (var set : steps)
            for (var h : set) {
                var f = h.value().feature().value().feature();
                if (f instanceof SeagrassFeature
                        || f instanceof KelpFeature
                        || f instanceof CoralFeature
                        || f instanceof SeaPickleFeature) return true;
            }
        return false;
    }

    /** The dimension's own noise generator; a flat or custom dimension borrows the vanilla one of its kind. */
    private static Island setup(MinecraftServer server, ServerLevel level, Holder<Biome> biome, long seed) {
        Island is = new Island();
        is.server = server;
        is.level = level;
        is.biome = biome;
        if (level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator ng) {
            is.gen = ng;
            is.noise = level.getChunkSource().randomState();
        } else {
            var key = level.dimensionType().hasCeiling()
                    ? NoiseGeneratorSettings.NETHER
                    : level.dimension() == Level.END ? NoiseGeneratorSettings.END : NoiseGeneratorSettings.OVERWORLD;
            var settings = server.registryAccess()
                    .registryOrThrow(Registries.NOISE_SETTINGS)
                    .getHolderOrThrow(key);
            is.gen = new NoiseBasedChunkGenerator(new FixedBiomeSource(biome), settings);
            is.noise =
                    RandomState.create(settings.value(), server.registryAccess().lookupOrThrow(Registries.NOISE), seed);
        }
        return is;
    }

    private static BlockState stone(Island is) {
        return is.gen.generatorSettings().value().defaultBlock();
    }

    // ------------------------------------------------------------------ the three shapes

    /** Land biomes: a floating half-sphere island. */
    private static Map<BlockPos, BlockState> island(Island is, RandomSource rnd) {
        BlockState stone = stone(is);
        int sea = is.gen.getSeaLevel();
        int[] spot = is.level.dimensionType().hasCeiling()
                ? new int[] {0, 0, sea + 8}
                : spot(is, sea + 3, sea + 14, sea + 4);
        is.ox = spot[0];
        is.oz = spot[1];
        is.top = spot[2];
        SimplexNoise n = new SimplexNoise(rnd);
        Map<Long, Integer> topAt = new HashMap<>();
        for (int x = -R - 3; x <= R + 3; x++)
            for (int z = -R - 3; z <= R + 3; z++) {
                double a = Math.atan2(z, x), d = Math.sqrt(x * x + z * z);
                double r = R * (1 + 0.16 * n.getValue(Math.cos(a) * 1.3, Math.sin(a) * 1.3));
                if (d > r) continue;
                double edge = d / r;
                int top = is.top + (int) Math.round(n.getValue(x * 0.09, z * 0.09) * 1.3);
                if (edge > 0.82 && n.getValue(x * 0.4 + 50, z * 0.4) < -0.15)
                    top -= 1 + (edge > 0.93 ? 1 : 0); // broken rim
                double depth = (R * 0.85)
                                * Math.sqrt(Math.max(0, 1 - edge * edge))
                                * (0.8 + 0.3 * n.getValue(x * 0.12 + 9, z * 0.12))
                        + 1;
                for (int y = is.top - (int) Math.round(depth); y <= top; y++)
                    is.blocks.put(new BlockPos(x, y, z), stone);
                topAt.put(col(x, z), top);
            }
        for (int i = 0; i < 6; i++) { // rock spikes hanging under the island
            int x = rnd.nextInt(R) - R / 2, z = rnd.nextInt(R) - R / 2;
            int y = lowest(is, x, z);
            if (y == Integer.MAX_VALUE) continue;
            int len = 2 + rnd.nextInt(5);
            for (int k = 1; k <= len; k++) {
                is.blocks.put(new BlockPos(x, y - k, z), stone);
                if (k <= len / 2) is.blocks.put(new BlockPos(x + (k % 2), y - k, z + ((k + 1) % 2)), stone);
            }
        }
        if (!surface(is)) guessGround(is.biome, is, topAt, stone);
        ores(is, is.gen, rnd);
        topAt.forEach((c, y) -> {
            BlockPos above = new BlockPos((int) (c >> 32), y + 1, c.intValue());
            if (is.at(above).isAir() && !is.at(above.below()).isAir()) is.land.add(above);
        });
        smallStructure(is.server, is.level, is.biome, is, rnd);
        Map<PlacedFeature, Kind> kinds = kinds(is, rnd);
        Set<BlockPos> ground = new HashSet<>(is.blocks.keySet());
        // The biome's own generation, at its real density (trees and plants twice, plus tufts of flowers below: a small
        // island
        // must still look like the biome), then its top layer (snow, ice).
        generate(
                is,
                rnd,
                f -> switch (kinds.getOrDefault(f, Kind.DECO)) {
                    case TREE -> 2;
                    case FLORA -> 2;
                    default -> 1;
                },
                GenerationStep.Decoration.LOCAL_MODIFICATIONS,
                GenerationStep.Decoration.SURFACE_STRUCTURES,
                GenerationStep.Decoration.VEGETAL_DECORATION);
        ensureTrees(is, rnd, kinds);
        tufts(is, rnd, kinds);
        generate(is, rnd, f -> 1, GenerationStep.Decoration.TOP_LAYER_MODIFICATION);
        // Nothing grows off the island: a feature placed on an empty column (a swamp tree on the "sea floor" far below,
        // a patch beside the rim) is dropped; trees on the island may still lean a little over its edge.
        is.blocks
                .keySet()
                .removeIf(p -> !ground.contains(p)
                        && (p.getY() < is.top - 3 || p.getX() * p.getX() + p.getZ() * p.getZ() > (R + 5) * (R + 5)));
        is.blocks.values().removeIf(BlockState::isAir);
        return is.blocks;
    }

    /** Cave biomes: a bubble of rock deep down, a wide window in its side, its own cave life inside (four times over). */
    private static Map<BlockPos, BlockState> cave(Island is, RandomSource rnd) {
        int[] spot = spot(is, is.gen.getSeaLevel() + 3, is.gen.getSeaLevel() + 14, is.gen.getSeaLevel() + 4);
        is.ox = spot[0];
        is.oz = spot[1];
        is.top = is.level.dimensionType().hasCeiling()
                ? is.gen.getSeaLevel() + 8
                : Math.max(is.level.getMinBuildHeight() + 24, 4); // stone fading into the deep rock
        bubble(is, new SimplexNoise(rnd), stone(is));
        surface(is);
        ores(is, is.gen, rnd);
        Map<BlockPos, BlockState> rock = new HashMap<>(is.blocks);
        generate(
                is,
                rnd,
                f -> 4,
                GenerationStep.Decoration.LOCAL_MODIFICATIONS,
                GenerationStep.Decoration.UNDERGROUND_DECORATION,
                GenerationStep.Decoration.VEGETAL_DECORATION);
        is.blocks
                .keySet()
                .removeIf(
                        p -> !is.inside.contains(p)); // vines found the bubble's underside too: only its inside counts
        rock.forEach((p, st) -> { // the outside of the bubble stays bare rock (moss and sculk only line the inside)
            for (var d : Direction.values()) if (is.hollow.contains(p.relative(d))) return;
            is.blocks.put(p, st);
        });
        is.blocks.values().removeIf(BlockState::isAir);
        return is.blocks;
    }

    /**
     * Water biomes: a slice of sea seen from the side. A real stretch of sea floor is generated in 3D (16 blocks deep),
     * with its rules, rocks and plants at their real density; the 3 middle layers are kept, the water left to the book's
     * background. A few of the biome's own water creatures swim in it.
     */
    private static Map<BlockPos, BlockState> slice(Island is, RandomSource rnd, List<long[]> creatures, int[] min) {
        int sea = is.gen.getSeaLevel();
        int[] spot = spot(is, sea - 26, sea - 14, Integer.MIN_VALUE);
        if (spot[2] == Integer.MIN_VALUE) spot = spot(is, sea - 12, sea - 3, sea - 18);
        is.ox = spot[0];
        is.oz = spot[1];
        int floor = spot[2], bottom = floor - 7;
        is.top = sea;
        SimplexNoise n = new SimplexNoise(rnd);
        BlockState stone = stone(is), water = Blocks.WATER.defaultBlockState();
        int x0 = -SLICE_W / 2;
        for (int x = x0; x < x0 + SLICE_W; x++)
            for (int z = 0; z < 16; z++) {
                int f = floor
                        + (int) Math.round(n.getValue(x * 0.07, z * 0.07) * 2.5 + n.getValue(x * 0.25, z * 0.25) * 0.8);
                for (int y = bottom; y <= sea; y++) is.blocks.put(new BlockPos(x, y, z), y <= f ? stone : water);
            }
        if (!surface(is)) // no surface rules: a sandy floor
        for (int x = x0; x < x0 + SLICE_W; x++)
                for (int z = 0; z < 16; z++) {
                    int y = is.height(x, z);
                    for (int k = 0;
                            k < 64
                                    && !is.at(new BlockPos(x, y - 1, z))
                                            .getFluidState()
                                            .isEmpty();
                            k++) y--;
                    for (int k = 1; k <= 3; k++)
                        is.blocks.put(new BlockPos(x, y - k, z), Blocks.SAND.defaultBlockState());
                }
        ores(is, is.gen, rnd);
        generate(
                is,
                rnd,
                f -> 1,
                GenerationStep.Decoration.LOCAL_MODIFICATIONS,
                GenerationStep.Decoration.VEGETAL_DECORATION,
                GenerationStep.Decoration.TOP_LAYER_MODIFICATION);
        // The creatures: the biome's own water mobs (any mod), picked by their spawn weight.
        List<MobSpawnSettings.SpawnerData> mobs = new ArrayList<>();
        var settings = is.biome.value().getMobSettings();
        for (var cat : new MobCategory[] {
            MobCategory.WATER_AMBIENT,
            MobCategory.WATER_CREATURE,
            MobCategory.UNDERGROUND_WATER_CREATURE,
            MobCategory.AXOLOTLS
        }) mobs.addAll(settings.getMobs(cat).unwrap());
        var pool = WeightedRandomList.create(mobs);
        for (int i = 0, tries = 0; i < 16 && tries < 80 && !mobs.isEmpty(); tries++) {
            var data = pool.getRandom(rnd).orElse(null);
            if (data == null) break;
            int x = x0 + 3 + rnd.nextInt(SLICE_W - 6), y = floor + 2 + rnd.nextInt(Math.max(1, sea - floor - 3));
            // A small school, as the game spawns them (its group size, at most 4), close together.
            int group = Math.max(
                    1, Math.min(4, data.minCount + rnd.nextInt(Math.max(1, data.maxCount - data.minCount + 1))));
            for (int g = 0; g < group && i < 16; g++) {
                int gx = x + (g == 0 ? 0 : rnd.nextInt(5) - 2), gy = y + (g == 0 ? 0 : rnd.nextInt(3) - 1);
                if (!is.at(new BlockPos(gx, gy, SLICE_Z + 1)).is(Blocks.WATER)) continue;
                creatures.add(new long[] {BuiltInRegistries.ENTITY_TYPE.getId(data.type), gx, gy, SLICE_Z + 1});
                i++;
            }
        }
        // Keep the three middle layers, without their water (the book paints the sea behind).
        Map<BlockPos, BlockState> out = new HashMap<>();
        is.blocks.forEach((p, st) -> {
            if (p.getZ() >= SLICE_Z
                    && p.getZ() <= SLICE_Z + 2
                    && !st.isAir()
                    && !(st.getBlock() instanceof LiquidBlock)) out.put(p, st);
        });
        // The frame's bottom is the sea floor's low level: the floor's top layer (sand, gravel...) shows with its
        // rises,
        // not the rock below. Taken low but not at the very deepest column, so one deep drop does not pull up the rock.
        List<Integer> tops = new ArrayList<>();
        for (int x = x0; x < x0 + SLICE_W; x++)
            for (int y = sea; y >= bottom; y--) {
                BlockState st = out.get(new BlockPos(x, y, SLICE_Z + 1));
                if (st != null && st.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) {
                    tops.add(y);
                    break;
                }
            }
        Collections.sort(tops);
        int base = tops.isEmpty() ? bottom : tops.get(tops.size() / 8);
        out.keySet().removeIf(p -> p.getY() < base);
        min[0] = Integer.MAX_VALUE;
        min[1] = Integer.MAX_VALUE;
        min[2] = Integer.MAX_VALUE;
        for (BlockPos p : out.keySet()) {
            min[0] = Math.min(min[0], p.getX());
            min[1] = Math.min(min[1], p.getY());
            min[2] = Math.min(min[2], p.getZ());
        }
        creatures.removeIf(c -> c[2] < base || c[1] < min[0]);
        return out;
    }

    /**
     * A real spot of the dimension whose ground height lies in [lo, hi] (the surface rules then see ordinary ground of
     * that kind: lowland, sea floor); {@code fallback} height at 0, 0 when none is found.
     */
    private static int[] spot(Island is, int lo, int hi, int fallback) {
        try {
            for (int i = 0; i < 49; i++) {
                int x = (i % 7 - 3) * 512, z = (i / 7 - 3) * 512;
                int h = is.gen.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, is.level, is.noise);
                if (h >= lo && h <= hi) return new int[] {x, z, h};
            }
        } catch (RuntimeException ignored) {
        }
        return new int[] {0, 0, fallback};
    }

    /** Runs the dimension's surface rules on every chunk the preview touches, forced to its biome (water included). */
    private static boolean surface(Island is) {
        try {
            Registry<Biome> reg = is.server.registryAccess().registryOrThrow(Registries.BIOME);
            long seed = is.biome.hashCode();
            WorldGenLevel fake = StructurePreview.fakeLevel(
                    is.server, is.level, new HashMap<>(), is.biome, p -> AIR, (x, z) -> is.top + 1);
            StructureManager structures = new StructureManager(
                    fake, new WorldOptions(seed, false, false), null); // never touches a real chunk
            Set<Long> chunks = new HashSet<>();
            for (BlockPos p : is.blocks.keySet()) chunks.add(ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4));
            for (long ck : chunks) {
                int cx = ChunkPos.getX(ck), cz = ChunkPos.getZ(ck);
                ProtoChunk c = new ProtoChunk(
                        new ChunkPos((is.ox >> 4) + cx, (is.oz >> 4) + cz), UpgradeData.EMPTY, is.level, reg, null);
                c.fillBiomesFromNoise((x, y, z, s) -> is.biome, is.noise.sampler());
                List<BlockPos> mine = new ArrayList<>();
                for (var e : is.blocks.entrySet()) {
                    BlockPos p = e.getKey();
                    if (p.getX() >> 4 == cx && p.getZ() >> 4 == cz) {
                        mine.add(p);
                        c.setBlockState(p.offset(is.ox, 0, is.oz), e.getValue(), false);
                    }
                }
                Heightmap.primeHeightmaps(
                        c, EnumSet.of(Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG));
                is.gen.buildSurface(
                        c,
                        new WorldGenerationContext(is.gen, is.level),
                        is.noise,
                        structures,
                        new BiomeManager((x, y, z) -> is.biome, seed),
                        reg,
                        Blender.empty());
                for (BlockPos p : mine) is.blocks.put(p, c.getBlockState(p.offset(is.ox, 0, is.oz)));
            }
            return true;
        } catch (RuntimeException | LinkageError e) {
            GuidingWind.LOGGER.debug("Biome preview: surface rules failed", e);
            return false;
        }
    }

    /**
     * The biome's own generation steps, as the game runs them: every feature with its own placement rules (count,
     * rarity, height, surface, biome) on each chunk the preview covers, {@code rounds} times. Trees, flowers, grass,
     * cave vines, kelp... all at their real density, for any biome of any mod.
     */
    private static void generate(
            Island is, RandomSource rnd, ToIntFunction<PlacedFeature> rounds, GenerationStep.Decoration... steps) {
        var all = is.biome.value().getGenerationSettings().features();
        WorldGenLevel world = StructurePreview.fakeLevel(is.server, is.level, is.blocks, is.biome, is::at, is::height);
        Set<Long> chunks = new TreeSet<>();
        for (BlockPos p : is.blocks.keySet()) chunks.add(ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4));
        // Whole passes in the game's order, repeated: each kind (grass, then flowers...) gets its turn before any
        // repeats.
        for (int round = 0; round < 4; round++)
            for (GenerationStep.Decoration step : steps) {
                if (step.ordinal() >= all.size()) continue;
                for (Holder<PlacedFeature> h : all.get(step.ordinal())) {
                    if (round >= rounds.applyAsInt(h.value())) continue;
                    for (long ck : chunks) {
                        if (StructurePreview.late()) return;
                        try {
                            h.value()
                                    .placeWithBiomeCheck(
                                            world,
                                            is.gen,
                                            RandomSource.create(rnd.nextLong()),
                                            new BlockPos(ChunkPos.getX(ck) << 4, 0, ChunkPos.getZ(ck) << 4));
                        } catch (RuntimeException | LinkageError ignored) {
                        }
                    }
                }
            }
    }

    /** What each vegetation feature makes (tree, plants, ground), tried once on the island's land. */
    private static Map<PlacedFeature, Kind> kinds(Island is, RandomSource rnd) {
        Map<PlacedFeature, Kind> out = new HashMap<>();
        if (is.land.isEmpty()) return out;
        BlockPos at = nearest(is.land, 0, 0);
        var all = is.biome.value().getGenerationSettings().features();
        int veg = GenerationStep.Decoration.VEGETAL_DECORATION.ordinal();
        if (veg >= all.size()) return out;
        for (Holder<PlacedFeature> h : all.get(veg)) {
            if (StructurePreview.late()) break;
            Kind k = classify(trial(
                    is.server,
                    is.level,
                    is.gen,
                    is.biome,
                    is,
                    h.value().feature().value(),
                    at,
                    rnd.nextLong()));
            if (k != null) out.put(h.value(), k);
        }
        return out;
    }

    /**
     * Tufts of the biome's own flowers and plants on top of the real pass: their placement follows a world noise that may
     * leave the island's few chunks bare (no flowers in plains, no cactus in the desert), so each kind gets a few small
     * tufts anyway, in turn.
     */
    private static void tufts(Island is, RandomSource rnd, Map<PlacedFeature, Kind> kinds) {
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
    private static void ensureTrees(Island is, RandomSource rnd, Map<PlacedFeature, Kind> kinds) {
        List<PlacedFeature> trees = new ArrayList<>();
        kinds.forEach((f, k) -> {
            if (k == Kind.TREE) trees.add(f);
        });
        if (trees.isEmpty() || is.land.isEmpty()) return;
        for (BlockPos p : is.land) if (is.at(p).is(BlockTags.LOGS)) return; // the real pass already grew some
        int want = 1 + rnd.nextInt(2);
        for (int i = 0; i < 30 && want > 0; i++) {
            BlockPos at = is.land.get(rnd.nextInt(is.land.size()));
            if (Math.sqrt(at.getX() * at.getX() + at.getZ() * at.getZ()) > R * 0.62
                    || !is.at(at).isAir()) continue;
            Candidate c = new Candidate(
                    trees.get(rnd.nextInt(trees.size())).feature().value(), null, Kind.TREE, false, false);
            if (commit(is.gen, is, c, at, rnd.nextLong(), R, Integer.MAX_VALUE)) want--;
        }
    }

    // ------------------------------------------------------------------ helpers

    private static boolean is(Holder<Biome> b, TagKey<Biome> t) {
        return b.is(t);
    }

    private static String biomeName(Holder<Biome> b) {
        return b.unwrapKey().map(k -> k.location().getPath()).orElse("");
    }

    private static long col(int x, int z) {
        return (long) x << 32 | (z & 0xFFFFFFFFL);
    }

    private static int lowest(Island is, int x, int z) {
        for (int y = is.top - 30; y <= is.top + 5; y++)
            if (!is.at(new BlockPos(x, y, z)).isAir()) return y;
        return Integer.MAX_VALUE;
    }

    /** Fallback ground: sand when hot and dry, grass on dirt otherwise (cold biomes get their snow from their top layer). */
    private static void guessGround(Holder<Biome> biome, Island is, Map<Long, Integer> topAt, BlockState stone) {
        Biome b = biome.value();
        boolean dry = !b.hasPrecipitation() && b.getBaseTemperature() > 1.0f;
        BlockState top = dry ? Blocks.SAND.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
        BlockState under = dry ? Blocks.SANDSTONE.defaultBlockState() : Blocks.DIRT.defaultBlockState();
        if (!stone.is(Blocks.STONE)) return; // Nether, End, modded dimension: their own default block is their ground
        topAt.forEach((c, y) -> {
            int x = (int) (c >> 32), z = c.intValue();
            is.blocks.put(new BlockPos(x, y, z), top);
            for (int k = 1; k <= 3; k++) {
                BlockPos p = new BlockPos(x, y - k, z);
                if (is.blocks.containsKey(p)) is.blocks.put(p, under);
            }
        });
    }

    /**
     * Cave biomes: a bubble of rock (a little flattened), hollow inside with a flat floor, and a wide window cut in its
     * +Z side so the inside shows. Its floor and roof are kept for the cave's plants and rocks.
     */
    private static void bubble(Island is, SimplexNoise n, BlockState stone) {
        Set<BlockPos> hollow = is.hollow;
        for (int x = -13; x <= 13; x++)
            for (int y = -12; y <= 12; y++)
                for (int z = -13; z <= 13; z++) {
                    double d = Math.sqrt(x * x + y * y * 1.25 + z * z);
                    double outer = 10.5 + 1.3 * n.getValue(x * 0.2 + y * 0.1, z * 0.2 - y * 0.1);
                    if (d > outer) continue;
                    double inner = 7.6 + 0.9 * n.getValue(x * 0.25 + 30, z * 0.25 + y * 0.2);
                    BlockPos p = new BlockPos(x, is.top + y, z);
                    boolean window = z > 1
                            && y > -4
                            && (x * x) / 56.0 + (y - 1) * (y - 1) / 30.0 + 0.2 * n.getValue(x * 0.3 + 90, y * 0.3) < 1;
                    is.inside.add(p);
                    if (d < inner && y > -4) {
                        hollow.add(p);
                        continue;
                    }
                    if (window) continue;
                    is.blocks.put(p, stone);
                }
        for (BlockPos p : hollow) {
            if (!is.at(p.below()).isAir()) is.caveFloor.add(p);
            if (!is.at(p.above()).isAir()) is.caveRoof.add(p);
        }
    }

    /**
     * The rock patches and ores the biome really has at this height: each ore feature's own placement rules (count,
     * height range) give its spots; those inside the island get a small blob, as the game would (granite, andesite, dirt,
     * gravel, tuff, coal, iron, copper... and modded ores). Only where its targets allow (stone, deepslate...).
     */
    private static void ores(Island is, NoiseBasedChunkGenerator gen, RandomSource rnd) {
        var steps = is.biome.value().getGenerationSettings().features();
        int step = GenerationStep.Decoration.UNDERGROUND_ORES.ordinal();
        if (steps.size() <= step) return;
        WorldGenLevel lvl =
                StructurePreview.fakeLevel(is.server, is.level, new HashMap<>(), is.biome, is::at, is::height);
        int blobs = 0;
        for (Holder<PlacedFeature> h : steps.get(step)) {
            if (!(h.value().feature().value().config() instanceof OreConfiguration ore)) continue;
            var ctx = new PlacementContext(lvl, gen, Optional.of(h.value()));
            for (int round = 0;
                    round < 3;
                    round++) // three draws: the island's few visible faces still show the rock patches
            for (int cx = -1; cx <= 0; cx++)
                    for (int cz = -1; cz <= 0; cz++) {
                        if (StructurePreview.late() || blobs > 150) return;
                        try {
                            Stream<BlockPos> spots = Stream.of(new BlockPos(cx * 16, 0, cz * 16));
                            for (var m : h.value().placement()) {
                                var mm = m;
                                spots = spots.flatMap(p -> mm.getPositions(ctx, rnd, p));
                            }
                            for (BlockPos p : spots.toList())
                                if (is.blocks.containsKey(p) && blob(is, ore, p, rnd)) blobs++;
                        } catch (RuntimeException | LinkageError ignored) {
                        }
                    }
        }
    }

    /** One blob of an ore feature around {@code at}, about its size, on the blocks its targets accept. */
    private static boolean blob(Island is, OreConfiguration ore, BlockPos at, RandomSource rnd) {
        double r = Mth.clamp(Math.cbrt(ore.size) * 0.62, 0.7, 3.2);
        int k = (int) Math.ceil(r);
        boolean any = false;
        for (int x = -k; x <= k; x++)
            for (int y = -k; y <= k; y++)
                for (int z = -k; z <= k; z++) {
                    if (x * x + y * y + z * z > r * r * (0.75 + 0.5 * rnd.nextFloat())) continue;
                    BlockPos p = at.offset(x, y, z);
                    BlockState st = is.blocks.get(p);
                    if (st == null || st.isAir()) continue;
                    if (ore.discardChanceOnAirExposure > 0 && rnd.nextFloat() < ore.discardChanceOnAirExposure) {
                        boolean open = false;
                        for (var d : Direction.values())
                            if (is.at(p.relative(d)).isAir()) {
                                open = true;
                                break;
                            }
                        if (open) continue;
                    }
                    for (var target : ore.targetStates)
                        if (target.target.test(st, rnd)) {
                            is.blocks.put(p, target.state);
                            any = true;
                            break;
                        }
                }
        return any;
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
            Island is,
            ConfiguredFeature<?, ?> f,
            BlockPos at,
            long seed) {
        Map<BlockPos, BlockState> set = new HashMap<>();
        WorldGenLevel sandbox = StructurePreview.fakeLevel(
                server, level, set, biome, p -> set.containsKey(p) ? set.get(p) : is.at(p), is::height);
        try {
            if (!f.place(sandbox, gen, RandomSource.create(seed), at)) return Map.of();
        } catch (RuntimeException | LinkageError e) {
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
        for (var e : placed.entrySet()) {
            BlockPos p = e.getKey();
            BlockState st = e.getValue();
            minX = Math.min(minX, p.getX());
            maxX = Math.max(maxX, p.getX());
            minY = Math.min(minY, p.getY());
            maxY = Math.max(maxY, p.getY());
            minZ = Math.min(minZ, p.getZ());
            maxZ = Math.max(maxZ, p.getZ());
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
            ChunkGenerator gen, Island is, Candidate c, BlockPos at, long seed, int radius, int maxColumns) {
        Map<BlockPos, BlockState> set = new HashMap<>();
        WorldGenLevel sandbox = StructurePreview.fakeLevel(
                is.server, is.level, set, is.biome, p -> set.containsKey(p) ? set.get(p) : is.at(p), is::height);
        try {
            if (!c.feature().place(sandbox, gen, RandomSource.create(seed), at)) return false;
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
        set.entrySet().removeIf(e -> e.getValue().equals(is.at(e.getKey())));
        if (set.isEmpty()) return false;
        Map<Long, List<BlockPos>> columns = new LinkedHashMap<>();
        for (BlockPos p : set.keySet()) {
            if (Math.max(Math.abs(p.getX() - at.getX()), Math.abs(p.getZ() - at.getZ())) > radius) continue;
            if (Math.sqrt(p.getX() * p.getX() + p.getZ() * p.getZ()) > R + 2) return false; // hangs off the island
            if (is.taken.contains(col(p.getX(), p.getZ()))) {
                if (c.kind() == Kind.TREE) return false;
                continue;
            }
            columns.computeIfAbsent(col(p.getX(), p.getZ()), k -> new ArrayList<>())
                    .add(p);
        }
        if (columns.isEmpty()) return false;
        int kept = 0;
        for (var e : columns.entrySet()) {
            if (kept++ >= maxColumns) break;
            for (BlockPos p : e.getValue()) is.blocks.put(p, set.get(p));
            if (c.kind() != Kind.FLORA) is.taken.add(e.getKey());
        }
        return true;
    }

    /** At most one of the biome's structures, only if it is tiny (fits in 9 x 9 x 10), set into the island near its rim. */
    private static void smallStructure(
            MinecraftServer server, ServerLevel level, Holder<Biome> biome, Island is, RandomSource rnd) {
        if (is.land.isEmpty()) return;
        List<Structure> mine = new ArrayList<>();
        for (Structure s : server.registryAccess().registryOrThrow(Registries.STRUCTURE))
            if (s.biomes().contains(biome)) mine.add(s);
        Collections.shuffle(mine, new Random(rnd.nextLong()));
        long end = StructurePreview.deadline();
        int tries = 0;
        for (Structure s : mine) {
            if (tries++ >= 4 || System.nanoTime() > end) break;
            boolean cut = StructurePreview.cut();
            StructurePreview.deadline(Math.min(end, System.nanoTime() + 700_000_000L));
            Map<BlockPos, BlockState> b;
            try {
                b = StructurePreview.generateFull(server, s);
            } catch (RuntimeException | LinkageError e) {
                b = Map.of();
            }
            StructurePreview.deadline(end);
            StructurePreview.cut(cut); // too long to be tiny: left out, the island is whole without it
            if (b.size() < 8) continue;
            int minX = Integer.MAX_VALUE,
                    maxX = Integer.MIN_VALUE,
                    minY = Integer.MAX_VALUE,
                    maxY = Integer.MIN_VALUE,
                    minZ = Integer.MAX_VALUE,
                    maxZ = Integer.MIN_VALUE;
            for (BlockPos p : b.keySet()) {
                minX = Math.min(minX, p.getX());
                maxX = Math.max(maxX, p.getX());
                minY = Math.min(minY, p.getY());
                maxY = Math.max(maxY, p.getY());
                minZ = Math.min(minZ, p.getZ());
                maxZ = Math.max(maxZ, p.getZ());
            }
            if (maxX - minX > 8 || maxZ - minZ > 8 || maxY - minY > 9) continue;
            double a = rnd.nextDouble() * Math.PI * 2;
            int ox = (int) Math.round(Math.cos(a) * R * 0.45) - (maxX - minX) / 2,
                    oz = (int) Math.round(Math.sin(a) * R * 0.45) - (maxZ - minZ) / 2;
            int base = is.top - 1;
            boolean fits = true;
            for (int x = 0; x <= maxX - minX && fits; x++)
                for (int z = 0; z <= maxZ - minZ; z++)
                    if (is.at(new BlockPos(ox + x, base, oz + z)).isAir()) {
                        fits = false;
                        break;
                    }
            if (!fits) continue;
            for (var e : b.entrySet()) {
                BlockPos p = new BlockPos(
                        ox + e.getKey().getX() - minX,
                        base + e.getKey().getY() - minY,
                        oz + e.getKey().getZ() - minZ);
                is.blocks.put(p, e.getValue());
                is.taken.add(col(p.getX(), p.getZ()));
            }
            return;
        }
    }

    private BiomePreview() {}
}
