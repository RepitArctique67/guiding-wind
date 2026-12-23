package com.repit.guidingwind.search;

import com.repit.guidingwind.GuidingWind;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.jetbrains.annotations.Nullable;

/**
 * Finds the nearest structure among a set (one structure or a whole tag), like vanilla /locate:
 * structures are grouped by placement, and every placement strategy advances in turn. A strategy
 * stops as soon as it can no longer beat the best distance found, so the result is the true nearest.
 * <p>
 * Each {@link #step()} tests a single candidate chunk. Presence is answered off-thread by the same
 * generation-point check as vanilla StructureCheck (never its unsynchronized cache), which never loads a chunk; a chunk is only loaded in the rare
 * CHUNK_LOAD_NEEDED case, and always on the server thread.
 */
public final class StructureSearchJob implements SearchJob {

    private final ServerLevel level;
    private final BlockPos origin;
    private final int maxRadius;
    private final List<Strategy> strategies = new ArrayList<>();
    private int cursor;
    private long bestDistSq = Long.MAX_VALUE;
    private BlockPos best;
    private Structure lastHit, bestStructure;

    public StructureSearchJob(
            ServerLevel level, BlockPos origin, Collection<Holder<Structure>> structures, int maxRadius) {
        this.level = level;
        this.origin = origin;
        this.maxRadius = maxRadius;
        if (!level.getServer().getWorldData().worldGenOptions().generateStructures()) return;

        var genState = level.getChunkSource().getGeneratorState();
        Map<StructurePlacement, List<Structure>> byPlacement = new LinkedHashMap<>();
        for (Holder<Structure> h : structures) {
            for (StructurePlacement p : genState.getPlacementsForStructure(h)) {
                byPlacement.computeIfAbsent(p, k -> new ArrayList<>()).add(h.value());
            }
        }
        int originChunkX = SectionPos.blockToSectionCoord(origin.getX());
        int originChunkZ = SectionPos.blockToSectionCoord(origin.getZ());
        long seed = level.getSeed();
        byPlacement.forEach((placement, list) -> {
            if (placement instanceof RandomSpreadStructurePlacement rs) {
                int spacing = rs.spacing();
                strategies.add(new RingStrategy(placement, list, spacing) {
                    @Override
                    ChunkPos candidate(int dx, int dz) {
                        return rs.getPotentialStructureChunk(
                                seed, originChunkX + spacing * dx, originChunkZ + spacing * dz);
                    }
                });
            } else if (placement instanceof ConcentricRingsStructurePlacement cr) {
                List<ChunkPos> ring = genState.getRingPositionsFor(cr);
                if (ring != null && !ring.isEmpty()) strategies.add(new SortedStrategy(placement, list, ring));
            } else {
                strategies.add(new RingStrategy(placement, list, 1) {
                    @Override
                    @Nullable
                    ChunkPos candidate(int dx, int dz) {
                        int cx = originChunkX + dx, cz = originChunkZ + dz;
                        return placement.isStructureChunk(genState, cx, cz)
                                ? new ChunkPos(cx, cz)
                                : null; // a mod's own placement: only it knows where
                    }
                });
            }
        });
    }

    @Override
    public boolean step() {
        int n = strategies.size();
        for (int tries = 0; tries < n; tries++) {
            Strategy s = strategies.get(cursor);
            cursor = (cursor + 1) % n;
            if (s.exhausted()) continue;
            s.step();
            return false;
        }
        return true; // every strategy is exhausted
    }

    @Override
    public @Nullable BlockPos result() {
        return best;
    }

    /** Which structure the result is (to look up its real bounding box later), or null. */
    public @Nullable ResourceKey<Structure> resultKey() {
        return bestStructure == null
                ? null
                : level.registryAccess()
                        .registryOrThrow(Registries.STRUCTURE)
                        .getResourceKey(bestStructure)
                        .orElse(null);
    }

    @Override
    public int radius() {
        int r = 0;
        for (Strategy s : strategies) r = Math.max(r, s.lowerBound());
        return r;
    }

    private long distSq(BlockPos pos) {
        long dx = pos.getX() - origin.getX(), dz = pos.getZ() - origin.getZ();
        return dx * dx + dz * dz;
    }

    private void offer(BlockPos pos) {
        long d = distSq(pos);
        if (d < bestDistSq) {
            bestDistSq = d;
            best = pos;
            bestStructure = lastHit;
        }
    }

    private boolean cannotBeat(long lowerBoundBlocks) {
        return lowerBoundBlocks > maxRadius || (best != null && lowerBoundBlocks * lowerBoundBlocks > bestDistSq);
    }

    /** Generation-point checks per world and structure, shared by every search (like vanilla's featureChecks). */
    private static final Map<ServerLevel, Map<Structure, Long2BooleanOpenHashMap>> FEATURE_CHECKS = new HashMap<>();

    /** Server stopping: forget every world's checks. */
    public static void clearCache() {
        synchronized (FEATURE_CHECKS) {
            FEATURE_CHECKS.clear();
        }
    }

    /** Could this structure start in this chunk (biome, terrain, jigsaw fit)? Same test as vanilla StructureCheck. */
    /** Off-thread presence test: true where vanilla StructureCheck would answer START_PRESENT or CHUNK_LOAD_NEEDED for an unknown chunk. */
    public static boolean presumedPresent(
            ServerLevel level, ChunkPos chunk, Structure structure, StructurePlacement placement) {
        return placement.applyAdditionalChunkRestrictions(chunk.x, chunk.z, level.getSeed())
                && canCreate(level, chunk, structure);
    }

    private static boolean canCreate(ServerLevel level, ChunkPos chunk, Structure structure) {
        Long2BooleanOpenHashMap map;
        synchronized (FEATURE_CHECKS) {
            map = FEATURE_CHECKS
                    .computeIfAbsent(level, l -> new HashMap<>())
                    .computeIfAbsent(structure, s -> new Long2BooleanOpenHashMap());
        }
        long key = chunk.toLong();
        synchronized (map) {
            if (map.containsKey(key)) return map.get(key);
        }
        var gen = level.getChunkSource().getGenerator();
        boolean ok = structure
                .findValidGenerationPoint(new Structure.GenerationContext(
                        level.registryAccess(),
                        gen,
                        gen.getBiomeSource(),
                        level.getChunkSource().randomState(),
                        level.getStructureManager(),
                        level.getSeed(),
                        chunk,
                        level,
                        structure.biomes()::contains))
                .isPresent();
        synchronized (map) {
            if (map.size() > 100_000) map.clear();
            map.put(key, ok);
        }
        return ok;
    }

    /** Tests one candidate chunk for any structure of the list. Returns the locate position or null. */
    private @Nullable BlockPos probe(@Nullable ChunkPos chunk, StructurePlacement placement, List<Structure> list) {
        if (chunk == null) return null;
        BlockPos at = placement.getLocatePos(chunk);
        if (distSq(at) >= bestDistSq || !level.getWorldBorder().isWithinBounds(at))
            return null; // no nearer than what was found, or out of reach
        boolean serverThread = level.getServer().isSameThread();
        for (Structure structure : list) {
            if (serverThread) { // tick mode: vanilla's cached check, as /locate does
                StructureCheckResult r =
                        level.structureManager().checkStructurePresence(chunk, structure, placement, false);
                if (r == StructureCheckResult.START_NOT_PRESENT) continue;
                if (r == StructureCheckResult.START_PRESENT) {
                    lastHit = structure;
                    return placement.getLocatePos(chunk);
                }
            } else {
                // Background thread: never touch vanilla's StructureCheck, whose maps are not thread-safe and
                // are written by the server thread as chunks load. Same test it runs for unknown chunks
                // (pure seed maths), then the server thread confirms the rare candidates on the real chunk.
                if (!presumedPresent(level, chunk, structure, placement)) continue;
            }
            BlockPos loaded = onServerThread(() -> {
                ChunkAccess access = level.getChunk(chunk.x, chunk.z, ChunkStatus.STRUCTURE_STARTS);
                StructureStart start =
                        level.structureManager().getStartForStructure(SectionPos.bottomOf(access), structure, access);
                return start != null && start.isValid() ? placement.getLocatePos(start.getChunkPos()) : null;
            });
            if (loaded != null) {
                lastHit = structure;
                return loaded;
            }
        }
        return null;
    }

    private <T> @Nullable T onServerThread(Supplier<T> task) {
        var server = level.getServer();
        if (server.isSameThread()) return task.get();
        try {
            return server.submit(task).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            GuidingWind.LOGGER.warn("Chunk load for structure search failed", e);
            return null;
        }
    }

    private abstract static class Strategy {
        final StructurePlacement placement;
        final List<Structure> structures;

        Strategy(StructurePlacement placement, List<Structure> structures) {
            this.placement = placement;
            this.structures = structures;
        }

        abstract void step();

        abstract boolean exhausted();
        /** No result of this strategy can be closer than this (blocks). */
        abstract int lowerBound();
    }

    /** Square rings around the origin over a grid of {@code spacing} chunks. Goes on until nothing nearer than the best hit is left. */
    private abstract class RingStrategy extends Strategy {
        private final int spacing;
        private int ring, x, z;

        RingStrategy(StructurePlacement placement, List<Structure> structures, int spacing) {
            super(placement, structures);
            this.spacing = spacing;
        }

        abstract @Nullable ChunkPos candidate(int dx, int dz);

        @Override
        void step() {
            if (ring == 0 || Math.abs(x) == ring || Math.abs(z) == ring) {
                BlockPos hit = probe(candidate(x, z), placement, structures);
                if (hit != null) offer(hit);
            }
            if (++z > ring) {
                if (++x > ring) {
                    ring++;
                    x = -ring;
                }
                z = -ring;
            }
        }

        @Override
        boolean exhausted() {
            return cannotBeat(lowerBound());
        }

        @Override
        int lowerBound() {
            return Math.max(0, ring - 1) * spacing * 16;
        }
    }

    /** Precomputed positions (strongholds), tested nearest first: the first valid one is the nearest. */
    private final class SortedStrategy extends Strategy {
        private final List<ChunkPos> positions;
        private int index;
        private boolean found;

        SortedStrategy(StructurePlacement placement, List<Structure> structures, List<ChunkPos> ring) {
            super(placement, structures);
            this.positions = new ArrayList<>(ring);
            this.positions.sort(Comparator.comparingLong(this::distSq));
        }

        private long distSq(ChunkPos c) {
            long dx = c.getMiddleBlockX() - origin.getX(), dz = c.getMiddleBlockZ() - origin.getZ();
            return dx * dx + dz * dz;
        }

        @Override
        void step() {
            BlockPos hit = probe(positions.get(index++), placement, structures);
            if (hit != null) {
                offer(hit);
                found = true;
            }
        }

        @Override
        boolean exhausted() {
            return found || index >= positions.size() || cannotBeat(lowerBound());
        }

        @Override
        int lowerBound() {
            return index < positions.size() ? (int) Math.sqrt(distSq(positions.get(index))) : Integer.MAX_VALUE;
        }
    }
}
