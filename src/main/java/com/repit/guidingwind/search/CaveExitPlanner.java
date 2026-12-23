package com.repit.guidingwind.search;

import com.repit.guidingwind.GuidingWind;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Predicts a way out of a cave from the WORLD SEED, without generating anything: the 1.18+ caves
 * come from the noise router's final density (< 0 = air or aquifer water), and the surface height
 * from {@code getBaseHeight}. A* on a coarse 4-block grid, from the player up to a cell above the
 * predicted surface. A "blurry" route: player tunnels, carvers (ravines), water and structures are
 * not in the density, so the client mixes it with its own search on real blocks.
 * <p>
 * Only for noise-based generators (vanilla, Terralith, Tectonic...). Anything else returns an empty
 * route and the client falls back to its local search.
 */
public final class CaveExitPlanner {
    private static final int STEP = 4, RADIUS = 128, MAX_NODES = 30000;
    private static final int[][] DIRS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    /** Above this many entries a cache is emptied before the next plan (about 1-2 MB at most). */
    private static final int CACHE_LIMIT = 65536;

    /**
     * Seed predictions never change for a given world, so they are kept between plans: the client
     * asks again every 48 blocks and buried structures ask for their entry route, mostly over the
     * same columns. One cache per level, used by one plan at a time; emptied when the server stops.
     */
    private static final class Cache {
        final Long2ByteOpenHashMap air = new Long2ByteOpenHashMap(); // 1 = air, 2 = solid
        final Long2IntOpenHashMap surface = new Long2IntOpenHashMap(); // column -> predicted surface y

        Cache() {
            surface.defaultReturnValue(Integer.MIN_VALUE);
        }
    }

    private static final Map<ServerLevel, Cache> CACHES = new HashMap<>();

    /** Server stopping: forget every world's predictions (the next world has another seed). */
    public static void clearCache() {
        synchronized (CACHES) {
            CACHES.clear();
        }
    }

    /** Runs on a background thread. Returns route waypoints (block positions), or an empty list. */
    public static List<BlockPos> plan(ServerLevel level, BlockPos from) {
        if (!(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator gen)) return List.of();
        Cache cache;
        synchronized (CACHES) {
            cache = CACHES.computeIfAbsent(level, l -> new Cache());
        }
        synchronized (cache) {
            if (cache.air.size() > CACHE_LIMIT) cache.air.clear();
            if (cache.surface.size() > CACHE_LIMIT) cache.surface.clear();
            return plan(level, from, gen, cache.air, cache.surface);
        }
    }

    private static List<BlockPos> plan(
            ServerLevel level,
            BlockPos from,
            NoiseBasedChunkGenerator gen,
            Long2ByteOpenHashMap air,
            Long2IntOpenHashMap surface) {
        RandomState rs = level.getChunkSource().randomState();
        DensityFunction density = rs.router().finalDensity();
        int minY = level.getMinBuildHeight() + STEP, maxY = level.getMaxBuildHeight() - STEP;
        Long2LongOpenHashMap parent = new Long2LongOpenHashMap();
        Long2IntOpenHashMap cost = new Long2IntOpenHashMap();
        cost.defaultReturnValue(Integer.MAX_VALUE);

        int sx = Math.floorDiv(from.getX(), STEP),
                sy = Math.floorDiv(from.getY(), STEP),
                sz = Math.floorDiv(from.getZ(), STEP);
        long start = BlockPos.asLong(sx, sy, sz);
        PriorityQueue<long[]> open = new PriorityQueue<>((a, b) -> Long.compare(a[1], b[1]));
        cost.put(start, 0);
        open.add(new long[] {start, 0});
        long goal = Long.MIN_VALUE;
        int visited = 0;
        try {
            while (!open.isEmpty() && visited++ < MAX_NODES) {
                long cell = open.poll()[0];
                int cx = BlockPos.getX(cell), cy = BlockPos.getY(cell), cz = BlockPos.getZ(cell);
                int surf = surface(gen, level, rs, surface, cx, cz);
                if (cy * STEP + 2 > surf) { // above the predicted ground: open sky
                    goal = cell;
                    break;
                }
                int g = cost.get(cell);
                for (int[] step : DIRS) {
                    int nx = cx + step[0], ny = cy + step[1], nz = cz + step[2];
                    if (Math.abs(nx - sx) * STEP > RADIUS
                            || Math.abs(nz - sz) * STEP > RADIUS
                            || ny * STEP < minY
                            || ny * STEP > maxY) continue;
                    long n = BlockPos.asLong(nx, ny, nz);
                    int ng = g + (isAir(density, air, n, nx, ny, nz) ? 1 : 10); // rock: possible but costly (dig)
                    if (ng >= cost.get(n)) continue;
                    cost.put(n, ng);
                    parent.put(n, cell);
                    int h = Math.max(0, surface(gen, level, rs, surface, nx, nz) - ny * STEP) / STEP;
                    open.add(new long[] {n, ng + h});
                }
            }
        } catch (Throwable t) {
            GuidingWind.LOGGER.warn("Cave exit prediction failed, falling back to local search", t);
            return List.of();
        }
        if (goal == Long.MIN_VALUE) return List.of();
        List<BlockPos> route = new ArrayList<>();
        for (long c = goal; ; c = parent.get(c)) {
            route.add(new BlockPos(
                    BlockPos.getX(c) * STEP + 2, BlockPos.getY(c) * STEP + 2, BlockPos.getZ(c) * STEP + 2));
            if (c == start || !parent.containsKey(c)) break;
        }
        Collections.reverse(route);
        return route;
    }

    /** Coarse cell is air if the density is negative at its centre or 2 blocks above (catches thin tunnels). */
    private static boolean isAir(
            DensityFunction density, Long2ByteOpenHashMap cache, long key, int cx, int cy, int cz) {
        byte cached = cache.get(key);
        if (cached == 0) {
            int x = cx * STEP + 2, y = cy * STEP + 1, z = cz * STEP + 2;
            boolean a = density.compute(new DensityFunction.SinglePointContext(x, y, z)) < 0
                    || density.compute(new DensityFunction.SinglePointContext(x, y + 2, z)) < 0;
            cached = (byte) (a ? 1 : 2);
            cache.put(key, cached);
        }
        return cached == 1;
    }

    private static int surface(
            NoiseBasedChunkGenerator gen,
            ServerLevel level,
            RandomState rs,
            Long2IntOpenHashMap cache,
            int cx,
            int cz) {
        long key = ChunkPos.asLong(cx, cz);
        int s = cache.get(key);
        if (s == Integer.MIN_VALUE) {
            s = gen.getBaseHeight(cx * STEP + 2, cz * STEP + 2, Heightmap.Types.WORLD_SURFACE_WG, level, rs);
            cache.put(key, s);
        }
        return s;
    }

    private CaveExitPlanner() {}
}
