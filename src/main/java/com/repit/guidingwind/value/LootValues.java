package com.repit.guidingwind.value;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.repit.guidingwind.GuidingWind;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.storage.loot.LootTable;

/**
 * Expected value of one roll of a loot table (what one chest gives on average), for any mod: the
 * table is encoded to JSON with the game's own codec, then pools / entries / weights / counts /
 * chances / enchantments are read from the JSON. No reflection, works for every data-driven table.
 */
public final class LootValues {
    private final MinecraftServer server;
    private final Map<ResourceLocation, Double> cache = new HashMap<>();

    LootValues(MinecraftServer server) {
        this.server = server;
    }

    public double value(ResourceLocation id) {
        return value(id, 0);
    }

    private double value(ResourceLocation id, int depth) {
        Double cached = cache.get(id);
        if (cached != null) return cached;
        if (depth > 4) return 0;
        cache.put(id, 0.0); // loop guard
        double value = 0;
        try {
            LootTable table = server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, id));
            if (table != LootTable.EMPTY) {
                JsonElement json = LootTable.DIRECT_CODEC
                        .encodeStart(server.registryAccess().createSerializationContext(JsonOps.INSTANCE), table)
                        .result()
                        .orElse(null);
                if (json != null) value = table(json.getAsJsonObject(), depth);
            }
        } catch (Exception e) {
            GuidingWind.LOGGER.debug("Loot table {} could not be read, it counts for nothing: {}", id, e.toString());
        }
        cache.put(id, value);
        return value;
    }

    private double table(JsonObject t, int depth) {
        double total = 0;
        if (t.has("pools")) for (JsonElement p : t.getAsJsonArray("pools")) total += pool(p.getAsJsonObject(), depth);
        return total;
    }

    private double pool(JsonObject p, int depth) {
        double rolls = number(p.get("rolls"), 1) + number(p.get("bonus_rolls"), 0) * 0.0;
        rolls *= chance(p.getAsJsonArray("conditions"));
        if (!p.has("entries")) return 0;
        return rolls * entries(p.getAsJsonArray("entries"), depth);
    }

    /** One pick among weighted entries: Σ weight/total × value. */
    private double entries(JsonArray entries, int depth) {
        double weightSum = 0, acc = 0;
        for (JsonElement element : entries) {
            JsonObject json = element.getAsJsonObject();
            double w = json.has("weight") ? json.get("weight").getAsDouble() : 1;
            weightSum += w;
            acc += w * entry(json, depth);
        }
        return weightSum > 0 ? acc / weightSum : 0;
    }

    private double entry(JsonObject json, int depth) {
        String type = json.has("type") ? json.get("type").getAsString() : "";
        double p = chance(json.getAsJsonArray("conditions"));
        double v =
                switch (type.replace("minecraft:", "")) {
                    case "item" -> itemValue(json.get("name").getAsString())
                            * functions(json.getAsJsonArray("functions"));
                    case "tag" -> tagValue(json.get("name").getAsString())
                            * functions(json.getAsJsonArray("functions"));
                    case "loot_table" -> {
                        JsonElement val = json.get("value");
                        yield val == null
                                ? 0
                                : val.isJsonPrimitive()
                                        ? value(ResourceLocation.parse(val.getAsString()), depth + 1)
                                        : table(val.getAsJsonObject(), depth + 1);
                    }
                    case "alternatives", "group", "sequence" -> {
                        double s = 0;
                        if (json.has("children"))
                            for (JsonElement c : json.getAsJsonArray("children"))
                                s += entry(c.getAsJsonObject(), depth);
                        yield type.endsWith("alternatives")
                                        && json.getAsJsonArray("children").size() > 0
                                ? s / json.getAsJsonArray("children").size()
                                : s;
                    }
                    default -> 0; // empty, dynamic...
                };
        return p * v;
    }

    /** Multiplier from functions: expected count, enchantment bonus. */
    private double functions(JsonArray fns) {
        double count = 1, bonus = 1;
        if (fns == null) return 1;
        for (JsonElement f : fns) {
            JsonObject json = f.getAsJsonObject();
            String fn =
                    json.has("function") ? json.get("function").getAsString().replace("minecraft:", "") : "";
            double chance = chance(json.getAsJsonArray("conditions"));
            switch (fn) {
                case "set_count" -> {
                    double n = number(json.get("count"), 1);
                    count = json.has("add") && json.get("add").getAsBoolean()
                            ? count + chance * n
                            : chance * n + (1 - chance) * count;
                }
                case "enchant_randomly" -> bonus *= 1 + 1.0 * chance;
                case "enchant_with_levels" -> bonus *= 1 + chance * number(json.get("levels"), 15) / 15.0;
                default -> {}
            }
        }
        return count * bonus;
    }

    /** Probability that conditions pass (random chances only; other conditions count as true). */
    private double chance(JsonArray conditions) {
        double chance = 1;
        if (conditions == null) return 1;
        for (JsonElement child : conditions) {
            JsonObject json = child.getAsJsonObject();
            String type =
                    json.has("condition") ? json.get("condition").getAsString().replace("minecraft:", "") : "";
            if (type.equals("random_chance")) chance *= number(json.get("chance"), 1);
            else if (type.equals("random_chance_with_enchanted_bonus"))
                chance *= number(json.get("unenchanted_chance"), 1);
        }
        return Math.max(0, Math.min(1, chance));
    }

    /** Expected value of a NumberProvider (constant, uniform, binomial; else default). */
    static double number(JsonElement element, double def) {
        if (element == null) return def;
        if (element.isJsonPrimitive()) return element.getAsDouble();
        JsonObject json = element.getAsJsonObject();
        String t = json.has("type") ? json.get("type").getAsString().replace("minecraft:", "") : "uniform";
        return switch (t) {
            case "constant" -> number(json.get("value"), def);
            case "uniform" -> (number(json.get("min"), 0) + number(json.get("max"), 0)) / 2;
            case "binomial" -> number(json.get("n"), 1) * number(json.get("p"), 0.5);
            default -> def;
        };
    }

    private static double itemValue(String id) {
        return BuiltInRegistries.ITEM
                .getOptional(ResourceLocation.parse(id))
                .map(ItemValues::get)
                .orElse(0.0);
    }

    private static double tagValue(String id) {
        double s = 0;
        int n = 0;
        for (Holder<Item> h :
                BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, ResourceLocation.parse(id)))) {
            s += ItemValues.get(h.value());
            n++;
        }
        return n == 0 ? 0 : s / n;
    }
}
