package com.repit.guidingwind.compat.ftbquests;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.guide.Tiers;
import com.repit.guidingwind.quest.Journey;
import com.repit.guidingwind.quest.JourneyEvent;
import com.repit.guidingwind.quest.QuestSource;
import com.repit.guidingwind.quest.QuestTarget;
import com.repit.guidingwind.quest.Quests;
import dev.ftb.mods.ftblibrary.icon.Icon;
import dev.ftb.mods.ftbquests.quest.Quest;
import dev.ftb.mods.ftbquests.quest.QuestObjectBase;
import dev.ftb.mods.ftbquests.quest.ServerQuestFile;
import dev.ftb.mods.ftbquests.quest.TeamData;
import dev.ftb.mods.ftbquests.quest.reward.RewardTypes;
import dev.ftb.mods.ftbquests.quest.task.Task;
import dev.ftb.mods.ftbquests.quest.task.TaskTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * FTB Quests integration, only loaded when FTB Quests is installed: its own quests lead somewhere, two tasks and three
 * rewards are added to its editor, and the tags of a chapter, a quest or a task set how it leads: {@code gw_auto},
 * {@code gw_ask}, {@code gw_manual}, {@code gw_off}, {@code gw_takeover}, {@code gw_use_<file>}.
 */
public final class FtbQuestsCompat implements QuestSource {
    /** What each task says, read again now and then: tasks are edited in the middle of a game. */
    private static final Map<Task, JsonObject> READ = new WeakHashMap<>();

    private static long readAt;

    public static void init() {
        JourneyTask.type = TaskTypes.register(
                GuidingWind.id("journey"), JourneyTask::new, () -> Icon.getIcon("minecraft:item/feather"));
        CaptureTask.type = TaskTypes.register(
                GuidingWind.id("capture"), CaptureTask::new, () -> Icon.getIcon("minecraft:item/lead"));
        WindRewards.journeyType = RewardTypes.register(
                GuidingWind.id("guide"), WindRewards.JourneyReward::new, () -> Icon.getIcon("minecraft:item/feather"));
        WindRewards.guideType = RewardTypes.register(
                GuidingWind.id("give_guide"),
                WindRewards.GiveGuideReward::new,
                () -> Icon.getIcon("minecraft:item/lead"));
        if (Tiers.enabled())
            WindRewards.unlockType = RewardTypes.register(
                    GuidingWind.id("unlock_tier"),
                    WindRewards.UnlockReward::new,
                    () -> Icon.getIcon("minecraft:item/writable_book"));
        Quests.add("ftbquests", new FtbQuestsCompat());
        GuidingWind.LOGGER.info("FTB Quests integration enabled");
    }

    @Override
    public Component name() {
        return Component.translatable("screen.guidingwind.mission.source.ftbquests");
    }

    @Override
    public List<Active> active(ServerPlayer player) {
        List<Active> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        if (now - readAt > 10_000) {
            readAt = now;
            READ.clear();
        }
        open(player, (data, quest) -> {
            List<Step> steps = new ArrayList<>();
            for (Task t : quest.getTasks()) {
                if (data.isCompleted(t)) continue;
                JsonObject own = tags(t);
                if (t instanceof JourneyTask j) own = Journey.merge(own, j.journey.json());
                steps.add(new Step(code(t), READ.computeIfAbsent(t, k -> json(k, player)), own));
                if (quest.getRequireSequentialTasks()) break; // the next ones wait for this one
            }
            out.add(new Active(
                    ResourceLocation.fromNamespaceAndPath("ftbquests", code(quest)),
                    quest.getTitle(),
                    data.isQuestPinned(player, quest.getId()),
                    Journey.merge(tags(quest.getChapter()), tags(quest)),
                    steps));
        });
        return out;
    }

    /** The quests the player can see and work on. */
    private static void open(ServerPlayer player, BiConsumer<TeamData, Quest> each) {
        ServerQuestFile file = ServerQuestFile.INSTANCE;
        TeamData data = file == null ? null : file.getTeamData(player).orElse(null);
        if (data == null || data.isLocked()) return;
        file.forAllQuests(q -> {
            if (!data.isCompleted(q) && data.canStartTasks(q) && q.isVisible(data)) each.accept(data, q);
        });
    }

    private static String code(QuestObjectBase o) {
        return o.getCodeString().toLowerCase(Locale.ROOT);
    }

    private static JsonObject json(Task t, ServerPlayer player) {
        CompoundTag nbt = new CompoundTag();
        t.writeData(nbt, player.registryAccess());
        return NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE, nbt) instanceof JsonObject o ? o : new JsonObject();
    }

    /** FTB Quests only accepts small letters, digits and _ in a tag. */
    private static @Nullable JsonObject tags(QuestObjectBase o) {
        JsonObject out = new JsonObject();
        for (String t : o.getTags()) {
            if (!t.startsWith("gw_")) continue;
            String s = t.substring(3);
            if (s.startsWith("use_")) out.addProperty("use", s.substring(4));
            else if (s.equals("takeover")) out.addProperty("takeover", true);
            else if (List.of("auto", "ask", "manual", "off").contains(s)) out.addProperty("mode", s);
            else GuidingWind.LOGGER.debug("Unknown FTB Quests tag {}", t);
        }
        return out.isEmpty() ? null : out;
    }

    // ------------------------------------------------------------------ the two tasks

    @Override
    public void arrived(ServerPlayer player, JourneyEvent.Arrived journey) {
        List<Runnable> done = new ArrayList<>(); // completing one opens others: they are for the next journey
        open(player, (data, quest) -> {
            for (Task t : quest.getTasks())
                if (t instanceof JourneyTask j
                        && !data.isCompleted(t)
                        && journey.fulfils(
                                ResourceLocation.fromNamespaceAndPath("ftbquests", code(quest)),
                                code(t),
                                QuestTarget.written(j.journey.json(), player.registryAccess())))
                    done.add(() -> j.arrived(data, player));
        });
        if (!done.isEmpty()) ServerQuestFile.INSTANCE.withPlayerContext(player, () -> done.forEach(Runnable::run));
    }

    @Override
    public void captured(ServerPlayer player, String creature) {
        List<Runnable> done = new ArrayList<>();
        open(player, (data, quest) -> {
            for (Task t : quest.getTasks())
                if (t instanceof CaptureTask c && !data.isCompleted(t) && Quests.creature(c.creature, creature))
                    done.add(() -> c.captured(data));
        });
        if (!done.isEmpty()) ServerQuestFile.INSTANCE.withPlayerContext(player, () -> done.forEach(Runnable::run));
    }

    private FtbQuestsCompat() {}
}
