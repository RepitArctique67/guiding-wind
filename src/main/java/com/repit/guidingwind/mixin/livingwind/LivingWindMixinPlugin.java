package com.repit.guidingwind.mixin.livingwind;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Adds the Living Wind mixins only on a client where either edition is installed: otherwise nothing is even looked up. */
public final class LivingWindMixinPlugin implements IMixinConfigPlugin {
    @Override
    public List<String> getMixins() {
        try {
            var mods = LoadingModList.get();
            boolean present =
                    mods.getModFileById("livingwind") != null || mods.getModFileById("livingwind_client") != null;
            if (!present || !FMLLoader.getDist().isClient()) return null;
            return mods.getModFileById("veil") != null
                    ? List.of("ClientWindStateMixin", "VeilShaderMixin")
                    : List.of("ClientWindStateMixin");
        } catch (RuntimeException | LinkageError e) {
            // the mod list cannot be read this early: no mixin, the game starts without this link
            return null;
        }
    }

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
