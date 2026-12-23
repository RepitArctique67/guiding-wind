package com.repit.guidingwind.guide;

import com.repit.guidingwind.mixin.PathTypeAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * A way that a player can also take, on foot: one block wide and two high, up one block at a time, down three at most,
 * swimming at the surface. Found a little at a time ({@link #work}), so it never holds a frame. It only reads blocks: it
 * works in the world, in a test and in a small scene alike, for blocks of any mod.
 */
public final class GuidePath {
    /** Which columns may be read: loaded chunks. */
    public interface Loaded {
        boolean at(int x, int z);
    }

    /** Tells a cave from the open ground. */
    public interface Caves {
        boolean at(int x, int y, int z);
    }

    private static final class Node {
        final int x, y, z;
        final double floor; // where the feet stand
        final boolean swim;
        Node from;
        double cost, guess;
        boolean closed;

        Node(int x, int y, int z, double floor, boolean swim) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.floor = floor;
            this.swim = swim;
        }
    }

    /** One place of the way: the block, the height of the feet, swimming or not. */
    public record Step(BlockPos pos, double floor, boolean swim) {}

    /** What else than walking is possible. */
    public record Can(boolean swim, boolean onWater, boolean onLava) {
        public static final Can SWIM = new Can(true, false, false);
    }

    private static final Node NONE = new Node(0, 0, 0, 0, false);
    private static final int DROP = 3;
    private static final double CLIMB = 1.25; // a player's jump

    private final BlockGetter level;
    private final Loaded loaded;
    private final BlockPos goal;
    /** Outdoors the goal is only a direction: any height will do. */
    private final boolean anyHeight;

    private final int maxNodes;
    /** Close enough to the goal, in blocks: a passing point needs not be reached exactly. */
    private final int near;

    private final Can can;
    private final Long2ObjectOpenHashMap<PathType> types = new Long2ObjectOpenHashMap<>();
    /** In water every step costs more: aiming straighter keeps the search as short as on land. */
    private double aimed = 1.2;

    private final Long2ObjectOpenHashMap<Node> nodes = new Long2ObjectOpenHashMap<>();
    /** A node waits once per better way found to it; only its first turn counts. */
    private record Turn(Node node, double value) {}

    private final PriorityQueue<Turn> open = new PriorityQueue<>((a, b) -> Double.compare(a.value, b.value));
    private final BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
    private Node best;
    private int visited;
    private boolean done, reached;

    public GuidePath(BlockGetter level, Loaded loaded, BlockPos start, BlockPos goal, boolean anyHeight, int maxNodes) {
        this(level, loaded, start, goal, anyHeight, maxNodes, Can.SWIM, 1);
    }

    public GuidePath(
            BlockGetter level, Loaded loaded, BlockPos start, BlockPos goal, boolean anyHeight, int maxNodes, Can can) {
        this(level, loaded, start, goal, anyHeight, maxNodes, can, 1);
    }

    public GuidePath(
            BlockGetter level,
            Loaded loaded,
            BlockPos start,
            BlockPos goal,
            boolean anyHeight,
            int maxNodes,
            Can can,
            int near) {
        this.can = can;
        this.near = near;
        this.level = level;
        this.loaded = loaded;
        this.goal = goal;
        this.anyHeight = anyHeight;
        this.maxNodes = maxNodes;
        Node first = null;
        // the ground under the start
        for (int dy = 0; dy <= 8 && first == null; dy++) first = node(start.getX(), start.getY() - dy, start.getZ());
        if (first == null) first = node(start.getX(), start.getY() + 1, start.getZ());
        if (first == null) {
            done = true;
            return;
        }
        if (first.swim) aimed = 3;
        first.guess = guess(first);
        startX = first.x;
        startZ = first.z;
        double lx = goal.getX() - first.x, lz = goal.getZ() - first.z, l = Math.max(1, Math.sqrt(lx * lx + lz * lz));
        lineX = lx / l;
        lineZ = lz / l;
        best = first;
        open.add(new Turn(first, first.guess));
    }

    private @Nullable Caves caves;

    /** Crossing the open: under a tree or an arch if need be, never down into caves. */
    public GuidePath inTheOpen(Caves caves) {
        this.caves = caves;
        return this;
    }

    /** Searches on. True when finished (see {@link #reached} and {@link #steps}). */
    public boolean work(int count, long deadline) {
        for (int i = 0; i < count && !done; i++) {
            if ((i & 31) == 31 && System.nanoTime() > deadline) return false;
            Turn turn = open.poll();
            if (turn == null) {
                done = true;
                break;
            }
            Node node = turn.node;
            if (node.closed) continue;
            if (visited++ >= maxNodes) {
                done = true;
                break;
            }
            node.closed = true;
            if (node.guess < best.guess) best = node;
            if (arrived(node)) {
                best = node;
                reached = done = true;
                break;
            }
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (dx != 0 || dz != 0) go(node, dx, dz);
        }
        return done;
    }

    public boolean reached() {
        return reached;
    }

    /** The way to the goal, or to the nearest place to it; empty if there is nowhere to stand at the start. */
    public List<Step> steps() {
        List<Step> out = new ArrayList<>();
        for (Node n = best; n != null; n = n.from) out.add(new Step(new BlockPos(n.x, n.y, n.z), n.floor, n.swim));
        Collections.reverse(out);
        return out;
    }

    /** Room for a body here, its feet at about this height: it is not brushing a wall, a hole or anything that hurts. */
    public boolean open(double x, double feet, double z) {
        for (int c = 0; c < 4; c++) {
            int bx = Mth.floor(x + ((c & 1) == 0 ? -0.35 : 0.35)),
                    bz = Mth.floor(z + ((c & 2) == 0 ? -0.35 : 0.35)),
                    by = Mth.floor(feet + 0.01);
            Node n = null;
            for (int dy = 1; dy >= -1 && (n == null || Math.abs(n.floor - feet) > 0.6); dy--) n = node(bx, by + dy, bz);
            if (n == null || Math.abs(n.floor - feet) > 0.6) return false;
        }
        return true;
    }

    private boolean arrived(Node node) {
        return Math.abs(node.x - goal.getX()) <= near
                && Math.abs(node.z - goal.getZ()) <= near
                && (anyHeight || Math.abs(node.y - goal.getY()) <= 2);
    }

    private double guess(Node node) {
        double dx = node.x - goal.getX(), dz = node.z - goal.getZ();
        return aimed * Math.sqrt(dx * dx + dz * dz)
                + // a little greedy: far fewer places looked at for nearly the same way
                (anyHeight ? 0 : Math.abs(node.y - goal.getY()) * 0.8);
    }

    private void go(Node node, int dx, int dz) {
        boolean diagonal = dx != 0 && dz != 0;
        Node to = null;
        for (int dy = 1; dy >= -DROP; dy--) { // the highest place to stand on that side
            if (dy == 1 && !body(node.x, node.y + 2, node.z)) continue; // no room to jump
            Node t = node(node.x + dx, node.y + dy, node.z + dz);
            if (t == null) {
                if (dy <= 0 && !body(node.x + dx, node.y + dy, node.z + dz)) break; // nothing to fall into
                continue;
            }
            to = t;
            break;
        }
        if (!diagonal
                && !node.swim
                && (to == null || to.floor < node.floor - CLIMB)
                && body(node.x + dx, node.y, node.z + dz)
                && body(node.x + dx, node.y + 1, node.z + dz)
                && body(node.x + dx, node.y + 2, node.z + dz)
                && body(node.x, node.y + 2, node.z)) {
            Node far = node(node.x + 2 * dx, node.y, node.z + 2 * dz); // over a hole one block wide, as a player would
            if (far == null) far = node(node.x + 2 * dx, node.y - 1, node.z + 2 * dz);
            if (far != null && !far.closed && Math.abs(far.floor - node.floor) <= 0.6)
                reach(node, far, node.cost + 6 + near(far));
        }
        if (to == null && !diagonal && can.swim) // a long drop is fine into water
        for (int y = node.y - DROP - 1; y > node.y - 30 && body(node.x + dx, y + 1, node.z + dz); y--) {
                Node t = node(node.x + dx, y, node.z + dz);
                if (t == null) continue;
                if (t.swim) to = t;
                break;
            }
        if (to == null || to.closed) return;
        if (caves != null && caves.at(to.x, to.y, to.z)) return; // a cave: no way through there when crossing the open
        double rise = to.floor - node.floor;
        if (rise > CLIMB) return;
        if (rise < 0.0 && !body(to.x, node.y + 1, to.z)) return;
        // A corner is cut over even ground, or going up or down a slope with room on both sides: otherwise hills are
        // crossed at right angles.
        if (diagonal
                && (Math.abs(rise) > 0.6
                        ? !side(node.x + dx, node.z, node, to) || !side(node.x, node.z + dz, node, to)
                        : !flat(node.x + dx, node.y, node.z, node.floor)
                                || !flat(node.x, node.y, node.z + dz, node.floor))) return;
        double step = diagonal ? 1.414 : 1;
        double cost = node.cost
                + step * (to.swim ? 2.5 : 1)
                + (rise > 0.6 ? 0.8 : 0)
                + (rise < -1.1 ? 1.0 - rise * 0.5 : 0)
                + near(to)
                + step * aside(to);
        reach(node, to, cost);
    }

    private double startX, startZ, lineX, lineZ;

    /** A few blocks to the side are free, as one walks; further out every step costs a little more, so that a hill is not gone all the way round. */
    private double aside(Node n) {
        double d = Math.abs((n.x - startX) * lineZ - (n.z - startZ) * lineX);
        return Math.min(0.6, Math.max(0, d - 3) * 0.03);
    }

    private void reach(Node node, Node to, double cost) {
        if (to.from == null && to != best || cost < to.cost) {
            if (to.cost > 0 && cost >= to.cost) return;
            to.from = node;
            to.cost = cost;
            to.guess = guess(to);
            open.add(new Turn(to, to.cost + to.guess));
        }
    }

    /** Beside a diagonal step on a slope: room for the body at the higher of both heights, and ground not far under it. */
    private boolean side(int x, int z, Node a, Node b) {
        int high = Math.max(a.y, b.y), low = Math.min(a.y, b.y);
        if (!body(x, high, z) || !body(x, high + 1, z)) return false;
        for (int y = high; y >= low - 1; y--) if (node(x, y, z) != null) return true;
        return false;
    }

    private boolean flat(int x, int y, int z, double floor) {
        Node a = node(x, y, z);
        if (a == null) a = node(x, y - 1, z);
        return a != null && Math.abs(a.floor - floor) <= 0.6;
    }

    /** Kept away from what hurts and from closed doors, if the detour is short. */
    private double near(Node node) {
        double c = type(node.x, node.y, node.z) == PathType.DOOR_WOOD_CLOSED ? 12 : 0;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            PathType t = type(node.x + direction.getStepX(), node.y, node.z + direction.getStepZ()),
                    below = type(node.x + direction.getStepX(), node.y - 1, node.z + direction.getStepZ());
            if (hurts(t) || hurts(below)) c += 6;
            else if (t.getMalus() < 0) c += 0.15; // not brushing the walls
        }
        return c;
    }

    private boolean hurts(PathType type) {
        return type == PathType.LAVA && !can.onLava
                || type == PathType.DAMAGE_FIRE
                || type == PathType.DAMAGE_OTHER
                || type == PathType.POWDER_SNOW;
    }

    private PathType type(int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z); // asked many times from the places around it: read once
        PathType t = types.get(key);
        if (t == null) types.put(key, t = PathTypeAccess.guidingwind$type(level, m.set(x, y, z)));
        return t;
    }

    /** Room for a part of the body: air, an open door, or a wooden door that the player can open. */
    private boolean body(int x, int y, int z) {
        PathType t = type(x, y, z);
        if (t == PathType.DOOR_WOOD_CLOSED || t == PathType.DOOR_OPEN) return true;
        return t.getMalus() >= 0
                && !hurts(t)
                && (t == PathType.WATER
                        || level.getBlockState(m.set(x, y, z))
                                .getCollisionShape(level, m)
                                .isEmpty());
    }

    /** Where feet can be in this block (one answer per block, kept), or null. */
    private Node node(int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        Node n = nodes.get(key);
        if (n == null) nodes.put(key, n = read(x, y, z));
        return n == NONE ? null : n;
    }

    private Node read(int x, int y, int z) {
        if (!loaded.at(x, z)
                || y <= level.getMinBuildHeight()
                || y + 1 >= level.getMaxBuildHeight()
                || !body(x, y + 1, z)) return NONE;
        PathType type = type(x, y, z);
        if (type == PathType.WATER) { // at the surface: on it, or in it
            if (type(x, y + 1, z) == PathType.WATER) return NONE;
            return can.onWater
                    ? new Node(x, y, z, y + 0.9, false)
                    : can.swim ? new Node(x, y, z, y + 0.45, true) : NONE;
        }
        if (type == PathType.LAVA && can.onLava)
            return type(x, y + 1, z) == PathType.LAVA ? NONE : new Node(x, y, z, y + 0.9, false);
        if (type != PathType.DOOR_WOOD_CLOSED && type != PathType.BLOCKED && (type.getMalus() < 0 || hurts(type)))
            return NONE; // blocked: its shape tells (a slab can be stood on)
        boolean door = type == PathType.DOOR_WOOD_CLOSED || type == PathType.DOOR_OPEN;
        VoxelShape in = door ? Shapes.empty() : shape(x, y, z);
        if (!in.isEmpty()) { // a slab, snow, a carpet: stands on it, in the same block
            double top = in.max(Direction.Axis.Y);
            return top <= 0.6 ? new Node(x, y, z, y + top, false) : NONE;
        }
        PathType below = type(x, y - 1, z);
        if (hurts(below) || below == PathType.LEAVES || below == PathType.FENCE) return NONE;
        VoxelShape under = shape(x, y - 1, z);
        if (under.isEmpty()) return NONE;
        double top = under.max(Direction.Axis.Y);
        return top > 0.6 && top <= 1.001 ? new Node(x, y, z, y - 1 + top, false) : NONE;
    }

    private VoxelShape shape(int x, int y, int z) {
        return level.getBlockState(m.set(x, y, z)).getCollisionShape(level, m);
    }
}
