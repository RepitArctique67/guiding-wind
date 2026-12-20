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
