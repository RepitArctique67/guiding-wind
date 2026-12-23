package com.repit.guidingwind.value;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.search.StructureSearchJob;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntBinaryOperator;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.ticks.BlackholeTickAccess;

/**
 * 3D preview of any structure (automatic, every mod): the whole structure generated in a fake world (see generateFull); failing that, its jigsaw start piece, read from the structure
 * template itself (its NBT: blocks and palette), each block sent as its block state (drawn with its real model). Structures
 * built without templates (strongholds, mineshafts...) have no preview. Cached per structure.
 */
public final class StructurePreview {
    private static final int MAX = 2500;
    private static final Map<String, List<Long>> CACHE = new ConcurrentHashMap<>();

    /** Previews that ran out of time, and how many times: after a few tries, what there is stays. */
    private static final Map<String, Integer> UNFINISHED = new ConcurrentHashMap<>();

    private static final int TRIES = 3;
    /** This thread's build was cut short. */
    private static final ThreadLocal<Boolean> CUT = ThreadLocal.withInitial(() -> false);

    static boolean cut() {
        return CUT.get();
    }

    static void cut(boolean is) {
        CUT.set(is);
    }

    public static List<Long> of(MinecraftServer server, String structureId) {
        List<Long> cached = CACHE.get(structureId);
        if (cached != null && UNFINISHED.getOrDefault(structureId, TRIES) >= TRIES) return cached;
        // Built outside the map (it can take seconds): structures and biomes are built on two threads side by side.
        String id = structureId;
        String key = id + "#"
                + definition(server, id); // a datapack that redefines this id in another world gets its own entry
        List<Long> v = PreviewDiskCache.load(key); // built once, ever (shared by all worlds)
        if (v == null) {
            CUT.set(false);
            v = id.startsWith(BiomePreview.PREFIX)
                    ? BiomePreview.build(server, id.substring(BiomePreview.PREFIX.length()))
                    : build(server, id);
            if (CUT.get()) { // out of time (a busy computer): shown as it is, tried again next time, never kept on disk
                UNFINISHED.merge(id, 1, Integer::sum);
                if (cached != null && cached.size() >= v.size()) return cached;
            } else {
                UNFINISHED.remove(id);
                if (!v.isEmpty()) PreviewDiskCache.save(key, v);
            }
        } else UNFINISHED.remove(id);
        CACHE.put(id, v);
        return v;
    }

    /** A short hash of the structure's or biome's definition in this world (its JSON as the registry holds it). */
    private static String definition(MinecraftServer server, String id) {
        try {
            var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            boolean biome = id.startsWith(BiomePreview.PREFIX);
            ResourceLocation rl = ResourceLocation.tryParse(biome ? id.substring(BiomePreview.PREFIX.length()) : id);
            if (rl == null) return "0";
            Object json = biome
                    ? server.registryAccess()
                            .registryOrThrow(Registries.BIOME)
                            .getOptional(rl)
                            .flatMap(b -> Biome.DIRECT_CODEC.encodeStart(ops, b).result())
                            .orElse(null)
                    : server.registryAccess()
                            .registryOrThrow(Registries.STRUCTURE)
                            .getOptional(rl)
                            .flatMap(s ->
                                    Structure.DIRECT_CODEC.encodeStart(ops, s).result())
                            .orElse(null);
            return json == null ? "0" : Integer.toHexString(json.toString().hashCode() * 31 + pieces(server));
        } catch (RuntimeException e) {
            return "0";
        }
    }

    private static volatile int pieces;

    /** The data packs of this world and the pieces they give to structures: another set makes other previews. */
    private static int pieces(MinecraftServer server) {
        if (pieces != 0) return pieces;
        int h = server.getPackRepository().getSelectedIds().stream()
                .sorted()
                .toList()
                .hashCode();
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        for (var e : server.registryAccess()
                .registryOrThrow(Registries.TEMPLATE_POOL)
                .entrySet()) {
            try {
                h += (e.getKey().location() + "="
                                + StructureTemplatePool.DIRECT_CODEC
                                        .encodeStart(ops, e.getValue())
                                        .result()
                                        .map(Object::toString)
                                        .orElse(""))
                        .hashCode();
            } catch (RuntimeException ignored) { // a mod's own piece that cannot be written down
            }
        }
        return pieces = h == 0 ? 1 : h;
    }

    public static void clear() {
        CACHE.clear();
        UNFINISHED.clear();
        pieces = 0;
    }

    /** Value after a preview's voxels: only a silhouette of the structure's volumes could be drawn. */
    public static final long SILHOUETTE = -1002L;

    /**
     * The full structure, else its first template piece, else a silhouette of its pieces' volumes (a structure too big or
     * too strange to build: the book shows it in ink, saying the wind struggles to sketch it).
     */
    private static List<Long> build(MinecraftServer server, String structureId) {
        START.remove(); // an unknown id must not reuse the start of the previous structure
        List<Long> v = buildBlocks(server, structureId);
        StructureStart start = START.get();
        if (!v.isEmpty() || start == null) return v;
        Map<BlockPos, BlockState> shell = new HashMap<>();
        BlockState ink = Blocks.STONE.defaultBlockState();
        for (StructurePiece piece : start.getPieces()) {
            BoundingBox b = piece.getBoundingBox();
            for (int x = b.minX(); x <= b.maxX() && shell.size() < 300_000; x++)
                for (int y = b.minY(); y <= b.maxY(); y++)
                    for (int z = b.minZ(); z <= b.maxZ(); z++)
                        if (x == b.minX()
                                || x == b.maxX()
                                || y == b.minY()
                                || y == b.maxY()
                                || z == b.minZ()
                                || z == b.maxZ()) shell.put(new BlockPos(x, y, z), ink);
        }
        if (shell.isEmpty()) return v;
        List<Long> out = new ArrayList<>(pack(shell));
        out.add(SILHOUETTE);
        return out;
    }

    private static List<Long> buildBlocks(MinecraftServer server, String structureId) {
        try {
            var access = server.registryAccess();
            ResourceLocation sid = ResourceLocation.tryParse(structureId);
            Structure structure = sid == null
                    ? null
                    : access.registryOrThrow(Registries.STRUCTURE).get(sid);
            if (structure == null) return List.of();
            long t0 = System.nanoTime();
            deadline(t0 + STRUCTURE_BUDGET_NS);
            try {
                var full = generateFull(server, structure);
                GuidingWind.LOGGER.debug(
                        "Structure preview {}: {} blocks in {} ms",
                        structureId,
                        full.size(),
                        (System.nanoTime() - t0) / 1_000_000);
                if (!full.isEmpty()) return pack(full);
            } catch (RuntimeException | LinkageError ignored) { // fall back to the start piece
            }
            var ops = access.createSerializationContext(JsonOps.INSTANCE);
            JsonElement sj =
                    Structure.DIRECT_CODEC.encodeStart(ops, structure).result().orElse(null);
            if (sj == null || !sj.isJsonObject() || !sj.getAsJsonObject().has("start_pool")) return List.of();
            ResourceLocation poolId = ResourceLocation.tryParse(
                    sj.getAsJsonObject().get("start_pool").getAsString());
            StructureTemplatePool pool = poolId == null
                    ? null
                    : access.registryOrThrow(Registries.TEMPLATE_POOL).get(poolId);
            if (pool == null) return List.of();
            JsonElement pj = StructureTemplatePool.DIRECT_CODEC
                    .encodeStart(ops, pool)
                    .result()
                    .orElse(null);
            String location = firstLocation(pj);
            if (location == null) return List.of();
            var template = server.getStructureManager()
                    .get(ResourceLocation.parse(location))
                    .orElse(null);
            if (template == null) return List.of();
            CompoundTag nbt = template.save(new CompoundTag());
            ListTag palette = nbt.getList("palette", Tag.TAG_COMPOUND);
            if (palette.isEmpty() && nbt.contains("palettes"))
                palette = nbt.getList("palettes", Tag.TAG_LIST).getList(0);
            int[] colors = new int[palette.size()]; // here: the global block-state id (the same on the client)
            for (int i = 0; i < palette.size(); i++) {
                var state = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), palette.getCompound(i));
                Block b = state.getBlock();
                boolean skip = state.isAir()
                        || b == Blocks.STRUCTURE_VOID
                        || b == Blocks.JIGSAW
                        || b == Blocks.STRUCTURE_BLOCK;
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
            if (o.has("location") && o.get("location").isJsonPrimitive())
                return o.get("location").getAsString();
            for (var c : o.entrySet()) {
                String r = firstLocation(c.getValue());
                if (r != null) return r;
            }
        } else if (e.isJsonArray()) {
            for (JsonElement c : e.getAsJsonArray()) {
                String r = firstLocation(c);
                if (r != null) return r;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ full structure, generated in a fake world

    /** Chunks tried in turn when a structure refuses a spot (terrain too low, water...). */
    private static final int[][] SPOTS = {
        {0, 0},
        {40, 12},
        {-31, 57},
        {97, -64},
        {-120, -88},
        {200, 150},
        {-260, 310},
        {415, -190},
        {-530, -470},
        {640, 520},
        {-90, 800},
        {900, 60},
        {-1100, 240},
        {300, -1250},
        {1500, 1500},
        {-1800, -900}
    };

    /**
     * The whole structure as the game would build it: {@link Structure#generate} (biome check lifted) gives every
     * piece, then each piece is placed into a fake {@link WorldGenLevel} that only records the blocks set. Works for
     * jigsaw structures (all pieces) and Java-built ones (strongholds, fortresses...), from any mod. A piece that needs
     * more than a fake world can give is skipped (its blocks set so far are kept).
     */
    /** Why the last full generation gave nothing (for the logs and the diagnostic test). */
    private static final ThreadLocal<String> WHY = ThreadLocal.withInitial(() -> "");

    /** Why this thread's last full generation gave nothing. */
    public static String lastWhy() {
        return WHY.get();
    }

    /** The last valid start found (its pieces' boxes give the silhouette when nothing could be built). */
    private static final ThreadLocal<StructureStart> START = new ThreadLocal<>();

    static Map<BlockPos, BlockState> generateFull(MinecraftServer server, Structure structure) {
        WHY.set("no valid start at any tried spot");
        START.remove();
        // Fast first: fixed spots on a flat world (most structures, a fraction of a second). Only if that gives
        // nothing,
        // the careful way: where the game would really place it, on its real relief (slower: it checks candidate
        // spots).
        long end = deadline();
        boolean cut = cut();
        deadline(Math.min(end, System.nanoTime() + FAST_BUDGET_NS));
        Map<BlockPos, BlockState> fast = attempt(server, structure, false);
        deadline(end);
        if (!fast.isEmpty() || late()) return fast;
        cut(cut); // the careful way starts afresh
        return attempt(server, structure, true);
    }

    /** Fast mode only gets this much of a structure's budget, so the careful mode still has time. */
    private static final long FAST_BUDGET_NS = 3_000_000_000L;

    private static Map<BlockPos, BlockState> attempt(MinecraftServer server, Structure structure, boolean careful) {
        int starts = 0;
        var access = server.registryAccess();
        Holder<Biome> plains = access.registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
        List<ServerLevel> levels = new ArrayList<>();
        levels.add(server.overworld());
        server.getAllLevels().forEach(l -> {
            if (l != server.overworld()) levels.add(l);
        });
        // First the real biomes; then, for structures that check the biomes around them (ocean monument...), a world
        // made
        // entirely of one of the structure's own biomes.
        List<Holder<Biome>> own = new ArrayList<>();
        structure.biomes().forEach(own::add);
        for (int pass = 0; pass <= (careful ? 0 : Math.min(3, own.size())); pass++) {
            var forced = pass == 0 ? null : new FixedBiomeSource(own.get(pass - 1));
            for (ServerLevel level : levels) {
                var source = level.getChunkSource();
                var gen = source.getGenerator();
                // First where the game itself would place it (its spacing rules, checked on the world's noise, no chunk
                // loaded): there every condition of a structure that checks its own spot (biome from its config, flat
                // dry
                // ground, height) holds. Then fixed spots, for structures with no placement of their own.
                List<ChunkPos> spots = new ArrayList<>();
                if (careful) spots.addAll(realSpots(level, structure, 3));
                int real = spots.size();
                if (!careful) for (int[] s : SPOTS) spots.add(new ChunkPos(s[0], s[1]));
                for (int si = 0; si < spots.size(); si++) {
                    if (late()) {
                        WHY.set("out of time (" + WHY.get() + ")");
                        return Map.of();
                    }
                    if (careful && si >= real) break;
                    StructureStart start;
                    try {
                        start = structure.generate(
                                access,
                                gen,
                                forced != null ? forced : gen.getBiomeSource(),
                                source.randomState(),
                                server.getStructureManager(),
                                si < real ? level.getSeed() : SEED,
                                spots.get(si),
                                0,
                                level,
                                h -> true);
                    } catch (RuntimeException e) {
                        WHY.set("generate() threw " + e);
                        continue;
                    }
                    if (start == null || !start.isValid() || start.getPieces().isEmpty()) continue;
                    starts++;
                    if (START.get() == null) START.set(start);
                    Map<BlockPos, BlockState> blocks = new HashMap<>();
                    Map<Long, ProtoChunk> chunks = new HashMap<>();
                    WorldGenLevel fake = careful
                            ? reliefLevel(server, level, blocks, plains, chunks)
                            : fakeLevel(server, level, blocks, plains, chunks);
                    // Full height (and a margin): pieces that settle on the ground while placing (shipwrecks, buried
                    // treasure,
                    // trail ruins...) move away from the height they were generated at, and must not be clipped.
                    BoundingBox sb = start.getBoundingBox();
                    BoundingBox box = new BoundingBox(
                            sb.minX() - 32,
                            level.getMinBuildHeight(),
                            sb.minZ() - 32,
                            sb.maxX() + 32,
                            level.getMaxBuildHeight(),
                            sb.maxZ() + 32);
                    BoundingBox first = start.getPieces().get(0).getBoundingBox();
                    BlockPos pivot = new BlockPos(
                            first.getCenter().getX(),
                            first.minY(),
                            first.getCenter().getZ());
                    RandomSource random = RandomSource.create(SEED);
                    // Each piece once, in one big box (fast). If the whole structure placed nothing that way, its
                    // pieces only draw
                    // the chunk they are given (terrain shapes: plateaus): it is placed again chunk by chunk, as the
                    // game does.
                    for (StructurePiece piece : start.getPieces()) {
                        if (late()) break;
                        try {
                            piece.postProcess(
                                    fake, level.structureManager(), gen, random, box, new ChunkPos(pivot), pivot);
                        } catch (RuntimeException | LinkageError e) {
                            WHY.set("piece " + piece.getClass().getSimpleName() + " threw " + e);
                        }
                    }
                    if (blocks.isEmpty() && chunks.isEmpty())
                        for (StructurePiece piece : start.getPieces()) {
                            BoundingBox pb = piece.getBoundingBox();
                            for (int cx = (pb.minX() - 8) >> 4; cx <= (pb.maxX() + 8) >> 4 && !late(); cx++)
                                for (int cz = (pb.minZ() - 8) >> 4; cz <= (pb.maxZ() + 8) >> 4 && !late(); cz++) {
                                    ChunkPos cp = new ChunkPos(cx, cz);
                                    BoundingBox cb = new BoundingBox(
                                            cp.getMinBlockX(),
                                            box.minY(),
                                            cp.getMinBlockZ(),
                                            cp.getMaxBlockX(),
                                            box.maxY(),
                                            cp.getMaxBlockZ());
                                    try {
                                        piece.postProcess(fake, level.structureManager(), gen, random, cb, cp, pivot);
                                    } catch (RuntimeException | LinkageError e) {
                                        WHY.set("piece " + piece.getClass().getSimpleName() + " threw " + e);
                                    }
                                }
                        }
                    harvest(chunks, blocks);
                    blocks.values()
                            .removeIf(st -> st.isAir()
                                    || st.is(Blocks.STRUCTURE_VOID)
                                    || st.is(Blocks.JIGSAW)
                                    || st.is(Blocks.STRUCTURE_BLOCK));
                    if (!blocks.isEmpty()) return blocks;
                    if (WHY.get().startsWith("no valid"))
                        WHY.set("start found, its pieces placed nothing ("
                                + start.getPieces().size() + " pieces, "
                                + start.getPieces().get(0).getClass().getSimpleName() + ")");
                }
            }
        }
        return Map.of();
    }

    /**
     * Candidate chunks where the game would really start this structure: its placement's own spacing (random spread
     * rings, or the stronghold rings), each checked as the locator does on the world's noise. No chunk is loaded.
     */
    private static List<ChunkPos> realSpots(ServerLevel level, Structure structure, int max) {
        List<ChunkPos> out = new ArrayList<>();
        try {
            if (!level.getServer().getWorldData().worldGenOptions().generateStructures()) return out;
            var state = level.getChunkSource().getGeneratorState();
            var holder =
                    level.registryAccess().registryOrThrow(Registries.STRUCTURE).wrapAsHolder(structure);
            long seed = level.getSeed();
            for (var placement : state.getPlacementsForStructure(holder)) {
                if (placement instanceof RandomSpreadStructurePlacement rs) {
                    int s = rs.spacing();
                    for (int ring = 0; ring <= 24 && out.size() < max && !late(); ring++)
                        for (int dx = -ring; dx <= ring && out.size() < max; dx++)
                            for (int dz = -ring; dz <= ring && out.size() < max; dz++) {
                                if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                                ChunkPos c = rs.getPotentialStructureChunk(seed, s * dx, s * dz);
                                if (StructureSearchJob.presumedPresent(level, c, structure, placement)) out.add(c);
                            }
                } else if (placement instanceof ConcentricRingsStructurePlacement cr) {
                    var ring = state.getRingPositionsFor(cr);
                    if (ring != null)
                        for (ChunkPos c : ring) {
                            if (out.size() >= max || late()) break;
                            if (StructureSearchJob.presumedPresent(level, c, structure, placement)) out.add(c);
                        }
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
        }
        return out;
    }

    /**
     * The fake world over the real relief of that spot: below the world's own ground height (read on its noise, per
     * column, no chunk loaded) is its rock, then its sea up to sea level, then air. Structures that settle on the
     * ground or dig into it find their real ground.
     */
    private static WorldGenLevel reliefLevel(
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
                h = GROUND;
            }
            floors.put(k, h);
            return h;
        };
        Function<BlockPos, BlockState> ground = p -> {
            BlockState s = blocks.get(p);
            if (s != null) return s;
            int f = floor.applyAsInt(p.getX(), p.getZ());
            return p.getY() < f ? rock : p.getY() < sea ? fluid : Blocks.AIR.defaultBlockState();
        };
        return fakeLevel(server, level, blocks, biome, ground, (x, z) -> Math.max(floor.applyAsInt(x, z), sea), chunks);
    }

    /** The blocks written straight into the scratch chunks (not through the world), added to the preview. */
    private static void harvest(Map<Long, ProtoChunk> chunks, Map<BlockPos, BlockState> blocks) {
        for (var c : chunks.values()) {
            var sections = c.getSections();
            for (int i = 0; i < sections.length; i++) {
                var s = sections[i];
                if (s == null || s.hasOnlyAir()) continue;
                int by = SectionPos.sectionToBlockCoord(c.getSectionYFromSectionIndex(i));
                int bx = c.getPos().getMinBlockX(), bz = c.getPos().getMinBlockZ();
                for (int y = 0; y < 16; y++)
                    for (int z = 0; z < 16; z++)
                        for (int x = 0; x < 16; x++) {
                            BlockState st = s.getBlockState(x, y, z);
                            if (!st.isAir()) blocks.putIfAbsent(new BlockPos(bx + x, by + y, bz + z), st);
                        }
            }
        }
    }

    private static final long SEED = 0x6A1D1A6L;
    /** Time a structure may take to build: a piece that loops forever in the empty fake world (searching for ground...) is stopped. */
    static final long BUDGET_NS = 3_000_000_000L;
    /** A structure's own budget: big terrain shapes (arches, lakes) are built block by block. Once, off-thread, cached. */
    private static final long STRUCTURE_BUDGET_NS = 12_000_000_000L;
    /** Each worker thread has its own time budget (structures and biomes are built side by side). */
    private static final ThreadLocal<long[]> DEADLINE = ThreadLocal.withInitial(() -> new long[] {Long.MAX_VALUE});

    static long deadline() {
        return DEADLINE.get()[0];
    }

    static void deadline(long at) {
        DEADLINE.get()[0] = at;
    }

    static boolean late() {
        if (System.nanoTime() <= deadline()) return false;
        cut(true);
        return true;
    }

    /** The fake world's flat ground: stone up to y 63, air above (the heightmaps answer 64), unless a piece set something there. */
    private static final int GROUND = 64;

    private static BlockState at(Map<BlockPos, BlockState> blocks, BlockPos p) {
        BlockState s = blocks.get(p);
        return s != null ? s : p.getY() < GROUND ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
    }

    /** A world that keeps the blocks set in a map and answers everything else with neutral values. */
    private static WorldGenLevel fakeLevel(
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
        InvocationHandler h = (proxy, m, args) -> {
            if (late()) throw new IllegalStateException("structure preview: out of time");
            switch (m.getName()) {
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

    /**
     * Visible blocks only (a face touching air), recentred to 0..255, packed for the client. Too many? The structure
     * is rebuilt in cells of k x k x k blocks (each cell = its top block, drawn k times bigger): a solid low-resolution
     * model instead of scattered dots. A negative first value tells the client the cell size k.
     */
    private static List<Long> pack(Map<BlockPos, BlockState> blocks) {
        return pack(blocks, MAX, false);
    }

    /** {@code seeThrough}: water and see-through blocks do not hide what lies behind them (a pond's floor). */
    static List<Long> pack(Map<BlockPos, BlockState> blocks, int max, boolean seeThrough) {
        for (int k = 1; ; k++) {
            Map<BlockPos, BlockState> cells = k == 1 ? blocks : coarse(blocks, k);
            List<BlockPos> visible = new ArrayList<>();
            for (BlockPos p : cells.keySet())
                for (Direction d : Direction.values()) {
                    BlockState n = cells.get(p.relative(d));
                    if (n == null || seeThrough && (!n.getFluidState().isEmpty() || !n.canOcclude())) {
                        visible.add(p);
                        break;
                    }
                }
            if (visible.size() > max && k < 16) continue;
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            for (BlockPos p : visible) {
                minX = Math.min(minX, p.getX());
                minY = Math.min(minY, p.getY());
                minZ = Math.min(minZ, p.getZ());
            }
            int step = Math.max(1, visible.size() / max + 1);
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
            BlockPos c =
                    new BlockPos(Math.floorDiv(p.getX(), k), Math.floorDiv(p.getY(), k), Math.floorDiv(p.getZ(), k));
            Integer y = top.get(c);
            if (y == null || p.getY() > y) {
                top.put(c, p.getY());
                cells.put(c, st);
            }
        });
        return cells;
    }

    /** Builds previews off the server thread (one at a time), then answers on the server thread. */
    /** Structures and biomes each have their own background thread: a slow structure never makes a biome wait. */
    private static final ExecutorService WORKER = worker("GuidingWind-preview"),
            BIOME_WORKER = worker("GuidingWind-biome-preview");
    /** Each player's latest request: an older one still waiting is dropped (that page was left; it is asked again on return). */
    private static final Map<UUID, String> LATEST = new ConcurrentHashMap<>();

    private static ExecutorService worker(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            t.setPriority(Thread.NORM_PRIORITY - 1);
            return t;
        });
    }

    private static final ScheduledExecutorService DELAY = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "GuidingWind-preview-queue");
        t.setDaemon(true);
        return t;
    });
    private static final Map<UUID, ArrayDeque<Long>> BUILDS = new ConcurrentHashMap<>();

    /** One more new build for this player, if their last minute allows it. */
    private static boolean takeBuild(UUID player) {
        var times = BUILDS.computeIfAbsent(player, k -> new ArrayDeque<>());
        synchronized (times) {
            long now = System.currentTimeMillis();
            while (!times.isEmpty() && now - times.peekFirst() > 60_000) times.pollFirst();
            int max;
            try {
                max = ServerConfig.MAX_BUILDS.get();
            } catch (IllegalStateException e) {
                max = 30;
            }
            if (times.size() >= max) return false;
            times.addLast(now);
            return true;
        }
    }

    /** A player left: forget their latest request. */
    public static void forget(UUID player) {
        LATEST.remove(player);
        BUILDS.remove(player);
    }

    /** Builds a preview off the server thread, then answers on the server thread. {@code player} may be null (no dropping). */
    public static void request(MinecraftServer server, String id, UUID player, Consumer<List<Long>> done) {
        if (player != null) LATEST.put(player, id);
        queue(server, id, player, done);
    }

    private static void queue(MinecraftServer server, String id, UUID player, Consumer<List<Long>> done) {
        if (!server.isRunning() || player != null && !id.equals(LATEST.get(player)))
            return; // the world closed, or the player moved on while it waited
        var exec = id.startsWith(BiomePreview.PREFIX) ? BIOME_WORKER : WORKER;
        // Per-player quota of new builds per minute: past it the request waits (a page left meanwhile is dropped).
        if (player != null && !CACHE.containsKey(id) && !takeBuild(player)) {
            DELAY.schedule(() -> queue(server, id, player, done), 2, TimeUnit.SECONDS);
            return;
        }
        exec.execute(() -> {
            if (player != null && !id.equals(LATEST.get(player)) && !CACHE.containsKey(id))
                return; // the player moved on
            List<Long> v;
            try {
                v = of(server, id);
            } catch (RuntimeException | LinkageError e) {
                v = List.of();
            }
            List<Long> result = v;
            server.execute(() -> done.accept(result));
        });
    }

    private StructurePreview() {}
}
