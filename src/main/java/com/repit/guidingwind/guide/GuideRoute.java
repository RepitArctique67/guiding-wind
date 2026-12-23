package com.repit.guidingwind.guide;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

/**
 * The next stretch of a guide's way toward a far destination. Straight ahead if it can; else it compares the ways around on
 * each side and takes the best one, never coming back to a place it already found blocked ({@code dead}, kept from one
 * stretch to the next). Worked out a little at a time. It knows nothing of the guide itself, so a whole journey can be tested in a moment.
 */
public final class GuideRoute {
    private static final int[] AROUND = {0, 45, -45, 90, -90, 135, -135};
    private static final int NODES = 4000;

    private final Level level;
    private final GuidePath.Loaded loaded;
    private final GuidePath.Can can;
    private final BlockPos from, aim;
    private final boolean last, exact, wide;
    private final double reach;
    private final List<BlockPos> dead;
    private int turn;
    private boolean above, arrived, stuck;
    private GuidePath path;
    private @Nullable GuidePath best, straight;
    private double bestValue = Double.MAX_VALUE;

    /** @param exact the height of the destination is known; {@code wide}: search much further. */
    public GuideRoute(
            Level level,
            GuidePath.Loaded loaded,
            GuidePath.Can can,
            BlockPos from,
            BlockPos aim,
            boolean exact,
            double reach,
            boolean wide,
            List<BlockPos> dead) {
        this.level = level;
        this.loaded = loaded;
        this.can = can;
        this.from = from;
        this.aim = aim;
        this.wide = wide;
        this.reach = wide ? reach * 1.75 : reach;
        this.last = flat(from, aim) <= this.reach;
        this.exact = exact;
        this.dead = dead;
        path = next();
    }

    private static double flat(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    private GuidePath next() {
        GuidePath path = make();
        // Under the sky, and not going to a buried place right here: it stays above ground.
        boolean sky = !level.dimensionType().hasCeiling() && !cave(from.getX(), from.getY(), from.getZ());
        return sky && !(last && turn == 0 && exact && !above) ? path.inTheOpen(this::cave) : path;
    }

    /** The open ground (or water) of a column, under the trees. Only the heights that a player's game receives are used: the one "without leaves" is not sent to it. */
    public static int top(Level level, int x, int z) {
        BlockPos.MutableBlockPos cursor =
                new BlockPos.MutableBlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1, z);
        for (int i = 0; i < 48; i++) {
            var state = level.getBlockState(cursor);
            if (!state.is(BlockTags.LEAVES)
                    && !state.is(BlockTags.LOGS)
                    && (!state.getCollisionShape(level, cursor).isEmpty()
                            || !state.getFluidState().isEmpty())) break;
            cursor.move(0, -1, 0);
        }
        return cursor.getY() + 1;
    }

    /** Far below the surface, and no daylight comes there. */
    private boolean cave(int x, int y, int z) {
        return loaded.at(x, z)
                && level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - y > 8
                && level.getBrightness(LightLayer.SKY, new BlockPos(x, y + 1, z)) < 3;
    }

    private GuidePath make() {
        if (last && turn == 0)
            return new GuidePath(
                    level, loaded, from, aim, above || !exact, wide ? NODES * 4 : NODES, can, above || !exact ? 2 : 1);
        double dx = aim.getX() - from.getX(),
                dz = aim.getZ() - from.getZ(),
                distance = Math.max(1, Math.sqrt(dx * dx + dz * dz)),
                angle = Math.toRadians(AROUND[turn]);
        double gx = dx / distance * reach, gz = dz / distance * reach;
        BlockPos goal = BlockPos.containing(
                from.getX() + 0.5 + gx * Math.cos(angle) - gz * Math.sin(angle),
                from.getY(),
                from.getZ() + 0.5 + gx * Math.sin(angle) + gz * Math.cos(angle));
        return new GuidePath(
                level,
                loaded,
                from,
                goal,
                true,
                wide ? NODES * 3 : turn == 0 ? NODES : NODES * 3 / 4,
                can,
                turn == 0 ? 6 : 3); // straight ahead any place nearby will do: the very one may be a cliff
    }

    /** Searches on. True when the stretch is decided. */
    public boolean work(int count, long deadline) {
        while (best == null && !stuck) {
            if (!path.work(count, deadline)) return false;
            if (last && turn == 0) {
                if (path.reached()) {
                    best = path;
                    arrived = true;
                    return true;
                }
                if (exact && !above) { // buried or inside walls: as near as one can stand, above it
                    above = true;
                    path = next();
                    continue;
                }
            }
            List<GuidePath.Step> steps = path.steps();
            BlockPos end = steps.isEmpty() ? from : steps.getLast().pos();
            // the very spot cannot be stood on: as near as it gets
            if (last && turn == 0 && flat(end, aim) <= (wide ? 25 : 12)) {
                best = path;
                arrived = true;
                return true;
            }
            if (last && turn == 0 && flat(end, aim) <= 25) { // nearly there: a wider look first, no wandering off
                best = path;
                stuck = true;
                return true;
            }
            if (turn == 0) {
                if (path.reached() && !known(end)) {
                    best = path;
                    return true;
                }
                straight = path;
                dead.add(from); // no need to come back here
            }
            // A way around counts by its length and by what is left after it; one that stops short must bring it
            // nearer.
            double left = flat(end, aim), gain = flat(from, aim) - left;
            if (steps.size() > 4 && !known(end) && (path.reached() || gain > 6)) {
                double value = steps.size() * 0.6 + left + (path.reached() ? 0 : 10);
                if (value < bestValue) {
                    bestValue = value;
                    best2 = path;
                }
            }
            turn++;
            // both sides compared
            if (turn == 3 && best2 != null || turn == 5 && best2 != null || turn >= AROUND.length) {
                best = best2;
                if (best == null) {
                    stuck = true;
                    best = straight;
                }
                return true;
            }
            path = next();
        }
        return true;
    }

    private @Nullable GuidePath best2;

    private boolean known(BlockPos p) {
        for (BlockPos d : dead) if (Math.abs(d.getY() - p.getY()) < 12 && flat(d, p) < 10) return true;
        return false;
    }

    /** The path found (for its steps, and the room around them). */
    public GuidePath path() {
        return best;
    }

    /** It ends at the destination. */
    public boolean arrived() {
        return arrived;
    }

    /** No way on from here: it only goes up to the edge. */
    public boolean stuck() {
        return stuck;
    }

    /** How many places {@link #beyond} can try. */
    public static final int PLACES = 200;

    /** A place past an obstacle to go on from, nearer to the destination: the {@code i}-th one to try, or null if it is no good. */
    public static @Nullable GuidePath.Step beyond(
            Level level, GuidePath.Loaded loaded, GuidePath.Can can, BlockPos at, BlockPos aim, int i) {
        double left = flat(at, aim),
                ux = (aim.getX() - at.getX()) / Math.max(1, left),
                uz = (aim.getZ() - at.getZ()) / Math.max(1, left);
        boolean second = i >= PLACES / 2; // nothing around: from the surface, and less demanding
        // never up there while the player is below
        if (second && level.getBrightness(LightLayer.SKY, at.above()) < 3) return null;
        i %= PLACES / 2;
        // ahead first, then to the sides
        int side = i % 5, reach = 8 + i / 5 * 5, off = (side + 1) / 2 * (side % 2 == 0 ? 10 : -10);
        if (reach > left + 5) return null;
        int x = (int) Math.floor(at.getX() + ux * reach - uz * off),
                z = (int) Math.floor(at.getZ() + uz * reach + ux * off);
        if (!loaded.at(x, z)) return null;
        boolean sky = !level.dimensionType().hasCeiling() && (second || level.canSeeSky(at.above(2)));
        int y = sky ? top(level, x, z) : at.getY() + 4;
        var path = new GuidePath(
                level,
                loaded,
                new BlockPos(x, y, z),
                BlockPos.containing(x + ux * 14, y, z + uz * 14),
                true,
                500,
                can,
                3);
        path.work(500, Long.MAX_VALUE);
        var s = path.steps();
        if (s.size() < 2 && reach + 8 < left
                || s.isEmpty()
                || s.getFirst().swim()
                || flat(s.getFirst().pos(), aim) > left - 2) return null;
        return path.reached() || reach + 10 > left || second && s.size() > 6 ? s.getFirst() : null;
    }
}
