package com.repit.guidingwind.mixin;

import com.repit.guidingwind.client.WindStreakParticle;
import com.repit.guidingwind.client.WindySteer;
import com.repit.guidingwind.client.wind.WindParticles;
import com.repit.guidingwind.registry.ModRegistry;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Particles that need settings (a colour, a block...): the last ones seen serve as an example for the workshop. And
 * Windy's wind particles, once made, are turned toward the target ({@link com.repit.guidingwind.client.WindySteer}).
 */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineWindMixin {
    @Inject(method = "createParticle", at = @At("HEAD"))
    private void guidingwind$seen(
            ParticleOptions options,
            double x,
            double y,
            double z,
            double xd,
            double yd,
            double zd,
            CallbackInfoReturnable<Particle> cir) {
        WindParticles.seen(options);
    }

    /** Resources reloaded or world changed: every particle is dropped without a word, ours are no longer counted. */
    @Inject(method = "clearParticles", at = @At("TAIL"))
    private void guidingwind$cleared(CallbackInfo ci) {
        WindStreakParticle.resetCount();
    }

    @Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
    private void guidingwind$steerWindy(
            ParticleOptions options,
            double x,
            double y,
            double z,
            double xd,
            double yd,
            double zd,
            CallbackInfoReturnable<Particle> cir) {
        if (ModRegistry.WINDY_STREAK == null) return;
        double[] h = WindySteer.heading(options, x, z);
        if (h != null)
            cir.setReturnValue(((ParticleEngine) (Object) this)
                    .createParticle(ModRegistry.WINDY_STREAK.get(), x, y, z, h[0] * 0.15, 0.005, h[1] * 0.15));
    }
}
