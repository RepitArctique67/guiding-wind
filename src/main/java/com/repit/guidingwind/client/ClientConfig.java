package com.repit.guidingwind.client;

import com.repit.guidingwind.compat.livingwind.LivingWindProfile;
import com.repit.guidingwind.quest.Journey;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import java.util.regex.Pattern;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.TranslatableEnum;

/**
 * The player's own settings: looks of the wind, the guide and the book. Never rename a key.
 * Most guide settings are written by the book, not typed by hand.
 */
public final class ClientConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue AMBIENT;
    public static final ModConfigSpec.DoubleValue DENSITY;
    public static final ModConfigSpec.DoubleValue OPACITY;
    public static final ModConfigSpec.IntValue MAX_STREAKS;
    public static final ModConfigSpec.BooleanValue GUST_SOUND;
    public static final ModConfigSpec.BooleanValue FIREFLY_LIGHT;
    public static final ModConfigSpec.BooleanValue LEAD_UNDERGROUND;
    public static final ModConfigSpec.BooleanValue STEER_WINDY;
    public static final ModConfigSpec.BooleanValue USE_WINDY_SPRITES;
    public static final ModConfigSpec.ConfigValue<String> GUIDE;
    public static final ModConfigSpec.DoubleValue GUIDE_NEAREST,
            GUIDE_FARTHEST,
            GUIDE_FASTER,
            GUIDE_LIVELINESS,
            GUIDE_SIZE;
    public static final ModConfigSpec.IntValue GUIDE_LIGHT;
    public static final ModConfigSpec.ConfigValue<String> GUIDE_HOLDS;
    public static final ModConfigSpec.ConfigValue<String> GUIDE_MOVES;
    public static final ModConfigSpec.BooleanValue GUIDE_GHOST,
            GUIDE_ACROSS,
            BOOK_MOTION,
            GUIDE_WIND,
            QUEST_TAKEOVER,
            QUEST_LOOKS;
    public static final ModConfigSpec.EnumValue<Journey.Mode> QUEST_JOURNEYS;
    public static final ModConfigSpec.ConfigValue<String> BOOK_TABS, GUIDE_PLACES, GUIDE_FAVOURITES, GUIDE_ORDER;

    public enum Trails implements TranslatableEnum {
        FULL,
        LIGHT,
        OFF;

        @Override
        public Component getTranslatedName() {
            return Component.translatable("screen.guidingwind.livingwind.trails." + name().toLowerCase(Locale.ROOT));
        }
    }

    public static final ModConfigSpec.BooleanValue LW_ENABLED, LW_WINDY_NEAR;
    public static final ModConfigSpec.EnumValue<LivingWindProfile.Preset> LW_PRESET;
    public static final ModConfigSpec.DoubleValue LW_FAR, LW_NEAR, LW_GUSTS, LW_PUSH, LW_RETURN;
    public static final ModConfigSpec.IntValue LW_FULL_AT;
    public static final ModConfigSpec.EnumValue<Trails> LW_TRAILS;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        AMBIENT = builder.comment("Show the gentle ambient wind toward the target (the gust is always available).")
                .define("ambientWind", true);
        DENSITY = builder.comment(
                        "All winds together: how many, on top of each wind's own density (My winds in the book).")
                .defineInRange("density", 1.0, 0.1, 3.0);
        OPACITY = builder.comment(
                        "Plain wind streaks: how visible at most, on top of the wind's own opacity (My winds in the book).")
                .defineInRange("opacity", 0.8, 0.1, 1.0);
        MAX_STREAKS =
                builder.comment("Hard cap on live wind streaks (performance).").defineInRange("maxStreaks", 60, 4, 200);
        GUST_SOUND = builder.define("gustSound", true);
        FIREFLY_LIGHT = builder.comment(
                        "Fireflies light up the cave around them (a few invisible client-side light blocks, very cheap).")
                .define("fireflyLight", true);
        LEAD_UNDERGROUND = builder.comment(
                        "To a buried structure, the guide leads to a cave entrance, then down to it.",
                        "If false, it stops on the ground right above the structure.")
                .define("leadUnderground", true);
        GUIDE_PLACES = builder.comment(
                        "A creature instead of the wind in some places only, e.g. outdoor=minecraft:fox,water=minecraft:dolphin (places: outdoor, cave, water, hot).",
                        "Chosen in My winds. A creature chosen for everywhere (guide) goes before.")
                .define("guidePlaces", "");
        GUIDE_ORDER = builder.comment("The order of the posters on the boards of the Guides tab, as you moved them.")
                .define("guideOrder", "");
        GUIDE_FAVOURITES = builder.comment("Guides and winds starred in the book's Guides tab: first on their board.")
                .define("guideFavourites", "");
        BOOK_TABS = builder.comment(
                        "The order of the book's bookmarks, as you moved them (hold one and slide it). Empty: the usual order.")
                .define("bookTabs", "");
        BOOK_MOTION = builder.comment(
                        "The book moves: bookmarks slide, pages turn, previews spin. Off: everything stays still.")
                .define("bookMotion", true);
        STEER_WINDY = builder.comment(
                        "If the Windy mod is installed, its wind particles blow toward the target you are tracking.",
                        "With Living Wind installed, Living Wind carries them instead (its own wind is turned toward the target) and this option is left aside.",
                        "Read live: no restart needed.")
                .define("steerWindyWind", true);
        USE_WINDY_SPRITES = builder.comment(
                        "If the Windy mod is installed, draw the guiding wind with Windy's own sprites.")
                .define("useWindySprites", true);
        GUIDE = builder.translation("guidingwind.configuration.guide.who")
                .comment(
                        "Who shows the way: empty = the wind, the id of any living creature (e.g. minecraft:fox), a model (gecko:<id> or model:<id>),",
                        "or the id of a wind of a pack made to guide. It then walks ahead of the player.",
                        "Only an image: it cannot be touched or hurt.")
                .define("guide", "");
        GUIDE_NEAREST = builder.comment(
                        "The guide always walks ahead. When the player comes closer than this (blocks), it speeds up, however fast the player is.")
                .defineInRange("guideNearest", 4.0, 1.5, 32);
        GUIDE_FARTHEST = builder.comment(
                        "How far ahead the guide may get (blocks): there it goes at the player's own speed, or waits if the player has stopped.")
                .defineInRange("guideFarthest", 12.0, 4, 64);
        GUIDE_FASTER = builder.comment(
                        "How much faster than the player the guide walks between the two (1.1: a tenth faster), so that the player has to keep up.")
                .defineInRange("guideFaster", 1.1, 1, 3);
        GUIDE_LIVELINESS = builder.comment(
                        "How much the guide wanders and varies its pace, to look alive (0: perfectly regular).")
                .defineInRange("guideLiveliness", 1.0, 0, 2);
        GUIDE_MOVES = builder.comment(
                        "What the guide can do besides walking, separated by commas: swim, water_walk, lava_walk, glide. Empty: what suits the creature.",
                        "Walking on water or lava may lead where the player has to find their own way across.")
                .define("guideMoves", "");
        GUIDE_SIZE = builder.comment("Size of the guide (1: its own, giants being brought down to two blocks).")
                .defineInRange("guideSize", 1.0, 0.1, 5);
        GUIDE_HOLDS = builder.comment(
                        "An item the guide holds, by its id (e.g. minecraft:lantern), if the creature can be seen holding things. Empty: nothing.")
                .define("guideHolds", "");
        GUIDE_LIGHT = builder.comment(
                        "Light around the guide: -1 = only if it holds something that shines (a lantern, a torch...), softly; 0 = never; 1 to 15 = always, this bright.",
                        "Seen by this player only; it changes nothing in the world.")
                .defineInRange("guideLight", -1, -1, 15);
        GUIDE_GHOST = builder.comment("The guide is see-through, like a ghost.").define("guideGhost", false);
        GUIDE_ACROSS = builder.comment(
                        "When there is no way on, the guide vanishes and waits on the other side, instead of stopping at the edge.")
                .define("guideAcross", false);
        GUIDE_WIND = builder.comment(
                        "With a creature guide: the wind streaks, and Living Wind's wind turned toward the target, show too. Off: the creature alone.")
                .define("guideWind", false);
        builder.comment("Quests (QuestLog, FTB Quests): how far they may lead you.")
                .push("quests");
        QUEST_JOURNEYS = builder.comment(
                        "AUTO: a quest may start its journey by itself. ASK: it only asks in the chat. MANUAL: only from the book's Missions.")
                .defineEnum("journeys", Journey.Mode.AUTO, Journey.Mode.AUTO, Journey.Mode.ASK, Journey.Mode.MANUAL);
        QUEST_TAKEOVER = builder.comment(
                        "A quest that asks for it may interrupt the journey you chose. Yours comes back when the quest's ends.")
                .define("takeover", true);
        QUEST_LOOKS = builder.comment("A quest may choose the guide and the wind of its journeys. Off: always yours.")
                .define("looks", true);
        builder.pop();
        builder.comment(
                        "Living Wind (either edition): during a journey, its wind blows toward your target, for you alone.")
                .push("livingWind");
        LW_ENABLED = builder.comment("Steer Living Wind's wind toward the target you are tracking. Read live.")
                .define("steer", true);
        LW_PRESET = builder.comment("GENTLE, NORMAL or STORM; CUSTOM uses the three values below.")
                .defineEnum("preset", LivingWindProfile.Preset.NORMAL);
        LW_FAR = builder.comment("Custom: wind strength when the journey begins (Living Wind's scale).")
                .defineInRange("far", 0.25, 0, 3);
        LW_NEAR = builder.comment("Custom: wind strength close to the target (never above Living Wind's own maximum).")
                .defineInRange("near", 1.4, 0, 3);
        LW_GUSTS = builder.comment("Custom: gusts close to the target (none far away).")
                .defineInRange("gustsNear", 0.6, 0, 2);
        LW_FULL_AT = builder.comment("Distance to the target, in blocks, under which the wind is at its strongest.")
                .defineInRange("strongestWithin", 64, 8, 512);
        LW_WINDY_NEAR = builder.comment("A windy period close to the target (louder wind, more leaves).")
                .define("windyNear", true);
        LW_PUSH = builder.comment("How much the wind pushes you toward the target (0: not at all).")
                .defineInRange("push", 0.3, 0, 1);
        LW_RETURN = builder.comment("Seconds for the natural wind to come back after a journey.")
                .defineInRange("returnSeconds", 5.0, 1, 30);
        LW_TRAILS = builder.comment("Guiding Wind's wind streaks beside Living Wind's: FULL, LIGHT or OFF.")
                .defineEnum("ourTrails", Trails.LIGHT);
        builder.pop();
        SPEC = builder.build();
    }

    /** What the former "windStyle" option asked for (WIND or FIREFLY), read before the file is rewritten without it; null: nothing. */
    public static String formerStyle;

    static void readFormer() {
        try {
            var file = FMLPaths.CONFIGDIR.get().resolve("guidingwind-client.toml");
            if (!Files.isRegularFile(file)) return;
            var m = Pattern.compile("windStyle\\s*=\\s*\"(WIND|FIREFLY)\"").matcher(Files.readString(file));
            if (m.find()) formerStyle = m.group(1);
        } catch (IOException ignored) {
        }
    }

    private ClientConfig() {}
}
