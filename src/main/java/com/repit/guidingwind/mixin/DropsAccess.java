package com.repit.guidingwind.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** What a creature lays down when it goes: its saddle, its chest, what it carries (modded creatures answer too). */
@Mixin(LivingEntity.class)
public interface DropsAccess {
    @Invoker("dropEquipment")
    void guidingwind$dropEquipment();
}
