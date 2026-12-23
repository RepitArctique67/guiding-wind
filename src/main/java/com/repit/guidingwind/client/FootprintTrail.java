package com.repit.guidingwind.client;

import com.repit.guidingwind.registry.ModRegistry;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Bestiary guides: instead of wind, red footprints appear one after another ahead of the player,
 * left and right in turn, as if someone walked toward the tracked mob. Each walk starts at the
 * player's feet, its first print {@link #START} blocks ahead, and lasts {@link #STEPS} steps (stopping at the target), then a short pause and a
 * new walk. Underground the steps follow the cave path of {@link WindField}; elsewhere they go
 * straight toward the target. Every step is laid on the floor found under it; steps over water or
 * lava (or inside a wall) are skipped. No allocation per tick.
 */
final class FootprintTrail {

    /** The first print lands this far ahead, and the tracks go on up to there: seen while looking in front. */
    private static final double FIRST = 2.5, AHEAD = 9.0, STRIDE = 0.85, SIDE = 0.19;
    /** The hunter stands still: after that long the tracks, faded by then, are walked again. */
    private static final int AGAIN = 60;

    private static int step = -1, timer, waiting;
    private static double ox, oz, dirX, dirZ, floorY, maxDist, gone;
    private static Vec3[] path;
    private static final BlockPos.MutableBlockPos P = new BlockPos.MutableBlockPos();
    /** Scratch output of {@link #along}: x, z, heading x, heading z. */
    private static final double[] AT = new double[4];

    static void reset() {
        step = -1;
        timer = waiting = 0;
        path = null;
    }

    static void tick(ClientLevel level, LocalPlayer player, BlockPos aim, double dx, double dz) {
        if (timer > 0) {
            timer--;
            return;
        }
        if (step >= 0) gone = progress(player);
        if (step < 0 || strayed(player, dx, dz)) start(player, aim, dx, dz);
        // a fast hunter: still in front
        if (FIRST + step * STRIDE < gone + FIRST - STRIDE) step = (int) Math.ceil(gone / STRIDE);
        double dist = FIRST + step * STRIDE;
        if (dist > gone + AHEAD) { // far enough: it waits for the hunter
            if (++waiting > AGAIN) reset();
            return;
        }
        if (dist > maxDist || path != null && !along(path, dist)) { // the target, or the end of the cave path
            if (++waiting > AGAIN) reset();
            return;
        }
        waiting = 0;
        double cx, cz, hx, hz;
        if (path != null) {
            cx = AT[0];
            cz = AT[1];
            hx = AT[2];
            hz = AT[3];
        } else {
            cx = ox + dirX * dist;
            cz = oz + dirZ * dist;
            hx = dirX;
            hz = dirZ;
        }
        double side = (step & 1) == 0 ? 1 : -1; // right, left, right...
        double x = cx - hz * SIDE * side, z = cz + hx * SIDE * side;
        double y = floor(level, x, path != null ? AT_Y : floorY, z, grounded ? 2 : 5);
        if (!Double.isNaN(y)) {
            floorY = y;
            grounded = true;
            level.addParticle(ModRegistry.FOOTPRINT.get(), x, y, z, hx, side, hz);
        }
        step++;
        timer = dist - gone < 5 ? 1 : 3; // quickly up to a few steps ahead, then at a walk
    }

    /** A new walk, from in front of the hunter. */
    private static void start(LocalPlayer player, BlockPos aim, double dx, double dz) {
        ox = player.getX();
        oz = player.getZ();
        dirX = dx;
        dirZ = dz;
        floorY = player.getY();
        grounded = true;
        Vec3[] trail = WindField.underground() ? WindField.trail() : null;
        path = trail != null && trail.length >= 2 ? trail : null;
        double ax = aim.getX() + 0.5 - ox, az = aim.getZ() + 0.5 - oz;
        maxDist = path != null ? Double.MAX_VALUE : Math.sqrt(ax * ax + az * az) - 0.5;
        step = waiting = 0;
        gone = 0;
    }

    /** How far the hunter has come along the tracks. */
    private static double progress(LocalPlayer player) {
        if (path == null) return (player.getX() - ox) * dirX + (player.getZ() - oz) * dirZ;
        double best = gone, near = Double.MAX_VALUE;
        for (double s = gone; s < gone + 4 && along(path, s); s += 0.4) {
            double d = (AT[0] - player.getX()) * (AT[0] - player.getX())
                    + (AT[1] - player.getZ()) * (AT[1] - player.getZ());
            if (d < near) {
                near = d;
                best = s;
            }
        }
        return best;
    }

    /** Gone another way, or the target moved aside: the tracks are no longer in front. */
    private static boolean strayed(LocalPlayer player, double dx, double dz) {
        if (gone < -2 || (path != null) != (WindField.underground() && WindField.trail() != null)) return true;
        if (path != null) return !along(path, gone) || Math.hypot(AT[0] - player.getX(), AT[1] - player.getZ()) > 4;
        double aside = Math.abs((player.getX() - ox) * dirZ - (player.getZ() - oz) * dirX);
        return aside > 3.5 || dx * dirX + dz * dirZ < 0.94;
    }

    private static double AT_Y;
    private static boolean grounded;

    /** Point at arc length {@code s} along the path (from its first point): fills AT and AT_Y; false past its end. */
    private static boolean along(Vec3[] points, double place) {
        for (int i = 0; i < points.length - 1; i++) {
            Vec3 from = points[i], to = points[i + 1];
            double sx = to.x - from.x, sz = to.z - from.z, length = Math.sqrt(sx * sx + sz * sz);
            if (length < 1.0E-4) continue;
            if (place <= length) {
                double f = place / length;
                AT[0] = from.x + sx * f;
                AT[1] = from.z + sz * f;
                AT[2] = sx / length;
                AT[3] = sz / length;
                AT_Y = from.y + (to.y - from.y) * f - 0.8; // path points hover 0.8 above the floor (WindField)
                return true;
            }
            place -= length;
        }
        return false;
    }

    /** Top of the floor under (x, z), searched from {@code up} blocks above {@code refY} down to 5 below; NaN over a liquid or in a wall. */
    private static double floor(ClientLevel level, double x, double refY, double z, int up) {
        int top = Mth.floor(refY) + up;
        for (int y = top; y >= Mth.floor(refY) - 5; y--) {
            P.set(x, y, z);
            if (!level.getFluidState(P).isEmpty()) return Double.NaN; // water or lava surface: no print
            VoxelShape shape = level.getBlockState(P).getCollisionShape(level, P);
            if (!shape.isEmpty()) return y == top ? Double.NaN : y + shape.max(Direction.Axis.Y);
        }
        return Double.NaN;
    }

    private FootprintTrail() {}
}
