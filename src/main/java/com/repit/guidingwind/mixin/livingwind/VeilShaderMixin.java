package com.repit.guidingwind.mixin.livingwind;

import com.repit.guidingwind.compat.livingwind.LivingWindFoliage;
import java.io.BufferedReader;
import java.io.IOException;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Veil (shipped inside Sable, so with Create Aeronautics) compiles the game's shaders a second time from the files, and
 * loses what Living Wind changed in the foliage one: plants then ignore the wind and only sway. The second reading goes
 * through Living Wind too. Optional: without Veil, or if it changes this method, nothing applies.
 */
@Pseudo
@Mixin(targets = "foundry.veil.impl.client.render.dynamicbuffer.VanillaShaderCompiler", remap = false)
public abstract class VeilShaderMixin {
    @Redirect(
            method = "compileShader",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/packs/resources/ResourceManager;openAsReader(Lnet/minecraft/resources/ResourceLocation;)Ljava/io/BufferedReader;"),
            require = 0)
    private BufferedReader guidingwind$withLivingWind(ResourceManager files, ResourceLocation path) throws IOException {
        return LivingWindFoliage.open(files, path);
    }
}
