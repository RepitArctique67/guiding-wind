package com.repit.guidingwind.test;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.target.CompassTarget;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The book shows what a group holds: every group offered has members, and each can be chosen on its own. */
@GameTestHolder(GuidingWind.MODID)
@PrefixGameTestTemplate(false)
public final class GroupMembersTest {
    /** The plan of an aircraft holds its own blocks only. */
    @GameTest(template = "empty")
    public static void aircraftPlanStaysOnTheAircraft(GameTestHelper helper) {
        var from = helper.absolutePos(new net.minecraft.core.BlockPos(1, 0, 1)).above(60);
        for (int i = 0; i < 4; i++) helper.getLevel().setBlockAndUpdate(from.east(i), net.minecraft.world.level.block.Blocks.OAK_PLANKS.defaultBlockState());
        helper.getLevel().setBlockAndUpdate(from.above(3), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState()); // apart
        int n = com.repit.guidingwind.compat.aeronautics.AeronauticsCompat.blocksAround(helper.getLevel(), from).size();
        helper.assertTrue(n == 4, "4 planks, not " + n);
        helper.succeed();
    }

    /** Even a group that nobody translated has a readable name. */
    @GameTest(template = "empty")
    public static void groupsHaveClearNames(GameTestHelper helper) {
        for (CompassTarget t : TargetCatalog.get(helper.getLevel()).all()) {
            if (!t.kind().isTag()) continue;
            String name = CompassTarget.clean(t.id().getPath()); // without any translation: they are made on the player's side
            if (name.startsWith("#") || name.startsWith("Is ") || name.contains("_") || name.contains("%") || name.isBlank()) helper.fail(t + " is shown as " + name);
        }
        helper.assertTrue(CompassTarget.clean("is_cold/overworld").equals("Cold: Overworld"), CompassTarget.clean("is_cold/overworld"));
        helper.assertTrue(CompassTarget.clean("has_big_trees").equals("Big Trees"), CompassTarget.clean("has_big_trees"));
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void groupsHaveMembers(GameTestHelper helper) {
        var level = helper.getLevel();
        for (CompassTarget t : TargetCatalog.get(level).all()) {
            var members = TargetCatalog.members(level, t);
            if (t.kind().isTag() == members.isEmpty()) helper.fail(t + " has members: " + members);
        }
        helper.succeed();
    }
}
