package com.repit.guidingwind.client;

import static io.github.peterbax117.modtestharness.client.ClientTestContext.check;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.repit.guidingwind.client.wind.WindPacks;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.quest.Journey;
import com.repit.guidingwind.quest.Quests;
import com.repit.guidingwind.registry.ModRegistry;
import io.github.peterbax117.modtestharness.client.*;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Fox;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/** What a quest may change of a journey, seen from the player's side. */
@ClientTestHolder
public final class QuestClientTests {
    private static final String FOX =
            "{\"target\":[600,-60,0],\"guide\":{\"subject\":\"minecraft:fox\",\"name\":\"Old Fox\",\"size\":2,\"nbt\":\"{Type:\\\"snow\\\"}\"},"
                    + "\"wind\":{\"style\":\"own\",\"look\":{\"tint\":\"#FF3030\"},\"motion\":{\"density\":2}}}";

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static Object field(Class<?> c, String n) {
        try {
            Field f = c.getDeclaredField(n);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void hold(ClientTestContext ctx, boolean compass) {
        ctx.giveMainHand(() -> {
            if (!compass) return ItemStack.EMPTY;
            ItemStack s = new ItemStack(ModRegistry.GUIDING_COMPASS.get());
            s.set(ModRegistry.BOOK.get(), 1);
            return s;
        });
        ctx.waitTicks(5);
    }

    private static void begin(ClientTestContext ctx, String journey) {
        String why = ctx.onServer(p -> Quests.start(p, json(journey), "test"));
        check(why == null, "did not begin: " + why);
        ctx.await("journey started", WindGuide::active);
    }

    private static void end(ClientTestContext ctx) {
        ctx.onServerDo(GuidingWindApi::stop);
        ctx.await("journey over", 10, () -> !WindGuide.active());
    }

    @ClientTest(value = "a quest dresses its journey, and only its own", order = 13)
    public static void look(ClientTestContext ctx) {
        hold(ctx, true);
        begin(ctx, FOX);
        ctx.await("the fox leads", 20, () -> MobGuide.leads() && field(MobGuide.class, "mob") instanceof Fox);
        ctx.waitTicks(60);
        ctx.onClient(() -> {
            var d = GuideDef.of(GuideDef.chosen());
            check(
                    d != null
                            && d.size() == 2
                            && GuideDef.name(GuideDef.chosen()).getString().equals("Old Fox"),
                    "guide: " + d);
            check(
                    ((Fox) (LivingEntity) field(MobGuide.class, "mob")).getVariant() == Fox.Type.SNOW,
                    "its nbt is not worn");
            check(
                    WindPacks.of("own").tint() == 0xFF3030
                            && WindPacks.raw("own").tint() != 0xFF3030,
                    "the quest's wind, without touching the player's");
            check(JourneyStyle.windToo(), "a wind that was chosen shows beside the creature");
        });
        ctx.await("its wind blows", 20, () -> WindStreakParticle.live() > 0);
        ctx.look(-90, 10);
        ctx.waitTicks(40);
        ctx.screenshot("quest_look");
        end(ctx);
        ctx.onClient(() -> check(
                GuideDef.imposed == null
                        && JourneyStyle.wind() == null
                        && WindPacks.of("own").tint() != 0xFF3030,
                "it stays after the journey"));

        begin(
                ctx,
                "{\"target\":[600,-60,0],\"wind\":{\"particles\":[\"minecraft:cherry_leaves\"],\"name\":\"Petals\"}}");
        ctx.waitTicks(10);
        ctx.onClient(() -> {
            check(!MobGuide.leads(), "a wind alone: no creature");
            check(
                    "custom_quest".equals(WindGuide.styleNow(ctx.mc().level)),
                    "a mix of particles: " + WindGuide.styleNow(ctx.mc().level));
            check(!WindPacks.customs().contains("custom_quest"), "it appears among the player's winds");
        });
        end(ctx);
        for (String wrong : new String[] {
            "{\"target\":[600,-60,0],\"guide\":\"nomod:gone\",\"wind\":\"nowind\"}",
            "{\"target\":[600,-60,0],\"wind\":{\"look\":{\"tint\":\"red\"}},\"guide\":{\"subject\":\"minecraft:fox\",\"nbt\":\"{oops\"}}"
        }) {
            begin(ctx, wrong);
            ctx.waitTicks(20);
            check(WindGuide.active(), "a mistake ended the journey");
            end(ctx);
        }
    }

    @ClientTest(value = "a quest may lead without the compass, if it says so", order = 14)
    public static void withoutCompass(ClientTestContext ctx) {
        hold(ctx, false);
        begin(ctx, "{\"target\":[600,-60,0]}");
        ctx.waitTicks(10);
        check(!WindGuide.visible(), "shown without the compass");
        end(ctx);
        begin(ctx, "{\"target\":[600,-60,0],\"without_compass\":true}");
        ctx.await("shown", 10, WindGuide::visible);
        end(ctx);
    }

    @ClientTest(value = "the player keeps the last word", order = 15)
    @SuppressWarnings("unchecked")
    public static void choices(ClientTestContext ctx) {
        hold(ctx, true);
        try {
            ctx.onClient(() -> {
                ClientConfig.QUEST_LOOKS.set(false);
                ClientConfig.QUEST_JOURNEYS.set(Journey.Mode.ASK);
                ClientConfig.QUEST_TAKEOVER.set(false);
                ClientConfig.SPEC.save();
            });
            ctx.await("the server knows", 10, () -> new Quests.Choice(Journey.Mode.ASK, false)
                    .equals(((Map<UUID, Quests.Choice>) field(Quests.class, "CHOICES"))
                            .get(ctx.mc().player.getUUID())));
            begin(ctx, FOX);
            ctx.waitTicks(10);
            ctx.onClient(
                    () -> check(GuideDef.imposed == null && JourneyStyle.wind() == null, "a look that was refused"));
            end(ctx);
            ctx.onServerDo(p -> Quests.reward(p, json(FOX), "test"));
            ctx.waitTicks(10);
            check(!WindGuide.active(), "asked first");
            ctx.onClient(() -> ctx.mc().player.connection.sendCommand("guidingwind follow"));
            ctx.await("followed from the chat", 10, WindGuide::active);
            end(ctx);
        } finally {
            ctx.onClient(() -> {
                ClientConfig.QUEST_LOOKS.set(true);
                ClientConfig.QUEST_JOURNEYS.set(Journey.Mode.AUTO);
                ClientConfig.QUEST_TAKEOVER.set(true);
                ClientConfig.SPEC.save();
            });
        }
    }

    @ClientTest(value = "the look survives the way out of a cave, and comes back with the journey", order = 16)
    public static void aside(ClientTestContext ctx) {
        hold(ctx, true);
        ctx.onServerDo(p -> GuidingWindApi.guideTo(
                p,
                GlobalPos.of(p.level().dimension(), new BlockPos(0, -60, 900)),
                GuidingWindApi.Source.COMPASS,
                null));
        ctx.await("own journey", WindGuide::active);
        begin(ctx, FOX);
        ctx.await("the fox leads", 20, MobGuide::leads);
        ctx.onServerDo(GuideManager::release);
        ctx.await(
                "the player's own journey is back",
                15,
                () -> WindGuide.target() != null && WindGuide.target().pos().getZ() == 900);
        ctx.onClient(() -> check(GuideDef.imposed == null && JourneyStyle.wind() == null, "with its own look"));
        end(ctx);
    }

    @ClientTest(value = "FTB Quests: the editor shows every setting", order = 17)
    public static void editor(ClientTestContext ctx) {
        if (!ModList.get().isLoaded("ftbquests")) return;
        for (String kind : new String[] {"journey", "capture", "guide", "give_guide"}) {
            ctx.onClient(() -> FtbEditor.open(kind));
            ctx.waitTicks(10);
            check(ctx.mc().screen != null, kind + ": no editor");
            ctx.screenshot("ftb_" + kind);
            ctx.onClient(() -> ctx.mc().setScreen(null));
        }
    }
}
