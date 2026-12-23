package com.repit.guidingwind.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Features that can be switched off (e.g. to keep only the wind guide). COMMON config: read on both
 * sides (recipes, client visuals, server rules), so a modpack ships the same file to everyone.
 */
public final class CommonConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue NETHER,
            GROUPS,
            BESTIARY,
            CAVES,
            MISSIONS,
            GUSTS,
            REQUIRE_UPGRADES,
            SOUL_LANTERN,
            DIVINATION,
            ASTRONOMY,
            ATLAS,
            AERONAUTICS;
    public static final ModConfigSpec.BooleanValue PREVIEW_CACHE;
    public static final ModConfigSpec.IntValue PREVIEW_CACHE_KB;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.push("features");
        NETHER = builder.comment(
                        "Dimensions chapter of the book, and guidance in the Nether and other roofed or hot dimensions.")
                .define("netherGuide", true);
        BESTIARY = builder.comment(
                        "Bestiary chapter: tracks the creatures scanned with Field Guide, with footprints on the ground.")
                .define("animalHunter", true);
        GROUPS = builder.comment("Groups chapter: the nearest place of a whole family (villages, temples, forests...).")
                .define("groups", true);
        CAVES = builder.comment(
                        "Guidance underground and under water (fireflies, bubbles), and the Caves chapter that finds the way out.")
                .define("caveGuide", true);
        MISSIONS = builder.comment(
                        "Missions chapter: Bountiful bounties, QuestLog and FTB Quests quests, with the places they send you to.")
                .define("missions", true);
        GUSTS = builder.comment("Gusts of wind on left-click (attack) or G while a guide is active.")
                .define("gusts", true);
        SOUL_LANTERN = builder.comment("Soul lantern post: soul spiral, ghostly replay of passages, slow life drain.")
                .define("soulLantern", true);
        DIVINATION = builder.comment("Divination: ritual knife, soul flasks, and the black wind that senses players.")
                .define("divination", true);
        ASTRONOMY = builder.comment(
                        "Astronomy: a guiding constellation at night, echo fragments that lead to valuable places.")
                .define("astronomy", true);
        ATLAS = builder.comment(
                        "Antique Atlas / Surveyor bridge: found places written on the map, map landmarks listed in the book.")
                .define("atlas", true);
        AERONAUTICS = builder.comment(
                        "Create Aeronautics bridge: the compass in a Navigation Table, remembered aircraft in the book.")
                .define("aeronautics", true);
        REQUIRE_UPGRADES = builder.comment(
                        "If true, a new compass opens Structures, Biomes and Missions, and every other chapter is added with its bookmark (crafted, or found in",
                        "the chests of structures: recipes and loot are data). If false, every compass has every enabled chapter.")
                .define("requireUpgrades", true);
        builder.pop();
        builder.translation("guidingwind.configuration.previews.cache").push("previews");
        PREVIEW_CACHE = builder.comment(
                        "Keep the 3D previews of the book on disk (guidingwind/previews in the game folder), shared by all worlds:",
                        "each is built once, ever. Rebuilt when a mod changes.")
                .define("diskCache", true);
        PREVIEW_CACHE_KB = builder.comment(
                        "Largest size of that cache, in KB (the oldest previews are dropped beyond it). A preview takes about 2 to 6 KB.")
                .defineInRange("diskCacheMaxKB", 2048, 64, 65536);
        builder.pop();
        SPEC = builder.build();
    }

    private CommonConfig() {}
}
