package com.repit.guidingwind.client;

import com.repit.guidingwind.compat.livingwind.LivingWindLink;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * Windy's wind particles during a journey: one pilot only. Windy makes them still and the game gives each a random
 * drift, which hides any wind. With Living Wind linked, Living Wind is the pilot: it pushes every particle with its wind
 * (turned toward the target), and each Windy particle is born along that same wind instead of the random drift. Without
 * it, if the option allows, each one is born heading for the target. Pace and rise are kept.
 */
public final class WindySteer {
    public enum Pilot {
        LIVING_WIND,
        GUIDING_WIND,
        NONE
    }

    /** Who turns Windy's wind now. */
    public static Pilot pilot() {
        if (LivingWindLink.working()) return Pilot.LIVING_WIND;
        return ClientConfig.STEER_WINDY.get() ? Pilot.GUIDING_WIND : Pilot.NONE;
    }

    /**
     * Where a Windy wind particle about to be made should blow ({x, z}, unit), or null to leave it alone. Windy's own
     * particle is a flat picture facing the camera whose drawing always blows to the right, so it cannot be turned:
     * during a journey it is drawn instead as our streak wearing Windy's sprites, which lies along its heading.
     */
    public static double[] heading(ParticleOptions options, double x, double z) {
        if (!WindGuide.active() || WindGuide.exitMode()) return null;
        var key = BuiltInRegistries.PARTICLE_TYPE.getKey(options.getType());
        if (key == null || !key.getNamespace().equals("windy")) return null;
        switch (pilot()) {
            case LIVING_WIND -> { // Living Wind's own wind, as it blows now
                float deg = LivingWindLink.steering() ? LivingWindLink.windHeading() : Float.NaN;
                if (Float.isNaN(deg)) return null;
                return new double[] {-Math.sin(Math.toRadians(deg)), Math.cos(Math.toRadians(deg))};
            }
            case GUIDING_WIND -> {
                if (MobGuide.leads() && !JourneyStyle.windToo())
                    return null; // a creature guides alone, as for Living Wind
                var level = Minecraft.getInstance().level;
                var target = WindGuide.target();
                BlockPos aim = WindGuide.aim();
                if (level == null || target == null || aim == null || target.dimension() != level.dimension())
                    return null;
                double dx = aim.getX() + 0.5 - x, dz = aim.getZ() + 0.5 - z, len = Math.sqrt(dx * dx + dz * dz);
                return len < 1 ? null : new double[] {dx / len, dz / len};
            }
            default -> {
                return null;
            }
        }
    }

    private WindySteer() {}
}
