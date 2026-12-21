package com.repit.guidingwind.client;

import com.repit.guidingwind.compat.livingwind.LivingWindLink;
import com.repit.guidingwind.mixin.ParticleAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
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
    public enum Pilot { LIVING_WIND, GUIDING_WIND, NONE }

    /** Who turns Windy's wind now. */
    public static Pilot pilot() {
        if (LivingWindLink.working()) return Pilot.LIVING_WIND;
        return ClientConfig.STEER_WINDY.get() ? Pilot.GUIDING_WIND : Pilot.NONE;
    }

    public static void adjust(Particle particle, ParticleOptions options, double x, double z) {
        if (!WindGuide.active() || WindGuide.exitMode()) return;
        var key = BuiltInRegistries.PARTICLE_TYPE.getKey(options.getType());
        if (key == null || !key.getNamespace().equals("windy")) return;
        double hx, hz;
        switch (pilot()) {
            case LIVING_WIND -> { // Living Wind's own wind, as it blows now
                float deg = LivingWindLink.steering() ? LivingWindLink.windHeading() : Float.NaN;
                if (Float.isNaN(deg)) return;
                hx = -Math.sin(Math.toRadians(deg));
                hz = Math.cos(Math.toRadians(deg));
            }
            case GUIDING_WIND -> {
                var level = Minecraft.getInstance().level;
                var target = WindGuide.target();
                BlockPos aim = WindGuide.aim();
                if (level == null || target == null || aim == null || target.dimension() != level.dimension()) return;
                double dx = aim.getX() + 0.5 - x, dz = aim.getZ() + 0.5 - z, len = Math.sqrt(dx * dx + dz * dz);
                if (len < 1) return;
                hx = dx / len;
                hz = dz / len;
            }
            default -> { return; }
        }
        ParticleAccess p = (ParticleAccess) particle;
        double speed = Math.max(Math.sqrt(p.guidingwind$xd() * p.guidingwind$xd() + p.guidingwind$zd() * p.guidingwind$zd()), 0.08);
        particle.setParticleSpeed(hx * speed, p.guidingwind$yd(), hz * speed);
    }

    private WindySteer() {}
}
