package com.repit.guidingwind.value;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import java.util.*;

/**
 * 3D preview of any structure (automatic, every mod): the whole structure generated in a fake world (see generateFull); failing that, its jigsaw start piece, read from the structure
 * template itself (its NBT: blocks and palette), each block sent as its block state (drawn with its real model). Structures
 * built without templates (strongholds, mineshafts...) have no preview. Cached per structure.
 */
public final class StructurePreview {
    private static final int MAX = 2500;
    private static final Map<String, List<Long>> CACHE = new HashMap<>();

    public static synchronized List<Long> of(MinecraftServer server, String structureId) {
        return CACHE.computeIfAbsent(structureId, id -> build(server, id));
    }

    public static synchronized void clear() {
        CACHE.clear();
    }

    private static List<Long> build(MinecraftServer server, String structureId) {
        try {
            var access = server.registryAccess();
            ResourceLocation sid = ResourceLocation.tryParse(structureId);
            Structure structure = sid == null ? null : access.registryOrThrow(Registries.STRUCTURE).get(sid);
            if (structure == null) return List.of();
            long t0 = System.nanoTime();
            deadline = t0 + BUDGET_NS;
            try {
                var full = generateFull(server, structure);
                com.repit.guidingwind.GuidingWind.LOGGER.debug("Structure preview {}: {} blocks in {} ms", structureId, full.size(), (System.nanoTime() - t0) / 1_000_000);
                if (!full.isEmpty()) return pack(full);
            } catch (RuntimeException | LinkageError ignored) { // fall back to the start piece
            }
            var ops = access.createSerializationContext(JsonOps.INSTANCE);
            JsonElement sj = Structure.DIRECT_CODEC.encodeStart(ops, structure).result().orElse(null);
            if (sj == null || !sj.isJsonObject() || !sj.getAsJsonObject().has("start_pool")) return List.of();
            ResourceLocation poolId = ResourceLocation.tryParse(sj.getAsJsonObject().get("start_pool").getAsString());
            StructureTemplatePool pool = poolId == null ? null : access.registryOrThrow(Registries.TEMPLATE_POOL).get(poolId);
            if (pool == null) return List.of();
            JsonElement pj = StructureTemplatePool.DIRECT_CODEC.encodeStart(ops, pool).result().orElse(null);
            String location = firstLocation(pj);
            if (location == null) return List.of();
            var template = server.getStructureManager().get(ResourceLocation.parse(location)).orElse(null);
            if (template == null) return List.of();
            CompoundTag nbt = template.save(new CompoundTag());
            ListTag palette = nbt.getList("palette", Tag.TAG_COMPOUND);
            if (palette.isEmpty() && nbt.contains("palettes")) palette = nbt.getList("palettes", Tag.TAG_LIST).getList(0);
            int[] colors = new int[palette.size()]; // here: the global block-state id (the same on the client)
            for (int i = 0; i < palette.size(); i++) {
                var state = net.minecraft.nbt.NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), palette.getCompound(i));
                Block b = state.getBlock();
                boolean skip = state.isAir() || b == Blocks.STRUCTURE_VOID || b == Blocks.JIGSAW || b == Blocks.STRUCTURE_BLOCK;
                colors[i] = skip ? -1 : Block.getId(state);
            }
            ListTag blocks = nbt.getList("blocks", Tag.TAG_COMPOUND);
            int step = Math.max(1, blocks.size() / MAX + 1);
            List<Long> out = new ArrayList<>();
            for (int i = 0; i < blocks.size(); i += step) {
                CompoundTag b = blocks.getCompound(i);
                int s = b.getInt("state");
                if (s < 0 || s >= colors.length || colors[s] < 0) continue;
                ListTag p = b.getList("pos", Tag.TAG_INT);
                int x = p.getInt(0), y = p.getInt(1), z = p.getInt(2);
                if (x > 255 || y > 255 || z > 255) continue;
                out.add((long) x | (long) y << 8 | (long) z << 16 | (long) colors[s] << 24);
            }
            return out;
        } catch (Exception e) {
            return List.of();
        }
    }

    /** First template location found in a pool's JSON (single or legacy elements, nested lists). */
    private static String firstLocation(JsonElement e) {
        if (e == null) return null;
        if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("location") && o.get("location").isJsonPrimitive()) return o.get("location").getAsString();
            for (var c : o.entrySet()) { String r = firstLocation(c.getValue()); if (r != null) return r; }
        } else if (e.isJsonArray()) {
            for (JsonElement c : e.getAsJsonArray()) { String r = firstLocation(c); if (r != null) return r; }
        }
        return null;
    }

    // ------------------------------------------------------------------ full structure, generated in a fake world

    /** Chunks tried in turn when a structure refuses a spot (terrain too low, water...). */
    private static final int[][] SPOTS = {{0, 0}, {40, 12}, {-31, 57}, {97, -64}, {-120, -88}, {200, 150}};

    /**
     * The whole structure as the game would build it: {@link Structure#generate} (biome check lifted) gives every
     * piece, then each piece is placed into a fake {@link WorldGenLevel} that only records the blocks set. Works for
     * jigsaw structures (all pieces) and Java-built ones (strongholds, fortresses...), from any mod. A piece that needs
     * more than a fake world can give is skipped (its blocks set so far are kept).
     */
    private static Map<BlockPos, BlockState> generateFull(MinecraftServer server, Structure structure) {
        var access = server.registryAccess();
        Holder<Biome> plains = access.registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
        List<ServerLevel> levels = new ArrayList<>();
        levels.add(server.overworld());
        server.getAllLevels().forEach(l -> { if (l != server.overworld()) levels.add(l); });
        // First the real biomes; then, for structures that check the biomes around them (ocean monument...), a world made
        // entirely of one of the structure's own biomes.
        List<Holder<Biome>> own = new ArrayList<>();
        structure.biomes().forEach(own::add);
        for (int pass = 0; pass <= Math.min(3, own.size()); pass++) {
        var forced = pass == 0 ? null : new net.minecraft.world.level.biome.FixedBiomeSource(own.get(pass - 1));
        for (ServerLevel level : levels) {
            var source = level.getChunkSource();
            var gen = source.getGenerator();
            for (int[] s : SPOTS) {
                if (late()) return Map.of();
                StructureStart start;
                try {
                    start = structure.generate(access, gen, forced != null ? forced : gen.getBiomeSource(), source.randomState(), server.getStructureManager(),
                            SEED, new ChunkPos(s[0], s[1]), 0, level, h -> true);
                } catch (RuntimeException e) {
                    continue;
                }
                if (start == null || !start.isValid() || start.getPieces().isEmpty()) continue;
                Map<BlockPos, BlockState> blocks = new HashMap<>();
                WorldGenLevel fake = fakeLevel(server, level, blocks, plains);
                // Full height (and a margin): pieces that settle on the ground while placing (shipwrecks, buried treasure,
                // trail ruins...) move away from the height they were generated at, and must not be clipped.
                BoundingBox sb = start.getBoundingBox();
                BoundingBox box = new BoundingBox(sb.minX() - 32, level.getMinBuildHeight(), sb.minZ() - 32, sb.maxX() + 32, level.getMaxBuildHeight(), sb.maxZ() + 32);
                BoundingBox first = start.getPieces().get(0).getBoundingBox();
                BlockPos pivot = new BlockPos(first.getCenter().getX(), first.minY(), first.getCenter().getZ());
                RandomSource random = RandomSource.create(SEED);
                for (StructurePiece piece : start.getPieces()) {
                    if (late()) break;
                    try {
                        piece.postProcess(fake, level.structureManager(), gen, random, box, new ChunkPos(pivot), pivot);
                    } catch (RuntimeException | LinkageError ignored) {
                    }
                }
                blocks.values().removeIf(st -> st.isAir() || st.is(Blocks.STRUCTURE_VOID) || st.is(Blocks.JIGSAW) || st.is(Blocks.STRUCTURE_BLOCK));
                if (!blocks.isEmpty()) return blocks;
            }
        }
        }
        return Map.of();
    }

    private static final long SEED = 0x6A1D1A6L;
    /** Time a structure may take to build: a piece that loops forever in the empty fake world (searching for ground...) is stopped. */
    private static final long BUDGET_NS = 3_000_000_000L;
    private static volatile long deadline = Long.MAX_VALUE;

    private static boolean late() {
        return System.nanoTime() > deadline;
    }

    /** The fake world's flat ground: stone up to y 63, air above (the heightmaps answer 64), unless a piece set something there. */
    private static final int GROUND = 64;

    private static BlockState at(Map<BlockPos, BlockState> blocks, BlockPos p) {
        BlockState s = blocks.get(p);
        return s != null ? s : p.getY() < GROUND ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
    }

    /** A world that keeps the blocks set in a map and answers everything else with neutral values. */
    private static WorldGenLevel fakeLevel(MinecraftServer server, ServerLevel real, Map<BlockPos, BlockState> blocks, Holder<Biome> biome) {
        RandomSource rnd = RandomSource.create(SEED);
        // One scratch chunk answers getChunk (pieces mark fences and stairs there for later shape updates: nothing to do here).
        net.minecraft.world.level.chunk.ProtoChunk scratch = new net.minecraft.world.level.chunk.ProtoChunk(ChunkPos.ZERO,
                net.minecraft.world.level.chunk.UpgradeData.EMPTY, real, server.registryAccess().registryOrThrow(Registries.BIOME), null);
        InvocationHandler h = (proxy, m, args) -> {
            if (late()) throw new IllegalStateException("structure preview: out of time");
            switch (m.getName()) {
                case "setBlock": { blocks.put(((BlockPos) args[0]).immutable(), (BlockState) args[1]); return true; }
                case "getBlockState": return at(blocks, (BlockPos) args[0]);
                case "getFluidState": return at(blocks, (BlockPos) args[0]).getFluidState();
                case "removeBlock": case "destroyBlock": { blocks.put(((BlockPos) args[0]).immutable(), Blocks.AIR.defaultBlockState()); return true; }
                case "isStateAtPosition": return ((java.util.function.Predicate<BlockState>) args[1]).test(at(blocks, (BlockPos) args[0]));
                case "isFluidAtPosition": return ((java.util.function.Predicate<net.minecraft.world.level.material.FluidState>) args[1]).test(at(blocks, (BlockPos) args[0]).getFluidState());
                case "getHeight": if (args != null && args.length == 3) return GROUND; return real.getHeight();
                case "getHeightmapPos": { BlockPos p = (BlockPos) args[1]; return new BlockPos(p.getX(), GROUND, p.getZ()); }
                case "getChunk": return scratch;
                case "getLevelData": return real.getLevelData();
                case "getMinBuildHeight": return real.getMinBuildHeight();
                case "getSeaLevel": return real.getSeaLevel();
                case "getRandom": return rnd;
                case "getSeed": return SEED;
                case "getBiome": case "getUncachedNoiseBiome": case "getNoiseBiome": return biome;
                case "registryAccess": return server.registryAccess();
                case "enabledFeatures": return real.enabledFeatures();
                case "dimensionType": return real.dimensionType();
                case "getServer": return server;
                case "getWorldBorder": return new net.minecraft.world.level.border.WorldBorder();
                case "getBlockTicks": case "getFluidTicks": return net.minecraft.world.ticks.BlackholeTickAccess.emptyLevelList();
                case "isClientSide": return false;
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return proxy == args[0];
                case "toString": return "GuidingWindPreviewLevel";
                default:
            }
            if (m.isDefault()) return InvocationHandler.invokeDefault(proxy, m, args);
            Class<?> t = m.getReturnType();
            if (t == boolean.class) return false;
            if (t == int.class) return 0;
            if (t == long.class) return 0L;
            if (t == float.class) return 0f;
            if (t == double.class) return 0d;
            if (t == short.class) return (short) 0;
            if (t == byte.class) return (byte) 0;
            if (t == char.class) return (char) 0;
            return null;
        };
        return (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(), new Class<?>[]{WorldGenLevel.class}, h);
    }

    /**
     * Visible blocks only (a face touching air), recentred to 0..255, packed for the client. Too many? The structure
     * is rebuilt in cells of k x k x k blocks (each cell = its top block, drawn k times bigger): a solid low-resolution
     * model instead of scattered dots. A negative first value tells the client the cell size k.
     */
    private static List<Long> pack(Map<BlockPos, BlockState> blocks) {
        for (int k = 1; ; k++) {
            Map<BlockPos, BlockState> cells = k == 1 ? blocks : coarse(blocks, k);
            List<BlockPos> visible = new ArrayList<>();
            for (BlockPos p : cells.keySet())
                for (Direction d : Direction.values()) if (!cells.containsKey(p.relative(d))) { visible.add(p); break; }
            if (visible.size() > MAX && k < 16) continue;
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            for (BlockPos p : visible) { minX = Math.min(minX, p.getX()); minY = Math.min(minY, p.getY()); minZ = Math.min(minZ, p.getZ()); }
            int step = Math.max(1, visible.size() / MAX + 1);
            List<Long> out = new ArrayList<>();
            if (k > 1) out.add((long) -k);
            for (int i = 0; i < visible.size(); i += step) {
                BlockPos p = visible.get(i);
                int x = p.getX() - minX, y = p.getY() - minY, z = p.getZ() - minZ;
                if (x > 255 || y > 255 || z > 255) continue;
                out.add((long) x | (long) y << 8 | (long) z << 16 | (long) Block.getId(cells.get(p)) << 24);
            }
            return out;
        }
    }

    /** Cells of k blocks: each keeps the highest block inside it (roofs and grass show from above). */
    private static Map<BlockPos, BlockState> coarse(Map<BlockPos, BlockState> blocks, int k) {
        Map<BlockPos, BlockState> cells = new HashMap<>();
        Map<BlockPos, Integer> top = new HashMap<>();
        blocks.forEach((p, st) -> {
            BlockPos c = new BlockPos(Math.floorDiv(p.getX(), k), Math.floorDiv(p.getY(), k), Math.floorDiv(p.getZ(), k));
            Integer y = top.get(c);
            if (y == null || p.getY() > y) { top.put(c, p.getY()); cells.put(c, st); }
        });
        return cells;
    }

    /** Builds previews off the server thread (one at a time), then answers on the server thread. */
    private static final java.util.concurrent.ExecutorService WORKER = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "GuidingWind-preview");
        t.setDaemon(true);
        return t;
    });

    public static void request(MinecraftServer server, String structureId, java.util.function.Consumer<List<Long>> done) {
        WORKER.execute(() -> {
            List<Long> v;
            try {
                v = of(server, structureId);
            } catch (RuntimeException | LinkageError e) {
                v = List.of();
            }
            List<Long> result = v;
            server.execute(() -> done.accept(result));
        });
    }

    private StructurePreview() {}
}
