package com.repit.guidingwind.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.repit.guidingwind.GuidingWind;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** Creatures, blocks and items of any mod are drawn out of their usual place: one that fails must never take the game with it. */
public final class SafeDraw {
    /** What failed once: not tried again until the game restarts. */
    private static final Set<Object> FAILED = new HashSet<>();

    /** Draws, and puts the pose back as it was whatever happens. False: it failed (told once in the log). */
    public static boolean draw(PoseStack pose, Object what, Runnable drawing) {
        PoseStack.Pose before = pose.last();
        try {
            drawing.run();
            return true;
        } catch (RuntimeException | LinkageError e) {
            fail(what, e);
            Minecraft.getInstance()
                    .getEntityRenderDispatcher()
                    .setRenderShadow(true); // screens turn it off while they draw
            return false;
        } finally {
            unwind(pose, before);
        }
    }

    /** Takes off what a failed renderer left on the stack: the game stops when it finds any. */
    public static void unwind(PoseStack pose, PoseStack.Pose before) {
        while (pose.last() != before && !pose.clear()) pose.popPose();
    }

    public static boolean failed(Object what) {
        return FAILED.contains(what);
    }

    public static void fail(Object what, Throwable e) {
        if (FAILED.add(what)) GuidingWind.LOGGER.warn("{} cannot be shown, it is left out", what, e);
    }

    /** A living creature of this type for the screen, or null (not living, or its mod does not allow it here). */
    public static @Nullable LivingEntity living(@Nullable EntityType<?> type, Level level) {
        if (type == null || failed(type)) return null;
        try {
            return type.create(level) instanceof LivingEntity le ? le : null;
        } catch (RuntimeException | LinkageError e) {
            fail(type, e);
            return null;
        }
    }

    private SafeDraw() {}
}
