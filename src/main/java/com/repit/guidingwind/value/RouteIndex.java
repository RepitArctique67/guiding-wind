package com.repit.guidingwind.value;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.target.CompassTarget;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.neoforge.common.Tags;

/**
 * Where to find a mob or an item, deduced from the game's own data (works for any mod):
 * <ul>
 *   <li>a mob lives in the biomes whose spawn settings list it, and in the structures whose spawn
 *       overrides list it (fortress → blaze, monument → guardian...);</li>
 *   <li>an item is in the chests of the structures whose loot tables contain it (the tables found by
 *       {@link AutoPricing}), or dropped by the mobs whose loot table contains it.</li>
 * </ul>
 * The loot part is built in the background once prices are ready; spawn queries are cheap and live.
 */
public final class RouteIndex {

    private static volatile Map<Item, Set<ResourceLocation>> itemStructures = Map.of();
    private static volatile Map<Item, Set<EntityType<?>>> itemMobs = Map.of();
    private static volatile boolean ready;

    /** Server stopped: the next world has its own. */
    static void clear() {
        ready = false;
        itemStructures = Map.of();
        itemMobs = Map.of();
        mobWorth = Map.of();
        basicWorth = 1;
    }

    public static boolean ready() {
        return ready;
    }

    /** Structures (ids) whose chests can contain this item. */
    public static Set<ResourceLocation> structuresWithItem(Item item) {
        return itemStructures.getOrDefault(item, Set.of());
    }

    /** Mobs whose drops can contain this item. */
    public static Set<EntityType<?>> mobsDropping(Item item) {
        return itemMobs.getOrDefault(item, Set.of());
    }

    /** Biomes of this level where the mob spawns naturally. */
    public static List<Holder<Biome>> biomesWithMob(ServerLevel level, EntityType<?> type) {
        List<Holder<Biome>> out = new ArrayList<>();
        var catalog = TargetCatalog.get(level); // what the server hides stays hidden
        for (Holder<Biome> biome :
                level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes()) {
            if (!catalog.contains(CompassTarget.Kind.BIOME, biome)) continue;
            var settings = biome.value().getMobSettings();
            for (MobCategory c : MobCategory.values()) {
                if (settings.getMobs(c).unwrap().stream().anyMatch(d -> d.type == type)) {
                    out.add(biome);
                    break;
                }
            }
        }
        return out;
    }

    /** Structures of this level whose spawn overrides list the mob. */
    public static List<Holder<Structure>> structuresWithMob(ServerLevel level, EntityType<?> type) {
        List<Holder<Structure>> out = new ArrayList<>();
        var catalog = TargetCatalog.get(level);
        for (var set : level.getChunkSource().getGeneratorState().possibleStructureSets()) {
            for (var entry : set.value().structures()) {
                var overrides = entry.structure().value().spawnOverrides();
                if (overrides.values().stream()
                                .anyMatch(o -> o.spawns().unwrap().stream().anyMatch(d -> d.type == type))
                        && !out.contains(entry.structure())
                        && catalog.contains(CompassTarget.Kind.STRUCTURE, entry.structure()))
                    out.add(entry.structure());
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ price of tracking a mob, in health

    /** Expected value of each mob's drops (same item values as the hunting board: recipes decomposed into parts). */
    private static volatile Map<EntityType<?>, Double> mobWorth = Map.of();
    /** Worth of a "basic animal": the median of the passive mobs that drop something. Costs half a heart. */
    private static volatile double basicWorth = 1;

    public static final int MIN_HP = 1, MAX_HP = 19, BOSS_HP = 12;

    /**
     * Health points (1 = half a heart) it costs to track this mob from the Bestiary: half a heart for a
     * basic animal, plus half a heart each time the value of its drops doubles, up to 9.5 hearts.
     * Bosses (any mod's, through the common {@code c:bosses} tag) cost at least 6 hearts, since
     * some drop little through their loot table (the dragon's egg and XP are not in it).
     */
    public static int trackingCost(EntityType<?> type) {
        double w = mobWorth.getOrDefault(type, 0.0);
        int hp = MIN_HP;
        if (w > basicWorth) hp += (int) Math.round(Math.log(w / basicWorth) / Math.log(2));
        if (isBoss(type)) hp = Math.max(hp, BOSS_HP);
        return Math.max(MIN_HP, Math.min(MAX_HP, hp));
    }

    public static boolean isBoss(EntityType<?> type) {
        return type.is(Tags.EntityTypes.BOSSES);
    }

    /** Background thread, after auto-pricing: reads the chest tables of every priced structure and every mob's drops. */
    static void build(MinecraftServer server, BooleanSupplier wanted) {
        try {
            long t0 = System.currentTimeMillis();
            if (!ItemValues.ready()) ItemValues.compute(server); // prices loaded from the world save skip it
            LootValues loot = new LootValues(server);
            Map<EntityType<?>, Double> worth = new HashMap<>();
            List<Double> basic = new ArrayList<>();
            for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                ResourceKey<LootTable> key = type.getDefaultLootTable();
                if (key == null || type.getCategory() == MobCategory.MISC) continue;
                double value;
                try {
                    value = loot.value(key.location());
                } catch (RuntimeException | LinkageError e) { // this creature only
                    GuidingWind.LOGGER.warn("Drops of {} unreadable", key.location(), e);
                    continue;
                }
                worth.put(type, value);
                if (type.getCategory() == MobCategory.CREATURE && value > 0) basic.add(value);
            }
            Collections.sort(basic);
            if (!wanted.getAsBoolean()) return; // another world since
            basicWorth = basic.isEmpty() ? 1 : Math.max(1e-3, basic.get(basic.size() / 2));
            mobWorth = worth;
            Walker walker = new Walker(server);
            Map<Item, Set<ResourceLocation>> byItem = new HashMap<>();
            AutoPricing.structures().forEach((id, info) -> {
                for (ResourceLocation table : info.tables()) {
                    for (Item item : walker.items(table))
                        byItem.computeIfAbsent(item, k -> new HashSet<>()).add(id);
                }
            });
            Map<Item, Set<EntityType<?>>> byMob = new HashMap<>();
            for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                ResourceKey<LootTable> key = type.getDefaultLootTable();
                if (key == null) continue;
                for (Item item : walker.items(key.location()))
                    byMob.computeIfAbsent(item, k -> new HashSet<>()).add(type);
            }
            if (!wanted.getAsBoolean()) return;
            itemStructures = byItem;
            itemMobs = byMob;
            ready = true;
            GuidingWind.LOGGER.info(
                    "Guiding Wind route index ready: {} items in structure chests, {} in mob drops, {} ms",
                    byItem.size(),
                    byMob.size(),
                    System.currentTimeMillis() - t0);
        } catch (Throwable t) {
            GuidingWind.LOGGER.warn("Guiding Wind route index failed (mission routes by item disabled)", t);
        }
    }

    /** Collects the item ids of a loot table, following nested tables (depth-limited). */
    private static final class Walker {
        private final MinecraftServer server;
        private final Map<ResourceLocation, Set<Item>> cache = new HashMap<>();

        Walker(MinecraftServer server) {
            this.server = server;
        }

        Set<Item> items(ResourceLocation id) {
            return items(id, 0);
        }

        private Set<Item> items(ResourceLocation id, int depth) {
            Set<Item> cached = cache.get(id);
            if (cached != null) return cached;
            if (depth > 4) return Set.of();
            cache.put(id, Set.of()); // loop guard
            Set<Item> out = new HashSet<>();
            try {
                LootTable table =
                        server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, id));
                if (table != LootTable.EMPTY) {
                    JsonElement json = LootTable.DIRECT_CODEC
                            .encodeStart(server.registryAccess().createSerializationContext(JsonOps.INSTANCE), table)
                            .result()
                            .orElse(null);
                    if (json != null) walk(json, out, depth);
                }
            } catch (Exception e) {
                GuidingWind.LOGGER.debug("Loot table {} could not be read, it leads to nothing: {}", id, e.toString());
            }
            cache.put(id, out);
            return out;
        }

        private void walk(JsonElement element, Set<Item> out, int depth) {
            if (element.isJsonArray()) {
                for (JsonElement c : (JsonArray) element) walk(c, out, depth);
            } else if (element.isJsonObject()) {
                JsonObject json = element.getAsJsonObject();
                String type = json.has("type") && json.get("type").isJsonPrimitive()
                        ? json.get("type").getAsString()
                        : "";
                if (type.endsWith("item")
                        && json.has("name")
                        && json.get("name").isJsonPrimitive()) {
                    ResourceLocation rl =
                            ResourceLocation.tryParse(json.get("name").getAsString());
                    if (rl != null) BuiltInRegistries.ITEM.getOptional(rl).ifPresent(out::add);
                } else if (type.endsWith("loot_table") && json.has("value")) {
                    JsonElement v = json.get("value");
                    if (v.isJsonPrimitive()) {
                        ResourceLocation rl = ResourceLocation.tryParse(v.getAsString());
                        if (rl != null) out.addAll(items(rl, depth + 1));
                    } else {
                        walk(v, out, depth + 1); // inline table
                    }
                }
                for (Map.Entry<String, JsonElement> c : json.entrySet()) {
                    if (c.getKey().equals("entries")
                            || c.getKey().equals("pools")
                            || c.getKey().equals("children")) walk(c.getValue(), out, depth);
                }
            }
        }
    }

    private RouteIndex() {}
}
