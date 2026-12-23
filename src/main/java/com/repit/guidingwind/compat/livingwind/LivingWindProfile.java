package com.repit.guidingwind.compat.livingwind;

import java.util.Locale;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.TranslatableEnum;

/**
 * How the world's wind (Living Wind's) behaves during a journey, with no tie to that mod: pure numbers, tested by
 * GameTests. The progress {@code p} goes from 0 (where the search began) to 1 (within the last stretch, where the wind
 * is at its strongest); a profile turns it into a strength, gusts, turbulence, direction instability and a windy period.
 */
public final class LivingWindProfile {
    public enum Preset implements TranslatableEnum {
        GENTLE(0.15, 0.8, 0.3),
        NORMAL(0.5, 1.4, 0.6),
        STORM(0.6, 1.8, 1.0),
        CUSTOM(0.25, 1.4, 0.6);
        public final double far, near, gusts;

        Preset(double far, double near, double gusts) {
            this.far = far;
            this.near = near;
            this.gusts = gusts;
        }

        @Override
        public Component getTranslatedName() {
            return Component.translatable("screen.guidingwind.livingwind.preset." + name().toLowerCase(Locale.ROOT));
        }
    }

    /** What the world's wind should be at one moment of the journey. */
    public record Values(
            float strength,
            float directionDegrees,
            float turbulence,
            float instability,
            float gust,
            boolean windyPeriod) {}

    /**
     * Progress of the journey. {@code start}: the distance when the search began; {@code now}: the distance left;
     * {@code full}: the distance under which the wind is at its strongest. Walking away never goes below 0.
     */
    public static double progress(double start, double now, double full) {
        if (now <= full) return 1;
        if (start <= full) return 0; // started inside the last stretch, then walked out of it
        return clamp((start - now) / (start - full), 0, 1);
    }

    /** Living Wind's convention: the heading the wind blows TO, 0 = south (+Z), 90 = west (-X), 180 = north, 270 = east. */
    public static float heading(double dx, double dz) {
        double deg = Math.toDegrees(Math.atan2(-dx, dz));
        return (float) (deg < 0 ? deg + 360 : deg);
    }

    /** The wind at progress {@code p}, toward {@code heading}, never stronger than {@code cap} (Living Wind's own limit). */
    public static Values at(
            double p, float heading, double far, double near, double gusts, boolean windyNear, double cap) {
        double s = smooth(clamp(p, 0, 1));
        double strength = clamp(far + (near - far) * s, 0, cap);
        double gust = Math.max(0, gusts) * s * s; // none far away, light midway, frequent close
        double turbulence = 0.2 + 0.25 * Math.sin(Math.PI * s); // calmest at both ends, liveliest midway
        double instability = 0.45 - 0.4 * s; // a wandering breeze far away, a sure heading close
        return new Values(
                (float) strength, heading, (float) turbulence, (float) instability, (float) gust, windyNear && p > 0.8);
    }

    /** Between the natural wind (w = 0) and the guiding one (w = 1); the heading takes the shortest way round. */
    public static float mixDegrees(float natural, float guided, double w) {
        float d = ((guided - natural) % 360 + 540) % 360 - 180;
        float out = (float) (natural + d * clamp(w, 0, 1));
        return (out % 360 + 360) % 360;
    }

    public static float mix(float natural, float guided, double w) {
        return (float) (natural + (guided - natural) * clamp(w, 0, 1));
    }

    static double smooth(double x) {
        return x * x * (3 - 2 * x);
    }

    static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    private LivingWindProfile() {}
}
