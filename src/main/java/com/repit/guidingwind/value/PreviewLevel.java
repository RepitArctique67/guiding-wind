package com.repit.guidingwind.value;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.Function;
import java.util.function.IntBinaryOperator;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.ticks.BlackholeTickAccess;

/** Worlds that only exist to draw a preview: a structure or a feature is built in them as if they were real. */
final class PreviewLevel {
    /**
     * The fake world over the real relief of that spot: below the world's own ground height (read on its noise, per
     * column, no chunk loaded) is its rock, then its sea up to sea level, then air. Structures that settle on the
     * ground or dig into it find their real ground.
     */
    static WorldGenLevel reliefLevel(
            MinecraftServer server,
            ServerLevel level,
            Map<BlockPos, BlockState> blocks,
            Holder<Biome> biome,
            Map<Long, ProtoChunk> chunks) {
        var gen = level.getChunkSource().getGenerator();
        var random = level.getChunkSource().randomState();
        int sea = gen.getSeaLevel();
        BlockState rock = gen instanceof NoiseBasedChunkGenerator ng
                ? ng.generatorSettings().value().defaultBlock()
                : Blocks.STONE.defaultBlockState();
        BlockState fluid = gen instanceof NoiseBasedChunkGenerator ng
                ? ng.generatorSettings().value().defaultFluid()
                : Blocks.WATER.defaultBlockState();
        Long2IntOpenHashMap floors = new Long2IntOpenHashMap();
        IntBinaryOperator floor = (x, z) -> {
            long k = (long) x << 32 | (z & 0xFFFFFFFFL);
            if (floors.containsKey(k)) return floors.get(k);
            int h;
            try {
                h = gen.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, random);
            } catch (RuntimeException e) {
                // a generator of another mod that cannot answer here: the usual height
                h = GROUND;
            }
            floors.put(k, h);
            return h;
        };
        Function<BlockPos, BlockState> ground = pos -> {
            BlockState state = blocks.get(pos);
            if (state != null) return state;
            int f = floor.applyAsInt(pos.getX(), pos.getZ());
            return pos.getY() < f ? rock : pos.getY() < sea ? fluid : Blocks.AIR.defaultBlockState();
        };
        return fakeLevel(server, level, blocks, biome, ground, (x, z) -> Math.max(floor.applyAsInt(x, z), sea), chunks);
    }

    static final long SEED = 0x6A1D1A6L;

    /** The fake world's flat ground: stone up to y 63, air above (the heightmaps answer 64), unless a piece set something there. */
    private static final int GROUND = 64;

    private static BlockState at(Map<BlockPos, BlockState> blocks, BlockPos p) {
        BlockState s = blocks.get(p);
        return s != null ? s : p.getY() < GROUND ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
    }

    /** A world that keeps the blocks set in a map and answers everything else with neutral values. */
    static WorldGenLevel fakeLevel(
            MinecraftServer server,
            ServerLevel real,
            Map<BlockPos, BlockState> blocks,
            Holder<Biome> biome,
            Map<Long, ProtoChunk> chunks) {
        return fakeLevel(server, real, blocks, biome, p -> at(blocks, p), (x, z) -> GROUND, chunks);
    }

    /** The same fake world on any ground: {@code ground} answers the blocks, {@code height} the heightmaps (first free y). */
    static WorldGenLevel fakeLevel(
            MinecraftServer server,
            ServerLevel real,
            Map<BlockPos, BlockState> blocks,
            Holder<Biome> biome,
            Function<BlockPos, BlockState> ground,
            IntBinaryOperator height) {
        return fakeLevel(server, real, blocks, biome, ground, height, null);
    }

    /**
     * {@code chunks}: when given, each chunk asked for is its own scratch chunk, kept there, so a piece that writes straight
     * into chunks (terrain shapes: plateaus, arches, lakes) can be read back afterwards ({@link #harvest}).
     */
    static WorldGenLevel fakeLevel(
            MinecraftServer server,
            ServerLevel real,
            Map<BlockPos, BlockState> blocks,
            Holder<Biome> biome,
            Function<BlockPos, BlockState> ground,
            IntBinaryOperator height,
            Map<Long, ProtoChunk> chunks) {
        return (WorldGenLevel) Proxy.newProxyInstance(
                WorldGenLevel.class.getClassLoader(),
                new Class<?>[] {WorldGenLevel.class},
                new FakeWorld(server, real, blocks, biome, ground, height, chunks));
    }

    /** Answers every call made to the fake world. */
    private static final class FakeWorld implements InvocationHandler {
        /** The question is not about this. Null is a real answer. */
        private static final Object UNANSWERED = new Object();

        private final MinecraftServer server;
        private final ServerLevel real;
        private final Map<BlockPos, BlockState> blocks;
        private final Holder<Biome> biome;
        private final Function<BlockPos, BlockState> ground;
        private final IntBinaryOperator height;
        private final Map<Long, ProtoChunk> chunks;
        private final RandomSource random = RandomSource.create(SEED);
        /**
         * One scratch chunk answers getChunk when {@code chunks} is null (pieces mark fences and stairs there for later
         * shape updates: nothing to do here).
         */
        private final ProtoChunk scratch;

        FakeWorld(
                MinecraftServer server,
                ServerLevel real,
                Map<BlockPos, BlockState> blocks,
                Holder<Biome> biome,
                Function<BlockPos, BlockState> ground,
                IntBinaryOperator height,
                Map<Long, ProtoChunk> chunks) {
            this.server = server;
            this.real = real;
            this.blocks = blocks;
            this.biome = biome;
            this.ground = ground;
            this.height = height;
            this.chunks = chunks;
            scratch = emptyChunk(ChunkPos.ZERO);
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (StructurePreview.late()) throw new IllegalStateException("structure preview: out of time");
            Object answer = blocks(method.getName(), args);
            if (answer == UNANSWERED) answer = world(method.getName(), args);
            if (answer == UNANSWERED) answer = itself(proxy, method.getName(), args);
            if (answer != UNANSWERED) return answer;
            if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
            return neutral(method.getReturnType());
        }

        /** Blocks set and read, heights, chunks. */
        private Object blocks(String question, Object[] args) {
            return switch (question) {
                case "setBlock" -> set((BlockPos) args[0], (BlockState) args[1]);
                case "removeBlock", "destroyBlock" -> set((BlockPos) args[0], Blocks.AIR.defaultBlockState());
                case "getBlockState" -> ground.apply((BlockPos) args[0]);
                case "getFluidState" -> ground.apply((BlockPos) args[0]).getFluidState();
                case "isStateAtPosition" -> ((Predicate<BlockState>) args[1]).test(ground.apply((BlockPos) args[0]));
                case "isFluidAtPosition" -> ((Predicate<FluidState>) args[1])
                        .test(ground.apply((BlockPos) args[0]).getFluidState());
                case "getHeight" -> args != null && args.length == 3
                        ? surface(ground, height, (Heightmap.Types) args[0], (Integer) args[1], (Integer) args[2])
                        : real.getHeight();
                case "getHeightmapPos" -> {
                    BlockPos p = (BlockPos) args[1];
                    yield p.atY(surface(ground, height, (Heightmap.Types) args[0], p.getX(), p.getZ()));
                }
                case "getChunk" -> chunk(args);
                default -> UNANSWERED;
            };
        }

        /** What does not depend on the blocks: light, seed, biome, registries... */
        private Object world(String question, Object[] args) {
            return switch (question) {
                case "getLevel" -> real; // read only in practice: the seed, the server, the registries
                case "getLevelData" -> real.getLevelData();
                case "getMinBuildHeight" -> real.getMinBuildHeight();
                case "getSeaLevel" -> real.getSeaLevel();
                case "getBrightness" -> args[0] == LightLayer.SKY ? 15 : 0; // no light engine: open sky, no torches
                case "getRawBrightness" -> 15;
                case "getRandom" -> random;
                case "getSeed" -> SEED;
                case "getBiome", "getUncachedNoiseBiome", "getNoiseBiome" -> biome;
                case "registryAccess" -> server.registryAccess();
                case "enabledFeatures" -> real.enabledFeatures();
                case "dimensionType" -> real.dimensionType();
                case "getServer" -> server;
                case "getWorldBorder" -> new WorldBorder();
                case "getBlockTicks", "getFluidTicks" -> BlackholeTickAccess.emptyLevelList();
                case "isClientSide" -> false;
                default -> UNANSWERED;
            };
        }

        private static Object itself(Object proxy, String question, Object[] args) {
            return switch (question) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> "GuidingWindPreviewLevel";
                default -> UNANSWERED;
            };
        }

        private boolean set(BlockPos pos, BlockState state) {
            blocks.put(pos.immutable(), state);
            return true;
        }

        /** Asked with a position in blocks, or with the two numbers of the chunk. */
        private ProtoChunk chunk(Object[] args) {
            if (chunks == null) return scratch;
            ChunkPos at = args[0] instanceof BlockPos pos
                    ? new ChunkPos(pos)
                    : new ChunkPos((Integer) args[0], (Integer) args[1]);
            return chunks.computeIfAbsent(at.toLong(), k -> emptyChunk(at));
        }

        private ProtoChunk emptyChunk(ChunkPos at) {
            return new ProtoChunk(
                    at, UpgradeData.EMPTY, real, server.registryAccess().registryOrThrow(Registries.BIOME), null);
        }

        /** Zero, false or nothing, for every question not listed above. */
        private static Object neutral(Class<?> type) {
            if (type == boolean.class) return false;
            if (type == int.class) return 0;
            if (type == long.class) return 0L;
            if (type == float.class) return 0f;
            if (type == double.class) return 0d;
            if (type == short.class) return (short) 0;
            if (type == byte.class) return (byte) 0;
            if (type == char.class) return (char) 0;
            return null;
        }
    }

    /** First free y of a column; the ocean-floor heightmaps look through water (kelp and seagrass grow on the floor). */
    private static int surface(
            Function<BlockPos, BlockState> ground, IntBinaryOperator height, Heightmap.Types type, int x, int z) {
        int y = height.applyAsInt(x, z);
        if (type == Heightmap.Types.OCEAN_FLOOR || type == Heightmap.Types.OCEAN_FLOOR_WG)
            for (int k = 0;
                    k < 64
                            && !ground.apply(new BlockPos(x, y - 1, z))
                                    .getFluidState()
                                    .isEmpty();
                    k++) y--;
        return y;
    }

    private PreviewLevel() {}
}
