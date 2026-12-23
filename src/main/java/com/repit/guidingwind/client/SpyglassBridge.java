package com.repit.guidingwind.client;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.network.ConstellationFoundPayload;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * With Spyglass Astronomy (client side, reflection, no compile dependency):
 * <ul>
 *   <li>while guiding at night, the player's own constellation closest to the direction of the target
 *       is selected (Spyglass Astronomy highlights it): the stars show the way;</li>
 *   <li>each constellation the player names for the first time is a discovery: an echo fragment.</li>
 * </ul>
 * Without the mod, {@link StarGuide} draws its own constellation instead.
 */
final class SpyglassBridge {
    private static boolean broken;
    private static Field constellations, name;
    private static Method average, isUnnamed, select;
    private static final Set<String> KNOWN = new HashSet<>();
    private static boolean primed;

    static boolean available() {
        return !broken && ModList.get().isLoaded("spyglass_astronomy") && init();
    }

    private static boolean init() {
        if (constellations != null) return true;
        try {
            Class<?> client = Class.forName("com.nettakrim.spyglass_astronomy.SpyglassAstronomyClient");
            Class<?> type = Class.forName("com.nettakrim.spyglass_astronomy.Constellation");
            constellations = client.getField("constellations");
            name = type.getField("name");
            average = type.getMethod("getAveragePosition");
            isUnnamed = type.getMethod("isUnnamed");
            select = type.getMethod("select");
            return true;
        } catch (ReflectiveOperationException | LinkageError e) {
            broken = true;
            GuidingWind.LOGGER.warn("Spyglass Astronomy bridge disabled (API changed?)", e);
            return false;
        }
    }

    private static List<?> list() throws IllegalAccessException {
        Object l = constellations.get(null);
        return l instanceof List<?> ls ? ls : List.of();
    }

    /**
     * Selects the constellation nearest to the bearing (dx, dz) and above the horizon. The sky turns
     * like vanilla's (rotate -90 deg around Y, then the time of day around X). False if none is up.
     */
    static boolean guide(ClientLevel level, double dx, double dz) {
        try {
            float tod = level.getTimeOfDay(1f);
            var rot = new Quaternionf().rotateY((float) Math.toRadians(-90)).rotateX((float) (tod * Math.PI * 2));
            Object best = null;
            double bestDot = -2;
            for (Object constellation : list()) {
                Vector3f direction = new Vector3f((Vector3f) average.invoke(constellation)).normalize();
                rot.transform(direction);
                if (direction.y < 0.08f) continue; // below or on the horizon
                double h = Math.sqrt(direction.x * direction.x + direction.z * direction.z);
                double dot = h < 1e-4 ? -1 : (direction.x * dx + direction.z * dz) / h;
                if (dot > bestDot) {
                    bestDot = dot;
                    best = constellation;
                }
            }
            if (best == null || bestDot < 0.3) return false;
            select.invoke(best);
            return true;
        } catch (Throwable t) {
            broken = true;
            GuidingWind.LOGGER.warn("Spyglass Astronomy bridge disabled", t);
            return false;
        }
    }

    private static Method starAngle;

    /** Spyglass Astronomy's current sky angle in degrees (its stars turn by it around X, after -90 around Y), or null. */
    static Float starAngle() {
        try {
            if (starAngle == null)
                starAngle = Class.forName("com.nettakrim.spyglass_astronomy.SpyglassAstronomyClient")
                        .getMethod("getStarAngle");
            return (Float) starAngle.invoke(null);
        } catch (Throwable t) {
            // another version of Spyglass Astronomy: the sky keeps its usual angle
            return null;
        }
    }

    /** New named constellations since last time: each is a discovery (the first look only primes the list). */
    static void checkDiscoveries() {
        try {
            for (Object c : list()) {
                if ((boolean) isUnnamed.invoke(c)) continue;
                String n = String.valueOf(name.get(c));
                if (KNOWN.add(n) && primed) PacketDistributor.sendToServer(new ConstellationFoundPayload(n));
            }
            primed = true;
        } catch (Throwable t) {
            GuidingWind.LOGGER.warn(
                    "Spyglass Astronomy could not be read, its discoveries no longer count: {}", t.toString());
            broken = true;
        }
    }

    /** The stars as the mod made them: direction (x, y, z), brightness, colour. */
    static List<Sky.Star> stars() throws ReflectiveOperationException {
        List<Sky.Star> out = new ArrayList<>();
        Method position = null, alpha = null, color = null;
        Object l = Class.forName("com.nettakrim.spyglass_astronomy.SpyglassAstronomyClient")
                .getField("stars")
                .get(null);
        if (l instanceof List<?> all)
            for (Object star : all) {
                if (position == null) {
                    position = star.getClass().getMethod("getPosition");
                    alpha = star.getClass().getMethod("getAlpha");
                    color = star.getClass().getMethod("getColor");
                }
                float[] p = (float[]) position.invoke(star);
                int[] c = (int[]) color.invoke(star);
                out.add(new Sky.Star(p[0], p[1], p[2], (float) alpha.invoke(star), c[0] << 16 | c[1] << 8 | c[2]));
            }
        return out;
    }

    /** The constellations the player drew, with their lines. */
    static List<Sky.Figure> figures() throws ReflectiveOperationException {
        List<Sky.Figure> out = new ArrayList<>();
        Method lines = null, ends = null, position = null;
        for (Object constellation : list()) {
            if (lines == null) lines = constellation.getClass().getMethod("getLines");
            List<float[]> drawn = new ArrayList<>();
            for (Object line : (List<?>) lines.invoke(constellation)) {
                if (ends == null) ends = line.getClass().getMethod("getStars");
                Object[] two = (Object[]) ends.invoke(line);
                if (two == null || two.length < 2 || two[0] == null || two[1] == null) continue;
                if (position == null) position = two[0].getClass().getMethod("getPosition");
                float[] a = (float[]) position.invoke(two[0]), b = (float[]) position.invoke(two[1]);
                drawn.add(new float[] {a[0], a[1], a[2], b[0], b[1], b[2]});
            }
            if (!drawn.isEmpty())
                out.add(new Sky.Figure(
                        (boolean) isUnnamed.invoke(constellation) ? "" : String.valueOf(name.get(constellation)),
                        drawn,
                        constellation));
        }
        return out;
    }

    /** What one of the mod's commands does, without typing it. */
    static boolean command(String where, String what, Object... with) {
        try {
            Class<?> type = Class.forName("com.nettakrim.spyglass_astronomy.commands." + where);
            for (Method method : type.getDeclaredMethods()) {
                if (!method.getName().equals(what)
                        || method.getParameterCount() != with.length
                        || !method.getParameterTypes()[0].isInstance(with[0])) continue;
                method.setAccessible(true);
                method.invoke(
                        Modifier.isStatic(method.getModifiers())
                                ? null
                                : type.getConstructor().newInstance(),
                        with);
                return true;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            GuidingWind.LOGGER.warn("Spyglass Astronomy: {} failed from the book", where, e);
        }
        return false;
    }

    static void reset() {
        KNOWN.clear();
        primed = false;
    }

    private SpyglassBridge() {}
}
