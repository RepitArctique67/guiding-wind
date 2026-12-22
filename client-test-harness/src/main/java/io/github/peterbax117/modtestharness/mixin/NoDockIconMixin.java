package io.github.peterbax117.modtestharness.mixin;

import com.mojang.blaze3d.platform.GLX;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Local addition (not upstream): a hidden test client has no Dock icon and never comes to the front (macOS). */
@Mixin(GLX.class)
public abstract class NoDockIconMixin
{
    @Inject(method = "_initGlfw", at = @At("HEAD"), remap = false)
    private static void modtestharness$background(CallbackInfoReturnable<?> cir) {
        if(Boolean.getBoolean("modtestharness.hidden")) GLFW.glfwInitHint(GLFW.GLFW_COCOA_MENUBAR, GLFW.GLFW_FALSE);
    }
}
