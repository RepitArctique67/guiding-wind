package com.repit.guidingwind.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.quest.JourneyEvent;
import com.repit.guidingwind.quest.QuestSource;
import com.repit.guidingwind.quest.Quests;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.loot.LootTable;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The examples of the wiki for other mods ("For creators"): what is between the wiki marks is shown there word for word. */
@GameTestHolder(GuidingWind.MODID)
@PrefixGameTestTemplate(false)
public class AddonGameTest {
    // wiki:start
    public static final class MyQuests implements QuestSource {
        static final ResourceLocation QUEST = ResourceLocation.fromNamespaceAndPath("myquests", "first_village");

        /** Call it from FMLCommonSetupEvent, inside event.enqueueWork. */
        public static void init() {
            Quests.add("myquests", new MyQuests());
        }

        @Override
        public Component name() {
            return Component.literal("My Quests");
        }

        @Override
        public List<Active> active(ServerPlayer player) {
            if (player.getTags().contains("found_village")) return List.of();
            JsonObject objective = new JsonObject();
            objective.addProperty("structure", "#minecraft:village");
            return List.of(new Active(
                    QUEST, Component.literal("Find a village"), true, null, List.of(new Step("1", objective, null))));
        }

        @Override
        public void arrived(ServerPlayer player, JourneyEvent.Arrived journey) {
            if (QUEST.equals(journey.getQuest())) player.addTag("found_village");
        }

        @Override
        public void captured(ServerPlayer player, String creature) {}
    }
    // wiki:end

    @GameTest(template = "empty")
    public static void theQuestModOfTheWikiWorks(GameTestHelper helper) {
        var p = QuestGameTest.player(helper, "addon-quests");
        var mine = new MyQuests(); // not registered: the other tests would see its quest
        var ways = Quests.ways(p, mine.active(p).get(0));
        QuestGameTest.check(
                ways.size() == 1 && ways.get(0).target().place() && ways.get(0).followed(), "ways: " + ways);
        mine.arrived(
                p,
                new JourneyEvent.Arrived(
                        p, GlobalPos.of(p.level().dimension(), BlockPos.ZERO), Optional.empty(), MyQuests.QUEST, "1"));
        QuestGameTest.check(mine.active(p).isEmpty(), "the quest is not done on arrival");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theCallsOfTheWikiWork(GameTestHelper helper) {
        var player = QuestGameTest.player(helper, "addon-calls");
        JsonObject journey = JsonParser.parseString(
                        "{\"target\": [" + (player.getBlockX() + 500) + ", 70, 0], \"guide\": \"minecraft:fox\"}")
                .getAsJsonObject();
        String problem = GuidingWindApi.startJourney(player, journey);
        QuestGameTest.check(problem == null, "journey refused: " + problem);
        GuidingWindApi.stop(player);
        QuestGameTest.check(
                GuidingWindApi.startJourney(player, new JsonObject()) != null, "a journey without a target begins");
        QuestGameTest.check(
                GuidingWindApi.giveGuide(player, "mypack:old_fox")
                        && GuidingWindApi.hasGuide(player, "mypack:old_fox")
                        && !GuidingWindApi.giveGuide(player, "mypack:old_fox")
                        && GuidingWindApi.takeGuide(player, "mypack:old_fox")
                        && !GuidingWindApi.hasGuide(player, "mypack:old_fox"),
                "guides given and taken");
        helper.succeed();
    }

    /** Only where the sources are: the example is not in the released file. */
    @GameTest(template = "empty")
    public static void theLootOfTheWikiIsRead(GameTestHelper helper) throws Exception {
        Path file = null;
        for (Path d = Path.of("").toAbsolutePath(); d != null && file == null; d = d.getParent()) {
            Path f = d.resolve("docs/examples/datapack/data/mypack/loot_table/chests/library.json");
            if (Files.exists(f)) file = f;
        }
        if (file != null) {
            var ops = RegistryOps.create(JsonOps.INSTANCE, helper.getLevel().registryAccess());
            LootTable.DIRECT_CODEC
                    .parse(ops, JsonParser.parseString(Files.readString(file)))
                    .getOrThrow();
        }
        helper.succeed();
    }
}
