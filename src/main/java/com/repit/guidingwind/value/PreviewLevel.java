package com.repit.guidingwind.value;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.lang.reflect.InvocationHandler;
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
        RandomSource rnd = RandomSource.create(SEED);
        // One scratch chunk answers getChunk (pieces mark fences and stairs there for later shape updates: nothing to
        // do here).
        ProtoChunk scratch = new ProtoChunk(
                ChunkPos.ZERO,
                UpgradeData.EMPTY,
                real,
                server.registryAccess().registryOrThrow(Registries.BIOME),
                null);
        InvocationHandler h = (proxy, method, args) -> {
            if (StructurePreview.late()) throw new IllegalStateException("structure preview: out of time");
            switch (method.getName()) {
                case "setBlock": {
                    blocks.put(((BlockPos) args[0]).immutable(), (BlockState) args[1]);
                    return true;
                }
                case "getBlockState":
                    return ground.apply((BlockPos) args[0]);
                case "getFluidState":
                    return ground.apply((BlockPos) args[0]).getFluidState();
                case "removeBlock":
                case "destroyBlock": {
                    blocks.put(((BlockPos) args[0]).immutable(), Blocks.AIR.defaultBlockState());
                    return true;
                }
                case "isStateAtPosition":
                    return ((Predicate<BlockState>) args[1]).test(ground.apply((BlockPos) args[0]));
                case "isFluidAtPosition":
                    return ((Predicate<FluidState>) args[1])
                            .test(ground.apply((BlockPos) args[0]).getFluidState());
                case "getHeight":
                    if (args != null && args.length == 3)
                        return surface(ground, height, (Heightmap.Types) args[0], (Integer) args[1], (Integer) args[2]);
                    return real.getHeight();
                case "getHeightmapPos": {
                    BlockPos p = (BlockPos) args[1];
                    return new BlockPos(
                            p.getX(), surface(ground, height, (Heightmap.Types) args[0], p.getX(), p.getZ()), p.getZ());
                }
                case "getChunk": {
                    if (chunks == null) return scratch;
                    int cx, cz;
                    if (args[0] instanceof BlockPos bp) {
                        cx = bp.getX() >> 4;
                        cz = bp.getZ() >> 4;
                    } else {
                        cx = (Integer) args[0];
                        cz = (Integer) args[1];
                    }
                    return chunks.computeIfAbsent(
                            ChunkPos.asLong(cx, cz),
                            k -> new ProtoChunk(
                                    new ChunkPos(cx, cz),
                                    UpgradeData.EMPTY,
                                    real,
                                    server.registryAccess().registryOrThrow(Registries.BIOME),
                                    null));
                }
                case "getLevel":
                    return real; // read only in practice: the seed, the server, the registries
                case "getLevelData":
                    return real.getLevelData();
                case "getMinBuildHeight":
                    return real.getMinBuildHeight();
                case "getSeaLevel":
                    return real.getSeaLevel();
                case "getBrightness":
                    return args[0] == LightLayer.SKY ? 15 : 0; // no light engine: open sky, no torches
                case "getRawBrightness":
                    return 15;
                case "getRandom":
                    return rnd;
                case "getSeed":
                    return SEED;
                case "getBiome":
                case "getUncachedNoiseBiome":
                case "getNoiseBiome":
                    return biome;
                case "registryAccess":
                    return server.registryAccess();
                case "enabledFeatures":
                    return real.enabledFeatures();
                case "dimensionType":
                    return real.dimensionType();
                case "getServer":
                    return server;
                case "getWorldBorder":
                    return new WorldBorder();
                case "getBlockTicks":
                case "getFluidTicks":
                    return BlackholeTickAccess.emptyLevelList();
                case "isClientSide":
                    return false;
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "equals":
                    return proxy == args[0];
                case "toString":
                    return "GuidingWindPreviewLevel";
                default:
            }
            if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
            Class<?> type = method.getReturnType();
            if (type == boolean.class) return false;
            if (type == int.class) return 0;
            if (type == long.class) return 0L;
            if (type == float.class) return 0f;
            if (type == double.class) return 0d;
            if (type == short.class) return (short) 0;
            if (type == byte.class) return (byte) 0;
            if (type == char.class) return (char) 0;
            return null;
        };
        return (WorldGenLevel)
                Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, h);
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
