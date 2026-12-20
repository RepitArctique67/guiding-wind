package com.repit.guidingwind.client;

import com.repit.guidingwind.GuidingWind;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.RandomSource;

/**
 * The night sky as the book draws it, flat: the stars of Spyglass Astronomy and the constellations the player drew there, or
 * the game's own stars without that mod. The sky turns around the east-west axis (x): it is the axis of the map.
 */
public final class Sky {
    /** A direction from the player, how bright (0 to 1), its colour. */
    public record Star(float x, float y, float z, float light, int color) {}

    /** A constellation: its name (empty: not named yet) and its lines, each two directions. */
    public record Figure(String name, List<float[]> lines) {}

    private static boolean broken;

    /** Read when the page opens. */
    public static List<Star> stars() {
        if (!broken && SpyglassBridge.available()) try {
            List<Star> l = SpyglassBridge.stars();
            if (!l.isEmpty()) return l;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            GuidingWind.LOGGER.warn("Spyglass Astronomy's stars cannot be read: the book shows the game's own ({})", e.toString());
        }
        return vanilla();
    }

    public static List<Figure> figures() {
        if (!broken && SpyglassBridge.available()) try {
            return SpyglassBridge.figures();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
        }
        return List.of();
    }

    /** The same draw as the game's (LevelRenderer): same seed, same places. */
    private static List<Star> vanilla() {
        RandomSource r = RandomSource.create(10842L);
        List<Star> out = new ArrayList<>();
        for (int i = 0; i < 1500; i++) {
            float x = r.nextFloat() * 2 - 1, y = r.nextFloat() * 2 - 1, z = r.nextFloat() * 2 - 1, size = 0.15f + r.nextFloat() * 0.1f, d = x * x + y * y + z * z;
            if (d <= 0.010000001f || d >= 1) continue;
            float k = (float) (1 / Math.sqrt(d));
            out.add(new Star(x * k, y * k, z * k, (size - 0.1f) * 6, 0xFFFFFF));
            r.nextDouble(); // the star's own turn
        }
        return out;
    }

    private Sky() {}
}
