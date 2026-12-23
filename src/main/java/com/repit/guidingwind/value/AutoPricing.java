package com.repit.guidingwind.value;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.guide.XpEconomy;
import com.repit.guidingwind.search.SearchScheduler;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.target.CompassTarget;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import org.jetbrains.annotations.Nullable;

/**
 * Automatic hunting-board prices for ANY structure and biome, computed once per server start on a
 * background thread:
 * <ul>
 *   <li>structure loot value = expected value of its chests' loot tables, found by scanning its
 *       jigsaw templates (NBT "LootTable" of any container), else by matching loot table names;</li>
 *   <li>structure rarity = mean distance between two occurrences (placement spacing, frequency,
 *       share of the structure set, and how much of the world its biomes cover);</li>
 *   <li>biome rarity = frequency measured by sampling the world's real biome source.</li>
 * </ul>
 * Prices are calibrated on vanilla anchors (shipwreck → 3, end city → 35) so modded structures
 * land on the same scale. Results feed {@link com.repit.guidingwind.guide.XpEconomy}.
 */
public final class AutoPricing {

    public record StructureInfo(
            double lootValue, double meanDistance, List<ResourceLocation> tables, String source, int price) {}

    private static volatile Map<ResourceLocation, StructureInfo> structures = Map.of();
    private static volatile Map<ResourceKey<Level>, Map<ResourceLocation, Integer>> biomePrices = Map.of();
    private static volatile boolean ready;
    /** Biomes actually met when sampling each dimension's generator (TerraBlender / Biolith inject theirs here). */
    private static volatile Map<ResourceKey<Level>, Set<ResourceLocation>> sampled = Map.of();

    public static Set<ResourceLocation> sampledBiomes(ResourceKey<Level> dim) {
        return sampled.getOrDefault(dim, Set.of());
    }

    public static boolean ready() {
        return ready;
    }

    public static @Nullable StructureInfo structure(ResourceLocation id) {
        return structures.get(id);
    }

    public static Map<ResourceLocation, StructureInfo> structures() {
        return structures;
    }

    static Map<ResourceKey<Level>, Map<ResourceLocation, Integer>> biomePricesView() {
        return biomePrices;
    }

    static Map<ResourceKey<Level>, Set<ResourceLocation>> sampledView() {
        return sampled;
    }

    /** Which computation counts: one still running for a world that was left, or started before a reload, publishes nothing. */
    private static final AtomicInteger RUN = new AtomicInteger();

    /** Server stopping: these prices are those of its world. */
    public static void clear() {
        RUN.incrementAndGet();
        ready = false;
        structures = Map.of();
        biomePrices = Map.of();
        sampled = Map.of();
        ItemValues.clear();
        RouteIndex.clear();
    }

    /** Auto price of a biome in a dimension, or -1 if unknown. */
    public static int biome(ResourceKey<Level> dim, ResourceLocation id) {
        var m = biomePrices.get(dim);
        if (m == null) return -1;
        return m.getOrDefault(id, -1);
    }

    /**
     * Server thread. On server start ({@code useSaved}), the prices saved with the world are used at
     * once if nothing they depend on has changed (see {@link PriceCache}); otherwise, and after a
     * datapack reload, everything is computed in the background and saved for next time.
     */
    public static void start(MinecraftServer server, boolean useSaved) {
        if (useSaved) clear(); // another world
        ready = false;
        final int mine = RUN.incrementAndGet();
        BooleanSupplier wanted = () -> RUN.get() == mine;
        String fingerprint;
        try {
            fingerprint = PriceCache.fingerprint(server);
            PriceCache saved =
                    useSaved && !Boolean.getBoolean("guidingwind.dumpPrices") ? PriceCache.read(server) : null;
            if (saved != null && fingerprint.equals(saved.fingerprint)) {
                structures = saved.structures;
                biomePrices = saved.biomePrices;
                sampled = saved.sampled;
                calibration = saved.calibration;
                TargetCatalog.clear();
                ready = true;
                GuidingWind.LOGGER.info(
                        "Guiding Wind auto-pricing loaded from the world save: {} structures", structures.size());
                SearchScheduler.executor().execute(() -> RouteIndex.build(server, wanted));
                return;
            }
        } catch (Throwable t) {
            GuidingWind.LOGGER.warn("Guiding Wind saved prices unreadable, recomputing", t);
            fingerprint = null;
        }
        final String fp = fingerprint;
        SearchScheduler.executor().execute(() -> {
            long t0 = System.currentTimeMillis();
            try {
                try {
                    ItemValues.compute(server);
                } catch (RuntimeException | LinkageError e) {
                    GuidingWind.LOGGER.warn("Item values not computed, their rarity is used", e);
                }
                Map<ResourceKey<Level>, Map<ResourceLocation, Double>> biomeFreq = new HashMap<>();
                for (ServerLevel level : server.getAllLevels()) {
                    try {
                        biomeFreq.put(level.dimension(), sampleBiomes(level));
                    } catch (RuntimeException | LinkageError e) { // this dimension only
                        GuidingWind.LOGGER.warn(
                                "Biomes of {} not sampled", level.dimension().location(), e);
                    }
                }
                Map<ResourceLocation, StructureInfo> found = computeStructures(server, biomeFreq);
                if (!wanted.getAsBoolean()) return;
                structures = found;
                Map<ResourceKey<Level>, Map<ResourceLocation, Integer>> bp = new HashMap<>();
                biomeFreq.forEach((dim, freq) -> {
                    Map<ResourceLocation, Integer> prices = new HashMap<>();
                    freq.forEach((b, f) -> prices.put(b, biomePrice(f)));
                    bp.put(dim, prices);
                });
                biomePrices = bp;
                Map<ResourceKey<Level>, Set<ResourceLocation>> seen = new HashMap<>();
                biomeFreq.forEach((dim, freq) -> {
                    Set<ResourceLocation> s = new HashSet<>();
                    freq.forEach((b, f) -> {
                        if (f > 0) s.add(b);
                    });
                    seen.put(dim, s);
                });
                sampled = seen;
                TargetCatalog.clear(); // rebuild the board with the sampled biomes
                ready = true;
                if (fp != null) {
                    var st = structures;
                    var b = biomePrices;
                    var sm = sampled;
                    var cal = calibration;
                    server.execute(() -> PriceCache.write(server, fp, cal, st, b, sm)); // saved with the world
                }
                GuidingWind.LOGGER.info(
                        "Guiding Wind auto-pricing ready: {} structures, {} ms",
                        structures.size(),
                        System.currentTimeMillis() - t0);
                RouteIndex.build(server, wanted); // mission routes by item, from the same loot tables
                GuidingWind.LOGGER.info("Guiding Wind calibration: {}", calibration);
                if (Boolean.getBoolean("guidingwind.dumpPrices")) { // dev calibration
                    structures.entrySet().stream()
                            .sorted(Map.Entry.comparingByKey())
                            .forEach(e -> GuidingWind.LOGGER.info(
                                    "[dump] {} price={} loot={} dist={} src={} tables={}",
                                    e.getKey(),
                                    e.getValue().price(),
                                    Math.round(e.getValue().lootValue()),
                                    Math.round(e.getValue().meanDistance()),
                                    e.getValue().source(),
                                    e.getValue().tables().size()));
                    biomePrices.forEach((d, m) -> m.forEach(
                            (b, p) -> GuidingWind.LOGGER.info("[dump-biome] {} {} price={}", d.location(), b, p)));
                    var ow = server.overworld();
                    var cat = TargetCatalog.get(ow).all();
                    GuidingWind.LOGGER.info(
                            "[dump-catalog] overworld targets={} biomes={} modded biomes={}",
                            cat.size(),
                            cat.stream()
                                    .filter(t -> t.kind() == CompassTarget.Kind.BIOME)
                                    .count(),
                            cat.stream()
                                    .filter(t -> t.kind() == CompassTarget.Kind.BIOME
                                            && !t.id().getNamespace().equals("minecraft"))
                                    .count());
                }
            } catch (Throwable t) {
                GuidingWind.LOGGER.warn("Guiding Wind auto-pricing failed, using keyword prices", t);
                // the missions do not need the prices
                if (wanted.getAsBoolean() && !RouteIndex.ready()) RouteIndex.build(server, wanted);
            }
        });
    }

    // ---------------------------------------------------------------- structures

    private static Map<ResourceLocation, StructureInfo> computeStructures(
            MinecraftServer server, Map<ResourceKey<Level>, Map<ResourceLocation, Double>> biomeFreq) {
        var access = server.registryAccess();
        var structureReg = access.registryOrThrow(Registries.STRUCTURE);
        LootValues loot = new LootValues(server);
        Collection<ResourceLocation> lootIds = server.reloadableRegistries().getKeys(Registries.LOOT_TABLE);

        // Placement info per structure: spacing (chunks), frequency, share in its set.
        Map<ResourceLocation, double[]> placement = new HashMap<>(); // {meanDistanceBlocks}
        for (StructureSet set : access.registryOrThrow(Registries.STRUCTURE_SET)) {
            int total = set.structures().stream()
                    .mapToInt(StructureSet.StructureSelectionEntry::weight)
                    .sum();
            StructurePlacement placed = set.placement();
            double area; // blocks² per occurrence of ANY structure of the set
            if (placed instanceof RandomSpreadStructurePlacement rs) {
                double freq = frequency(server, placed);
                area = Math.pow(rs.spacing() * 16.0, 2) / Math.max(1.0E-4, freq);
            } else if (placed instanceof ConcentricRingsStructurePlacement) {
                area = Math.pow(1500, 2); // strongholds: ~1 per 1.5 km around spawn
            } else {
                area = Math.pow(32 * 16.0, 2);
            }
            for (var e : set.structures()) {
                ResourceLocation id =
                        e.structure().unwrapKey().map(ResourceKey::location).orElse(null);
                if (id == null) continue;
                double share = total > 0 ? e.weight() / (double) total : 1;
                double cover = biomeCoverage(e.structure().value(), biomeFreq);
                double a = area / Math.max(1.0E-4, share) / Math.max(0.01, cover);
                placement.merge(id, new double[] {Math.sqrt(a)}, (x, y) -> x[0] < y[0] ? x : y);
            }
        }

        Map<ResourceLocation, double[]> raw = new HashMap<>(); // id -> {lootValue, meanDistance}
        Map<ResourceLocation, List<ResourceLocation>> tablesOf = new HashMap<>();
        Map<ResourceLocation, String> sourceOf = new HashMap<>();
        for (var structure : structureReg.holders().toList()) {
            ResourceLocation id = structure.key().location();
            Set<ResourceLocation> tables = new LinkedHashSet<>();
            String source = "templates";
            try {
                scanJigsaw(server, structure.value(), tables);
            } catch (Exception e) {
                GuidingWind.LOGGER.debug("The loot of a structure could not be read: {}", e.toString());
            }
            if (tables.isEmpty()) {
                source = "names";
                matchByName(id, lootIds, tables);
            }
            if (tables.isEmpty()) source = "none";
            double value = 0;
            try {
                value = lootValue(loot, tables);
            } catch (RuntimeException | LinkageError e) { // this structure only
                GuidingWind.LOGGER.warn("Loot of {} unreadable", id, e);
            }
            double dist = placement.containsKey(id) ? placement.get(id)[0] : 512;
            raw.put(id, new double[] {value, dist});
            tablesOf.put(id, List.copyOf(tables));
            sourceOf.put(id, source);
        }

        // Calibration: fit  price = a + b·ln(worth) (mean + spread matching)  on the hand-made vanilla table,
        // so modded structures land on the scale the player approved.
        double sx = 0, sy = 0, sxx = 0, syy = 0, sxy = 0;
        int n = 0;
        for (var entry : raw.entrySet()) {
            if (!entry.getKey().getNamespace().equals("minecraft")) continue;
            double w = worth(entry.getValue());
            Integer ref = vanillaPrice(entry.getKey().getPath());
            if (w <= 0 || ref == null) continue;
            double x = Math.log(w);
            sx += x;
            sy += ref;
            sxx += x * x;
            syy += (double) ref * ref;
            sxy += x * ref;
            n++;
        }
        // Same mean and spread as the hand-made table (a plain regression would squash the range).
        double vx = n * sxx - sx * sx, vy = n * syy - sy * sy, cov = n * sxy - sx * sy;
        double slope = n >= 4 && vx > 0 && cov > 0 ? Math.sqrt(vy / vx) : 0;
        double intercept = n >= 4 ? (sy - slope * sx) / n : 0;
        if (!(slope > 0)) { // fallback scale
            slope = 6;
            intercept = -30;
        }
        calibration = String.format("price = %.1f + %.2f ln(worth), %d vanilla points", intercept, slope, n);
        Map<ResourceLocation, StructureInfo> out = new HashMap<>();
        for (var measured : raw.entrySet()) {
            double w = worth(measured.getValue());
            int price = 0;
            if (w > 0) {
                price = (int) Math.round(intercept + slope * Math.log(w));
                price = Math.max(1, Math.min(40, price));
            }
            out.put(
                    measured.getKey(),
                    new StructureInfo(
                            measured.getValue()[0],
                            measured.getValue()[1],
                            tablesOf.get(measured.getKey()),
                            sourceOf.get(measured.getKey()),
                            price));
        }
        return out;
    }

    public static volatile String calibration = "";

    private static Integer vanillaPrice(String path) {
        for (var e : XpEconomy.VANILLA.entrySet()) if (path.startsWith(e.getKey())) return e.getValue();
        return null;
    }

    /** Loot value scaled by rarity (√ of mean distance relative to 1 km): rare places are worth more. */
    private static double worth(@Nullable double[] r) {
        if (r == null || r[0] <= 0) return 0;
        return r[0] * Math.pow(Math.max(64, r[1]) / 1000.0, 0.25);
    }

    /** Best chest dominates, the others add a little (a village has many poor chests). */
    private static double lootValue(LootValues loot, Set<ResourceLocation> tables) {
        List<Double> vals = new ArrayList<>();
        for (ResourceLocation t : tables) vals.add(loot.value(t));
        if (vals.isEmpty()) return 0;
        vals.sort(Comparator.reverseOrder());
        double v = vals.get(0);
        for (int i = 1; i < vals.size(); i++) v += vals.get(i) * 0.25;
        return v;
    }

    /** Reads placement frequency through the codec (the getter is protected). */
    private static double frequency(MinecraftServer server, StructurePlacement p) {
        try {
            JsonElement j = StructurePlacement.CODEC
                    .encodeStart(server.registryAccess().createSerializationContext(JsonOps.INSTANCE), p)
                    .result()
                    .orElse(null);
            if (j != null && j.getAsJsonObject().has("frequency"))
                return j.getAsJsonObject().get("frequency").getAsDouble();
        } catch (Exception ignored) {
            // a placement that cannot be written as JSON: as frequent as the others
        }
        return 1;
    }

    /** Fraction of the world covered by the structure's allowed biomes (max over dimensions). */
    private static double biomeCoverage(
            Structure structure, Map<ResourceKey<Level>, Map<ResourceLocation, Double>> biomeFreq) {
        double best = 0;
        for (var freq : biomeFreq.values()) {
            double c = 0;
            for (Holder<Biome> b : structure.biomes()) {
                var key = b.unwrapKey();
                if (key.isPresent()) c += freq.getOrDefault(key.get().location(), 0.0);
            }
            best = Math.max(best, c);
        }
        return best <= 0 ? 0.05 : best;
    }

    /** Walks jigsaw pools → templates → containers' "LootTable" and nested pools (jigsaw blocks). */
    private static void scanJigsaw(MinecraftServer server, Structure structure, Set<ResourceLocation> tables) {
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        JsonElement sj =
                Structure.DIRECT_CODEC.encodeStart(ops, structure).result().orElse(null);
        if (sj == null || !sj.getAsJsonObject().has("start_pool")) return;
        var poolReg = server.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL);
        Deque<ResourceLocation> pools = new ArrayDeque<>();
        Set<ResourceLocation> seenPools = new HashSet<>(), seenTemplates = new HashSet<>();
        pools.add(ResourceLocation.parse(sj.getAsJsonObject().get("start_pool").getAsString()));
        while (!pools.isEmpty() && seenTemplates.size() < 300) {
            ResourceLocation pid = pools.poll();
            if (!seenPools.add(pid)) continue;
            StructureTemplatePool pool = poolReg.get(pid);
            if (pool == null) continue;
            JsonElement pj = StructureTemplatePool.DIRECT_CODEC
                    .encodeStart(ops, pool)
                    .result()
                    .orElse(null);
            if (pj == null) continue;
            List<String> locations = new ArrayList<>();
            collectLocations(pj, locations);
            for (String loc : locations) {
                ResourceLocation tid = ResourceLocation.tryParse(loc);
                if (tid == null || !seenTemplates.add(tid)) continue;
                server.getStructureManager().get(tid).ifPresent(tpl -> {
                    CompoundTag nbt = tpl.save(new CompoundTag());
                    ListTag blocks = nbt.getList("blocks", Tag.TAG_COMPOUND);
                    for (int i = 0; i < blocks.size(); i++) {
                        CompoundTag block = blocks.getCompound(i);
                        if (!block.contains("nbt")) continue;
                        CompoundTag be = block.getCompound("nbt");
                        if (be.contains("LootTable")) {
                            ResourceLocation lt = ResourceLocation.tryParse(be.getString("LootTable"));
                            if (lt != null) tables.add(lt);
                        }
                        if (be.contains("pool")) { // jigsaw block: more pieces
                            ResourceLocation np = ResourceLocation.tryParse(be.getString("pool"));
                            if (np != null) pools.add(np);
                        }
                    }
                });
            }
        }
    }

    private static void collectLocations(JsonElement element, List<String> out) {
        if (element.isJsonObject()) {
            JsonObject json = element.getAsJsonObject();
            if (json.has("location") && json.get("location").isJsonPrimitive())
                out.add(json.get("location").getAsString());
            for (var en : json.entrySet()) collectLocations(en.getValue(), out);
        } else if (element.isJsonArray()) {
            for (JsonElement c : element.getAsJsonArray()) collectLocations(c, out);
        }
    }

    /** Vanilla structures whose loot tables use another name. */
    private static final Map<String, String> ALIASES = Map.of(
            "minecraft:fortress",
            "nether_bridge",
            "minecraft:jungle_pyramid",
            "jungle_temple",
            "minecraft:ocean_ruin_cold",
            "underwater_ruin",
            "minecraft:ocean_ruin_warm",
            "underwater_ruin");

    /** Loot tables of the same namespace under chests/ or archaeology/ whose path contains the structure name. */
    private static void matchByName(
            ResourceLocation id, Collection<ResourceLocation> lootIds, Set<ResourceLocation> out) {
        String path = id.getPath().substring(id.getPath().lastIndexOf('/') + 1);
        path = ALIASES.getOrDefault(id.toString(), path);
        String first = path.split("_")[0];
        for (ResourceLocation lt : lootIds) {
            if (!lt.getNamespace().equals(id.getNamespace())) continue;
            String p = lt.getPath();
            if (!(p.startsWith("chests/") || p.startsWith("archaeology/") || p.contains("/chests/"))) continue;
            if (p.contains(path) || (first.length() >= 5 && p.contains(first))) out.add(lt);
        }
    }

    // ---------------------------------------------------------------- biomes

    /** Frequency of each biome: 128×128 samples, 64 blocks apart, at surface and cave depth. */
    private static Map<ResourceLocation, Double> sampleBiomes(ServerLevel level) {
        BiomeSource source = level.getChunkSource().getGenerator().getBiomeSource();
        Climate.Sampler sampler = level.getChunkSource().randomState().sampler();
        if (level.dimension() == Level.OVERWORLD && source.possibleBiomes().size() <= 2) {
            // Flat / void / single-biome world: measure rarity on the standard overworld generator instead.
            var access = level.registryAccess();
            var preset = access.registryOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                    .getHolder(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
            if (preset.isPresent()) {
                source = MultiNoiseBiomeSource.createFromPreset(preset.get());
                sampler = RandomState.create(access.asGetterLookup(), NoiseGeneratorSettings.OVERWORLD, level.getSeed())
                        .sampler();
            }
        }
        Map<ResourceLocation, Double> count = new HashMap<>();
        int n = 0;
        int[] ys = {64, -20};
        var spawn = level.getSharedSpawnPos();
        for (int i = -64; i < 64; i++)
            for (int j = -64; j < 64; j++) {
                for (int y : ys) {
                    if (y < level.getMinBuildHeight() || y >= level.getMaxBuildHeight()) continue;
                    Holder<Biome> biome = source.getNoiseBiome(
                            QuartPos.fromBlock(spawn.getX() + i * 64),
                            QuartPos.fromBlock(y),
                            QuartPos.fromBlock(spawn.getZ() + j * 64),
                            sampler);
                    var key = biome.unwrapKey();
                    if (key.isPresent()) count.merge(key.get().location(), 1.0, Double::sum);
                    n++;
                }
            }
        final int total = Math.max(1, n);
        count.replaceAll((k, v) -> v / total);
        for (Holder<Biome> b : source.possibleBiomes())
            b.unwrapKey().ifPresent(k -> count.putIfAbsent(k.location(), 0.0));
        return count;
    }

    /** Common biomes are free; rare ones cost more (≈ 1.2 × log2(5% / frequency)), up to 15. */
    private static int biomePrice(double freq) {
        if (freq <= 0) return 12;
        return (int) Math.max(0, Math.min(15, Math.round(1.2 * (Math.log(0.05 / freq) / Math.log(2)))));
    }

    private AutoPricing() {}
}
