package com.repit.guidingwind.search;

import com.repit.guidingwind.GuidingWind;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Finds a way between a point underground and the open sky, in the real blocks of the loaded chunks, on a
 * coarse 4-block grid (A*). Dry caves cost little, water more, rock most: a way through rock is given only
 * when no opening is near.
 */
public final class CaveExitPlanner {
    private static final int STEP = 4, RADIUS = 128, MAX_NODES = 120000;
    /** What one cell costs to cross; and what it costs to come out in water, or to begin there. */
    private static final int DRY_COST = 1, WATER_COST = 5, ROCK_COST = 12, WATER_OPENING = 30;

    private static final byte DRY = 1, ROCK = 2, WATER = 3;

    private static final int[][] DIRS = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    /** The loaded chunks a plan from here may cross. On the server thread; the plan then reads them from its own. */
    public static Long2ObjectOpenHashMap<LevelChunk> loaded(ServerLevel level, BlockPos from) {
        var chunks = new Long2ObjectOpenHashMap<LevelChunk>();
        int r = RADIUS / 16 + 1, cx = from.getX() >> 4, cz = from.getZ() >> 4;
        for (int x = cx - r; x <= cx + r; x++)
            for (int z = cz - r; z <= cz + r; z++) {
                LevelChunk c = level.getChunkSource().getChunkNow(x, z);
                if (c != null) chunks.put(ChunkPos.asLong(x, z), c);
            }
        return chunks;
    }

    /** Runs on a background thread. Waypoints from here up to the open sky (empty: none). */
    public static List<BlockPos> plan(ServerLevel level, BlockPos from, Long2ObjectOpenHashMap<LevelChunk> chunks) {
        try {
            return new Plan(level, chunks).run(from);
        } catch (Throwable t) {
            GuidingWind.LOGGER.warn("Cave route failed, falling back to local search", t);
            return List.of();
        }
    }

    /** One search. */
    private static final class Plan {
        final int minY, maxY;
        final Long2ObjectOpenHashMap<LevelChunk> chunks;
        final Long2ByteOpenHashMap kinds = new Long2ByteOpenHashMap();
        final Long2IntOpenHashMap tops = new Long2IntOpenHashMap();
        final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

        Plan(ServerLevel level, Long2ObjectOpenHashMap<LevelChunk> chunks) {
            this.chunks = chunks;
            minY = level.getMinBuildHeight() + STEP;
            maxY = level.getMaxBuildHeight() - STEP;
            tops.defaultReturnValue(Integer.MIN_VALUE);
        }

        List<BlockPos> run(BlockPos from) {
            var parent = new Long2LongOpenHashMap();
            var cost = new Long2IntOpenHashMap();
            cost.defaultReturnValue(Integer.MAX_VALUE);
            var done = new LongOpenHashSet();
            int sx = Math.floorDiv(from.getX(), STEP),
                    sy = Math.floorDiv(from.getY(), STEP),
                    sz = Math.floorDiv(from.getZ(), STEP);
            if (chunk(sx, sz) == null) return List.of();
            long start = BlockPos.asLong(sx, sy, sz);
            var open = new PriorityQueue<long[]>((a, b) -> Long.compare(a[1], b[1]));
            cost.put(start, 0);
            open.add(new long[] {start, 0});
            while (!open.isEmpty() && done.size() < MAX_NODES) {
                long cell = open.poll()[0];
                if (!done.add(cell)) continue; // reached before at a lower cost
                int cx = BlockPos.getX(cell), cy = BlockPos.getY(cell), cz = BlockPos.getZ(cell);
                if (inSky(cx, cy, cz)) return way(cell, start, parent);
                int g = cost.get(cell);
                for (int[] step : DIRS) {
                    int nx = cx + step[0], ny = cy + step[1], nz = cz + step[2];
                    if (Math.abs(nx - sx) * STEP > RADIUS
                            || Math.abs(nz - sz) * STEP > RADIUS
                            || ny * STEP < minY
                            || ny * STEP > maxY) continue;
                    if (chunk(nx, nz) == null) continue;
                    long n = BlockPos.asLong(nx, ny, nz);
                    int ng = g + (inSky(nx, ny, nz) ? opening(nx, nz) : crossing(n, nx, ny, nz));
                    if (ng >= cost.get(n)) continue;
                    cost.put(n, ng);
                    parent.put(n, cell);
                    open.add(new long[] {n, ng + Math.max(0, top(nx, nz) - ny * STEP) / STEP});
                }
            }
            return straightUp(sx, sy, sz);
        }

        /** Nothing found within the limits: through the rock, right above. */
        List<BlockPos> straightUp(int cx, int cy, int cz) {
            var parent = new Long2LongOpenHashMap();
            int y = cy;
            for (; !inSky(cx, y, cz) && y * STEP < maxY; y++)
                parent.put(BlockPos.asLong(cx, y + 1, cz), BlockPos.asLong(cx, y, cz));
            return way(BlockPos.asLong(cx, y, cz), BlockPos.asLong(cx, cy, cz), parent);
        }

        List<BlockPos> way(long goal, long start, Long2LongOpenHashMap parent) {
            List<BlockPos> route = new ArrayList<>();
            for (long c = goal; ; c = parent.get(c)) {
                int x = BlockPos.getX(c), z = BlockPos.getZ(c);
                route.add(new BlockPos(x * STEP + 2, BlockPos.getY(c) * STEP + 2, z * STEP + 2));
                if (c == start || !parent.containsKey(c)) break;
            }
            Collections.reverse(route);
            return route;
        }

        LevelChunk chunk(int cx, int cz) {
            return chunks.get(ChunkPos.asLong(cx >> 2, cz >> 2)); // 4 cells to a chunk
        }

        boolean inSky(int cx, int cy, int cz) {
            return cy * STEP + 2 > top(cx, cz);
        }

        /** Out in the open: on land, or on water. */
        int opening(int cx, int cz) {
            boolean wet = !chunk(cx, cz)
                    .getFluidState(at.set(cx * STEP + 2, top(cx, cz) - 1, cz * STEP + 2))
                    .isEmpty();
            return wet ? WATER_OPENING : DRY_COST;
        }

        int crossing(long key, int cx, int cy, int cz) {
            byte kind = kinds.get(key);
            if (kind == 0) {
                kind = kind(chunk(cx, cz), cx, cy, cz);
                kinds.put(key, kind);
            }
            return kind == DRY ? DRY_COST : kind == WATER ? WATER_COST : ROCK_COST;
        }

        /** Five columns of the cell: open when a player fits (two blocks high) in at least two of them. */
        byte kind(LevelChunk chunk, int cx, int cy, int cz) {
            int dry = 0, wet = 0;
            for (int i = 0; i < 5; i++) {
                int x = cx * STEP + (i == 4 ? 2 : (i & 1) * 2 + 1), z = cz * STEP + (i == 4 ? 2 : (i >> 1) * 2 + 1);
                int air = 0, free = 0, bestAir = 0, bestFree = 0;
                for (int y = cy * STEP; y < cy * STEP + STEP; y++) {
                    BlockState s = chunk.getBlockState(at.set(x, y, z));
                    boolean body = s.isAir() || s.getCollisionShape(chunk, at).isEmpty();
                    boolean noFluid = s.getFluidState().isEmpty();
                    air = body && noFluid ? air + 1 : 0;
                    free = body && (noFluid || s.getFluidState().is(FluidTags.WATER)) ? free + 1 : 0;
                    bestAir = Math.max(bestAir, air);
                    bestFree = Math.max(bestFree, free);
                }
                if (bestAir >= 2) dry++;
                else if (bestFree >= 2) wet++;
            }
            return dry >= 2 ? DRY : dry + wet >= 2 ? WATER : ROCK;
        }

        /** The first block above the ground or the water here. */
        int top(int cx, int cz) {
            long key = ChunkPos.asLong(cx, cz);
            int top = tops.get(key);
            if (top != Integer.MIN_VALUE) return top;
            int x = cx * STEP + 2, z = cz * STEP + 2;
            top = chunk(cx, cz).getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
            tops.put(key, top);
            return top;
        }
    }

    private CaveExitPlanner() {}
}
