package com.repit.guidingwind.value;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

/**
 * An "EMC-like" value for every item, vanilla or modded, since Minecraft has none:
 * 1) base values for raw resources (common c: tags + a few rare vanilla items),
 * 2) propagated through every recipe (crafted item = sum of ingredients / count, cheapest recipe wins),
 * 3) fallback on the item's Rarity. Computed once per server start, off the server thread.
 */
public final class ItemValues {

    /** Base values. Keys: "#tag" or "item id". Unit ~ one iron ingot = 8. */
    public static final Map<String, Double> BASE = new LinkedHashMap<>();

    static {
        b("#c:nuggets", 1);
        b("#c:ingots/copper", 3);
        b("#c:ingots/iron", 8);
        b("#c:ingots/gold", 16);
        b("#c:gems/lapis", 4);
        b("#c:dusts/redstone", 3);
        b("#c:gems/quartz", 4);
        b("#c:gems/amethyst", 6);
        b("#c:gems/emerald", 24);
        b("#c:gems/diamond", 64);
        b("#c:ingots/netherite", 1200);
        b("#c:ingots", 8);
        b("#c:gems", 16);
        b("#c:raw_materials", 6);
        b("#c:ores", 10);
        b("minecraft:netherite_scrap", 280);
        b("minecraft:ancient_debris", 280);
        b("minecraft:coal", 2);
        b("minecraft:ender_pearl", 20);
        b("minecraft:blaze_rod", 16);
        b("minecraft:ghast_tear", 30);
        b("minecraft:nether_star", 3000);
        b("minecraft:totem_of_undying", 600);
        b("minecraft:elytra", 2500);
        b("minecraft:enchanted_golden_apple", 1500);
        b("minecraft:heart_of_the_sea", 400);
        b("minecraft:nautilus_shell", 30);
        b("minecraft:echo_shard", 120);
        b("minecraft:heavy_core", 900);
        b("minecraft:trial_key", 40);
        b("minecraft:ominous_trial_key", 160);
        b("minecraft:sniffer_egg", 300);
        b("minecraft:shulker_shell", 150);
        b("minecraft:dragon_egg", 5000);
        b("minecraft:wither_skeleton_skull", 200);
        b("minecraft:saddle", 40);
        b("minecraft:name_tag", 40);
        b("minecraft:experience_bottle", 10);
        b("minecraft:diamond_horse_armor", 200);
        b("minecraft:golden_horse_armor", 60);
        b("minecraft:iron_horse_armor", 30);
        b("minecraft:book", 4);
        b("minecraft:enchanted_book", 40);
        b("minecraft:string", 1);
        b("minecraft:leather", 3);
        b("minecraft:bone", 1);
        b("minecraft:gunpowder", 3);
        b("minecraft:slime_ball", 4);
        b("minecraft:prismarine_shard", 3);
        b("minecraft:wheat", 1);
        b("minecraft:sponge", 60);
        b("minecraft:wet_sponge", 60);
        b("#minecraft:trim_templates", 250);
        b("minecraft:netherite_upgrade_smithing_template", 1500);
        b("#c:music_discs", 150);
        b("#minecraft:decorated_pot_sherds", 40);
    }

    private static void b(String key, double v) {
        BASE.put(key, v);
    }

    private static volatile Map<Item, Double> values = Map.of();

    /** True once {@link #compute} has run since the server started. */
    static boolean ready() {
        return !values.isEmpty();
    }

    public static double get(Item item) {
        Double v = values.get(item);
        return v != null ? v : rarityValue(item.getDefaultInstance());
    }

    static void clear() {
        values = Map.of();
    }

    static double rarityValue(ItemStack stack) {
        return switch (stack.getRarity()) {
            case COMMON -> 1;
            case UNCOMMON -> 6;
            case RARE -> 30;
            case EPIC -> 150;
            default -> 150
                    * (1
                            // a modded rarity (NeoForge lets mods add some): above epic
                            << Math.min(4, stack.getRarity().ordinal() - 3));
        };
    }

    /** Computes every value. Call off the server thread. */
    static void compute(MinecraftServer server) {
        Map<Item, Double> base = baseValues();
        Map<Item, Double> worth = new HashMap<>(base);
        var recipes = server.getRecipeManager().getRecipes();
        Set<Object> unreadable = new HashSet<>(); // a mod's recipe that fails: left out
        for (int pass = 0; pass < 8; pass++)
            if (!readRecipes(server.registryAccess(), recipes, base, worth, unreadable)) break;
        values = worth;
    }

    /** {@link #BASE}, item by item. Specific items override tag values; first tag listed wins among tags. */
    private static Map<Item, Double> baseValues() {
        Map<Item, Double> base = new HashMap<>();
        for (var e : BASE.entrySet()) {
            String key = e.getKey();
            if (!key.startsWith("#")) continue;
            TagKey<Item> tag = TagKey.create(Registries.ITEM, ResourceLocation.parse(key.substring(1)));
            for (Holder<Item> item : BuiltInRegistries.ITEM.getTagOrEmpty(tag))
                base.putIfAbsent(item.value(), e.getValue());
        }
        for (var e : BASE.entrySet()) {
            if (e.getKey().startsWith("#")) continue;
            BuiltInRegistries.ITEM
                    .getOptional(ResourceLocation.parse(e.getKey()))
                    .ifPresent(item -> base.put(item, e.getValue()));
        }
        return base;
    }

    /** One pass over every recipe: the cheapest wins, base values are never overwritten. False once nothing changes. */
    private static boolean readRecipes(
            RegistryAccess access,
            Collection<RecipeHolder<?>> recipes,
            Map<Item, Double> base,
            Map<Item, Double> worth,
            Set<Object> unreadable) {
        boolean changed = false;
        for (RecipeHolder<?> recipe : recipes) {
            if (unreadable.contains(recipe.id())) continue;
            try {
                ItemStack out = recipe.value().getResultItem(access);
                if (out.isEmpty() || base.containsKey(out.getItem())) continue;
                double sum = ingredientsWorth(recipe.value(), worth);
                if (sum <= 0) continue;
                double value = sum / Math.max(1, out.getCount());
                Double old = worth.get(out.getItem());
                if (old == null || value < old - 1.0E-6) {
                    worth.put(out.getItem(), value);
                    changed = true;
                }
            } catch (RuntimeException | LinkageError e) {
                // listed in the log with the others, once all recipes are read
                unreadable.add(recipe.id());
            }
        }
        return changed;
    }

    /** The cheapest choice of each ingredient, added up; 0 if an ingredient has no item. */
    private static double ingredientsWorth(Recipe<?> recipe, Map<Item, Double> worth) {
        double sum = 0;
        for (Ingredient ingredient : recipe.getIngredients()) {
            if (ingredient.isEmpty()) continue;
            double best = Double.MAX_VALUE;
            for (ItemStack choice : ingredient.getItems()) {
                Double known = worth.get(choice.getItem());
                best = Math.min(best, known != null ? known : rarityValue(choice));
            }
            if (best == Double.MAX_VALUE) return 0;
            sum += best;
        }
        return sum;
    }

    private ItemValues() {}
}
