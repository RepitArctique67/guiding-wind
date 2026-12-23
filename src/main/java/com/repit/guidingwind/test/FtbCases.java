package com.repit.guidingwind.test;

import static com.repit.guidingwind.test.QuestGameTest.check;
import static com.repit.guidingwind.test.QuestGameTest.id;
import static com.repit.guidingwind.test.QuestGameTest.show;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.guide.Guides;
import com.repit.guidingwind.guide.Tiers;
import com.repit.guidingwind.quest.Journey;
import com.repit.guidingwind.quest.JourneyEvent;
import com.repit.guidingwind.quest.JourneyFiles;
import com.repit.guidingwind.quest.Quests;
import dev.ftb.mods.ftbquests.quest.Chapter;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.ServerQuestFile;
import dev.ftb.mods.ftbquests.quest.reward.Reward;
import dev.ftb.mods.ftbquests.quest.reward.RewardTypes;
import dev.ftb.mods.ftbquests.quest.task.Task;
import dev.ftb.mods.ftbquests.quest.task.TaskTypes;
import dev.ftb.mods.ftbteams.data.TeamManagerImpl;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;

/** With FTB Quests itself: only loaded when it is here. */
final class FtbCases {
    private static CompoundTag nbt(String s) {
        try {
            return TagParser.parseTag(s);
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static Task task(Quest q, String type, String data) {
        Task t = TaskTypes.TYPES.get(id(type)).createTask(q.getQuestFile().newID(), q);
        t.readData(nbt(data), q.getQuestFile().holderLookup());
        t.onCreated();
        return t;
    }

    static void run(GameTestHelper helper, FakePlayer p) {
        var file = ServerQuestFile.INSTANCE;
        TeamManagerImpl.INSTANCE.playerLoggedIn(null, p.getUUID(), "ftb");
        var data = file.getTeamData(p).orElseThrow(() -> new IllegalStateException("no team"));
        var chapter = new Chapter(file.newID(), file, file.getDefaultChapterGroup());
        chapter.onCreated();
        Quest q = new Quest(file.newID(), chapter);
        q.onCreated();
        int x = p.getBlockX() + 600, z = p.getBlockZ();
        Task biome = task(q, "ftbquests:biome", "{biome:\"minecraft:desert\"}"),
                kill = task(q, "ftbquests:kill", "{entity:\"minecraft:zombie\",value:3L}"),
                place =
                        task(
                                q,
                                "ftbquests:location",
                                "{dimension:\"minecraft:overworld\",position:[I;10,60,20],size:[I;4,4,4],ignore_dimension:0b}"),
                look = task(q, "ftbquests:checkmark", "{}"),
                wind =
                        task(
                                q,
                                "guidingwind:journey",
                                "{journey:{target:\"" + x + " 70 " + z
                                        + "\",guide:\"minecraft:fox\",arrival_radius:6,takeover:1b}}"),
                capture = task(q, "guidingwind:capture", "{entity:\"minecraft:fox\",value:2}");
        var quest = id("ftbquests:" + q.getCodeString().toLowerCase(Locale.ROOT));

        var ways = Quests.ways(p).stream().filter(w -> w.quest().equals(quest)).toList();
        String all = String.join(", ", ways.stream().map(w -> show(w.target())).toList());
        check(
                all.equals(
                        "BIOME minecraft:desert, creature minecraft:zombie, position minecraft:overworld 12 60 22, position null "
                                + x + " 70 " + z + ", creature minecraft:fox"),
                all);
        check(
                ways.get(3).journey().look().who().equals("minecraft:fox")
                        && ways.get(3).journey().takeover()
                        && ways.get(3).journey().arrival() == 6,
                "" + ways.get(3));

        // Sent to the players and back, saved and back: the same.
        for (Task t : List.of(wind, capture)) {
            var buf = new RegistryFriendlyByteBuf(
                    Unpooled.buffer(), helper.getLevel().registryAccess());
            t.writeNetData(buf);
            Task copy = t.getType().createTask(1, q);
            copy.readNetData(buf);
            CompoundTag a = new CompoundTag(), b = new CompoundTag();
            t.writeData(a, file.holderLookup());
            copy.writeData(b, file.holderLookup());
            check(a.equals(b), a + " sent as " + b);
        }

        for (Task t : List.of(biome, kill, place, look)) data.setProgress(t, t.getMaxProgress());
        Quests.turn(p);
        check(GuideManager.get(p) == null, "not pinned, does not ask to: waits in the book");
        data.setQuestPinned(p, q.getId(), true);
        Quests.turn(p);
        check(GuideManager.get(p) != null && quest.equals(GuideManager.get(p).quest()), "pinned: leads by itself");
        wind.submitTask(data, p, ItemStack.EMPTY);
        check(!data.isCompleted(wind), "a click does not complete it");
        p.setPos(x, 70, z);
        GuideManager.step(p);
        check(data.isCompleted(wind), "followed to the end");
        NeoForge.EVENT_BUS.post(new JourneyEvent.Captured(p, "minecraft:fox"));
        check(data.getProgress(capture) == 1 && !data.isCompleted(q), "one of two");
        NeoForge.EVENT_BUS.post(new JourneyEvent.Captured(p, "minecraft:fox"));
        check(data.isCompleted(q), "the quest is done");
        check(Quests.ways(p).stream().noneMatch(w -> w.quest().equals(quest)), "a finished quest leads nowhere");

        String[][] rewards = {
            {"guidingwind:guide", "{journey:{target:\"" + (x + 300) + " 70 " + z + "\",guide:\"minecraft:cow\"}}"},
            {"guidingwind:give_guide", "{guide:\"minecraft:cow\"}"},
            {"guidingwind:unlock_tier", "{chapter:\"biomes\",tier:2}"}
        };
        for (String[] r : rewards) {
            if (r[0].endsWith("unlock_tier") && !Tiers.enabled()) continue;
            Reward reward = RewardTypes.TYPES.get(id(r[0])).createReward(file.newID(), q);
            reward.readData(nbt(r[1]), file.holderLookup());
            var buf = new RegistryFriendlyByteBuf(
                    Unpooled.buffer(), helper.getLevel().registryAccess());
            reward.writeNetData(buf);
            Reward copy = reward.getType().createReward(1, q);
            copy.readNetData(buf);
            check(copy.claim(p, false), r[0]);
        }
        check(
                GuideManager.get(p) != null && GuideManager.get(p).look().who().equals("minecraft:cow"),
                "the reward leads");
        check(Guides.has(p, "minecraft:cow") && Tiers.unlocked(p, Tiers.Chapter.BIOMES) >= 2, "guide and tier given");
        GuideManager.forget(p.getUUID());

        // Tags of the chapter and the quest.
        Quest tagged = new Quest(file.newID(), chapter);
        tagged.onCreated();
        task(tagged, "ftbquests:biome", "{biome:\"minecraft:desert\"}");
        file.clearCachedData(); // as the editor does after adding a quest
        var other = id("ftbquests:" + tagged.getCodeString().toLowerCase(Locale.ROOT));
        JourneyFiles.set(Map.of(id("mypack:old_fox"), QuestGameTest.json("{'guide':'minecraft:fox'}")));
        try {
            tagged.readData(nbt("{x:0d,y:0d,tags:[\"gw_ask\",\"gw_use_old_fox\"]}"), file.holderLookup());
            var found =
                    Quests.ways(p).stream().filter(v -> v.quest().equals(other)).toList();
            check(
                    found.size() == 1,
                    "one way: " + found + ", tasks can start: " + data.canStartTasks(tagged) + ", visible: "
                            + tagged.isVisible(data) + ", done: " + data.isCompleted(tagged) + ", tags "
                            + tagged.getTags());
            var w = found.get(0);
            check(
                    w.journey().mode() == Journey.Mode.ASK
                            && w.journey().look().who().equals("minecraft:fox"),
                    "tags: " + w);
            tagged.readData(nbt("{x:0d,y:0d,tags:[\"gw_off\"]}"), file.holderLookup());
            file.clearCachedData();
            check(Quests.ways(p).stream().noneMatch(v -> v.quest().equals(other)), "gw_off");
        } finally {
            JourneyFiles.set(Map.of());
        }
    }

    private FtbCases() {}
}
