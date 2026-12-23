package com.repit.guidingwind.test;

import static com.repit.guidingwind.test.QuestGameTest.check;
import static com.repit.guidingwind.test.QuestGameTest.id;
import static com.repit.guidingwind.test.QuestGameTest.json;

import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.guide.Guides;
import com.repit.guidingwind.guide.Tiers;
import com.repit.guidingwind.quest.JourneyEvent;
import com.repit.guidingwind.quest.Quests;
import java.util.List;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.infernalstudios.questlog.core.DefinitionUtil;
import org.infernalstudios.questlog.core.ServerPlayerManager;
import org.infernalstudios.questlog.core.quests.Quest;

/** With QuestLog itself: only loaded when it is here. */
final class QuestLogCases {
    static void run(GameTestHelper helper, FakePlayer p) {
        var quest = id("questlog:gw_test");
        int x = p.getBlockX() + 600, z = p.getBlockZ();
        var j = json(
                "{'display':{'title':'Test','description':'d'},'title':'Test','guidingwind':{'guide':{'subject':'minecraft:fox','size':1.5}},'objectives':["
                        + "{'type':'questlog:not','objectives':[{'type':'questlog:visit_biome','biome':'minecraft:swamp','required_amount':1}],'required_amount':1},"
                        + "{'type':'questlog:and','required_amount':1,'objectives':[{'type':'guidingwind:journey','target':["
                        + x + ",70," + z + "],'arrival_radius':5,'required_amount':1}]},"
                        + "{'type':'questlog:entity_kill','entity':'minecraft:zombie','required_amount':2},"
                        + "{'type':'guidingwind:capture','entity':'minecraft:fox','required_amount':1}],"
                        + "'rewards':[{'type':'guidingwind:guide','target':[" + x + ",70," + (z + 300)
                        + "],'guide':'minecraft:cow'},{'type':'guidingwind:give_guide','guide':'minecraft:cow'},{'type':'guidingwind:unlock_tier','unlock':'biomes:2'}]}");
        DefinitionUtil.putCachedQuest(quest, j);
        var qm = ServerPlayerManager.INSTANCE.getManagerByPlayer(p);
        Quest q = Quest.create(j, quest, qm);
        qm.addQuest(q);
        check(q.isTriggered(), "a quest without a condition is under way");
        var ways = Quests.ways(p).stream().filter(w -> w.quest().equals(quest)).toList();
        check(
                ways.stream().map(w -> w.step()).toList().equals(List.of("2.1", "3", "4")),
                "journey, zombies and foxes, not the biome to avoid: " + ways);
        Quests.turn(p);
        var g = GuideManager.get(p);
        check(
                g != null && quest.equals(g.quest()) && g.look().who().contains("1.5"),
                "begins by itself, with the guide of the quest");
        p.setPos(x, 70, z);
        GuideManager.step(p);
        check(q.objectives.get(1).isCompleted(), "followed to the end");
        NeoForge.EVENT_BUS.post(new JourneyEvent.Captured(p, "minecraft:cow"));
        check(!q.objectives.get(3).isCompleted(), "not that creature");
        NeoForge.EVENT_BUS.post(new JourneyEvent.Captured(p, "minecraft:fox"));
        check(q.objectives.get(3).isCompleted(), "captured");
        q.rewards.forEach(r -> r.applyReward(p));
        check(
                GuideManager.get(p) != null && GuideManager.get(p).look().who().equals("minecraft:cow"),
                "the reward leads");
        check(Guides.has(p, "minecraft:cow") && Tiers.unlocked(p, Tiers.Chapter.BIOMES) >= 2, "guide and tier given");
        GuideManager.forget(p.getUUID());
        qm.removeQuest(quest);
    }

    private QuestLogCases() {}
}
