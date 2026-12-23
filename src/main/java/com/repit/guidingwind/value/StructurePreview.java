package com.repit.guidingwind.value;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.search.StructureSearchJob;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.jetbrains.annotations.Nullable;

/**
 * 3D preview of any structure (automatic, every mod): the whole structure generated in a fake world (see generateFull); failing that, its jigsaw start piece, read from the structure
 * template itself (its NBT: blocks and palette), each block sent as its block state (drawn with its real model). Structures
 * built without templates (strongholds, mineshafts...) have no preview. Cached per structure.
 */
public final class StructurePreview {
    static final Map<String, List<Long>> CACHE = new ConcurrentHashMap<>();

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
        // a datapack that redefines this id in another world gets its own entry
        String key = id + "#" + definition(server, id);
        List<Long> voxels = PreviewDiskCache.load(key); // built once, ever (shared by all worlds)
        if (voxels == null) {
            CUT.set(false);
            voxels = id.startsWith(BiomePreview.PREFIX)
                    ? BiomePreview.build(server, id.substring(BiomePreview.PREFIX.length()))
                    : build(server, id);
            if (CUT.get()) { // out of time (a busy computer): shown as it is, tried again next time, never kept on disk
                UNFINISHED.merge(id, 1, Integer::sum);
                if (cached != null && cached.size() >= voxels.size()) return cached;
            } else {
                UNFINISHED.remove(id);
                if (!voxels.isEmpty()) PreviewDiskCache.save(key, voxels);
            }
        } else UNFINISHED.remove(id);
        CACHE.put(id, voxels);
        return voxels;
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
            // cannot be written as JSON: "0", so its preview is not told apart from an older one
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
        for (var entry : server.registryAccess()
                .registryOrThrow(Registries.TEMPLATE_POOL)
                .entrySet()) {
            try {
                h += (entry.getKey().location() + "="
                                + StructureTemplatePool.DIRECT_CODEC
                                        .encodeStart(ops, entry.getValue())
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
        List<Long> voxels = buildBlocks(server, structureId);
        StructureStart start = START.get();
        if (!voxels.isEmpty() || start == null) return voxels;
        Map<BlockPos, BlockState> shell = new HashMap<>();
        BlockState ink = Blocks.STONE.defaultBlockState();
        for (StructurePiece piece : start.getPieces()) {
            BoundingBox box = piece.getBoundingBox();
            for (int x = box.minX(); x <= box.maxX() && shell.size() < 300_000; x++)
                for (int y = box.minY(); y <= box.maxY(); y++)
                    for (int z = box.minZ(); z <= box.maxZ(); z++)
                        if (x == box.minX()
                                || x == box.maxX()
                                || y == box.minY()
                                || y == box.maxY()
                                || z == box.minZ()
                                || z == box.maxZ()) shell.put(new BlockPos(x, y, z), ink);
        }
        if (shell.isEmpty()) return voxels;
        List<Long> out = new ArrayList<>(Voxels.pack(shell));
        out.add(SILHOUETTE);
        return out;
    }

    /** The whole structure, else its first template piece. */
    private static List<Long> buildBlocks(MinecraftServer server, String structureId) {
        try {
            ResourceLocation id = ResourceLocation.tryParse(structureId);
            Structure structure = id == null
                    ? null
                    : server.registryAccess()
                            .registryOrThrow(Registries.STRUCTURE)
                            .get(id);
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
                if (!full.isEmpty()) return Voxels.pack(full);
            } catch (RuntimeException | LinkageError ignored) { // fall back to the start piece
            }
            StructureTemplate piece = startPiece(server, structure);
            return piece == null ? List.of() : templateBlocks(piece);
        } catch (Exception e) {
            // a damaged or unusual file: no preview from it
            return List.of();
        }
    }

    /** The first template of a jigsaw structure's start pool; null if it has none. */
    private static @Nullable StructureTemplate startPiece(MinecraftServer server, Structure structure) {
        var access = server.registryAccess();
        var ops = access.createSerializationContext(JsonOps.INSTANCE);
        JsonElement json =
                Structure.DIRECT_CODEC.encodeStart(ops, structure).result().orElse(null);
        if (json == null || !json.isJsonObject() || !json.getAsJsonObject().has("start_pool")) return null;
        ResourceLocation poolId = ResourceLocation.tryParse(
                json.getAsJsonObject().get("start_pool").getAsString());
        StructureTemplatePool pool = poolId == null
                ? null
                : access.registryOrThrow(Registries.TEMPLATE_POOL).get(poolId);
        if (pool == null) return null;
        String location = firstLocation(StructureTemplatePool.DIRECT_CODEC
                .encodeStart(ops, pool)
                .result()
                .orElse(null));
        if (location == null) return null;
        return server.getStructureManager()
                .get(ResourceLocation.parse(location))
                .orElse(null);
    }

    /** A template's blocks as voxels, read from its NBT. A big one is thinned out. */
    private static List<Long> templateBlocks(StructureTemplate template) {
        CompoundTag nbt = template.save(new CompoundTag());
        int[] states = paletteStates(nbt);
        ListTag blocks = nbt.getList("blocks", Tag.TAG_COMPOUND);
        int step = Math.max(1, blocks.size() / Voxels.MAX + 1);
        List<Long> out = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i += step) {
            CompoundTag block = blocks.getCompound(i);
            int s = block.getInt("state");
            if (s < 0 || s >= states.length || states[s] < 0) continue;
            ListTag pos = block.getList("pos", Tag.TAG_INT);
            int x = pos.getInt(0), y = pos.getInt(1), z = pos.getInt(2);
            if (x > 255 || y > 255 || z > 255) continue;
            out.add((long) x | (long) y << 8 | (long) z << 16 | (long) states[s] << 24);
        }
        return out;
    }

    /** The template's palette as global block-state ids (the same on the client); -1 for what is not drawn. */
    private static int[] paletteStates(CompoundTag template) {
        ListTag palette = template.getList("palette", Tag.TAG_COMPOUND);
        if (palette.isEmpty() && template.contains("palettes"))
            palette = template.getList("palettes", Tag.TAG_LIST).getList(0);
        int[] states = new int[palette.size()];
        for (int i = 0; i < states.length; i++) {
            BlockState state = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), palette.getCompound(i));
            states[i] = notDrawn(state) ? -1 : Block.getId(state);
        }
        return states;
    }

    /** Air, and the blocks that only serve to build structures. */
    private static boolean notDrawn(BlockState state) {
        return state.isAir()
                || state.is(Blocks.STRUCTURE_VOID)
                || state.is(Blocks.JIGSAW)
                || state.is(Blocks.STRUCTURE_BLOCK);
    }

    /** First template location found in a pool's JSON (single or legacy elements, nested lists). */
    private static String firstLocation(JsonElement element) {
        if (element == null) return null;
        if (element.isJsonObject()) {
            JsonObject json = element.getAsJsonObject();
            if (json.has("location") && json.get("location").isJsonPrimitive())
                return json.get("location").getAsString();
            for (var c : json.entrySet()) {
                String r = firstLocation(c.getValue());
                if (r != null) return r;
            }
        } else if (element.isJsonArray()) {
            for (JsonElement c : element.getAsJsonArray()) {
                String r = firstLocation(c);
                if (r != null) return r;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ full structure, generated in a fake world

    /** Chunks tried in turn when a structure refuses a spot (terrain too low, water...). */
    private static final List<ChunkPos> FIXED_SPOTS = List.of(
            new ChunkPos(0, 0),
            new ChunkPos(40, 12),
            new ChunkPos(-31, 57),
            new ChunkPos(97, -64),
            new ChunkPos(-120, -88),
            new ChunkPos(200, 150),
            new ChunkPos(-260, 310),
            new ChunkPos(415, -190),
            new ChunkPos(-530, -470),
            new ChunkPos(640, 520),
            new ChunkPos(-90, 800),
            new ChunkPos(900, 60),
            new ChunkPos(-1100, 240),
            new ChunkPos(300, -1250),
            new ChunkPos(1500, 1500),
            new ChunkPos(-1800, -900));

    /** Why the last full generation gave nothing (for the logs and the diagnostic test). */
    private static final ThreadLocal<String> WHY = ThreadLocal.withInitial(() -> "");

    /** Why this thread's last full generation gave nothing. */
    public static String lastWhy() {
        return WHY.get();
    }

    /** The last valid start found (its pieces' boxes give the silhouette when nothing could be built). */
    private static final ThreadLocal<StructureStart> START = new ThreadLocal<>();

    /**
     * The whole structure as the game would build it: {@link Structure#generate} (biome check lifted) gives every
     * piece, then each piece is placed into a fake {@link WorldGenLevel} that only records the blocks set. Works for
     * jigsaw structures (all pieces) and Java-built ones (strongholds, fortresses...), from any mod. A piece that needs
     * more than a fake world can give is skipped (its blocks set so far are kept).
     */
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

    /**
     * The blocks of the first start that places some; empty if none does. Careful: where the game itself would place it (its
     * spacing rules, checked on the world's noise, no chunk loaded), so every condition of a structure that checks its own
     * spot (biome from its config, flat dry ground, height) holds. Otherwise at fixed spots, for structures with no
     * placement of their own.
     */
    private static Map<BlockPos, BlockState> attempt(MinecraftServer server, Structure structure, boolean careful) {
        List<ServerLevel> levels = new ArrayList<>();
        levels.add(server.overworld());
        for (ServerLevel level : server.getAllLevels()) if (level != server.overworld()) levels.add(level);
        // First the real biomes; then, for structures that check the biomes around them (ocean monument...), a world
        // made entirely of one of the structure's own biomes.
        List<Holder<Biome>> own = new ArrayList<>();
        structure.biomes().forEach(own::add);
        for (int pass = 0; pass <= (careful ? 0 : Math.min(3, own.size())); pass++) {
            BiomeSource forced = pass == 0 ? null : new FixedBiomeSource(own.get(pass - 1));
            for (ServerLevel level : levels) {
                List<ChunkPos> spots = careful ? realSpots(level, structure, 3) : FIXED_SPOTS;
                for (ChunkPos spot : spots) {
                    if (late()) {
                        WHY.set("out of time (" + WHY.get() + ")");
                        return Map.of();
                    }
                    StructureStart start =
                            startAt(structure, level, forced, careful ? level.getSeed() : PreviewLevel.SEED, spot);
                    if (start == null) continue;
                    if (START.get() == null) START.set(start);
                    Map<BlockPos, BlockState> blocks = place(start, level, careful);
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

    /** The structure's pieces at that chunk; null if it refuses the spot. {@code forced}: the only biome there is, or null. */
    private static @Nullable StructureStart startAt(
            Structure structure, ServerLevel level, @Nullable BiomeSource forced, long seed, ChunkPos spot) {
        var source = level.getChunkSource();
        try {
            StructureStart start = structure.generate(
                    level.registryAccess(),
                    source.getGenerator(),
                    forced != null ? forced : source.getGenerator().getBiomeSource(),
                    source.randomState(),
                    level.getServer().getStructureManager(),
                    seed,
                    spot,
                    0,
                    level,
                    biome -> true);
            return start == null || !start.isValid() || start.getPieces().isEmpty() ? null : start;
        } catch (RuntimeException e) {
            WHY.set("generate() threw " + e);
            return null;
        }
    }

    /** Builds the pieces in a fake world and gives the blocks to draw. */
    private static Map<BlockPos, BlockState> place(StructureStart start, ServerLevel level, boolean careful) {
        MinecraftServer server = level.getServer();
        Holder<Biome> plains =
                server.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS);
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        Map<Long, ProtoChunk> chunks = new HashMap<>();
        WorldGenLevel fake = careful
                ? PreviewLevel.reliefLevel(server, level, blocks, plains, chunks)
                : PreviewLevel.fakeLevel(server, level, blocks, plains, chunks);
        BoundingBox first = start.getPieces().get(0).getBoundingBox();
        BlockPos pivot = first.getCenter().atY(first.minY());
        Site site = new Site(fake, level, RandomSource.create(PreviewLevel.SEED), pivot);
        // Each piece once, in one big box (fast). If the whole structure placed nothing that way, its pieces only draw
        // the chunk they are given (terrain shapes: plateaus): it is placed again chunk by chunk, as the game does.
        site.placeWhole(start);
        if (blocks.isEmpty() && chunks.isEmpty()) site.placeByChunk(start);
        harvest(chunks, blocks);
        blocks.values().removeIf(StructurePreview::notDrawn);
        return blocks;
    }

    /** Where a structure is being built: the fake world, and what each piece asks for. */
    private record Site(WorldGenLevel fake, ServerLevel level, RandomSource random, BlockPos pivot) {
        void placeWhole(StructureStart start) {
            // Full height (and a margin): pieces that settle on the ground while placing (shipwrecks, buried treasure,
            // trail ruins...) move away from the height they were generated at, and must not be clipped.
            BoundingBox all = start.getBoundingBox();
            BoundingBox area = new BoundingBox(
                    all.minX() - 32,
                    level.getMinBuildHeight(),
                    all.minZ() - 32,
                    all.maxX() + 32,
                    level.getMaxBuildHeight(),
                    all.maxZ() + 32);
            for (StructurePiece piece : start.getPieces()) {
                if (late()) break;
                place(piece, area, new ChunkPos(pivot));
            }
        }

        void placeByChunk(StructureStart start) {
            for (StructurePiece piece : start.getPieces()) {
                BoundingBox box = piece.getBoundingBox();
                for (int cx = (box.minX() - 8) >> 4; cx <= (box.maxX() + 8) >> 4 && !late(); cx++)
                    for (int cz = (box.minZ() - 8) >> 4; cz <= (box.maxZ() + 8) >> 4 && !late(); cz++) {
                        ChunkPos chunk = new ChunkPos(cx, cz);
                        BoundingBox area = new BoundingBox(
                                chunk.getMinBlockX(),
                                level.getMinBuildHeight(),
                                chunk.getMinBlockZ(),
                                chunk.getMaxBlockX(),
                                level.getMaxBuildHeight(),
                                chunk.getMaxBlockZ());
                        place(piece, area, chunk);
                    }
            }
        }

        /** A piece that needs more than the fake world can give is skipped: the blocks it has set so far are kept. */
        private void place(StructurePiece piece, BoundingBox area, ChunkPos chunk) {
            try {
                var generator = level.getChunkSource().getGenerator();
                piece.postProcess(fake, level.structureManager(), generator, random, area, chunk, pivot);
            } catch (RuntimeException | LinkageError e) {
                WHY.set("piece " + piece.getClass().getSimpleName() + " threw " + e);
            }
        }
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
            // a placement of another mod that cannot answer here: the places found so far
        }
        return out;
    }

    /** The blocks written straight into the scratch chunks (not through the world), added to the preview. */
    private static void harvest(Map<Long, ProtoChunk> chunks, Map<BlockPos, BlockState> blocks) {
        for (var chunk : chunks.values()) {
            var sections = chunk.getSections();
            for (int i = 0; i < sections.length; i++) {
                var section = sections[i];
                if (section == null || section.hasOnlyAir()) continue;
                int by = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
                int bx = chunk.getPos().getMinBlockX(), bz = chunk.getPos().getMinBlockZ();
                for (int y = 0; y < 16; y++)
                    for (int z = 0; z < 16; z++)
                        for (int x = 0; x < 16; x++) {
                            BlockState st = section.getBlockState(x, y, z);
                            if (!st.isAir()) blocks.putIfAbsent(new BlockPos(bx + x, by + y, bz + z), st);
                        }
            }
        }
    }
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

    private StructurePreview() {}
}
