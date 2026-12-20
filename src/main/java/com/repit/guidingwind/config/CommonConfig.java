package com.repit.guidingwind.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Features that can be switched off (e.g. to keep only the wind guide). COMMON config: read on both
 * sides (recipes, client visuals, server rules), so a modpack ships the same file to everyone.
 */
public final class CommonConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue NETHER, BESTIARY, CAVES, MISSIONS, GUSTS, REQUIRE_UPGRADES, SOUL_LANTERN, DIVINATION, ASTRONOMY, ATLAS, AERONAUTICS;
    public static final ModConfigSpec.BooleanValue PREVIEW_CACHE;
    public static final ModConfigSpec.IntValue PREVIEW_CACHE_KB;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("features");
        NETHER = b.comment("Guidance in the Nether (and any roofed or hot dimension), (Nether upgrade: 8 blaze rods around the compass).")
                .define("netherGuide", true);
        BESTIARY = b.comment("Bestiary tab (mobs scanned with Field Guide), footprint tracking (Bestiary upgrade: 8 rotten flesh around the compass).")
                .define("animalHunter", true);
        CAVES = b.comment("Guidance underground and under water (fireflies, bubbles, 'get out of the cave') (Cave upgrade: a lantern in the anvil).")
                .define("caveGuide", true);
        MISSIONS = b.comment("Missions tab: Bountiful bounties and QuestLog quests with deduced routes.")
                .define("missions", true);
        GUSTS = b.comment("Gusts of wind on left-click (attack) or G while a guide is active.")
                .define("gusts", true);
        SOUL_LANTERN = b.comment("Soul lantern post: soul spiral, ghostly replay of passages, slow life drain.").define("soulLantern", true);
        DIVINATION = b.comment("Divination: ritual knife, soul flasks, and the black wind that senses players.").define("divination", true);
        ASTRONOMY = b.comment("Astronomy: a guiding constellation at night, echo fragments that lead to valuable places.").define("astronomy", true);
        ATLAS = b.comment("Antique Atlas / Surveyor bridge: found places written on the map, map landmarks listed in the book.").define("atlas", true);
        AERONAUTICS = b.comment("Create Aeronautics bridge: the compass in a Navigation Table, remembered aircraft in the book.").define("aeronautics", true);
        REQUIRE_UPGRADES = b.comment("If true, a new compass opens Structures, Biomes and Missions, and every other chapter is added with its bookmark (crafted, or found in",
                        "the chests of structures: recipes and loot are data). If false, every compass has every enabled chapter.")
                .define("requireUpgrades", true);
        b.pop();
        b.push("previews");
        PREVIEW_CACHE = b.comment("Keep the 3D previews of the book on disk (guidingwind/previews in the game folder), shared by all worlds:",
                "each is built once, ever. Rebuilt when a mod changes.").define("diskCache", true);
        PREVIEW_CACHE_KB = b.comment("Largest size of that cache, in KB (the oldest previews are dropped beyond it). A preview takes about 2 to 6 KB.")
                .defineInRange("diskCacheMaxKB", 2048, 64, 65536);
        b.pop();
        SPEC = b.build();
    }

    private CommonConfig() {}
}
