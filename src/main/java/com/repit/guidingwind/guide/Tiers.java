package com.repit.guidingwind.guide;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.target.CompassTarget;
import com.repit.guidingwind.value.RouteIndex;
import java.util.*;
import java.util.function.ToIntFunction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Grimoire tiers. Every chapter (structures, biomes, groups, bestiary) is cut into 3 tiers by price,
 * automatically (so any mod's entries fall in place): the cheapest third is tier 1, open from the
 * start; tiers 2 and 3 are unlocked with emeralds and/or by the QuestLog reward
 * {@code guidingwind:unlock_tier} (see {@link #MODE}). Hunting still costs its
 * own price: higher tiers simply hold the dearer hunts. Progress is kept per player.
 */
public final class Tiers {

    public enum Chapter {
        STRUCTURES,
        BIOMES,
        GROUPS,
        BESTIARY;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static @Nullable Chapter byKey(String key) {
            for (Chapter c : values()) if (c.key().equals(key)) return c;
            return null;
        }

        public static Chapter of(CompassTarget t) {
            if (t.kind().isTag()) return GROUPS;
            return t.kind().isBiome() ? BIOMES : STRUCTURES;
        }
    }

    public static final int MAX = 3;
    /** No setting while tiers are set aside: a player would change it for nothing. */
    public static final ServerConfig.TierMode MODE = ServerConfig.TierMode.EMERALDS;

    private static final String TAG = GuidingWind.MODID + ":tiers";

    public static boolean enabled() {
        return false; // not used: a bookmark opens its whole chapter. The rest of this class is kept as
        // a reference
    }

    /** Highest tier this player has opened in the chapter (1..3; 3 when tiers are off). */
    public static int unlocked(ServerPlayer player, Chapter chapter) {
        if (!enabled()) return MAX;
        CompoundTag t = player.getPersistentData().getCompound(TAG);
        return Math.max(1, Math.min(MAX, t.contains(chapter.key()) ? t.getInt(chapter.key()) : 1));
    }

    public static List<Integer> unlockedAll(ServerPlayer player) {
        List<Integer> out = new ArrayList<>();
        for (Chapter c : Chapter.values()) out.add(unlocked(player, c));
        return out;
    }

    /** Opens the chapter up to this tier (never lowers it). */
    public static void grant(ServerPlayer player, Chapter chapter, int tier) {
        CompoundTag t = player.getPersistentData().getCompound(TAG);
        t.putInt(chapter.key(), Math.max(unlocked(player, chapter), Math.min(MAX, tier)));
        player.getPersistentData().put(TAG, t);
    }

    /** The same, and the player is told (quests, commands). */
    public static void unlock(ServerPlayer player, Chapter chapter, int tier) {
        if (!enabled()) return;
        grant(player, chapter, tier);
        player.displayClientMessage(
                Component.translatable(
                        "message.guidingwind.tier_unlocked",
                        tier,
                        Component.translatable("screen.guidingwind.tab."
                                + (chapter == Chapter.BESTIARY ? "bestiary" : chapter.key()))),
                true);
    }

    public static int emeraldCost(int tier) {
        return tier <= 1 ? 0 : tier == 2 ? 16 : 48;
    }

    /** The player clicked "unlock the next tier" in the grimoire. True if something changed. */
    public static boolean buyNext(ServerPlayer player, Chapter chapter) {
        int next = unlocked(player, chapter) + 1;
        if (!enabled() || next > MAX) return false;
        if (MODE == ServerConfig.TierMode.QUESTS) {
            player.displayClientMessage(Component.translatable("message.guidingwind.tier_by_quests"), true);
            return false;
        }
        int cost = emeraldCost(next);
        if (cost > 0) { // paid in creative too, so the tiers can be tested
            var inv = player.getInventory();
            if (inv.countItem(Items.EMERALD) < cost) {
                player.displayClientMessage(
                        Component.translatable("message.guidingwind.tier_no_emeralds", cost, next), true);
                return false;
            }
            int left = cost;
            for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
                ItemStack stack = inv.getItem(i);
                if (!stack.is(Items.EMERALD)) continue;
                int take = Math.min(left, stack.getCount());
                stack.shrink(take);
                left -= take;
            }
        }
        grant(player, chapter, next);
        player.displayClientMessage(
                Component.translatable(
                        "message.guidingwind.tier_unlocked",
                        next,
                        Component.translatable("screen.guidingwind.tab."
                                + (chapter == Chapter.BESTIARY ? "bestiary" : chapter.key()))),
                true);
        return true;
    }

    // ------------------------------------------------------------------ which tier an entry is in

    /**
     * Tier of each target of the board, chapter by chapter, by price rank: entries with the same price
     * always share a tier (rank = first position of that price), so the cut is stable.
     */
    public static Map<CompassTarget, Integer> targetTiers(ServerLevel level, Collection<CompassTarget> targets) {
        Map<CompassTarget, Integer> out = new HashMap<>();
        Map<Chapter, List<CompassTarget>> byChapter = new EnumMap<>(Chapter.class);
        for (CompassTarget t : targets)
            byChapter.computeIfAbsent(Chapter.of(t), k -> new ArrayList<>()).add(t);
        byChapter.forEach((c, list) -> out.putAll(rankTiers(list, t -> XpEconomy.cost(level, t))));
        return out;
    }

    public static int targetTier(ServerLevel level, CompassTarget target) {
        List<CompassTarget> same = new ArrayList<>();
        Chapter chapter = Chapter.of(target);
        for (CompassTarget t : TargetCatalog.get(level).all()) if (Chapter.of(t) == chapter) same.add(t);
        if (!same.contains(target)) same.add(target);
        return rankTiers(same, t -> XpEconomy.cost(level, t)).getOrDefault(target, 1);
    }

    /** Bestiary tier of a mob: its tracking price ranked among every living mob of the game (all mods). */
    public static int mobTier(EntityType<?> type) {
        List<EntityType<?>> all = new ArrayList<>();
        for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE) if (t.getCategory() != MobCategory.MISC) all.add(t);
        if (!all.contains(type)) all.add(type);
        return rankTiers(all, RouteIndex::trackingCost).getOrDefault(type, 1);
    }

    private static <T> Map<T, Integer> rankTiers(List<T> items, ToIntFunction<T> price) {
        Map<T, Integer> out = new HashMap<>();
        int n = items.size();
        if (n == 0) return out;
        int[] prices = new int[n];
        List<T> sorted = new ArrayList<>(items);
        sorted.sort(Comparator.comparingInt(price));
        for (int i = 0; i < n; i++) prices[i] = price.applyAsInt(sorted.get(i));
        int first = 0;
        for (int i = 0; i < n; i++) {
            if (i > 0 && prices[i] != prices[i - 1]) first = i;
            out.put(sorted.get(i), 1 + Math.min(MAX - 1, first * MAX / n));
        }
        return out;
    }

    private Tiers() {}
}
