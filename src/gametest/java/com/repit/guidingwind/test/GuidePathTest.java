package com.repit.guidingwind.test;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.guide.GuidePath;
import com.repit.guidingwind.guide.GuideScene;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The guide's path, in small scenes: a floor 24 long and 9 wide, from one end to the other, with something in between. */
@GameTestHolder(GuidingWind.MODID)
@PrefixGameTestTemplate(false)
public final class GuidePathTest {
    private static final class Scene implements BlockGetter {
        final Map<BlockPos, BlockState> blocks = new HashMap<>();

        Scene() {
            fill(0, 0, 0, 23, 0, 8, Blocks.STONE);
        }

        void fill(int x0, int y0, int z0, int x1, int y1, int z1, Block b) {
            for (int x = x0; x <= x1; x++)
                for (int y = y0; y <= y1; y++)
                    for (int z = z0; z <= z1; z++) blocks.put(new BlockPos(x, y, z), b.defaultBlockState());
        }

        void door(Block b, boolean open) {
            fill(12, 1, 0, 12, 5, 8, Blocks.STONE);
            BlockState s = b.defaultBlockState().setValue(DoorBlock.OPEN, open);
            blocks.put(new BlockPos(12, 1, 4), s);
            blocks.put(new BlockPos(12, 2, 4), s.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        }

        GuidePath.Can can = GuidePath.Can.SWIM;

        GuidePath go() {
            var p = new GuidePath(
                    this,
                    (x, z) -> x >= 0 && x < 24 && z >= 0 && z < 9,
                    new BlockPos(1, 5, 4),
                    new BlockPos(22, 1, 4),
                    true,
                    4000,
                    can);
            for (int i = 0; i < 100 && !p.work(100, Long.MAX_VALUE); i++)
                ;
            return p;
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos p) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos p) {
            return blocks.getOrDefault(p, Blocks.AIR.defaultBlockState());
        }

        @Override
        public FluidState getFluidState(BlockPos p) {
            return getBlockState(p).getFluidState();
        }

        @Override
        public int getHeight() {
            return 64;
        }

        @Override
        public int getMinBuildHeight() {
            return -32;
        }
    }

    private static void check(GameTestHelper h, String what, boolean expected, Scene s) {
        boolean got = s.go().reached();
        if (got != expected) h.fail(what + ": expected " + (expected ? "a way" : "no way"));
    }

    @GameTest(template = "empty")
    public static void guideFindsItsWay(GameTestHelper h) {
        check(h, "flat", true, new Scene());
        var wall = new Scene();
        wall.fill(12, 1, 0, 12, 3, 7, Blocks.STONE);
        check(h, "around a wall", true, wall);
        for (var st : wall.go().steps())
            if (!wall.getBlockState(st.pos()).isAir()) h.fail("the way goes through the wall");
        wall.fill(12, 1, 8, 12, 3, 8, Blocks.STONE);
        check(h, "closed by a wall", false, wall);
        var step = new Scene();
        step.fill(8, 1, 0, 23, 1, 8, Blocks.STONE);
        step.fill(12, 2, 0, 23, 2, 8, Blocks.STONE_SLAB);
        check(h, "up a block, then a slab", true, step);
        step.fill(16, 2, 0, 23, 4, 8, Blocks.STONE);
        check(h, "up two blocks at once", false, step);
        var down = new Scene();
        down.fill(0, 1, 0, 10, 2, 8, Blocks.STONE);
        check(h, "down two blocks", true, down);
        var fence = new Scene();
        fence.fill(12, 1, 0, 12, 1, 8, Blocks.OAK_FENCE);
        check(h, "over a fence", false, fence);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void guideAvoidsWhatHurts(GameTestHelper h) {
        var river = new Scene();
        river.fill(8, 0, 0, 14, 0, 8, Blocks.WATER);
        river.fill(8, -1, 0, 14, -1, 8, Blocks.STONE);
        check(h, "across a river", true, river);
        if (river.go().steps().stream().noneMatch(GuidePath.Step::swim)) h.fail("it should swim");
        var lava = new Scene();
        lava.fill(8, 0, 0, 10, 0, 8, Blocks.LAVA);
        check(h, "across lava", false, lava);
        var gap = new Scene();
        gap.fill(8, 0, 0, 10, 0, 8, Blocks.AIR);
        check(h, "across the void", false, gap);
        var hole = new Scene();
        hole.fill(9, 0, 0, 9, 0, 8, Blocks.AIR);
        check(h, "over a hole one block wide", true, hole);
        river.can = new GuidePath.Can(false, false, false);
        check(h, "a river, unable to swim", false, river);
        river.can = new GuidePath.Can(false, true, false);
        check(h, "walking on water", true, river);
        lava.fill(8, -1, 0, 10, -1, 8, Blocks.STONE);
        lava.can = new GuidePath.Can(true, false, true);
        check(h, "walking on lava", true, lava);
        var wood = new Scene();
        wood.door(Blocks.OAK_DOOR, false);
        check(h, "a closed wooden door, that the player can open", true, wood);
        var iron = new Scene();
        iron.door(Blocks.IRON_DOOR, false);
        check(h, "a closed iron door", false, iron);
        iron.door(Blocks.IRON_DOOR, true);
        check(h, "an open iron door", true, iron);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void guideCrossesThePreviewScenes(GameTestHelper h) {
        for (String name : GuideScene.NAMES) {
            boolean lava = name.equals("lava");
            if (!GuideScene.of(name).path(new GuidePath.Can(true, false, lava)).reached())
                h.fail("no way through the scene " + name);
            if (lava && GuideScene.of(name).path(GuidePath.Can.SWIM).reached()) h.fail("the lava should stop it");
        }
        h.succeed();
    }

    private GuidePathTest() {}
}
