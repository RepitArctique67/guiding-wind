package com.repit.guidingwind.value;

import com.repit.guidingwind.GuidingWind;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/** The ground of an island: what covers it, its stone, its ores, the hollow of a cave. */
final class IslandGround {
    static BlockState stone(BiomePreview.Island is) {
        return is.gen.generatorSettings().value().defaultBlock();
    }

    /** Runs the dimension's surface rules on every chunk the preview touches, forced to its biome (water included). */
    static boolean surface(BiomePreview.Island is) {
        try {
            Registry<Biome> reg = is.server.registryAccess().registryOrThrow(Registries.BIOME);
            long seed = is.biome.hashCode();
            WorldGenLevel fake = PreviewLevel.fakeLevel(
                    is.server, is.level, new HashMap<>(), is.biome, p -> BiomePreview.AIR, (x, z) -> is.top + 1);
            // never touches a real chunk
            StructureManager structures = new StructureManager(fake, new WorldOptions(seed, false, false), null);
            Set<Long> chunks = new HashSet<>();
            for (BlockPos p : is.blocks.keySet()) chunks.add(ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4));
            for (long ck : chunks) {
                int cx = ChunkPos.getX(ck), cz = ChunkPos.getZ(ck);
                ProtoChunk chunk = new ProtoChunk(
                        new ChunkPos((is.ox >> 4) + cx, (is.oz >> 4) + cz), UpgradeData.EMPTY, is.level, reg, null);
                chunk.fillBiomesFromNoise((x, y, z, s) -> is.biome, is.noise.sampler());
                List<BlockPos> mine = new ArrayList<>();
                for (var e : is.blocks.entrySet()) {
                    BlockPos pos = e.getKey();
                    if (pos.getX() >> 4 == cx && pos.getZ() >> 4 == cz) {
                        mine.add(pos);
                        chunk.setBlockState(pos.offset(is.ox, 0, is.oz), e.getValue(), false);
                    }
                }
                Heightmap.primeHeightmaps(
                        chunk, EnumSet.of(Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG));
                is.gen.buildSurface(
                        chunk,
                        new WorldGenerationContext(is.gen, is.level),
                        is.noise,
                        structures,
                        new BiomeManager((x, y, z) -> is.biome, seed),
                        reg,
                        Blender.empty());
                for (BlockPos p : mine) is.blocks.put(p, chunk.getBlockState(p.offset(is.ox, 0, is.oz)));
            }
            return true;
        } catch (RuntimeException | LinkageError e) {
            GuidingWind.LOGGER.debug("Biome preview: surface rules failed", e);
            return false;
        }
    }

    /** Fallback ground: sand when hot and dry, grass on dirt otherwise (cold biomes get their snow from their top layer). */
    static void guessGround(Holder<Biome> biome, BiomePreview.Island is, Map<Long, Integer> topAt, BlockState stone) {
        Biome value = biome.value();
        boolean dry = !value.hasPrecipitation() && value.getBaseTemperature() > 1.0f;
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
    static void bubble(BiomePreview.Island is, SimplexNoise noise, BlockState stone) {
        Set<BlockPos> hollow = is.hollow;
        for (int x = -13; x <= 13; x++)
            for (int y = -12; y <= 12; y++)
                for (int z = -13; z <= 13; z++) {
                    double distance = Math.sqrt(x * x + y * y * 1.25 + z * z);
                    double outer = 10.5 + 1.3 * noise.getValue(x * 0.2 + y * 0.1, z * 0.2 - y * 0.1);
                    if (distance > outer) continue;
                    double inner = 7.6 + 0.9 * noise.getValue(x * 0.25 + 30, z * 0.25 + y * 0.2);
                    BlockPos pos = new BlockPos(x, is.top + y, z);
                    boolean window = z > 1
                            && y > -4
                            && (x * x) / 56.0 + (y - 1) * (y - 1) / 30.0 + 0.2 * noise.getValue(x * 0.3 + 90, y * 0.3)
                                    < 1;
                    is.inside.add(pos);
                    if (distance < inner && y > -4) {
                        hollow.add(pos);
                        continue;
                    }
                    if (window) continue;
                    is.blocks.put(pos, stone);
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
    static void ores(BiomePreview.Island is, NoiseBasedChunkGenerator gen, RandomSource rnd) {
        var steps = is.biome.value().getGenerationSettings().features();
        int step = GenerationStep.Decoration.UNDERGROUND_ORES.ordinal();
        if (steps.size() <= step) return;
        WorldGenLevel lvl = PreviewLevel.fakeLevel(is.server, is.level, new HashMap<>(), is.biome, is::at, is::height);
        int blobs = 0;
        for (Holder<PlacedFeature> feature : steps.get(step)) {
            if (!(feature.value().feature().value().config() instanceof OreConfiguration ore)) continue;
            var ctx = new PlacementContext(lvl, gen, Optional.of(feature.value()));
            for (int round = 0;
                    round < 3;
                    round++) // three draws: the island's few visible faces still show the rock patches
            for (int cx = -1; cx <= 0; cx++)
                    for (int cz = -1; cz <= 0; cz++) {
                        if (StructurePreview.late() || blobs > 150) return;
                        try {
                            Stream<BlockPos> spots = Stream.of(new BlockPos(cx * 16, 0, cz * 16));
                            for (var m : feature.value().placement()) {
                                var mm = m;
                                spots = spots.flatMap(p -> mm.getPositions(ctx, rnd, p));
                            }
                            for (BlockPos p : spots.toList())
                                if (is.blocks.containsKey(p) && blob(is, ore, p, rnd)) blobs++;
                        } catch (RuntimeException | LinkageError ignored) {
                            // an ore that needs a real world: left out of the preview
                        }
                    }
        }
    }

    /** One blob of an ore feature around {@code at}, about its size, on the blocks its targets accept. */
    private static boolean blob(BiomePreview.Island is, OreConfiguration ore, BlockPos at, RandomSource rnd) {
        double radius = Mth.clamp(Math.cbrt(ore.size) * 0.62, 0.7, 3.2);
        int k = (int) Math.ceil(radius);
        boolean any = false;
        for (int x = -k; x <= k; x++)
            for (int y = -k; y <= k; y++)
                for (int z = -k; z <= k; z++) {
                    if (x * x + y * y + z * z > radius * radius * (0.75 + 0.5 * rnd.nextFloat())) continue;
                    BlockPos pos = at.offset(x, y, z);
                    BlockState st = is.blocks.get(pos);
                    if (st == null || st.isAir()) continue;
                    if (ore.discardChanceOnAirExposure > 0 && rnd.nextFloat() < ore.discardChanceOnAirExposure) {
                        boolean open = false;
                        for (var direction : Direction.values())
                            if (is.at(pos.relative(direction)).isAir()) {
                                open = true;
                                break;
                            }
                        if (open) continue;
                    }
                    for (var target : ore.targetStates)
                        if (target.target.test(st, rnd)) {
                            is.blocks.put(pos, target.state);
                            any = true;
                            break;
                        }
                }
        return any;
    }

    private IslandGround() {}
}
