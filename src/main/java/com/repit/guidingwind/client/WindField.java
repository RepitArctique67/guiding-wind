package com.repit.guidingwind.client;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Where the wind may flow, client side only.
 * <ul>
 *   <li>Outdoors: {@link #passable} + the MOTION_BLOCKING heightmap (water counts as ground) let
 *       streaks avoid blocks and climb over hills before reaching them.</li>
 *   <li>Underground: a budgeted BFS flood-fill through air around the player (same idea as the
 *       CaveFlow mod) picks the reachable cell that best approaches the target, preferring cells
 *       open to the sky, and stores the path. Streaks spawn on it and follow it cell to cell.</li>
 * </ul>
 */
public final class WindField {
    private static final int RADIUS = 40, MAX_NODES = 24000;
    /** Per tick: at least MIN_NODES cells, then more while under TICK_BUDGET_NS (fast PCs finish sooner, slow PCs never stall a frame). */
    private static final int MIN_NODES = 1000, MAX_NODES_PER_TICK = 6000;

    private static final long TICK_BUDGET_NS = 350_000L;
    /** Standing still: keep the current path while it stays open, but re-plan fully at least this often (ticks). */
    private static final int FULL_REPLAN = 40;

    private static final Direction[] DIRS = Direction.values(); // values() clones its array at each call
    private static final BlockPos.MutableBlockPos CUR = new BlockPos.MutableBlockPos();
    private static int sinceFull;
    private static boolean force;
    private static @Nullable GlobalPos lastTarget;
    /** One-chunk cache for the search, valid within a single tick (chunks only unload between ticks). */
    private static @Nullable LevelChunk chunk;

    private static int chunkX, chunkZ;
    private static boolean chunkValid;
    /** Route planned by the server: its 4-block cells -> waypoint index. */
    private static final Long2IntOpenHashMap ROUTE = new Long2IntOpenHashMap();

    /** The cells of the way in, and those up to two cells around: on it, the search does not wander off. */
    private static final LongOpenHashSet NEAR = new LongOpenHashSet();

    private static int sinceReplan;

    private static final Long2LongOpenHashMap PARENT = new Long2LongOpenHashMap();
    private static final LongArrayFIFOQueue QUEUE = new LongArrayFIFOQueue();
    private static final Long2LongOpenHashMap FLOW = new Long2LongOpenHashMap(); // cell -> next cell on the path
    private static final LongArrayList PATH = new LongArrayList();
    private static final BlockPos.MutableBlockPos M = new BlockPos.MutableBlockPos();
    private static BlockPos origin = BlockPos.ZERO;
    private static boolean underground, searching;
    /** Player's head under water: the search goes through water and the beam is made of bubbles. */
    private static boolean water;

    public static boolean water() {
        return water && !PATH.isEmpty();
    }

    private static int cooldown;
    private static long bestCell;
    private static double bestScore;

    static {
        FLOW.defaultReturnValue(Long.MIN_VALUE);
        PARENT.defaultReturnValue(Long.MIN_VALUE);
    }

    /** Raw "inside" state (no sky above, or under water), whether or not a path was found. Also true under trees or a roof. */
    public static boolean inside() {
        return underground;
    }

    /**
     * A real cave or under water: what needs the Cave upgrade. Under leaves or a roof the sky light stays
     * high (the guide works there as before); in a cave it drops to almost nothing.
     */
    public static boolean deepInside(ClientLevel level, BlockPos eye) {
        return underground && (water || level.getBrightness(LightLayer.SKY, eye) <= 7);
    }

    public static boolean underground() {
        return underground && !PATH.isEmpty();
    }

    /** A path cell to spawn on, or null. */
    public static @Nullable BlockPos randomPathCell(RandomSource r) {
        if (PATH.isEmpty()) return null;
        return BlockPos.of(PATH.getLong(r.nextInt(PATH.size())));
    }

    /** The far end of the cave path, or null. */
    static @Nullable BlockPos pathEnd() {
        return PATH.isEmpty() ? null : BlockPos.of(PATH.getLong(PATH.size() - 1));
    }

    /** Next cell along the cave path from this packed block position, or {@link Long#MIN_VALUE} (no allocation). */
    public static long nextKey(long pos) {
        return FLOW.get(pos);
    }

    /** Next cell along the cave path from this block, or null if it is not on the path. */
    public static @Nullable BlockPos next(BlockPos pos) {
        long n = FLOW.get(pos.asLong());
        return n == Long.MIN_VALUE ? null : BlockPos.of(n);
    }

    public static boolean passable(ClientLevel level, BlockPos pos) {
        return passable(level, pos, level.getBlockState(pos));
    }

    private static boolean passable(ClientLevel level, BlockPos pos, BlockState s) {
        return s.getFluidState().isEmpty()
                && (s.isAir() || s.getCollisionShape(level, pos).isEmpty());
    }

    /** Water or air without collision: where bubbles may go. */
    public static boolean swimmable(ClientLevel level, BlockPos pos) {
        return swimmable(level, pos, level.getBlockState(pos));
    }

    private static boolean swimmable(ClientLevel level, BlockPos pos, BlockState s) {
        return (s.getFluidState().isEmpty() || s.getFluidState().is(FluidTags.WATER))
                && (s.isAir() || s.getCollisionShape(level, pos).isEmpty());
    }

    /** Height the wind should keep above here: terrain or water surface. */
    public static int ground(ClientLevel level, double x, double z) {
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
    }

    /** Server answer: the coarse route through the caves (empty: none). */
    static void setRoute(List<BlockPos> route) {
        routeList = List.copyOf(route);
        ROUTE.clear();
        NEAR.clear();
        for (int i = 0; i < route.size(); i++) {
            BlockPos p = route.get(i);
            long k = BlockPos.asLong(p.getX() >> 2, p.getY() >> 2, p.getZ() >> 2);
            ROUTE.put(k, Math.max(ROUTE.getOrDefault(k, -1), i));
            for (int dx = -2; dx <= 2; dx++)
                for (int dy = -2; dy <= 2; dy++)
                    for (int dz = -2; dz <= 2; dz++)
                        NEAR.add(BlockPos.asLong((p.getX() >> 2) + dx, (p.getY() >> 2) + dy, (p.getZ() >> 2) + dz));
        }
        force = true; // re-plan right away with the route
    }

    /** Another journey: the last one's route leads nowhere now. */
    static void clearRoute() {
        routeList = List.of();
        ROUTE.clear();
        NEAR.clear();
        force = true;
    }

    private static boolean near(BlockPos pos) {
        return NEAR.contains(BlockPos.asLong(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2));
    }

    /** Past the entrance of the way in, even where the sky is seen (a ravine, a shaft). */
    private static boolean wayInBegun(BlockPos eye) {
        if (exit || routeList.isEmpty()) return false;
        int best = routeProgress(eye);
        for (Direction d : Direction.Plane.HORIZONTAL) best = Math.max(best, routeProgress(eye.relative(d, 4)));
        return best >= 2;
    }

    /** The waypoint whose 4-block cell holds this block, or -1. */
    private static int routeProgress(BlockPos pos) {
        return ROUTE.getOrDefault(BlockPos.asLong(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2), -1);
    }

    private static volatile Vec3 @Nullable [] trail;

    /** Smoothed path for the firefly beam (immutable snapshot, replaced at each re-plan), or null. */
    public static Vec3 @Nullable [] trail() {
        return underground() ? trail : null;
    }

    static void reset() {
        trail = null;
        ROUTE.clear();
        NEAR.clear();
        PARENT.clear();
        QUEUE.clear();
        FLOW.clear();
        PATH.clear();
        underground = searching = force = false;
        digMode = false;
        routeList = List.of();
        lastTarget = null;
        chunk = null;
        chunkValid = false;
    }

    /** Same result as level.getBlockState, or null where level.isLoaded would be false. */
    private static @Nullable BlockState stateAt(ClientLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) return null;
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        if (!chunkValid || cx != chunkX || cz != chunkZ) {
            chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
            chunkX = cx;
            chunkZ = cz;
            chunkValid = true;
        }
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    /** Every cell of the current path is still open (the player has not blocked it). */
    private static boolean pathStillOpen(ClientLevel level) {
        chunkValid = false;
        for (int i = 1; i < PATH.size(); i++) {
            CUR.set(PATH.getLong(i));
            BlockState s = stateAt(level, CUR);
            if (s == null || !(swims() ? swimmable(level, CUR, s) : passable(level, CUR, s))) return false;
        }
        return true;
    }

    private static boolean exit;

    /** The path may cross water: the player is in it, or the way in goes through it. */
    private static boolean swims() {
        return water || !exit && !routeList.isEmpty();
    }

    static void tick(ClientLevel level, LocalPlayer player, @Nullable GlobalPos target, boolean exitMode) {
        if (exit != exitMode) force = true;
        exit = exitMode;
        if (target == null) {
            if (underground) reset();
            lastTarget = null;
            return;
        }
        if (!target.equals(lastTarget)) { // new or refined target: re-plan right away
            lastTarget = target;
            force = true;
        }
        if (searching) {
            step(level, target);
            return;
        }
        BlockPos eye = BlockPos.containing(player.getEyePosition());
        sinceReplan++;
        sinceFull++;
        // Check every 10 ticks, or sooner (5 ticks min) as soon as the player has moved 2 blocks.
        boolean moved = eye.distManhattan(origin) >= 2 && sinceReplan >= 5;
        if (!force && --cooldown > 0 && !moved) return;
        cooldown = 10;
        sinceReplan = 0;
        boolean wasWater = water, wasUnderground = underground;
        water = player.isEyeInFluid(FluidTags.WATER);
        // Under water counts as "inside" (bubbles lead the way). Under a ceiling (the Nether, any roofed
        // dimension) the sky is never visible: that is not a cave, the wind flows as in the open.
        underground = water || (!level.dimensionType().hasCeiling() && (!level.canSeeSky(eye) || wayInBegun(eye)));
        if (!underground) {
            FLOW.clear();
            PATH.clear();
            force = false;
            return;
        }
        // Standing still in an unchanged cave: the same search would give the same path, keep it
        // while every cell stays open (a block placed on it triggers a re-plan), re-plan fully every 2 s.
        if (!force
                && !moved
                && wasUnderground
                && wasWater == water
                && sinceFull < FULL_REPLAN
                && !PATH.isEmpty()
                && pathStillOpen(level)) return;
        force = false;
        sinceFull = 0;
        origin = eye;
        PARENT.clear();
        QUEUE.clear();
        PARENT.put(eye.asLong(), eye.asLong());
        QUEUE.enqueue(eye.asLong());
        onRoute = !exit && near(eye);
        // off the route: back to its nearest point; under trees or a roof, to the entrance
        if (!routeList.isEmpty()) toRoute = deepInside(level, eye) ? routeList.get(nearest()) : routeList.get(0);
        bestCell = eye.asLong();
        bestScore = score(level, eye, target);
        searching = true;
    }

    private static void step(ClientLevel level, GlobalPos target) {
        chunkValid = false; // the chunk cache only lives within one tick
        explore(level, target);
        if (!QUEUE.isEmpty() && PARENT.size() < MAX_NODES) return; // continue next tick
        searching = false;
        // stuck in a closed pocket (a tunnel dug by hand): all the air around was explored and none sees
        // the sky. Then the guide points THROUGH the rock: toward the route, which runs through the
        // nearest caves to the best exit, or straight up without a route. That is where to dig.
        // On the way in: nothing around leads any further than here.
        digMode = exit
                ? QUEUE.isEmpty() && PARENT.size() < STUCK_NODES && !level.canSeeSky(BlockPos.of(bestCell))
                : !routeList.isEmpty()
                        && BlockPos.of(bestCell).distManhattan(origin) <= 3
                        && (onRoute || deepInside(level, origin));
        if (digMode) buildDigTrail(level);
        else {
            tracePath();
            trail = throughAir(level, beam(level));
        }
        PARENT.clear();
    }

    /** Goes on through the open cells around the player, as far as this tick allows, and keeps the best one. */
    private static void explore(ClientLevel level, GlobalPos target) {
        long deadline = System.nanoTime() + TICK_BUDGET_NS;
        long originKey = origin.asLong();
        int done = 0;
        while (!QUEUE.isEmpty()
                && PARENT.size() < MAX_NODES
                && done < MAX_NODES_PER_TICK
                && (done < MIN_NODES || (done & 63) != 0 || System.nanoTime() < deadline)) {
            done++;
            long cell = QUEUE.dequeueLong();
            BlockPos pos = CUR.set(cell);
            double score = score(level, pos, target);
            if (score < bestScore) {
                bestScore = score;
                bestCell = cell;
            }
            if (exit && cell != originKey && level.canSeeSky(pos)) { // BFS order: first opening = nearest exit on foot
                bestCell = cell;
                QUEUE.clear();
                break;
            }
            for (Direction direction : DIRS) {
                M.setWithOffset(pos, direction);
                if (Math.abs(M.getX() - origin.getX()) > RADIUS
                        || Math.abs(M.getY() - origin.getY()) > RADIUS
                        || Math.abs(M.getZ() - origin.getZ()) > RADIUS) continue;
                long n = M.asLong();
                if (PARENT.containsKey(n) || onRoute && !near(M)) continue;
                BlockState st = stateAt(level, M); // null = not loaded / outside the world, like level.isLoaded
                if (st == null || !(swims() ? swimmable(level, M, st) : passable(level, M, st))) continue;
                PARENT.put(n, cell);
                QUEUE.enqueue(n);
            }
        }
    }

    /** The path from the player to the best cell, and the flow map along it. */
    private static void tracePath() {
        LongArrayList rev = new LongArrayList();
        long current = bestCell;
        while (current != origin.asLong() && rev.size() < 4 * RADIUS) {
            rev.add(current);
            current = PARENT.get(current);
            if (current == Long.MIN_VALUE) break;
        }
        rev.add(origin.asLong());
        PATH.clear();
        FLOW.clear();
        for (int i = rev.size() - 1; i >= 0; i--) PATH.add(rev.getLong(i));
        for (int i = 0; i + 1 < PATH.size(); i++) FLOW.put(PATH.getLong(i), PATH.getLong(i + 1));
    }

    /** Smoothed line for the firefly beam: the centres of the path's cells, averaged with their neighbours. */
    private static Vec3[] beam(ClientLevel level) {
        Vec3[] points = new Vec3[PATH.size()];
        double[] floorY = new double[points.length];
        Arrays.fill(floorY, Double.NaN);
        for (int i = 0; i < points.length; i++) {
            BlockPos pa = BlockPos.of(PATH.getLong(Math.max(0, i - 1))),
                    pb = BlockPos.of(PATH.getLong(i)),
                    pc = BlockPos.of(PATH.getLong(Math.min(points.length - 1, i + 1)));
            points[i] = new Vec3(
                    (pa.getX() + 2 * pb.getX() + pc.getX()) / 4.0 + 0.5,
                    (pa.getY() + 2 * pb.getY() + pc.getY()) / 4.0 + 0.5,
                    (pa.getZ() + 2 * pb.getZ() + pc.getZ()) / 4.0 + 0.5);
            if (!water) { // fireflies hover just above the floor (not along the ceiling); shafts keep their height
                M.set(points[i].x, points[i].y, points[i].z);
                for (int d = 0; d < 4 && passable(level, M.below()); d++) M.move(0, -1, 0);
                if (!passable(level, M.below())) {
                    floorY[i] = M.getY();
                    points[i] = new Vec3(points[i].x, M.getY() + 1.3, points[i].z);
                }
            }
        }
        smoothHeights(points, floorY);
        return points;
    }

    /**
     * Float, never drop: a sudden step becomes a gentle curve, and every point stays at least 0.7 above its own floor
     * (NaN: no floor near).
     */
    private static void smoothHeights(Vec3[] points, double[] floorY) {
        for (int pass = 0; pass < 3; pass++) {
            double[] ys = new double[points.length];
            for (int i = 0; i < points.length; i++) {
                double s = 0;
                int n = 0;
                for (int j = Math.max(0, i - 2); j <= Math.min(points.length - 1, i + 2); j++) {
                    s += points[j].y;
                    n++;
                }
                ys[i] = s / n;
            }
            for (int i = 0; i < points.length; i++) {
                double y = Double.isNaN(floorY[i]) ? ys[i] : Math.max(ys[i], floorY[i] + 0.7);
                points[i] = new Vec3(points[i].x, y, points[i].z);
            }
        }
    }

    /** No wall here, for what flies (or, under water, for bubbles). */
    static boolean open(ClientLevel level, double x, double y, double z) {
        OPEN.set(x, y, z);
        return swims() ? swimmable(level, OPEN) : passable(level, OPEN);
    }

    private static final BlockPos.MutableBlockPos OPEN = new BlockPos.MutableBlockPos();

    /**
     * The smoothed line cuts corners, and dips at ledges: wherever its curve would enter a block, it goes back to the middle of
     * the cells the search went through, which touch each other by a face. So the line itself never crosses a wall.
     */
    private static Vec3[] throughAir(ClientLevel level, Vec3[] trail) {
        boolean[] strict = new boolean[trail.length];
        double[] point = new double[3];
        for (int pass = 0; pass < 6; pass++) {
            boolean clean = true;
            for (int i = 0; i + 1 < trail.length; i++)
                for (int eighth = 0; eighth <= 8; eighth++) {
                    WindStreakParticle.point(trail, i + eighth / 8.0, point);
                    if (open(level, point[0], point[1], point[2])) continue;
                    // the four points that shape this piece
                    for (int j = Math.max(0, i - 1); j <= Math.min(trail.length - 1, i + 2); j++)
                        if (!strict[j]) {
                            strict[j] = true;
                            trail[j] = Vec3.atCenterOf(BlockPos.of(PATH.getLong(j)));
                            clean = false;
                        }
                    break;
                }
            if (clean) break;
        }
        return trail;
    }

    /** Smaller than this (cells), a fully explored air pocket with no sky counts as "stuck". */
    private static final int STUCK_NODES = 1500, DIG_REACH = 24;

    private static boolean digMode;
    private static List<BlockPos> routeList = List.of();

    /** The player is on the way in: only what is around it is searched. */
    private static boolean onRoute;

    /** Where the search goes while no cell of the route is within reach. */
    private static BlockPos toRoute = BlockPos.ZERO;

    /** True while the guide shows where to dig (no way on through the air). */
    public static boolean digging() {
        return digMode && underground;
    }

    /** Straight line from the eyes toward the dig target, as path cells through the rock; the fireflies stop at the wall, where to dig. */
    private static void buildDigTrail(ClientLevel level) {
        BlockPos goal = digTarget();
        double dx = goal.getX() + 0.5 - (origin.getX() + 0.5),
                dy = goal.getY() + 0.5 - (origin.getY() + 0.5),
                dz = goal.getZ() + 0.5 - (origin.getZ() + 0.5);
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int n = (int) Math.max(4, Math.min(DIG_REACH, len));
        PATH.clear();
        FLOW.clear();
        Vec3[] points = new Vec3[n + 1];
        for (int i = 0; i <= n; i++) {
            double f = len < 1e-3 ? 0 : i / len;
            double x = origin.getX() + 0.5 + dx * f, y = origin.getY() + 0.5 + dy * f, z = origin.getZ() + 0.5 + dz * f;
            points[i] = new Vec3(x, y, z);
            long cell = BlockPos.asLong((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
            if (PATH.isEmpty() || PATH.getLong(PATH.size() - 1) != cell) PATH.add(cell);
        }
        for (int i = 0; i + 1 < PATH.size(); i++) FLOW.put(PATH.getLong(i), PATH.getLong(i + 1));
        double wall = 0; // how far one can fly
        while (wall < n
                && (len < 1e-3
                        || open(
                                level,
                                origin.getX() + 0.5 + dx / len * (wall + 0.1),
                                origin.getY() + 0.5 + dy / len * (wall + 0.1),
                                origin.getZ() + 0.5 + dz / len * (wall + 0.1)))) wall += 0.1;
        wall = Math.max(0, wall - 0.2);
        Vec3 a = Vec3.atCenterOf(origin), step = len < 1e-3 ? Vec3.ZERO : new Vec3(dx / len, dy / len, dz / len);
        points = new Vec3[10];
        for (int i = 0; i < points.length; i++) points[i] = a.add(step.scale(wall * i / (points.length - 1)));
        trail = points;
    }

    /** A few waypoints ahead on the route (from the nearest route point), or 16 blocks straight up. */
    private static BlockPos digTarget() {
        if (routeList.isEmpty()) return origin.above(16);
        return routeList.get(Math.min(routeList.size() - 1, Math.max(nearest(), routeProgress(origin)) + 3));
    }

    /** The point of the route closest to the player. */
    private static int nearest() {
        int nearest = 0;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < routeList.size(); i++) {
            double d = routeList.get(i).distSqr(origin);
            if (d < best) {
                best = d;
                nearest = i;
            }
        }
        return nearest;
    }

    /** Lower is better: closer to the target, and a strong bonus for reaching open sky. */
    private static double score(ClientLevel level, BlockPos pos, GlobalPos target) {
        if (exit) {
            // Follow the route as far as the air allows; without a route, simply climb. A real opening to the sky
            // always wins (see step).
            int prog = ROUTE.isEmpty() ? -1 : routeProgress(pos);
            // same progress: the higher, the better
            return prog >= 0 ? -100.0 * (prog + 1) - pos.getY() * 0.5 : -pos.getY() * 0.5;
        }
        if (!ROUTE.isEmpty()) { // entry route to a buried structure: progress along it, then closeness
            int prog = routeProgress(pos);
            if (prog < 0) return Math.sqrt(pos.distSqr(toRoute));
            BlockPos next = routeList.get(Math.min(prog + 1, routeList.size() - 1));
            return -100.0 * (prog + 1) + Math.sqrt(pos.distSqr(next));
        }
        BlockPos t = target.pos();
        double dx = t.getX() - pos.getX(), dz = t.getZ() - pos.getZ();
        double d = Math.sqrt(dx * dx + dz * dz);
        if (t.getY() != 0) d += Math.abs(t.getY() - pos.getY()) * 1.5; // biomes have a known height
        if (level.canSeeSky(pos)) d -= 60;
        return d;
    }

    private WindField() {}
}
