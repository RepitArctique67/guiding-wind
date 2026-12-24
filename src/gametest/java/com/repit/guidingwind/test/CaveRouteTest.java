package com.repit.guidingwind.test;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.search.CaveExitPlanner;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The way in of a buried structure: through a dry opening if there is one, by water if not, through rock at last. */
@GameTestHolder(GuidingWind.MODID)
@PrefixGameTestTemplate(false)
public final class CaveRouteTest {
    private static final int X = 4096, Z = 4096, Y = -56, TOP = -30;

    private static void fill(ServerLevel level, int x0, int y0, int z0, int x1, int y1, int z1, Block block) {
        for (BlockPos p : BlockPos.betweenClosed(X + x0, y0, Z + z0, X + x1, y1, Z + z1))
            level.setBlock(p, block.defaultBlockState(), 2 | 16);
    }

    private static List<BlockPos> route(ServerLevel level) {
        var chunks = new Long2ObjectOpenHashMap<LevelChunk>();
        for (int x = -4; x < 4; x++)
            for (int z = -4; z < 4; z++) {
                LevelChunk c = level.getChunk((X >> 4) + x, (Z >> 4) + z);
                chunks.put(ChunkPos.asLong(c.getPos().x, c.getPos().z), c);
            }
        var way = CaveExitPlanner.plan(level, new BlockPos(X + 2, Y, Z + 2), chunks);
        if (way.isEmpty()) throw new GameTestAssertException("no way out");
        return way;
    }

    @GameTest(template = "empty", batch = "caves", timeoutTicks = 200)
    public static void dryThenWaterThenRock(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        fill(level, -44, Y - 3, -44, 47, TOP, 47, Blocks.STONE); // a hill
        fill(level, 0, Y, 0, 3, Y + 3, 3, Blocks.CAVE_AIR); // the room
        fill(level, 0, Y + 4, 0, 3, TOP, 3, Blocks.WATER); // a flooded shaft right above
        fill(level, 4, Y, 0, 47, Y + 3, 3, Blocks.CAVE_AIR); // a dry tunnel to the side of the hill
        BlockPos end = route(level).getLast();
        helper.assertTrue(end.getX() >= X + 44, "came out at " + end + ", not by the dry tunnel");
        fill(level, 8, Y, 0, 47, Y + 3, 3, Blocks.STONE);
        end = route(level).getLast();
        helper.assertTrue(
                end.getY() > TOP && Math.abs(end.getX() - X) < 8, "came out at " + end + ", not by the water");
        fill(level, 0, Y + 4, 0, 3, TOP, 3, Blocks.STONE);
        end = route(level).getLast();
        helper.assertTrue(end.getY() > TOP, "came out at " + end + ", not through the rock above");
        fill(level, -44, Y - 3, -44, 47, TOP, 47, Blocks.AIR);
        helper.succeed();
    }
}
