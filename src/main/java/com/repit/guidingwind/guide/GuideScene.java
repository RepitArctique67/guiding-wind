package com.repit.guidingwind.guide;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/** A small place, {@value #X} by {@value #Y} by {@value #Z} blocks, where a guide can be watched on its way: the same path as in the world. */
public final class GuideScene implements BlockGetter {
    public static final int X = 22, Y = 9, Z = 9;
    public static final List<String> NAMES = List.of("hills", "shore", "cave", "lava");

    private final BlockState[] blocks = new BlockState[X * Y * Z];
    public final BlockPos start = new BlockPos(1, 7, 4), goal = new BlockPos(X - 2, 2, 4);

    private GuideScene() {
        Arrays.fill(blocks, Blocks.AIR.defaultBlockState());
        fill(0, 0, 0, X - 1, 0, Z - 1, Blocks.DIRT);
        fill(0, 1, 0, X - 1, 1, Z - 1, Blocks.GRASS_BLOCK);
    }

    public static GuideScene of(String name) {
        GuideScene scene = new GuideScene();
        switch (name) {
            case "shore" -> { // a river with sandy banks
                scene.fill(6, 1, 0, 15, 1, Z - 1, Blocks.WATER);
                scene.fill(6, 0, 0, 15, 0, Z - 1, Blocks.SAND);
                scene.fill(4, 1, 0, 5, 1, Z - 1, Blocks.SAND);
                scene.fill(16, 1, 0, 17, 1, Z - 1, Blocks.SAND);
            }
            case "cave" -> { // a bent tunnel, open on the viewer's side
                scene.fill(0, 1, 0, X - 1, 1, Z - 1, Blocks.STONE);
                scene.fill(7, 2, 0, 8, 4, 5, Blocks.STONE);
                scene.fill(13, 2, 3, 14, 4, Z - 1, Blocks.STONE);
                scene.fill(3, 2, 0, 4, 2, 2, Blocks.COBBLESTONE);
                scene.fill(10, 2, 7, 11, 3, 8, Blocks.MOSSY_COBBLESTONE);
                scene.fill(17, 2, 6, 18, 2, 8, Blocks.COBBLESTONE);
                scene.fill(0, 2, 0, X - 1, 5, 0, Blocks.STONE);
            }
            case "lava" -> { // a lake of lava, and a hole before it
                scene.fill(0, 1, 0, X - 1, 1, Z - 1, Blocks.BLACKSTONE);
                scene.fill(0, 0, 0, X - 1, 0, Z - 1, Blocks.BLACKSTONE);
                scene.fill(5, 0, 0, 5, 1, Z - 1, Blocks.AIR);
                scene.fill(10, 1, 0, 15, 1, Z - 1, Blocks.LAVA);
            }
            default -> { // up and down, with a tree to go around
                scene.fill(5, 2, 0, 12, 2, Z - 1, Blocks.GRASS_BLOCK);
                scene.fill(7, 3, 0, 11, 3, Z - 1, Blocks.GRASS_BLOCK);
                scene.fill(5, 1, 0, 12, 1, Z - 1, Blocks.DIRT);
                scene.fill(7, 2, 0, 11, 2, Z - 1, Blocks.DIRT);
                scene.fill(9, 4, 4, 9, 6, 4, Blocks.OAK_LOG);
                scene.fill(8, 7, 3, 10, 7, 5, Blocks.OAK_LEAVES);
                scene.fill(9, 8, 4, 9, 8, 4, Blocks.OAK_LEAVES);
                scene.fill(15, 2, 2, 16, 3, 6, Blocks.STONE);
            }
        }
        return scene;
    }

    private void fill(int x0, int y0, int z0, int x1, int y1, int z1, Block b) {
        for (int x = x0; x <= x1; x++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++) blocks[x + X * (y + Y * z)] = b.defaultBlockState();
    }

    public GuidePath path(GuidePath.Can can) {
        var path = new GuidePath(this, (x, z) -> x >= 0 && x < X && z >= 0 && z < Z, start, goal, true, 3000, can);
        for (int i = 0; i < 60 && !path.work(100, Long.MAX_VALUE); i++)
            ;
        return path;
    }

    /** Each block as the previews pack them: x, y, z, then the state. */
    public List<Long> voxels() {
        List<Long> out = new ArrayList<>();
        for (int x = 0; x < X; x++)
            for (int y = 0; y < Y; y++)
                for (int z = 0; z < Z; z++) {
                    BlockState s = blocks[x + X * (y + Y * z)];
                    if (!s.isAir()) out.add(x | (long) y << 8 | (long) z << 16 | (long) Block.getId(s) << 24);
                }
        return out;
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        return x < 0 || y < 0 || z < 0 || x >= X || y >= Y || z >= Z
                ? Blocks.AIR.defaultBlockState()
                : blocks[x + X * (y + Y * z)];
    }

    @Override
    public BlockEntity getBlockEntity(BlockPos p) {
        return null;
    }

    @Override
    public FluidState getFluidState(BlockPos p) {
        return getBlockState(p).getFluidState();
    }

    @Override
    public int getHeight() {
        return 32;
    }

    @Override
    public int getMinBuildHeight() {
        return -8;
    }
}
