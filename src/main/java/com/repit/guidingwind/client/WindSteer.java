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
    /** The velocity it turns toward, worked out again each tick. */
    private double wantX, wantY, wantZ;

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
        wantX = dirX * speed;
        wantY = 0;
        wantZ = dirZ * speed;
        if (flutter != null) {
            wantX += (flutter.nextDouble() - 0.5) * speed * 1.2;
            wantZ += (flutter.nextDouble() - 0.5) * speed * 1.2;
            wantY += (flutter.nextDouble() - 0.5) * speed * 0.8;
        }
        long here = BlockPos.asLong(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        long next = WindField.nextKey(here);
        if (next != Long.MIN_VALUE) followPath(next, x, y, z);
        else if (!wet) keepAboveGround(level, here, x, y, z, age);
        boolean ok = avoid(level, x, y, z);
        xd += (wantX - xd) * 0.15;
        yd += (wantY - yd) * 0.15;
        zd += (wantZ - zd) * 0.15;
        // It turns gently, so a gust could still run into the block: then it slides along it.
        if (open(level, x, y, z)) {
            if (!open(level, x + xd, y, z)) xd = 0;
            if (!open(level, x + xd, y + yd, z)) yd = 0;
            if (!open(level, x + xd, y + yd, z + zd)) zd = 0;
        }
        return ok;
    }

    /** Toward the next cell of the cave path. */
    private void followPath(long next, double x, double y, double z) {
        double nx = BlockPos.getX(next) + 0.5 - x,
                ny = BlockPos.getY(next) + 0.5 - y,
                nz = BlockPos.getZ(next) + 0.5 - z;
        double l = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (l > 1.0E-4) want(nx / l * speed, ny / l * speed, nz / l * speed);
    }

    /**
     * Outdoors, rises or comes down to its height above the ground. Sky and terrain are read every 4 ticks, or as soon as
     * it has moved 1 block (fast gusts); the terrain is read 6 blocks ahead, so this never lets it hit a hill.
     */
    private void keepAboveGround(ClientLevel level, long here, double x, double y, double z, int age) {
        double mx = x - sampleX, mz = z - sampleZ;
        if (age - sampleAge >= 4 || mx * mx + mz * mz > 1) {
            sampleAge = age;
            sampleX = x;
            sampleZ = z;
            skyOpen = level.canSeeSky(PROBE.set(here));
            if (skyOpen)
                groundAhead =
                        Math.max(WindField.ground(level, x, z), WindField.ground(level, x + dirX * 6, z + dirZ * 6));
        }
        if (skyOpen)
            wantY = Mth.clamp(
                    (groundAhead + clearance - y) * 0.05,
                    -Math.min(0.06, speed),
                    Math.min(0.1, speed * 1.5)); // a slow wind also climbs slowly
    }

    /** An obstacle right ahead: tries up, then 45 and 90 degrees left and right. False: stuck, it slows down. */
    private boolean avoid(ClientLevel level, double x, double y, double z) {
        double ahead = wantX, rise = wantY, across = wantZ;
        if (free(level, x, y, z, ahead, rise, across)
                || !grounded && turn(level, x, y, z, ahead, rise + speed, across)
                || turn(level, x, y, z, ahead - across, rise, across + ahead)
                || turn(level, x, y, z, ahead + across, rise, across - ahead)
                || !grounded && skyOpen && turn(level, x, y, z, 0, speed, 0) // outdoors: straight up and over
                || turn(level, x, y, z, -across, rise, ahead)
                || turn(level, x, y, z, across, rise, -ahead)
                || !grounded && turn(level, x, y, z, 0, speed, 0)) return true;
        want(ahead * 0.2, 0.02, across * 0.2);
        return false;
    }

    /** Goes this way if nothing is in front. */
    private boolean turn(ClientLevel level, double x, double y, double z, double vx, double vy, double vz) {
        if (!free(level, x, y, z, vx, vy, vz)) return false;
        want(vx, vy, vz);
        return true;
    }

    private void want(double x, double y, double z) {
        wantX = x;
        wantY = y;
        wantZ = z;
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
