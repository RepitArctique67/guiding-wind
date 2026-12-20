package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.registry.ModRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.world.phys.Vec3;

/** Puts one element of a wind in the world, whatever its family: the guide and the workshop's test both use it. */
public final class WindSpawner {
    /** True if something was placed. Velocity: the wind's direction and pace (particles take it as is). */
    public static boolean spawn(ClientLevel level, String style, double x, double y, double z, double vx, double vy, double vz) {
        style = WindSkin.draw(style); // the plain wind wears Windy's sprites when that mod is there
        switch (WindPacks.custom(style) ? "custom" : style) {
            case "tumbleweed", "ally" -> {
                if (!WindObjects.drawable(style)) return spawn(level, "own", x, y, z, vx, vy, vz); // nothing to draw here: the plain wind
                if (level.random.nextInt(12) != 0) return true; // a few at a time: they are big
                double h = Math.sqrt(vx * vx + vz * vz);
                if (h < 1e-6) return false;
                WindObjects.spawn(style, new Vec3(x, y, z), new Vec3(vx / h, 0, vz / h));
                return true;
            }
            case "custom" -> {
                WindDef mix = WindPacks.of(style); // any particles, each one carried by the same wind
                int n = mix.particles().size(), first = n == 0 ? 0 : level.random.nextInt(n);
                String entry = null;
                for (int i = 0; i < n && entry == null; i++) { // one picked at random among those that work here
                    String e = mix.particles().get((first + i) % n);
                    if (WindParticles.options(e) != null) entry = e;
                }
                var p = entry == null ? null : WindParticles.make(entry, x, y, z, vx, vy, vz);
                if (p == null) return false;
                // One that draws nothing only spawns others where it stands: nothing to carry.
                Minecraft.getInstance().particleEngine.add(p.getRenderType() == ParticleRenderType.NO_RENDER ? p : new WindRider(level, x, y, z, vx, vy, vz, p, mix));
                return true;
            }
            default -> {
                SimpleParticleType t = switch (style) {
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
