package com.repit.guidingwind.guide;

import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.item.GuidingCompassItem;
import com.repit.guidingwind.target.CompassTarget;
import com.repit.guidingwind.value.AutoPricing;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;

/**
 * The hunting board prices, in XP LEVELS, paid once when a hunt is taken (refunded if nothing is
 * found). Based on how valuable each structure's loot is, so end-game places cannot be found
 * cheaply. Biomes, quests and commands are free by default. Everything is configurable.
 */
public final class XpEconomy {

    /** Vanilla structures by id path prefix (first match wins). Levels. */
    public static final Map<String, Integer> VANILLA = new LinkedHashMap<>();
    /** Fallback for modded structures, by keyword in the id path. Levels. */
    public static final Map<String, Integer> KEYWORDS = new LinkedHashMap<>();

    static {
        // Tier 1: common places, basic loot.
        VANILLA.put("nether_fossil", 1);
        VANILLA.put("ruined_portal", 2);
        VANILLA.put("village", 2);
        VANILLA.put("igloo", 3);
        VANILLA.put("shipwreck", 3);
        VANILLA.put("ocean_ruin", 3);
        VANILLA.put("swamp_hut", 4);
        VANILLA.put("mineshaft", 4);
        // Tier 2: real treasure.
        VANILLA.put("buried_treasure", 5); // heart of the sea
        VANILLA.put("pillager_outpost", 6);
        VANILLA.put("desert_pyramid", 6); // diamonds, enchanted books
        VANILLA.put("jungle_pyramid", 6);
        VANILLA.put("trail_ruins", 8); // sniffer egg, trims
        // Tier 3: dangerous, strong loot.
        VANILLA.put("fortress", 12); // blaze rods, saddles, diamonds
        VANILLA.put("monument", 15); // sponges, gold, elder guardians
        VANILLA.put("trial_chambers", 15); // heavy core, ominous vaults
        VANILLA.put("bastion_remnant", 18); // netherite template, ancient debris
        // Tier 4: end game.
        VANILLA.put("stronghold", 20); // the End portal
        VANILLA.put("mansion", 25); // totems of undying
        VANILLA.put("ancient_city", 30); // swift sneak, enchanted golden apples
        VANILLA.put("end_city", 35); // elytra

        KEYWORDS.put("city", 20);
        KEYWORDS.put("castle", 15);
        KEYWORDS.put("fortress", 12);
        KEYWORDS.put("citadel", 15);
        KEYWORDS.put("temple", 8);
        KEYWORDS.put("dungeon", 8);
        KEYWORDS.put("tower", 8);
        KEYWORDS.put("ruin", 4);
        KEYWORDS.put("camp", 3);
        KEYWORDS.put("house", 3);
        KEYWORDS.put("well", 2);
    }

    /** Levels to pay for this target in this level (0 = free). */
    public static int cost(ServerLevel level, CompassTarget target) {
        if (!ServerConfig.ECONOMY_ENABLED.get()) return 0;
        if (target.kind().isBiome()) return biomeCost(level, target);
        if (target.kind().isTag()) { // a group costs as much as its most valuable member: no cheap bypass
            int max = 0;
            var tag = level.registryAccess()
                    .registryOrThrow(Registries.STRUCTURE)
                    .getTag(TagKey.create(Registries.STRUCTURE, target.id()));
            if (tag.isPresent()) {
                for (var h : tag.get()) {
                    if (h.unwrapKey().isPresent())
                        max = Math.max(max, structureCost(h.unwrapKey().get().location()));
                }
            }
            return max;
        }
        return structureCost(target.id());
    }

    public static int structureCost(ResourceLocation id) {
        Integer base = null;
        for (String entry : ServerConfig.COST_OVERRIDES.get()) { // "mod:id=12" or "mod:*=10"
            int eq = entry.indexOf('=');
            if (eq < 0) continue;
            String key = entry.substring(0, eq).trim();
            boolean match = key.equals(id.toString())
                    || (key.endsWith(":*") && key.substring(0, key.length() - 2).equals(id.getNamespace()));
            if (match) {
                try {
                    base = Integer.parseInt(entry.substring(eq + 1).trim());
                } catch (NumberFormatException ignored) {
                }
                if (base != null) return Math.max(0, base); // explicit override: no multiplier
            }
        }
        boolean vanilla = id.getNamespace().equals("minecraft");
        var auto = AutoPricing.structure(id);
        if (auto != null
                && auto.price() > 0
                && (vanilla ? ServerConfig.AUTO_PRICE_VANILLA.get() : ServerConfig.AUTO_PRICE_MODDED.get())) {
            return (int) Math.round(auto.price() * ServerConfig.COST_MULTIPLIER.get());
        }
        String path = id.getPath();
        if (vanilla) {
            for (var e : VANILLA.entrySet())
                if (path.startsWith(e.getKey())) {
                    base = e.getValue();
                    break;
                }
        }
        if (base == null) {
            for (var e : KEYWORDS.entrySet())
                if (path.contains(e.getKey())) {
                    base = e.getValue();
                    break;
                }
        }
        if (base == null) base = ServerConfig.MODDED_STRUCTURE_COST.get();
        return (int) Math.round(base * ServerConfig.COST_MULTIPLIER.get());
    }

    /** Biomes: auto price from their measured rarity (tags: the cheapest member, as the search finds the nearest). */
    private static int biomeCost(ServerLevel level, CompassTarget target) {
        if (!ServerConfig.AUTO_PRICE_BIOMES.get()) return ServerConfig.BIOME_COST.get();
        if (!target.kind().isTag()) {
            int p = AutoPricing.biome(level.dimension(), target.id());
            return p >= 0 ? p : ServerConfig.BIOME_COST.get();
        }
        int min = Integer.MAX_VALUE;
        var tag = level.registryAccess()
                .registryOrThrow(Registries.BIOME)
                .getTag(TagKey.create(Registries.BIOME, target.id()));
        if (tag.isPresent())
            for (var h : tag.get()) {
                if (h.unwrapKey().isEmpty()) continue;
                int p = AutoPricing.biome(level.dimension(), h.unwrapKey().get().location());
                if (p >= 0) min = Math.min(min, p);
            }
        return min == Integer.MAX_VALUE ? ServerConfig.BIOME_COST.get() : min;
    }

    private static int ticks;

    /** Holding the compass while guided slowly drains XP points. Out of XP: the wind dies down. */
    public static void tick(MinecraftServer server) {
        int interval = ServerConfig.HOLD_DRAIN_INTERVAL.get(), points = ServerConfig.HOLD_DRAIN_POINTS.get();
        if (points <= 0 || ++ticks % interval != 0) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!GuideManager.isGuiding(player) || player.getAbilities().instabuild) continue;
            if (!(player.getMainHandItem().getItem() instanceof GuidingCompassItem)
                    && !(player.getOffhandItem().getItem() instanceof GuidingCompassItem)) continue;
            if (GustCost.totalPoints(player) >= points) {
                player.giveExperiencePoints(-points);
            } else {
                GuideManager.stop(player);
                player.displayClientMessage(Component.translatable("message.guidingwind.drained"), true);
            }
        }
    }

    private XpEconomy() {}
}
