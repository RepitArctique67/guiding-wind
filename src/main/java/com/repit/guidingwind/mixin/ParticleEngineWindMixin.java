package com.repit.guidingwind.mixin;

import com.repit.guidingwind.client.wind.WindParticles;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Particles that need settings (a colour, a block...): the last ones seen serve as an example for the workshop. And
 * Windy's wind particles, once made, are turned toward the target ({@link com.repit.guidingwind.client.WindySteer}).
 */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineWindMixin {
    @Inject(method = "createParticle", at = @At("HEAD"))
    private void guidingwind$seen(ParticleOptions options, double x, double y, double z, double xd, double yd, double zd, CallbackInfoReturnable<Particle> cir) {
        WindParticles.seen(options);
    }

    @Inject(method = "createParticle", at = @At("HEAD"), cancellable = true)
    private void guidingwind$steerWindy(ParticleOptions options, double x, double y, double z, double xd, double yd, double zd, CallbackInfoReturnable<Particle> cir) {
        if (com.repit.guidingwind.registry.ModRegistry.WINDY_STREAK == null) return;
        double[] h = com.repit.guidingwind.client.WindySteer.heading(options, x, z);
        if (h != null) cir.setReturnValue(((ParticleEngine) (Object) this).createParticle(com.repit.guidingwind.registry.ModRegistry.WINDY_STREAK.get(), x, y, z, h[0] * 0.15, 0.005, h[1] * 0.15));
    }
}
