package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.FireRecolorPack;
import com.repit.guidingwind.registry.ModRegistry;

/**
 * Which sprites the plain wind wears, decided in one place for the guide, the test, the preview and the fallbacks: with
 * the Windy mod (and {@code useWindySprites} on) Windy's, else ours. For the player it is one wind and one ablaze wind,
 * with one set of settings, kept under "own" and "own_fire".
 */
public final class WindSkin {
    /** The style really drawn here for this one. */
    public static String draw(String style) {
        boolean windy = ModRegistry.WINDY_STREAK != null && ClientConfig.USE_WINDY_SPRITES.get();
        return switch (base(style)) {
            case "own" -> windy ? "windy" : "own";
            case "own_fire" -> windy && FireRecolorPack.ready() ? "windy_fire" : "own_fire";
            default -> style;
        };
    }

    /** The wind behind a style, whatever its sprites. */
    public static String base(String style) {
        return style.equals("windy") ? "own" : style.equals("windy_fire") ? "own_fire" : style;
    }

    /** The other sprites of the same wind, or null if it has only one look. */
    static String twin(String style) {
        return switch (style) {
            case "own" -> "windy";
            case "own_fire" -> "windy_fire";
            case "windy" -> "own";
            case "windy_fire" -> "own_fire";
            default -> null;
        };
    }

    private WindSkin() {}
}
