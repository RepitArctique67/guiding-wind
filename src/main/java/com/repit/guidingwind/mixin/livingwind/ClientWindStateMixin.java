package com.repit.guidingwind.mixin.livingwind;

import com.repit.guidingwind.compat.livingwind.LivingWindLink;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Living Wind (either edition) keeps the wind every effect reads in one client class. Before its tick, and after each
 * new wind (from the server in the normal edition, from the local simulation in the Client Edition), the guiding wind
 * is written over it. Named by string and optional: without Living Wind, or if it renames these methods, nothing applies.
 */
@Pseudo
@Mixin(targets = "com.macatmovie.livingwind.client.ClientWindState", remap = false)
public abstract class ClientWindStateMixin {
    @Inject(method = "tick", at = @At("HEAD"), require = 0)
    private static void guidingwind$beforeTick(CallbackInfo ci) {
        LivingWindLink.apply();
    }

    @Inject(
            method = {"accept", "acceptLocal"},
            at = @At("TAIL"),
            require = 0)
    private static void guidingwind$afterWind(CallbackInfo ci) {
        LivingWindLink.apply();
    }
}
