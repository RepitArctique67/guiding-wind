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

    private static final int STEPS = 20, INTERVAL = 5, PAUSE = 14;
    /** Up to this distance (blocks) the prints appear almost at once (one per tick): the trail starts under
     *  the player's feet and is already {@link #LEAD} blocks long, then grows at the walking pace. */
    private static final double LEAD = 5.0;
    /** The first print of a walk lands under the player's feet. */
    private static final double START = 0.6, STRIDE = 0.85, SIDE = 0.19;

    private static int step = -1, timer;
    private static double ox, oz, dirX, dirZ, floorY, maxDist;
    private static Vec3[] path;
    private static final BlockPos.MutableBlockPos P = new BlockPos.MutableBlockPos();
    /** Scratch output of {@link #along}: x, z, heading x, heading z. */
    private static final double[] AT = new double[4];

    static void reset() {
        step = -1;
        timer = 0;
        path = null;
    }

    static void tick(ClientLevel level, LocalPlayer player, BlockPos aim, double dx, double dz) {
        if (timer > 0) { timer--; return; }
        if (step < 0 || step >= STEPS) { // a new walk from the player's feet
            ox = player.getX();
            oz = player.getZ();
            dirX = dx;
            dirZ = dz;
            floorY = player.getY();
            grounded = true; // the first print is under the feet: the usual height range (a wider one could land on a cave roof)
            Vec3[] trail = WindField.underground() ? WindField.trail() : null;
            path = trail != null && trail.length >= 2 ? trail : null;
            double ax = aim.getX() + 0.5 - ox, az = aim.getZ() + 0.5 - oz;
            maxDist = path != null ? Double.MAX_VALUE : Math.sqrt(ax * ax + az * az) - 0.5;
            step = 0;
        }
        double dist = START + step * STRIDE;
        if (dist > maxDist || (path != null && !along(path, dist))) { // reached the target (or the end of the cave path)
            step = STEPS;
            timer = PAUSE;
            return;
        }
        double cx, cz, hx, hz;
        if (path != null) { cx = AT[0]; cz = AT[1]; hx = AT[2]; hz = AT[3]; }
        else { cx = ox + dirX * dist; cz = oz + dirZ * dist; hx = dirX; hz = dirZ; }
        double side = (step & 1) == 0 ? 1 : -1; // right, left, right...
        double x = cx - hz * SIDE * side, z = cz + hx * SIDE * side;
        double y = floor(level, x, path != null ? AT_Y : floorY, z, grounded ? 2 : 5);
        if (!Double.isNaN(y)) {
            floorY = y;
            grounded = true;
            level.addParticle(ModRegistry.FOOTPRINT.get(), x, y, z, hx, side, hz);
        }
        step++;
        timer = step >= STEPS ? PAUSE : START + step * STRIDE < LEAD ? 1 : INTERVAL;
    }

    private static double AT_Y;
    private static boolean grounded;

    /** Point at arc length {@code s} along the path (from its first point): fills AT and AT_Y; false past its end. */
    private static boolean along(Vec3[] p, double s) {
        for (int i = 0; i < p.length - 1; i++) {
            Vec3 a = p[i], b = p[i + 1];
            double sx = b.x - a.x, sz = b.z - a.z, l = Math.sqrt(sx * sx + sz * sz);
            if (l < 1.0E-4) continue;
            if (s <= l) {
                double f = s / l;
                AT[0] = a.x + sx * f;
                AT[1] = a.z + sz * f;
                AT[2] = sx / l;
                AT[3] = sz / l;
                AT_Y = a.y + (b.y - a.y) * f - 0.8; // path points hover 0.8 above the floor (WindField)
                return true;
            }
            s -= l;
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
