package com.repit.guidingwind.client;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.network.ConstellationFoundPayload;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * M9 with Spyglass Astronomy (client side, reflection, no compile dependency):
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
            Class<?> c = Class.forName("com.nettakrim.spyglass_astronomy.Constellation");
            constellations = client.getField("constellations");
            name = c.getField("name");
            average = c.getMethod("getAveragePosition");
            isUnnamed = c.getMethod("isUnnamed");
            select = c.getMethod("select");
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
            var rot = new org.joml.Quaternionf().rotateY((float) Math.toRadians(-90)).rotateX((float) (tod * Math.PI * 2));
            Object best = null;
            double bestDot = -2;
            for (Object c : list()) {
                Vector3f v = new Vector3f((Vector3f) average.invoke(c)).normalize();
                rot.transform(v);
                if (v.y < 0.08f) continue; // below or on the horizon
                double h = Math.sqrt(v.x * v.x + v.z * v.z);
                double dot = h < 1e-4 ? -1 : (v.x * dx + v.z * dz) / h;
                if (dot > bestDot) { bestDot = dot; best = c; }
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
            if (starAngle == null) starAngle = Class.forName("com.nettakrim.spyglass_astronomy.SpyglassAstronomyClient").getMethod("getStarAngle");
            return (Float) starAngle.invoke(null);
        } catch (Throwable t) {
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
            broken = true;
        }
    }

    static void reset() {
        KNOWN.clear();
        primed = false;
    }

    private SpyglassBridge() {}
}
