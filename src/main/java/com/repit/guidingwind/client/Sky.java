package com.repit.guidingwind.client;

import com.repit.guidingwind.GuidingWind;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.util.RandomSource;

/**
 * The night sky as the book draws it, flat: the stars of Spyglass Astronomy and the constellations the player drew there, or
 * the game's own stars without that mod. The sky turns around the east-west axis (x): it is the axis of the map.
 */
public final class Sky {
    /** A direction from the player, how bright (0 to 1), its colour. */
    public record Star(float x, float y, float z, float light, int color) {}

    /** A constellation: its name (empty: not named yet) and its lines, each two directions. */
    public record Figure(String name, List<float[]> lines, Object own) {
        /** How many stars it joins. */
        public int stars() {
            Set<String> s = new HashSet<>();
            for (float[] l : lines) {
                s.add(l[0] + " " + l[1]);
                s.add(l[3] + " " + l[4]);
            }
            return s.size();
        }
    }

    private static boolean broken;

    /** Read when the page opens. */
    public static List<Star> stars() {
        if (!broken && SpyglassBridge.available())
            try {
                List<Star> l = SpyglassBridge.stars();
                if (!l.isEmpty()) return l;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                broken = true;
                GuidingWind.LOGGER.warn(
                        "Spyglass Astronomy's stars cannot be read: the book shows the game's own ({})", e.toString());
            }
        return vanilla();
    }

    public static List<Figure> figures() {
        if (!broken && SpyglassBridge.available())
            try {
                return SpyglassBridge.figures();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                GuidingWind.LOGGER.warn(
                        "Spyglass Astronomy could not be read, its constellations are left out: {}", e.toString());
                broken = true;
            }
        return List.of();
    }

    /** Spyglass Astronomy does it, as with its own command; false if it cannot. */
    public static boolean name(Figure f, String name) {
        return SpyglassBridge.command("NameCommand", "name", f.own(), name);
    }

    public static boolean share(Figure f) {
        return SpyglassBridge.command("ShareCommand", "share", f.own());
    }

    /** The same draw as the game's (LevelRenderer): same seed, same places. */
    private static List<Star> vanilla() {
        RandomSource random = RandomSource.create(10842L);
        List<Star> out = new ArrayList<>();
        for (int i = 0; i < 1500; i++) {
            float x = random.nextFloat() * 2 - 1,
                    y = random.nextFloat() * 2 - 1,
                    z = random.nextFloat() * 2 - 1,
                    size = 0.15f + random.nextFloat() * 0.1f,
                    lengthSquared = x * x + y * y + z * z;
            if (lengthSquared <= 0.010000001f || lengthSquared >= 1) continue;
            float k = (float) (1 / Math.sqrt(lengthSquared));
            out.add(new Star(x * k, y * k, z * k, (size - 0.1f) * 6, 0xFFFFFF));
            random.nextDouble(); // the star's own turn
        }
        return out;
    }

    private Sky() {}
}
