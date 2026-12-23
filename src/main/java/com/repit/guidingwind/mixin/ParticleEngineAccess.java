package com.repit.guidingwind.mixin;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Builds a particle without adding it to the world: the wind carries it itself. */
@Mixin(ParticleEngine.class)
public interface ParticleEngineAccess {
    @Invoker("makeParticle")
    <T extends ParticleOptions> Particle guidingwind$make(
            T options, double x, double y, double z, double xd, double yd, double zd);
}
