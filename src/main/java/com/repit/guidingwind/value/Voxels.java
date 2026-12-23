package com.repit.guidingwind.value;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Blocks turned into the list of voxels sent to the client: hidden ones left out, coarser when there are too many. */
final class Voxels {
    static final int MAX = 2500;

    /**
     * Visible blocks only (a face touching air), recentred to 0..255, packed for the client. Too many? The structure
     * is rebuilt in cells of k x k x k blocks (each cell = its top block, drawn k times bigger): a solid low-resolution
     * model instead of scattered dots. A negative first value tells the client the cell size k.
     */
    static List<Long> pack(Map<BlockPos, BlockState> blocks) {
        return pack(blocks, MAX, false);
    }

    /** {@code seeThrough}: water and see-through blocks do not hide what lies behind them (a pond's floor). */
    static List<Long> pack(Map<BlockPos, BlockState> blocks, int max, boolean seeThrough) {
        for (int k = 1; ; k++) {
            Map<BlockPos, BlockState> cells = k == 1 ? blocks : coarse(blocks, k);
            List<BlockPos> visible = new ArrayList<>();
            for (BlockPos pos : cells.keySet())
                for (Direction direction : Direction.values()) {
                    BlockState n = cells.get(pos.relative(direction));
                    if (n == null || seeThrough && (!n.getFluidState().isEmpty() || !n.canOcclude())) {
                        visible.add(pos);
                        break;
                    }
                }
            if (visible.size() > max && k < 16) continue;
            int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
            for (BlockPos p : visible) {
                minX = Math.min(minX, p.getX());
                minY = Math.min(minY, p.getY());
                minZ = Math.min(minZ, p.getZ());
            }
            int step = Math.max(1, visible.size() / max + 1);
            List<Long> out = new ArrayList<>();
            if (k > 1) out.add((long) -k);
            for (int i = 0; i < visible.size(); i += step) {
                BlockPos p = visible.get(i);
                int x = p.getX() - minX, y = p.getY() - minY, z = p.getZ() - minZ;
                if (x > 255 || y > 255 || z > 255) continue;
                out.add((long) x | (long) y << 8 | (long) z << 16 | (long) Block.getId(cells.get(p)) << 24);
            }
            return out;
        }
    }

    /** Cells of k blocks: each keeps the highest block inside it (roofs and grass show from above). */
    private static Map<BlockPos, BlockState> coarse(Map<BlockPos, BlockState> blocks, int k) {
        Map<BlockPos, BlockState> cells = new HashMap<>();
        Map<BlockPos, Integer> top = new HashMap<>();
        blocks.forEach((pos, st) -> {
            BlockPos c = new BlockPos(
                    Math.floorDiv(pos.getX(), k), Math.floorDiv(pos.getY(), k), Math.floorDiv(pos.getZ(), k));
            Integer y = top.get(c);
            if (y == null || pos.getY() > y) {
                top.put(c, pos.getY());
                cells.put(c, st);
            }
        });
        return cells;
    }

    private Voxels() {}
}
