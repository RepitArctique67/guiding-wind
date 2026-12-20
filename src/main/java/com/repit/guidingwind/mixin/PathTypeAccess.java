package com.repit.guidingwind.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** What the game itself thinks of a block for something that walks (modded blocks answer too); needs no mob. */
@Mixin(WalkNodeEvaluator.class)
public interface PathTypeAccess {
    @Invoker("getPathTypeFromState")
    static PathType guidingwind$type(BlockGetter level, BlockPos pos) {
        throw new AssertionError();
    }
}
