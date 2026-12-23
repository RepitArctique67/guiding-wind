package com.repit.guidingwind.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.mission.Missions;
import com.repit.guidingwind.quest.Journey;
import com.repit.guidingwind.quest.JourneyEvent;
import com.repit.guidingwind.quest.JourneyFiles;
import com.repit.guidingwind.quest.QuestSource;
import com.repit.guidingwind.quest.QuestTarget;
import com.repit.guidingwind.quest.Quests;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The journeys of quests: the shared rules with a quest mod made for the test, then QuestLog and FTB Quests themselves when they are here. */
@GameTestHolder(GuidingWind.MODID)
@PrefixGameTestTemplate(false)
public class QuestGameTest {
    /** A quest mod of a few lines: what it says is what the test wrote. */
    static final class Fake implements QuestSource {
        final Map<UUID, List<Active>> quests = new ConcurrentHashMap<>();
        final Map<UUID, List<String>> heard = new ConcurrentHashMap<>();

        @Override
        public Component name() {
            return Component.literal("Test");
        }

        @Override
        public List<Active> active(ServerPlayer p) {
            return quests.getOrDefault(p.getUUID(), List.of());
        }

        @Override
        public void arrived(ServerPlayer p, JourneyEvent.Arrived j) {
            heard.computeIfAbsent(p.getUUID(), k -> new ArrayList<>())
                    .add("arrived " + j.getQuest() + " " + j.getStep());
        }

        @Override
        public void captured(ServerPlayer p, String c) {
            heard.computeIfAbsent(p.getUUID(), k -> new ArrayList<>()).add("captured " + c);
        }
    }

    private static final Fake FAKE = new Fake();

    static FakePlayer player(GameTestHelper helper, String name) {
        Quests.add("testquests", FAKE);
        var p = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), name));
        var at = helper.absolutePos(BlockPos.ZERO);
        p.setPos(at.getX(), at.getY(), at.getZ());
        return p;
    }

    static void check(boolean ok, String why) {
        if (!ok) throw new GameTestAssertException(why);
    }

    static JsonObject json(String s) {
        return JsonParser.parseString(s.replace('\'', '"')).getAsJsonObject();
    }

    static ResourceLocation id(String s) {
        return ResourceLocation.parse(s);
    }

    private static QuestSource.Active quest(String id, boolean followed, String settings, String... steps) {
        List<QuestSource.Step> out = new ArrayList<>();
        for (int i = 0; i < steps.length; i++) {
            JsonObject data = json(steps[i]);
            out.add(new QuestSource.Step(
                    "" + (i + 1), data, data.get("guidingwind") instanceof JsonObject o ? o : null));
        }
        return new QuestSource.Active(
                id(id), Component.literal(id), followed, settings == null ? null : json(settings), out);
    }

    /** A place far enough not to be reached at once. */
    private static String far(ServerPlayer p, int dx) {
        return "[" + (p.getBlockX() + dx) + ",70," + p.getBlockZ() + "]";
    }

    // ------------------------------------------------------------------ reading

    /** Objectives as QuestLog, FTB Quests and its add-ons write them. */
    @GameTest(template = "empty")
    public static void objectivesAreUnderstood(GameTestHelper helper) {
        String[][] cases = {
            {"{'type':'questlog:visit_structure','structure':'#minecraft:village'}", "STRUCTURE_TAG minecraft:village"},
            {"{'structure':'minecraft:igloo'}", "STRUCTURE minecraft:igloo"},
            {"{'biome':'#minecraft:is_forest'}", "BIOME_TAG minecraft:is_forest"},
            {"{'type':'questlog:entity_kill','entity':'minecraft:zombie'}", "creature minecraft:zombie"},
            {"{'entity':{'id':'minecraft:fox'}}", "creature minecraft:fox"},
            {
                "{'entity':'minecraft:zombie','entityTypeTag':'minecraft:raiders','value':5}",
                "creature #minecraft:raiders"
            },
            {
                "{'entity':'minecraft:zombie','entityTypeTag':'','structure':'','biome':'minecraft:desert','dimension':''}",
                "BIOME minecraft:desert"
            }, // More Quest Types
            {"{'observation_type':'ENTITY_TYPE','to_observe':'minecraft:cow'}", "creature minecraft:cow"},
            {"{'observation_type':'BLOCK','to_observe':'minecraft:dirt'}", "null"},
            {
                "{'dimension':'minecraft:the_nether','position':[100,64,-200],'size':[10,4,10],'ignore_dimension':0}",
                "position minecraft:the_nether 105 64 -195"
            },
            {
                "{'dimension':'minecraft:overworld','position':[100,64,-200],'ignore_dimension':1}",
                "position null 100 64 -200"
            },
            {"{'bounds':{'x1':0,'y1':60,'z1':0,'x2':20,'y2':70,'z2':40}}", "position null 10 60 20"},
            {"{'bounds':[0,60,0,20,70,40]}", "position null 10 60 20"},
            {"{'dimension':'minecraft:the_end'}", "world minecraft:the_end"},
            {"{'item':{'id':'minecraft:diamond','count':1}}", "item minecraft:diamond"},
            {"{'item':'minecraft:diamond'}", "item minecraft:diamond"},
            {"{'entity':'nomod:gone'}", "null"},
            {"{'position':'nonsense'}", "null"},
            {"{'structure':'NOT AN ID'}", "null"},
            {"{}", "null"}
        };
        for (String[] c : cases)
            check(show(QuestTarget.read(json(c[0]))).equals(c[1]), c[0] + " -> " + show(QuestTarget.read(json(c[0]))));
        var r = helper.getLevel().registryAccess();
        String[][] written = {
            {"{'target':'minecraft:desert'}", "BIOME minecraft:desert"},
            {"{'target':'#minecraft:village'}", "STRUCTURE_TAG minecraft:village"},
            {"{'target':'minecraft:fox'}", "creature minecraft:fox"},
            {"{'target':'10 64 -20'}", "position null 10 64 -20"},
            {"{'target':[10,64,-20],'dimension':'minecraft:the_nether'}", "position minecraft:the_nether 10 64 -20"},
            {"{'target':'minecraft:the_nether','target_type':'dimension'}", "world minecraft:the_nether"},
            {"{'target':''}", "null"},
            {"{'target':'nomod:gone','target_type':'entity'}", "null"}
        };
        for (String[] c : written)
            check(
                    show(QuestTarget.written(json(c[0]), r)).equals(c[1]),
                    c[0] + " -> " + show(QuestTarget.written(json(c[0]), r)));
        helper.succeed();
    }

    static String show(QuestTarget t) {
        return switch (t) {
            case null -> "null";
            case QuestTarget.Place p -> p.target().kind() + " " + p.target().id();
            case QuestTarget.Position p -> "position " + p.dimension() + " "
                    + p.pos().getX() + " " + p.pos().getY() + " " + p.pos().getZ();
            case QuestTarget.Creature c -> "creature " + c.id();
            case QuestTarget.Thing i -> "item " + i.id();
            case QuestTarget.World w -> "world " + w.id();
        };
    }

    /** Guides and winds, by name, as an object or as a text holding JSON; mistakes are left out, never fatal. */
    @GameTest(template = "empty")
    public static void looksAreRead(GameTestHelper helper) {
        var j = Journey.parse(
                json(
                        "{'guide':{'subject':'minecraft:fox','size':2},'wind':'firefly','mode':'ask','trail':'dark','arrival_radius':9,'without_compass':true}"),
                "t1");
        check(
                j.look().who().contains("\"size\":2")
                        && j.look().wind().equals("firefly")
                        && j.look().withoutBook(),
                "" + j.look());
        check(j.mode() == Journey.Mode.ASK && j.trail().equals("dark") && j.arrival() == 9, "" + j);
        check(
                Journey.parse(json("{'wind':'mist'}"), "t2").look().who().equals("wind"),
                "a wind of its own is seen with every guide");
        check(
                Journey.parse(json("{'guide':'{\\\"subject\\\":\\\"minecraft:cow\\\"}'}"), "t3")
                        .look()
                        .who()
                        .contains("minecraft:cow"),
                "a guide as text");
        for (String bad : List.of(
                "{'guide':{'size':2}}",
                "{'guide':'{broken'}",
                "{'mode':'sometimes'}",
                "{'trail':'gold'}",
                "{'arrival_radius':'near'}",
                "{'guide':[1]}")) {
            var b = Journey.parse(json(bad), "t4");
            check(
                    b.look().who().isEmpty() && b.mode() == null && b.trail().isEmpty() && b.arrival() == 0,
                    bad + " -> " + b);
        }
        helper.succeed();
    }

    /** File of the quest, then the quest, then the file of the objective, then the objective: the most precise wins. */
    @GameTest(template = "empty", batch = "questfiles")
    public static void settingsAddUp(GameTestHelper helper) {
        var p = player(helper, "files");
        JourneyFiles.set(Map.of(
                id("t:whole"), json("{'quest':'testquests:a','guide':'minecraft:fox','message':'file'}"),
                id("t:second"), json("{'quest':'testquests:a','step':'2','message':'second'}"),
                id("t:base"), json("{'guide':'minecraft:cow','arrival_radius':50}"),
                id("t:hex"), json("{'quests':['0123456789ABCDEF'],'mode':'off'}")));
        try {
            var ways = Quests.ways(
                    p,
                    quest(
                            "testquests:a",
                            true,
                            "{'arrival_radius':7}",
                            "{'biome':'minecraft:desert'}",
                            "{'entity':'minecraft:cow'}",
                            "{'stat':'jump'}",
                            "{'biome':'minecraft:plains','guidingwind':{'use':'t:base','arrival_radius':12}}"));
            check(ways.size() == 3, "3 objectives lead somewhere: " + ways);
            check(
                    ways.get(0).journey().look().who().equals("minecraft:fox")
                            && ways.get(0).journey().message().equals("file")
                            && ways.get(0).journey().arrival() == 7,
                    "" + ways.get(0));
            check(
                    ways.get(1).step().equals("2")
                            && ways.get(1).journey().message().equals("second")
                            && ways.get(1).journey().arrival() == 7,
                    "" + ways.get(1));
            check(
                    ways.get(2).journey().look().who().equals("minecraft:cow")
                            && ways.get(2).journey().arrival() == 12,
                    "" + ways.get(2));
            // A destination said for the whole quest: one journey, even for objectives that lead nowhere.
            ways = Quests.ways(
                    p,
                    quest(
                            "testquests:b",
                            true,
                            "{'target':'minecraft:desert'}",
                            "{'stat':'jump'}",
                            "{'biome':'minecraft:plains'}"));
            check(
                    ways.size() == 1
                            && show(ways.get(0).target()).equals("BIOME minecraft:desert")
                            && ways.get(0).step().isEmpty(),
                    "" + ways);
            check(
                    Quests.ways(p, quest("ftbquests:0123456789abcdef", true, null, "{'biome':'minecraft:plains'}"))
                            .isEmpty(),
                    "off, by the id FTB Quests copies");
            check(
                    Quests.ways(
                                    p,
                                    quest(
                                            "testquests:c",
                                            true,
                                            "{'target':'10 60 10','target_type':'biome'}",
                                            "{'stat':'jump'}"))
                            .isEmpty(),
                    "a target that is not valid leads nowhere");
        } finally {
            JourneyFiles.set(Map.of());
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ who begins, and who may refuse

    private static GuideManager.Guide turn(FakePlayer p) {
        Quests.turn(p);
        return GuideManager.get(p);
    }

    @GameTest(template = "empty")
    public static void questsLeadOnlyAsAccepted(GameTestHelper helper) {
        Object[][] cases = { // followed, what the quest says, what the player accepts, does it begin
            {true, "", Journey.Mode.AUTO, true},
            {false, "", Journey.Mode.AUTO, false},
            {false, "'mode':'auto',", Journey.Mode.AUTO, true},
            {true, "'mode':'manual',", Journey.Mode.AUTO, false},
            {true, "'mode':'ask',", Journey.Mode.AUTO, false},
            {true, "'mode':'off',", Journey.Mode.AUTO, false},
            {true, "'mode':'auto',", Journey.Mode.ASK, false},
            {true, "'mode':'auto',", Journey.Mode.MANUAL, false}
        };
        for (Object[] c : cases) {
            var p = player(helper, "modes");
            Quests.choose(p.getUUID(), new Quests.Choice((Journey.Mode) c[2], true));
            FAKE.quests.put(
                    p.getUUID(),
                    List.of(quest(
                            "testquests:q",
                            (boolean) c[0],
                            "{" + c[1] + "'x':1}",
                            "{'position':" + far(p, 500) + "}")));
            boolean begun = turn(p) != null;
            check(begun == (boolean) c[3], Arrays.toString(c) + " began: " + begun);
            boolean off = c[1].toString().contains("off");
            check(Missions.lists(p, "quest:testquests:q") != off, "always in the book, unless off: " + c[1]);
            if (!begun) check(Quests.follow(p, id("testquests:q")) != off, "the player may always follow it: " + c[1]);
            GuideManager.forget(p.getUUID());
        }
        helper.succeed();
    }

    /** A quest that takes the lead gives the player's own journey back; one that does not ask waits; a refusal is respected. */
    @GameTest(template = "empty")
    public static void takeoverGivesBack(GameTestHelper helper) {
        var p = player(helper, "takeover");
        var level = helper.getLevel().dimension();
        BlockPos mine = p.blockPosition().offset(0, 0, 900);
        String at = "{'position':" + far(p, 500) + "}";
        GuidingWindApi.guideTo(p, GlobalPos.of(level, mine), GuidingWindApi.Source.COMPASS, null);

        FAKE.quests.put(p.getUUID(), List.of(quest("testquests:polite", true, "{'mode':'auto'}", at)));
        check(turn(p).pos().pos().equals(mine), "a quest that does not ask to never interrupts");
        FAKE.quests.put(
                p.getUUID(),
                List.of(quest(
                        "testquests:bold",
                        true,
                        "{'takeover':true,'guide':{'subject':'minecraft:fox'},'arrival_radius':3}",
                        at)));
        Quests.choose(p.getUUID(), new Quests.Choice(Journey.Mode.AUTO, false));
        check(turn(p).pos().pos().equals(mine), "the player refused to be interrupted");
        Quests.choose(p.getUUID(), new Quests.Choice(Journey.Mode.AUTO, true));
        var g = turn(p);
        check(
                id("testquests:bold").equals(g.quest())
                        && g.step().equals("1")
                        && g.look().who().contains("fox")
                        && g.before().pos().pos().equals(mine),
                "the quest leads, with its guide");

        p.setPos(p.getX() + 480, p.getY(), p.getZ()); // 20 blocks away: arrived usually, not with a radius of 3
        GuideManager.step(p);
        check(GuideManager.get(p) == g, "its own arrival distance");
        p.setPos(p.getX() + 20, p.getY(), p.getZ());
        GuideManager.step(p);
        check(GuideManager.get(p) == null, "arrived");
        check(
                FAKE.heard.get(p.getUUID()).equals(List.of("arrived testquests:bold 1")),
                "told once: " + FAKE.heard.get(p.getUUID()));
        GuideManager.resume(p);
        check(
                GuideManager.get(p).pos().pos().equals(mine)
                        && GuideManager.get(p).look().who().isEmpty(),
                "the player's journey is back, as it was");
        check(turn(p).pos().pos().equals(mine), "the same objective does not begin again");

        FAKE.quests.put(
                p.getUUID(), List.of(quest("testquests:bolder", true, "{'takeover':true}", at.replace("70", "71"))));
        check(id("testquests:bolder").equals(turn(p).quest()), "another one leads");
        FAKE.quests.put(p.getUUID(), List.of()); // finished some other way
        check(turn(p) == null, "a finished quest stops leading");
        GuideManager.resume(p);
        check(GuideManager.get(p).pos().pos().equals(mine), "back again");
        GuidingWindApi.stop(p);
        GuideManager.resume(p);
        check(GuideManager.get(p) == null, "stopped by the player: nothing comes back");
        helper.succeed();
    }

    /** Rewards and commands begin at once; a reward asks first a player who does not want to be led. */
    @GameTest(template = "empty")
    public static void rewardsAndCommands(GameTestHelper helper) {
        var p = player(helper, "reward");
        JsonObject j = json("{'target':" + far(p, 700) + ",'guide':'minecraft:cow'}");
        Quests.reward(p, j, "test");
        check(
                GuideManager.get(p) != null && GuideManager.get(p).look().who().equals("minecraft:cow"),
                "the reward leads");
        GuideManager.forget(p.getUUID());
        Quests.choose(p.getUUID(), new Quests.Choice(Journey.Mode.ASK, true));
        Quests.reward(p, j, "test");
        check(GuideManager.get(p) == null, "only offered");
        check(Quests.follow(p) && GuideManager.get(p) != null, "accepted");
        check(!Quests.follow(p), "accepted once");
        GuideManager.forget(p.getUUID());
        check(Quests.start(p, json("{'target':'nope nope'}"), "test") != null, "no valid target: says why");
        check(
                Quests.start(p, json("{'target':[0,64,0],'dimension':'minecraft:the_nether'}"), "test") != null,
                "another dimension: says why");
        check(GuidingWindApi.startJourney(p, j) == null, "for other mods too");
        check(
                Quests.creature("", "minecraft:fox")
                        && Quests.creature("#minecraft:raiders", "minecraft:pillager")
                        && !Quests.creature("minecraft:cow", "minecraft:fox"),
                "creatures asked for");
        GuideManager.forget(p.getUUID());
        helper.succeed();
    }

    // ------------------------------------------------------------------ the quest mods themselves

    @GameTest(template = "empty", batch = "questlog")
    public static void questLog(GameTestHelper helper) {
        if (ModList.get().isLoaded("questlog")) QuestLogCases.run(helper, player(helper, "questlog"));
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "ftbquests")
    public static void ftbQuests(GameTestHelper helper) {
        if (ModList.get().isLoaded("ftbquests")) FtbCases.run(helper, player(helper, "ftb"));
        helper.succeed();
    }
}
