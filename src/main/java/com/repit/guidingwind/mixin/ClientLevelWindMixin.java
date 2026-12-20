package com.repit.guidingwind.mixin;

import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.WindGuide;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * With the Windy mod, its ambient wind particles blow toward the target being tracked (same strength, new heading), so
 * the sky never contradicts the guide. Only Windy's own particle type; the option is read at each particle (live).
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelWindMixin {
    @Unique
    private static boolean guidingwind$steering;

    @Shadow
    public abstract void addParticle(ParticleOptions options, double x, double y, double z, double xd, double yd, double zd);

    @Inject(method = "addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V", at = @At("HEAD"), cancellable = true)
    private void guidingwind$steerWindy(ParticleOptions options, double x, double y, double z, double xd, double yd, double zd, CallbackInfo ci) {
        if (guidingwind$steering || !ClientConfig.STEER_WINDY.get() || !WindGuide.active() || WindGuide.exitMode()) return;
        var key = BuiltInRegistries.PARTICLE_TYPE.getKey(options.getType());
        if (key == null || !key.getNamespace().equals("windy")) return;
        var target = WindGuide.target();
        ClientLevel self = (ClientLevel) (Object) this;
        if (target == null || target.dimension() != self.dimension()) return;
        double dx = target.pos().getX() + 0.5 - x, dz = target.pos().getZ() + 0.5 - z, len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1) return;
        double speed = Math.max(Math.sqrt(xd * xd + zd * zd), 0.02);
        ci.cancel();
        guidingwind$steering = true;
        try {
            addParticle(options, x, y, z, dx / len * speed, yd, dz / len * speed);
        } finally {
            guidingwind$steering = false;
        }
    }
}
