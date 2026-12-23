package com.repit.guidingwind.value;

import com.repit.guidingwind.GuidingWind;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.ToIntFunction;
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
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.feature.CoralFeature;
import net.minecraft.world.level.levelgen.feature.KelpFeature;
import net.minecraft.world.level.levelgen.feature.SeaPickleFeature;
import net.minecraft.world.level.levelgen.feature.SeagrassFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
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

    static final int R = 11;
    private static final int MAX_VISIBLE = 6000;
    static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final TagKey<Biome> UNDERGROUND =
            TagKey.create(Registries.BIOME, ResourceLocation.parse("c:is_underground"));
    private static final TagKey<Biome> CAVE = TagKey.create(Registries.BIOME, ResourceLocation.parse("c:is_cave"));
    private static final TagKey<Biome> AQUATIC =
            TagKey.create(Registries.BIOME, ResourceLocation.parse("c:is_aquatic"));
    /** The sea slice: x from SLICE_X, z from 0 to 15 generated, the 3 layers around z 7 kept. */
    private static final int SLICE_W = 64, SLICE_X = -SLICE_W / 2, SLICE_Z = 6;

    /** The preview's blocks, and what the generation reads. */
    static final class Island {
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
        return blocks.isEmpty() ? List.of() : Voxels.pack(blocks, MAX_VISIBLE, true);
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
    private static boolean isWater(Holder<Biome> biome) {
        if (is(biome, BiomeTags.IS_OCEAN) || is(biome, BiomeTags.IS_RIVER) || is(biome, AQUATIC)) return true;
        var mobs = biome.value().getMobSettings();
        boolean water = !mobs.getMobs(MobCategory.WATER_CREATURE).isEmpty()
                || !mobs.getMobs(MobCategory.WATER_AMBIENT).isEmpty();
        if (!water
                || !mobs.getMobs(MobCategory.CREATURE).isEmpty()
                || is(biome, BiomeTags.IS_NETHER)
                || is(biome, BiomeTags.IS_END)) return false;
        // And it really is under water: it grows water plants (seagrass, kelp, coral, sea pickles), not only fish in a
        // marsh.
        var steps = biome.value().getGenerationSettings().features();
        for (var set : steps)
            for (var feature : set) {
                var f = feature.value().feature().value().feature();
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

    // ------------------------------------------------------------------ the three shapes

    /** Land biomes: a floating half-sphere island. */
    private static Map<BlockPos, BlockState> island(Island is, RandomSource rnd) {
        BlockState stone = IslandGround.stone(is);
        int sea = is.gen.getSeaLevel();
        int[] spot = is.level.dimensionType().hasCeiling()
                ? new int[] {0, 0, sea + 8}
                : spot(is, sea + 3, sea + 14, sea + 4);
        is.ox = spot[0];
        is.oz = spot[1];
        is.top = spot[2];
        Map<Long, Integer> topAt = halfSphere(is, new SimplexNoise(rnd), stone);
        spikes(is, rnd, stone);
        if (!IslandGround.surface(is)) IslandGround.guessGround(is.biome, is, topAt, stone);
        IslandGround.ores(is, is.gen, rnd);
        topAt.forEach((c, y) -> {
            BlockPos above = new BlockPos((int) (c >> 32), y + 1, c.intValue());
            if (is.at(above).isAir() && !is.at(above.below()).isAir()) is.land.add(above);
        });
        smallStructure(is.server, is.level, is.biome, is, rnd);
        grow(is, rnd);
        is.blocks.values().removeIf(BlockState::isAir);
        return is.blocks;
    }

    /** The bare rock of the island, its rim broken; gives the height of the ground of each column. */
    private static Map<Long, Integer> halfSphere(Island is, SimplexNoise noise, BlockState stone) {
        Map<Long, Integer> topAt = new HashMap<>();
        for (int x = -R - 3; x <= R + 3; x++)
            for (int z = -R - 3; z <= R + 3; z++) {
                double angle = Math.atan2(z, x), distance = Math.sqrt(x * x + z * z);
                double rim = R * (1 + 0.16 * noise.getValue(Math.cos(angle) * 1.3, Math.sin(angle) * 1.3));
                if (distance > rim) continue;
                double edge = distance / rim;
                int top = is.top + (int) Math.round(noise.getValue(x * 0.09, z * 0.09) * 1.3);
                // broken rim
                if (edge > 0.82 && noise.getValue(x * 0.4 + 50, z * 0.4) < -0.15) top -= 1 + (edge > 0.93 ? 1 : 0);
                double depth = (R * 0.85)
                                * Math.sqrt(Math.max(0, 1 - edge * edge))
                                * (0.8 + 0.3 * noise.getValue(x * 0.12 + 9, z * 0.12))
                        + 1;
                for (int y = is.top - (int) Math.round(depth); y <= top; y++)
                    is.blocks.put(new BlockPos(x, y, z), stone);
                topAt.put(col(x, z), top);
            }
        return topAt;
    }

    /** Rock spikes hanging under the island. */
    private static void spikes(Island is, RandomSource rnd, BlockState stone) {
        for (int i = 0; i < 6; i++) {
            int x = rnd.nextInt(R) - R / 2, z = rnd.nextInt(R) - R / 2;
            int y = lowest(is, x, z);
            if (y == Integer.MAX_VALUE) continue;
            int len = 2 + rnd.nextInt(5);
            for (int k = 1; k <= len; k++) {
                is.blocks.put(new BlockPos(x, y - k, z), stone);
                if (k <= len / 2) is.blocks.put(new BlockPos(x + (k % 2), y - k, z + ((k + 1) % 2)), stone);
            }
        }
    }

    /** What the biome puts on its ground: rocks, trees, plants, then its top layer (snow, ice). */
    private static void grow(Island is, RandomSource rnd) {
        Map<PlacedFeature, IslandPlants.Kind> kinds = IslandPlants.kinds(is, rnd);
        Set<BlockPos> ground = new HashSet<>(is.blocks.keySet());
        // The biome's own generation, at its real density (trees and plants twice, plus tufts of flowers below: a small
        // island
        // must still look like the biome), then its top layer (snow, ice).
        generate(
                is,
                rnd,
                f -> switch (kinds.getOrDefault(f, IslandPlants.Kind.DECO)) {
                    case TREE -> 2;
                    case FLORA -> 2;
                    default -> 1;
                },
                GenerationStep.Decoration.LOCAL_MODIFICATIONS,
                GenerationStep.Decoration.SURFACE_STRUCTURES,
                GenerationStep.Decoration.VEGETAL_DECORATION);
        IslandPlants.ensureTrees(is, rnd, kinds);
        IslandPlants.tufts(is, rnd, kinds);
        generate(is, rnd, f -> 1, GenerationStep.Decoration.TOP_LAYER_MODIFICATION);
        // Nothing grows off the island: a feature placed on an empty column (a swamp tree on the "sea floor" far below,
        // a patch beside the rim) is dropped; trees on the island may still lean a little over its edge.
        is.blocks
                .keySet()
                .removeIf(p -> !ground.contains(p)
                        && (p.getY() < is.top - 3 || p.getX() * p.getX() + p.getZ() * p.getZ() > (R + 5) * (R + 5)));
    }

    /** Cave biomes: a bubble of rock deep down, a wide window in its side, its own cave life inside (four times over). */
    private static Map<BlockPos, BlockState> cave(Island is, RandomSource rnd) {
        int[] spot = spot(is, is.gen.getSeaLevel() + 3, is.gen.getSeaLevel() + 14, is.gen.getSeaLevel() + 4);
        is.ox = spot[0];
        is.oz = spot[1];
        is.top = is.level.dimensionType().hasCeiling()
                ? is.gen.getSeaLevel() + 8
                : Math.max(is.level.getMinBuildHeight() + 24, 4); // stone fading into the deep rock
        IslandGround.bubble(is, new SimplexNoise(rnd), IslandGround.stone(is));
        IslandGround.surface(is);
        IslandGround.ores(is, is.gen, rnd);
        Map<BlockPos, BlockState> rock = new HashMap<>(is.blocks);
        generate(
                is,
                rnd,
                f -> 4,
                GenerationStep.Decoration.LOCAL_MODIFICATIONS,
                GenerationStep.Decoration.UNDERGROUND_DECORATION,
                GenerationStep.Decoration.VEGETAL_DECORATION);
        // vines found the bubble's underside too: only its inside counts
        is.blocks.keySet().removeIf(p -> !is.inside.contains(p));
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
        seaFloor(is, new SimplexNoise(rnd), floor, bottom);
        if (!IslandGround.surface(is)) sandyFloor(is); // no surface rules
        IslandGround.ores(is, is.gen, rnd);
        generate(
                is,
                rnd,
                f -> 1,
                GenerationStep.Decoration.LOCAL_MODIFICATIONS,
                GenerationStep.Decoration.VEGETAL_DECORATION,
                GenerationStep.Decoration.TOP_LAYER_MODIFICATION);
        swimmers(is, rnd, floor, creatures);
        Map<BlockPos, BlockState> out = middleLayers(is);
        int base = floorLevel(out, bottom, sea);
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

    /** Rock up to a wavy floor, water above it up to the sea level. */
    private static void seaFloor(Island is, SimplexNoise noise, int floor, int bottom) {
        BlockState stone = IslandGround.stone(is), water = Blocks.WATER.defaultBlockState();
        for (int x = SLICE_X; x < SLICE_X + SLICE_W; x++)
            for (int z = 0; z < 16; z++) {
                int f = floor
                        + (int) Math.round(
                                noise.getValue(x * 0.07, z * 0.07) * 2.5 + noise.getValue(x * 0.25, z * 0.25) * 0.8);
                for (int y = bottom; y <= is.top; y++) is.blocks.put(new BlockPos(x, y, z), y <= f ? stone : water);
            }
    }

    private static void sandyFloor(Island is) {
        for (int x = SLICE_X; x < SLICE_X + SLICE_W; x++)
            for (int z = 0; z < 16; z++) {
                int y = is.height(x, z);
                for (int k = 0; k < 64 && isFluid(is, x, y - 1, z); k++) y--;
                for (int k = 1; k <= 3; k++) is.blocks.put(new BlockPos(x, y - k, z), Blocks.SAND.defaultBlockState());
            }
    }

    private static boolean isFluid(Island is, int x, int y, int z) {
        return !is.at(new BlockPos(x, y, z)).getFluidState().isEmpty();
    }

    /** The biome's own water mobs (any mod), picked by their spawn weight, 16 at most. Each: type id, x, y, z. */
    private static void swimmers(Island is, RandomSource rnd, int floor, List<long[]> creatures) {
        List<MobSpawnSettings.SpawnerData> mobs = new ArrayList<>();
        var settings = is.biome.value().getMobSettings();
        for (var category : new MobCategory[] {
            MobCategory.WATER_AMBIENT,
            MobCategory.WATER_CREATURE,
            MobCategory.UNDERGROUND_WATER_CREATURE,
            MobCategory.AXOLOTLS
        }) mobs.addAll(settings.getMobs(category).unwrap());
        var pool = WeightedRandomList.create(mobs);
        for (int i = 0, tries = 0; i < 16 && tries < 80 && !mobs.isEmpty(); tries++) {
            var data = pool.getRandom(rnd).orElse(null);
            if (data == null) break;
            int x = SLICE_X + 3 + rnd.nextInt(SLICE_W - 6);
            int y = floor + 2 + rnd.nextInt(Math.max(1, is.top - floor - 3));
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
    }

    /** The three layers that are drawn, without their water (the book paints the sea behind). */
    private static Map<BlockPos, BlockState> middleLayers(Island is) {
        Map<BlockPos, BlockState> out = new HashMap<>();
        is.blocks.forEach((pos, st) -> {
            if (pos.getZ() >= SLICE_Z
                    && pos.getZ() <= SLICE_Z + 2
                    && !st.isAir()
                    && !(st.getBlock() instanceof LiquidBlock)) out.put(pos, st);
        });
        return out;
    }

    /**
     * The bottom of the frame, the sea floor's low level: the floor's top layer (sand, gravel...) shows with its rises, not
     * the rock below. Taken low but not at the very deepest column, so one deep drop does not pull up the rock.
     */
    private static int floorLevel(Map<BlockPos, BlockState> layers, int bottom, int sea) {
        List<Integer> tops = new ArrayList<>();
        for (int x = SLICE_X; x < SLICE_X + SLICE_W; x++)
            for (int y = sea; y >= bottom; y--) {
                BlockState st = layers.get(new BlockPos(x, y, SLICE_Z + 1));
                if (st != null && st.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) {
                    tops.add(y);
                    break;
                }
            }
        Collections.sort(tops);
        return tops.isEmpty() ? bottom : tops.get(tops.size() / 8);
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
            // a generator of another mod that cannot answer here: the usual height
        }
        return new int[] {0, 0, fallback};
    }

    /**
     * The biome's own generation steps, as the game runs them: every feature with its own placement rules (count,
     * rarity, height, surface, biome) on each chunk the preview covers, {@code rounds} times. Trees, flowers, grass,
     * cave vines, kelp... all at their real density, for any biome of any mod.
     */
    private static void generate(
            Island is, RandomSource rnd, ToIntFunction<PlacedFeature> rounds, GenerationStep.Decoration... steps) {
        var all = is.biome.value().getGenerationSettings().features();
        WorldGenLevel world = PreviewLevel.fakeLevel(is.server, is.level, is.blocks, is.biome, is::at, is::height);
        Set<Long> chunks = new TreeSet<>();
        for (BlockPos p : is.blocks.keySet()) chunks.add(ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4));
        // Whole passes in the game's order, repeated: each kind (grass, then flowers...) gets its turn before any
        // repeats.
        for (int round = 0; round < 4; round++)
            for (GenerationStep.Decoration step : steps) {
                if (step.ordinal() >= all.size()) continue;
                for (Holder<PlacedFeature> feature : all.get(step.ordinal())) {
                    if (round >= rounds.applyAsInt(feature.value())) continue;
                    for (long ck : chunks) {
                        if (StructurePreview.late()) return;
                        try {
                            feature.value()
                                    .placeWithBiomeCheck(
                                            world,
                                            is.gen,
                                            RandomSource.create(rnd.nextLong()),
                                            new BlockPos(ChunkPos.getX(ck) << 4, 0, ChunkPos.getZ(ck) << 4));
                        } catch (RuntimeException | LinkageError ignored) {
                            // a plant or a rock that needs a real world: left out of the preview
                        }
                    }
                }
            }
    }

    // ------------------------------------------------------------------ helpers

    private static boolean is(Holder<Biome> b, TagKey<Biome> t) {
        return b.is(t);
    }

    private static String biomeName(Holder<Biome> b) {
        return b.unwrapKey().map(k -> k.location().getPath()).orElse("");
    }

    static long col(int x, int z) {
        return (long) x << 32 | (z & 0xFFFFFFFFL);
    }

    private static int lowest(Island is, int x, int z) {
        for (int y = is.top - 30; y <= is.top + 5; y++)
            if (!is.at(new BlockPos(x, y, z)).isAir()) return y;
        return Integer.MAX_VALUE;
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
        for (Structure structure : mine) {
            if (tries++ >= 4 || System.nanoTime() > end) break;
            boolean cut = StructurePreview.cut();
            StructurePreview.deadline(Math.min(end, System.nanoTime() + 700_000_000L));
            Map<BlockPos, BlockState> blocks;
            try {
                blocks = StructurePreview.generateFull(server, structure);
            } catch (RuntimeException | LinkageError e) {
                // left out of the preview
                blocks = Map.of();
            }
            StructurePreview.deadline(end);
            StructurePreview.cut(cut); // too long to be tiny: left out, the island is whole without it
            if (blocks.size() < 8) continue;
            int minX = Integer.MAX_VALUE,
                    maxX = Integer.MIN_VALUE,
                    minY = Integer.MAX_VALUE,
                    maxY = Integer.MIN_VALUE,
                    minZ = Integer.MAX_VALUE,
                    maxZ = Integer.MIN_VALUE;
            for (BlockPos pos : blocks.keySet()) {
                minX = Math.min(minX, pos.getX());
                maxX = Math.max(maxX, pos.getX());
                minY = Math.min(minY, pos.getY());
                maxY = Math.max(maxY, pos.getY());
                minZ = Math.min(minZ, pos.getZ());
                maxZ = Math.max(maxZ, pos.getZ());
            }
            if (maxX - minX > 8 || maxZ - minZ > 8 || maxY - minY > 9) continue;
            double angle = rnd.nextDouble() * Math.PI * 2;
            int ox = (int) Math.round(Math.cos(angle) * R * 0.45) - (maxX - minX) / 2,
                    oz = (int) Math.round(Math.sin(angle) * R * 0.45) - (maxZ - minZ) / 2;
            int base = is.top - 1;
            boolean fits = true;
            for (int x = 0; x <= maxX - minX && fits; x++)
                for (int z = 0; z <= maxZ - minZ; z++)
                    if (is.at(new BlockPos(ox + x, base, oz + z)).isAir()) {
                        fits = false;
                        break;
                    }
            if (!fits) continue;
            for (var e : blocks.entrySet()) {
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
