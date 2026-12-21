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

    @Inject(method = "createParticle", at = @At("RETURN"))
    private void guidingwind$steerWindy(ParticleOptions options, double x, double y, double z, double xd, double yd, double zd, CallbackInfoReturnable<Particle> cir) {
        if (cir.getReturnValue() != null) com.repit.guidingwind.client.WindySteer.adjust(cir.getReturnValue(), options, x, z);
    }
}
