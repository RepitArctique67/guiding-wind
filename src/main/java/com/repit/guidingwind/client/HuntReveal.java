package com.repit.guidingwind.client;

import com.repit.guidingwind.guide.HuntGlow;
import com.repit.guidingwind.registry.ModRegistry;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3f;

/**
 * End of a Bestiary hunt (M4): the footprints close in a ring around the creature, the crimson climbs
 * up its body for two seconds, then it glows through walls for {@link #GLOW_MS} with an outline the
 * colour of the footprints (HuntGlow + mixin/EntityGlowMixin). Client side only.
 */
final class HuntReveal {
    private static final int RING = 10, CLIMB_TICKS = 40;
    private static final long GLOW_MS = 30_000;
    private static final DustParticleOptions CRIMSON = new DustParticleOptions(new Vector3f(0.64f, 0.13f, 0.29f), 1.0f);
    private static LivingEntity mob;
    private static int climb;

    /** The hunt arrived near pos: find the creature there (nearest living non-player within 8 blocks). */
    static void start(ClientLevel level, BlockPos pos) {
        mob = null;
        double best = Double.MAX_VALUE;
        for (LivingEntity e : level.getEntitiesOfClass(
                LivingEntity.class, new AABB(pos).inflate(8), e -> !(e instanceof Player) && e.isAlive())) {
            double d = e.distanceToSqr(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            if (d < best) {
                best = d;
                mob = e;
            }
        }
        if (mob == null) return;
        // The ring of prints around it, each turned along the circle (walking around the prey).
        double r = Math.max(1.2, mob.getBbWidth() + 0.6);
        for (int i = 0; i < RING; i++) {
            double a = i * Math.PI * 2 / RING;
            double x = mob.getX() + Math.cos(a) * r, z = mob.getZ() + Math.sin(a) * r;
            level.addParticle(
                    ModRegistry.FOOTPRINT.get(),
                    x,
                    mob.getY() + 0.01,
                    z,
                    -Math.sin(a),
                    (i & 1) == 0 ? 1 : -1,
                    Math.cos(a));
        }
        climb = CLIMB_TICKS;
    }

    /** Divination arrival: a black line drawn around the sensed area, mark after mark, as if walking it. */
    private static BlockPos ringAt;

    private static int ringStep = -1;
    private static final int RING_MARKS = 32;

    static void darkRing(BlockPos pos) {
        ringAt = pos;
        ringStep = 0;
    }

    private static void tickRing(ClientLevel level) {
        if (ringStep < 0 || ringAt == null) return;
        double a = ringStep * Math.PI * 2 / RING_MARKS, r = 5;
        double x = ringAt.getX() + 0.5 + Math.cos(a) * r, z = ringAt.getZ() + 0.5 + Math.sin(a) * r;
        var m = new BlockPos.MutableBlockPos(x, ringAt.getY() + 3, z);
        for (int i = 0;
                i < 8
                        && level.getBlockState(m.below())
                                .getCollisionShape(level, m.below())
                                .isEmpty();
                i++) m.move(0, -1, 0);
        level.addParticle(
                ModRegistry.FOOTPRINT.get(),
                x,
                m.getY() + 0.01,
                z,
                -Math.sin(a),
                (ringStep & 1) == 0 ? 1 : -1,
                Math.cos(a));
        if (++ringStep >= RING_MARKS) ringStep = -1;
    }

    static void forget() {
        mob = null;
        climb = 0;
        ringAt = null;
        ringStep = -1;
    }

    /** Every client tick: the crimson climbing the body, then the lasting glow. */
    static void tick(ClientLevel level) {
        tickRing(level);
        if (mob == null || climb <= 0) return;
        if (!mob.isAlive() || mob.level() != level) {
            mob = null;
            return;
        }
        climb--;
        double h = mob.getBbHeight() * (1 - climb / (double) CLIMB_TICKS); // rises from the feet to the head
        for (int i = 0; i < 3; i++) {
            double a = (climb * 0.6 + i * 2.1);
            double w = mob.getBbWidth() * 0.55;
            level.addParticle(
                    CRIMSON, mob.getX() + Math.cos(a) * w, mob.getY() + h, mob.getZ() + Math.sin(a) * w, 0, 0.01, 0);
        }
        if (climb == 0) HuntGlow.add(mob.getId(), GLOW_MS);
    }

    private HuntReveal() {}
}
