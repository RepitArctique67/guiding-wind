package com.repit.guidingwind.mixin;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** What the wind needs of a particle it carries: its previous place (smooth movement), and no bumping into blocks by itself. */
@Mixin(Particle.class)
public interface ParticleAccess {
    @Accessor("xo")
    void guidingwind$xo(double v);

    @Accessor("yo")
    void guidingwind$yo(double v);

    @Accessor("zo")
    void guidingwind$zo(double v);

    @Accessor("hasPhysics")
    void guidingwind$physics(boolean v);

    @Accessor("xd")
    double guidingwind$xd();

    @Accessor("yd")
    double guidingwind$yd();

    @Accessor("zd")
    double guidingwind$zd();
}
