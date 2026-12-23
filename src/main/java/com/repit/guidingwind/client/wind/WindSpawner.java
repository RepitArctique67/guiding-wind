package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.registry.ModRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.world.phys.Vec3;

/** Puts one element of a wind in the world, whatever its family: the guide and the workshop's test both use it. */
public final class WindSpawner {
    /** True if something was placed. Velocity: the wind's direction and pace (particles take it as is). */
    public static boolean spawn(
            ClientLevel level, String style, double x, double y, double z, double vx, double vy, double vz) {
        style = WindSkin.draw(style); // the plain wind wears Windy's sprites when that mod is there
        switch (WindPacks.custom(style) ? "custom" : style) {
            case "tumbleweed", "ally" -> {
                // nothing to draw here: the plain wind
                if (!WindObjects.drawable(style)) return spawn(level, "own", x, y, z, vx, vy, vz);
                if (level.random.nextInt(12) != 0) return true; // a few at a time: they are big
                double h = Math.sqrt(vx * vx + vz * vz);
                if (h < 1e-6) return false;
                WindObjects.spawn(style, new Vec3(x, y, z), new Vec3(vx / h, 0, vz / h));
                return true;
            }
            case "custom" -> {
                WindDef mix = WindPacks.of(style); // any particles, each one carried by the same wind
                int n = mix.particles().size(), first = n == 0 ? 0 : level.random.nextInt(n);
                Particle particle = null;
                for (int i = 0; i < n && particle == null; i++)
                    particle = WindParticles.make(
                            mix.particles().get((first + i) % n),
                            x,
                            y,
                            z,
                            vx,
                            vy,
                            vz); // one picked at random among those that work here
                // none left (their mod is gone): the plain wind
                if (particle == null) return spawn(level, "own", x, y, z, vx, vy, vz);
                // One that draws nothing only spawns others where it stands: nothing to carry.
                Minecraft.getInstance()
                        .particleEngine
                        .add(
                                particle.getRenderType() == ParticleRenderType.NO_RENDER
                                        ? particle
                                        : new WindRider(level, x, y, z, vx, vy, vz, particle, mix));
                return true;
            }
            default -> {
                SimpleParticleType t =
                        switch (style) {
                            case "firefly" -> ModRegistry.FIREFLY.get();
                            case "bubble" -> ModRegistry.BUBBLE.get();
                            case "dust_ball" -> ModRegistry.DUST_BALL.get();
                            case "mist" -> ModRegistry.MIST.get();
                            case "own_fire" -> ModRegistry.WIND_STREAK_FIRE.get();
                            case "windy" -> ModRegistry.WINDY_STREAK.get();
                            case "windy_fire" -> ModRegistry.WINDY_STREAK_FIRE.get();
                            default -> ModRegistry.WIND_STREAK.get();
                        };
                level.addParticle(t, x, y, z, vx, vy, vz);
                return true;
            }
        }
    }

    private WindSpawner() {}
}
