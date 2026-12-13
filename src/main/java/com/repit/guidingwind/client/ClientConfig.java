package com.repit.guidingwind.client;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class ClientConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue AMBIENT;
    public static final ModConfigSpec.DoubleValue DENSITY;
    public static final ModConfigSpec.DoubleValue OPACITY;
    public static final ModConfigSpec.IntValue MAX_STREAKS;
    public static final ModConfigSpec.BooleanValue GUST_SOUND;
    public static final ModConfigSpec.BooleanValue FIREFLY_LIGHT;
    public static final ModConfigSpec.BooleanValue USE_WINDY_SPRITES;
    public enum WindStyle { AUTO, WIND, FIREFLY }
    public static final ModConfigSpec.EnumValue<WindStyle> WIND_STYLE;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        AMBIENT = b.comment("Show the gentle ambient wind toward the target (the gust is always available).")
                .define("ambientWind", true);
        DENSITY = b.comment("Wind density multiplier.").defineInRange("density", 1.0, 0.1, 3.0);
        OPACITY = b.comment("Maximum opacity of a wind streak.").defineInRange("opacity", 0.8, 0.1, 1.0);
        MAX_STREAKS = b.comment("Hard cap on live wind streaks (performance).").defineInRange("maxStreaks", 60, 4, 200);
        GUST_SOUND = b.define("gustSound", true);
        FIREFLY_LIGHT = b.comment("Fireflies light up the cave around them (a few invisible client-side light blocks, very cheap).")
                .define("fireflyLight", true);
        USE_WINDY_SPRITES = b.comment("If the Windy mod is installed, draw the guiding wind with Windy's own sprites.")
                .define("useWindySprites", true);
        WIND_STYLE = b.comment("Look of the guide: AUTO = fireflies underground and wind outdoors, WIND = always wind, FIREFLY = always fireflies.")
                .defineEnum("windStyle", WindStyle.AUTO);
        SPEC = b.build();
    }

    private ClientConfig() {}
}
