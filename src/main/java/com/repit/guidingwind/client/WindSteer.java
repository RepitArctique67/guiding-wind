package com.repit.guidingwind.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

/**
 * The guiding wind's movement, one per thing it carries: our streaks, the particles picked by the player, the mist and
 * the dust balls. Once per tick it turns the velocity: along the cave path when there is one, else "clearance" blocks
 * above the terrain read a few blocks AHEAD (so it rises before a hill, and water counts as ground), then around any
 * block right in front (up first, then sideways), and never into one, however thin or fast. A wind born under water stays in water instead.
 */
public final class WindSteer {
    private static final BlockPos.MutableBlockPos PROBE = new BlockPos.MutableBlockPos();

    /** Current velocity, blocks per tick. */
    public double xd, yd, zd;

    private final double dirX, dirZ, speed;
    private double clearance;
    private final boolean wet;
    /** Stays on the ground: goes around obstacles, never over them. */
    private final boolean grounded;

    private int sampleAge = Integer.MIN_VALUE / 2, groundAhead;
    private double sampleX, sampleZ;
    private boolean skyOpen;

    public WindSteer(
            ClientLevel level, double x, double y, double z, double vx, double vy, double vz, RandomSource random) {
        this(level, x, y, z, vx, vy, vz, random, false);
    }

    public WindSteer(
            ClientLevel level,
            double x,
            double y,
            double z,
            double vx,
            double vy,
            double vz,
            RandomSource random,
            boolean grounded) {
        this.grounded = grounded;
        xd = vx;
        yd = vy;
        zd = vz;
        speed = Math.sqrt(vx * vx + vy * vy + vz * vz);
        clearance = 2.0 + random.nextFloat() * 4.0;
        double h = Math.sqrt(vx * vx + vz * vz);
        dirX = h > 1.0E-6 ? vx / h : 1;
        dirZ = h > 1.0E-6 ? vz / h : 0;
        wet = level.getFluidState(PROBE.set(x, y, z)).is(FluidTags.WATER);
    }

    /** Outdoors, blows this many blocks higher above the ground. */
    public WindSteer raise(double blocks) {
        clearance += blocks;
        return this;
    }

    /** How long the wind carries something, in ticks: 5.5 to 7.5 s in the breeze, 2.5 to 3 s in a gust. */
    public static int life(double speed, RandomSource random) {
        return speed > 0.3 ? 50 + random.nextInt(12) : 110 + random.nextInt(40);
    }

    public int life(RandomSource random) {
        return life(speed, random);
    }

    /** One tick at this place. {@code flutter}: an erratic little flight around the path (fireflies), or null. False: stuck. */
    public boolean step(ClientLevel level, double x, double y, double z, int age, RandomSource flutter) {
        double tx = dirX * speed, ty = 0, tz = dirZ * speed;
        boolean ok = true;
        if (flutter != null) {
            tx += (flutter.nextDouble() - 0.5) * speed * 1.2;
            tz += (flutter.nextDouble() - 0.5) * speed * 1.2;
            ty += (flutter.nextDouble() - 0.5) * speed * 0.8;
        }
        long here = BlockPos.asLong(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        long next = WindField.nextKey(here);
        if (next != Long.MIN_VALUE) {
            double nx = BlockPos.getX(next) + 0.5 - x,
                    ny = BlockPos.getY(next) + 0.5 - y,
                    nz = BlockPos.getZ(next) + 0.5 - z;
            double l = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (l > 1.0E-4) {
                tx = nx / l * speed;
                ty = ny / l * speed;
                tz = nz / l * speed;
            }
        } else if (!wet) {
            // Sky and terrain read every 4 ticks, or as soon as it has moved 1 block (fast gusts):
            // the terrain is read 6 blocks ahead, so this never lets it hit a hill.
            double mx = x - sampleX, mz = z - sampleZ;
            if (age - sampleAge >= 4 || mx * mx + mz * mz > 1) {
                sampleAge = age;
                sampleX = x;
                sampleZ = z;
                skyOpen = level.canSeeSky(PROBE.set(here));
                if (skyOpen)
                    groundAhead = Math.max(
                            WindField.ground(level, x, z), WindField.ground(level, x + dirX * 6, z + dirZ * 6));
            }
            if (skyOpen)
                ty = Mth.clamp(
                        (groundAhead + clearance - y) * 0.05,
                        -Math.min(0.06, speed),
                        Math.min(0.1, speed * 1.5)); // a slow wind also climbs slowly
        }
        // Obstacle right ahead: try up, then 45/90 degrees left and right (no array garbage).
        if (!free(level, x, y, z, tx, ty, tz)) {
            double towardX = tx, dirY = ty, towardZ = tz;
            if (!grounded && free(level, x, y, z, towardX, dirY + speed, towardZ)) {
                ty = dirY + speed;
            } else if (free(level, x, y, z, towardX - towardZ, dirY, towardZ + towardX)) {
                tx = towardX - towardZ;
                tz = towardZ + towardX;
            } else if (free(level, x, y, z, towardX + towardZ, dirY, towardZ - towardX)) {
                tx = towardX + towardZ;
                tz = towardZ - towardX;
            } else if (!grounded && skyOpen && free(level, x, y, z, 0, speed, 0)) { // outdoors: straight up and over
                tx = 0;
                ty = speed;
                tz = 0;
            } else if (free(level, x, y, z, -towardZ, dirY, towardX)) {
                tx = -towardZ;
                tz = towardX;
            } else if (free(level, x, y, z, towardZ, dirY, -towardX)) {
                tx = towardZ;
                tz = -towardX;
            } else if (!grounded && free(level, x, y, z, 0, speed, 0)) {
                tx = 0;
                ty = speed;
                tz = 0;
            } else {
                tx = towardX * 0.2;
                ty = 0.02;
                tz = towardZ * 0.2;
                ok = false;
            }
        }
        xd += (tx - xd) * 0.15;
        yd += (ty - yd) * 0.15;
        zd += (tz - zd) * 0.15;
        // It turns gently, so a gust could still run into the block: then it slides along it.
        if (open(level, x, y, z)) {
            if (!open(level, x + xd, y, z)) xd = 0;
            if (!open(level, x + xd, y + yd, z)) yd = 0;
            if (!open(level, x + xd, y + yd, z + zd)) zd = 0;
        }
        return ok;
    }

    private boolean free(ClientLevel level, double x, double y, double z, double vx, double vy, double vz) {
        double l = Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (l < 1.0E-5) return true;
        // Two looks, less than a block apart: a wall one block thick cannot hide between them.
        return open(level, x + vx / l * 0.75, y + vy / l * 0.75, z + vz / l * 0.75)
                && open(level, x + vx / l * 1.5, y + vy / l * 1.5, z + vz / l * 1.5);
    }

    private boolean open(ClientLevel level, double x, double y, double z) {
        PROBE.set(x, y, z);
        return wet ? WindField.swimmable(level, PROBE) : WindField.passable(level, PROBE);
    }
}
