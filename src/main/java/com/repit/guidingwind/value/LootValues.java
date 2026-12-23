package com.repit.guidingwind.value;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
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
        Double c = cache.get(id);
        if (c != null) return c;
        if (depth > 4) return 0;
        cache.put(id, 0.0); // loop guard
        double v = 0;
        try {
            LootTable table = server.reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE, id));
            if (table != LootTable.EMPTY) {
                JsonElement json = LootTable.DIRECT_CODEC
                        .encodeStart(server.registryAccess().createSerializationContext(JsonOps.INSTANCE), table)
                        .result()
                        .orElse(null);
                if (json != null) v = table(json.getAsJsonObject(), depth);
            }
        } catch (Exception ignored) {
        }
        cache.put(id, v);
        return v;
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
        for (JsonElement e : entries) {
            JsonObject o = e.getAsJsonObject();
            double w = o.has("weight") ? o.get("weight").getAsDouble() : 1;
            weightSum += w;
            acc += w * entry(o, depth);
        }
        return weightSum > 0 ? acc / weightSum : 0;
    }

    private double entry(JsonObject o, int depth) {
        String type = o.has("type") ? o.get("type").getAsString() : "";
        double p = chance(o.getAsJsonArray("conditions"));
        double v =
                switch (type.replace("minecraft:", "")) {
                    case "item" -> itemValue(o.get("name").getAsString()) * functions(o.getAsJsonArray("functions"));
                    case "tag" -> tagValue(o.get("name").getAsString()) * functions(o.getAsJsonArray("functions"));
                    case "loot_table" -> {
                        JsonElement val = o.get("value");
                        yield val == null
                                ? 0
                                : val.isJsonPrimitive()
                                        ? value(ResourceLocation.parse(val.getAsString()), depth + 1)
                                        : table(val.getAsJsonObject(), depth + 1);
                    }
                    case "alternatives", "group", "sequence" -> {
                        double s = 0;
                        if (o.has("children"))
                            for (JsonElement c : o.getAsJsonArray("children")) s += entry(c.getAsJsonObject(), depth);
                        yield type.endsWith("alternatives")
                                        && o.getAsJsonArray("children").size() > 0
                                ? s / o.getAsJsonArray("children").size()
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
            JsonObject o = f.getAsJsonObject();
            String fn = o.has("function") ? o.get("function").getAsString().replace("minecraft:", "") : "";
            double c = chance(o.getAsJsonArray("conditions"));
            switch (fn) {
                case "set_count" -> {
                    double n = number(o.get("count"), 1);
                    count = o.has("add") && o.get("add").getAsBoolean() ? count + c * n : c * n + (1 - c) * count;
                }
                case "enchant_randomly" -> bonus *= 1 + 1.0 * c;
                case "enchant_with_levels" -> bonus *= 1 + c * number(o.get("levels"), 15) / 15.0;
                default -> {}
            }
        }
        return count * bonus;
    }

    /** Probability that conditions pass (random chances only; other conditions count as true). */
    private double chance(JsonArray conditions) {
        double p = 1;
        if (conditions == null) return 1;
        for (JsonElement c : conditions) {
            JsonObject o = c.getAsJsonObject();
            String type = o.has("condition") ? o.get("condition").getAsString().replace("minecraft:", "") : "";
            if (type.equals("random_chance")) p *= number(o.get("chance"), 1);
            else if (type.equals("random_chance_with_enchanted_bonus")) p *= number(o.get("unenchanted_chance"), 1);
        }
        return Math.max(0, Math.min(1, p));
    }

    /** Expected value of a NumberProvider (constant, uniform, binomial; else default). */
    static double number(JsonElement e, double def) {
        if (e == null) return def;
        if (e.isJsonPrimitive()) return e.getAsDouble();
        JsonObject o = e.getAsJsonObject();
        String t = o.has("type") ? o.get("type").getAsString().replace("minecraft:", "") : "uniform";
        return switch (t) {
            case "constant" -> number(o.get("value"), def);
            case "uniform" -> (number(o.get("min"), 0) + number(o.get("max"), 0)) / 2;
            case "binomial" -> number(o.get("n"), 1) * number(o.get("p"), 0.5);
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
