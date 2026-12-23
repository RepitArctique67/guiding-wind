package com.repit.guidingwind.config;

import java.util.List;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * World rules, kept with each world and sent to the players: search, prices, guides, previews.
 * Never rename a key: servers would lose their value. Names and explanations are in the lang files.
 */
public final class ServerConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ASYNC_SEARCH;
    public static final ModConfigSpec.DoubleValue TICK_BUDGET_MS;
    public static final ModConfigSpec.IntValue STRUCTURE_MAX_RADIUS;
    public static final ModConfigSpec.IntValue BIOME_MAX_RADIUS;
    public static final ModConfigSpec.IntValue BIOME_SAMPLE_STEP;
    public static final ModConfigSpec.IntValue ARRIVAL_RADIUS;
    public static final ModConfigSpec.BooleanValue AUTO_GUIDE_QUESTS;
    public static final ModConfigSpec.IntValue GUST_XP_COST;
    public static final ModConfigSpec.BooleanValue ECONOMY_ENABLED, TRACKING_HEALTH, REFUND_IF_NOT_FOUND;
    public static final ModConfigSpec.DoubleValue COST_MULTIPLIER;
    public static final ModConfigSpec.IntValue MODDED_STRUCTURE_COST,
            BIOME_COST,
            HOLD_DRAIN_POINTS,
            HOLD_DRAIN_INTERVAL;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> COST_OVERRIDES;
    public static final ModConfigSpec.BooleanValue AUTO_PRICE_MODDED, AUTO_PRICE_VANILLA, AUTO_PRICE_BIOMES;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> BLACKLIST,
            DIMENSION_BLACKLIST,
            FREE_GUIDES,
            LOCKED_GUIDES,
            CAPTURE_BLACKLIST;
    public static final ModConfigSpec.BooleanValue CAPTURE, GUIDE_TWEAKS;
    public static final ModConfigSpec.DoubleValue CAPTURE_HEALTH;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.push("search");
        ASYNC_SEARCH = builder.comment(
                        "Run searches on a background thread (recommended). If false, searches run on the server thread within the tick budget.")
                .define("asyncSearch", true);
        TICK_BUDGET_MS = builder.comment(
                        "Server-thread time budget per tick (ms) for searches when asyncSearch is false or as a fallback.")
                .defineInRange("tickBudgetMs", 2.0, 0.1, 20.0);
        STRUCTURE_MAX_RADIUS = builder.comment("Maximum search radius for structures, in blocks.")
                .defineInRange("structureMaxRadius", 10000, 256, 100000);
        BIOME_MAX_RADIUS = builder.comment("Maximum search radius for biomes, in blocks.")
                .defineInRange("biomeMaxRadius", 8000, 256, 100000);
        BIOME_SAMPLE_STEP = builder.comment(
                        "Distance between biome samples, in blocks. Smaller finds small biomes better but is slower.")
                .defineInRange("biomeSampleStep", 32, 8, 256);
        BLACKLIST = builder.comment("Structure or biome ids (or namespace:* for a whole mod) hidden from the compass.")
                .defineListAllowEmpty("blacklist", List.of(), () -> "", o -> o instanceof String);
        DIMENSION_BLACKLIST = builder.comment(
                        "Dimension ids (or namespace:* for a whole mod) that the Dimensions page of the book leaves out.")
                .defineListAllowEmpty("dimensionBlacklist", List.of(), () -> "", o -> o instanceof String);
        builder.pop();
        builder.push("guide");
        ARRIVAL_RADIUS = builder.comment("Horizontal distance (blocks) at which the target counts as reached.")
                .defineInRange("arrivalRadius", 24, 4, 256);
        GUST_XP_COST = builder.comment(
                        "XP points charged for a gust (left-click or G). 16 = the first two levels (7 + 9). 0 = free. Creative is always free.")
                .defineInRange("gustXpCost", 16, 0, 10000);
        AUTO_GUIDE_QUESTS = builder.comment(
                        "Quests (QuestLog, FTB Quests) may start a journey by themselves. Off: they never do, whatever the quest asks; they stay in the book's Missions.")
                .define("autoGuideQuests", true);
        builder.pop();
        builder.push("guides");
        FREE_GUIDES = builder.comment(
                        "Creatures every player may choose as a guide in survival, besides their posters (entity ids). New players get four guides to begin with. In creative, every creature can be chosen.")
                .defineListAllowEmpty("freeGuides", List.of(), () -> "", o -> o instanceof String);
        LOCKED_GUIDES = builder.comment(
                        "Guides of resource packs that players must earn first (pack guide ids, e.g. mypack:knight). Given by /guidingwind guides give, the API or a captured creature.")
                .defineListAllowEmpty("lockedGuides", List.of(), () -> "", o -> o instanceof String);
        GUIDE_TWEAKS = builder.comment(
                        "Players in survival may open \"Who shows the way\" from the book's settings ribbon, to tweak guides further. Creative always may.")
                .define("guideTweaksInSurvival", true);
        CAPTURE = builder.comment("The Wind Lasso can capture creatures to make them guides.")
                .define("capture", true);
        CAPTURE_HEALTH = builder.comment(
                        "A creature can be captured when its health is at most this part of its maximum (0.10 = 10 %).")
                .defineInRange("captureHealth", 0.10, 0.01, 1.0);
        CAPTURE_BLACKLIST = builder.comment(
                        "Creatures that can never be captured (ids, or namespace:* for a whole mod). Bosses (tag c:bosses) and players never can.")
                .defineListAllowEmpty("captureBlacklist", List.of(), () -> "", o -> o instanceof String);
        builder.pop();
        builder.push("economy");
        ECONOMY_ENABLED = builder.translation("guidingwind.configuration.economy.enabled")
                .comment("Journeys have a price, paid when they begin: XP levels for places, health for creatures.")
                .define("enabled", true);
        TRACKING_HEALTH = builder.comment(
                        "Tracking a creature from the Bestiary costs health (more for precious prey). Off: it is free.")
                .define("trackingCostsHealth", true);
        COST_MULTIPLIER = builder.comment("Multiplies every built-in structure price.")
                .defineInRange("costMultiplier", 1.0, 0.0, 100.0);
        MODDED_STRUCTURE_COST = builder.comment("Levels for a modded structure with no known keyword.")
                .defineInRange("moddedStructureCost", 8, 0, 1000);
        BIOME_COST = builder.comment("Levels to hunt a biome.").defineInRange("biomeCost", 0, 0, 1000);
        COST_OVERRIDES = builder.comment(
                        "Price overrides in levels, e.g. \"minecraft:end_city=40\" or \"somemod:*=12\".")
                .defineListAllowEmpty("costOverrides", List.of(), () -> "", o -> o instanceof String);
        AUTO_PRICE_MODDED = builder.comment(
                        "Price modded structures automatically from their chests' loot value and rarity.")
                .define("autoPriceModded", true);
        AUTO_PRICE_VANILLA = builder.comment(
                        "Also price vanilla structures automatically (otherwise the hand-made table is used).")
                .define("autoPriceVanilla", false);
        AUTO_PRICE_BIOMES = builder.comment(
                        "Price biomes by rarity (sampled from the world generator). If false, biomeCost is used.")
                .define("autoPriceBiomes", true);
        REFUND_IF_NOT_FOUND =
                builder.comment("Give the levels back when nothing is found.").define("refundIfNotFound", true);
        HOLD_DRAIN_POINTS = builder.comment("XP points drained while holding the compass during a hunt (0 = off).")
                .defineInRange("holdDrainPoints", 1, 0, 1000);
        HOLD_DRAIN_INTERVAL = builder.comment("Ticks between two drains (20 ticks = 1 s).")
                .defineInRange("holdDrainIntervalTicks", 100, 1, 72000);
        builder.pop();
        builder.translation("guidingwind.configuration.soulLantern.rules").push("soulLantern");
        LANTERN_RADIUS = builder.comment("Radius (blocks) where the soul lantern drains life and shows passages.")
                .defineInRange("radius", 8, 2, 64);
        LANTERN_DRAIN_TICKS = builder.comment(
                        "Ticks between two drains of half a heart (players never go below half a heart).")
                .defineInRange("drainTicks", 100, 10, 72000);
        LANTERN_HISTORY_MINUTES = builder.comment("Minutes of passages remembered (players, bosses, named mobs).")
                .defineInRange("historyMinutes", 10, 1, 120);
        BOSS_SOUL_MULTIPLIER = builder.comment("Divination: a boss gives this many times its normal soul.")
                .defineInRange("bossSoulMultiplier", 8, 1, 1000);
        DIVINE_BASE_RADIUS = builder.comment(
                        "Divination circle radius = this / sqrt(soul spent), between 16 and 512 blocks.")
                .defineInRange("divineBaseRadius", 512, 16, 100000);
        DEBUG_PIGS_AS_PLAYERS = builder.comment("TEST: pigs count as players for the soul lantern and divination.")
                .define("debugPigsAsPlayers", false);
        builder.pop();
        builder.translation("guidingwind.configuration.previews.rules").push("previews");
        LOCK_PREVIEWS = builder.comment(
                        "3D previews of structures not visited yet show a black silhouette with a lock (no spoilers).")
                .define("lockPreviews", true);
        REVEAL_COST = builder.comment("Emeralds to reveal the preview of a structure not visited yet.")
                .defineInRange("revealEmeralds", 10, 0, 10000);
        MAX_BUILDS = builder.comment(
                        "Multiplayer: new previews (not cached yet) each player may have built per minute; past it, requests wait their turn.")
                .defineInRange("maxBuildsPerMinute", 30, 1, 1000);
        WINDS_SHARED = builder.comment(
                        "Wind packs: every player sees the others' guiding winds (a player without that wind sees the plain wind). Off: only the guided player sees it.")
                .define("windsVisibleToAll", false);
        WIND_BLACKLIST = builder.comment(
                        "Wind packs this server bans, by style or id. Also guides, by the id of the creature (or \"guide\": none at all) (for example \"ally\" or \"mypack:smoke\"). A banned wind falls back to the plain wind.")
                .defineListAllowEmpty("windBlacklist", List.of(), () -> "", o -> o instanceof String);
        MAX_WIND_DENSITY = builder.comment(
                        "Wind packs: highest density a wind may use on this server (1 = the normal wind).")
                .defineInRange("maxWindDensity", 3.0, 0.1, 10.0);
        builder.pop();
        SPEC = builder.build();
    }

    public enum TierMode {
        EMERALDS,
        QUESTS,
        BOTH
    }

    public static final ModConfigSpec.IntValue LANTERN_RADIUS, LANTERN_DRAIN_TICKS, LANTERN_HISTORY_MINUTES;
    public static final ModConfigSpec.BooleanValue DEBUG_PIGS_AS_PLAYERS;
    public static final ModConfigSpec.IntValue BOSS_SOUL_MULTIPLIER, DIVINE_BASE_RADIUS;
    public static final ModConfigSpec.BooleanValue LOCK_PREVIEWS;
    public static final ModConfigSpec.BooleanValue WINDS_SHARED;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> WIND_BLACKLIST;
    public static final ModConfigSpec.DoubleValue MAX_WIND_DENSITY;
    public static final ModConfigSpec.IntValue MAX_BUILDS;
    public static final ModConfigSpec.IntValue REVEAL_COST;

    private ServerConfig() {}
}
