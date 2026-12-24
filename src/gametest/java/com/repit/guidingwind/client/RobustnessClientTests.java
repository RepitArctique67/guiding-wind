package com.repit.guidingwind.client;

import static io.github.peterbax117.modtestharness.client.ClientTestContext.check;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.repit.guidingwind.client.screen.CompassScreen;
import com.repit.guidingwind.client.wind.*;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.guide.*;
import com.repit.guidingwind.item.*;
import com.repit.guidingwind.registry.ModRegistry;
import com.repit.guidingwind.search.SearchScheduler;
import com.repit.guidingwind.target.CompassTarget;
import io.github.peterbax117.modtestharness.client.*;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Fox;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.jetbrains.annotations.Nullable;

/** What broke once and must not again: broken packs, other mods that fail, searches cut short. */
@ClientTestHolder
public final class RobustnessClientTests {
    private static final CompassTarget VILLAGE =
            new CompassTarget(CompassTarget.Kind.STRUCTURE_TAG, rl("minecraft:village"));

    private static ResourceLocation rl(String s) {
        return ResourceLocation.parse(s);
    }

    private static Object field(Class<?> c, Object o, String n) {
        try {
            Field f = c.getDeclaredField(n);
            f.setAccessible(true);
            return f.get(o);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void compass(ClientTestContext ctx) {
        ctx.giveMainHand(() -> {
            ItemStack s = new ItemStack(ModRegistry.GUIDING_COMPASS.get());
            s.set(ModRegistry.BOOK.get(), 1);
            return s;
        });
    }

    private static void journey(ClientTestContext ctx) {
        ctx.onServerDo(p -> GuidingWindApi.guideTo(
                p,
                GlobalPos.of(p.level().dimension(), new BlockPos(600, -60, 0)),
                GuidingWindApi.Source.COMMAND,
                null));
        ctx.await("journey started", WindGuide::active);
    }

    private static CompassData search(ClientTestContext ctx, CompassTarget t) {
        ctx.onServerDo(p -> GuidingWindApi.searchAndGuide(p, t, GuidingWindApi.Source.COMMAND));
        ctx.waitTicks(3);
        ctx.await(
                "search over",
                90,
                () -> !SearchScheduler.isSearching(ctx.mc().player.getUUID()));
        ctx.waitTicks(3);
        return ctx.onServer(p -> p.getMainHandItem().get(ModRegistry.COMPASS_DATA.get()));
    }

    @ClientTest(value = "every page of the book opens", order = 20)
    public static void pages(ClientTestContext ctx) throws Exception {
        var mc = ctx.mc();
        compass(ctx);
        ctx.waitTicks(5);
        ctx.look(0, -60);
        ctx.clickUse();
        CompassScreen s = ctx.awaitScreen(CompassScreen.class);
        List<?> tabs = (List<?>) field(CompassScreen.class, s, "tabs");
        check(tabs.size() > 3, "only " + tabs.size() + " chapters");
        var open = CompassScreen.class.getDeclaredMethod("openChapter", int.class);
        open.setAccessible(true);
        for (int i = 0; i < tabs.size(); i++) {
            int n = i;
            ctx.onClient(() -> {
                try {
                    open.invoke(s, n);
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
            });
            ctx.waitTicks(14);
            check(mc.screen == s, "page " + n + " closed the book");
            ctx.screenshot(
                    "page_" + ((CompassScreen.Category) tabs.get(n)).key().replaceAll("[^a-z0-9_.-]", "_"));
        }
        ctx.onClient(() -> mc.setScreen(null));
    }

    @SuppressWarnings("unchecked")
    @ClientTest(value = "badly written wind packs do no harm", order = 21)
    public static void packs(ClientTestContext ctx) {
        var d = WindDef.parse(
                rl("bad:guide"),
                JsonParser.parseString(
                                "{\"name\":\"x\",\"style\":\"own\",\"subject\":\"minecraft:fox\",\"guide\":{\"moves\":\"swim\"}}")
                        .getAsJsonObject());
        GuideDef.parse(d.subject(), d.guide());
        WindDef.neutral("custom_My Mix");
        boolean nan;
        try {
            nan = Double.isNaN(WindDef.parse(
                            rl("bad:nan"),
                            JsonParser.parseString(
                                            "{\"name\":\"x\",\"style\":\"own\",\"motion\":{\"density\":\"NaN\"}}")
                                    .getAsJsonObject())
                    .density());
        } catch (RuntimeException refused) {
            nan = false;
        }
        check(!nan, "a density that is not a number is accepted");
        var mine = (Map<String, WindDef>) field(WindPacks.class, null, "OVERRIDES");
        mine.put(
                "custom_gone",
                WindDef.parse(
                        rl("guidingwind:custom_gone"),
                        JsonParser.parseString(
                                        "{\"name\":\"x\",\"style\":\"custom_gone\",\"particles\":[\"gonemod:x\"]}")
                                .getAsJsonObject()));
        try {
            check(
                    ctx.onClient(() -> WindSpawner.spawn(ctx.mc().level, "custom_gone", 0, -58, 0, 0.1, 0, 0)),
                    "a mix whose mod is gone shows no wind");
        } finally {
            mine.remove("custom_gone");
        }
    }

    @ClientTest(value = "the wind is as thick after a reload, and the constellation goes with the journey", order = 22)
    public static void reload(ClientTestContext ctx) {
        var mc = ctx.mc();
        compass(ctx);
        journey(ctx);
        ctx.onClient(() -> SkyGuide.point(1, 0));
        ctx.await("streaks", 20, () -> WindStreakParticle.live() > 0);
        var done = ctx.onClient(() -> mc.reloadResourcePacks());
        ctx.await("reloaded", 60, () -> done.isDone() && mc.getOverlay() == null);
        ctx.onServerDo(GuidingWindApi::stop);
        ctx.await("journey over", 10, () -> !WindGuide.active());
        ctx.waitTicks(200);
        check(WindStreakParticle.live() == 0, WindStreakParticle.live() + " streaks still counted");
        check(!(boolean) field(SkyGuide.class, null, "active"), "the constellation stays");
    }

    @ClientTest(value = "the wind lasso loses nothing of what the creature carries", order = 23)
    public static void lasso(ClientTestContext ctx) {
        ctx.onServerDo(p -> {
            var d = EntityType.DONKEY.create(p.serverLevel());
            try {
                d.load(
                        TagParser.parseTag(
                                "{Tame:1b,ChestedHorse:1b,SaddleItem:{id:\"minecraft:saddle\",count:1},Items:[{Slot:1b,id:\"minecraft:diamond\",count:7}]}"));
            } catch (CommandSyntaxException e) {
                throw new AssertionError(e);
            }
            d.setPos(p.position());
            d.setOwnerUUID(p.getUUID());
            p.serverLevel().addFreshEntity(d);
            check(d.getInventory().hasAnyMatching(i -> i.is(Items.DIAMOND)), "the donkey carries nothing");
            d.setHealth(1);
            WindLassoItem.capture(p, d, new ItemStack(ModRegistry.WIND_LASSO.get()));
            check(d.isRemoved(), "the donkey was not captured");
        });
        for (Item i : List.of(Items.DIAMOND, Items.SADDLE, Items.CHEST))
            check(
                    ctx.onServer(p -> p.getInventory().contains(new ItemStack(i))
                            || !p.serverLevel()
                                    .getEntitiesOfClass(
                                            ItemEntity.class, p.getBoundingBox().inflate(10), e -> e.getItem()
                                                    .is(i))
                                    .isEmpty()),
                    i + " is lost");
    }

    /** A buried structure: the way in, down to it; and only above it for who asked so, even on the way. */
    private static void buried(ClientTestContext ctx) {
        ctx.onServerDo(p -> GuidingWindApi.searchAndGuide(
                p,
                new CompassTarget(CompassTarget.Kind.STRUCTURE, rl("minecraft:trial_chambers")),
                GuidingWindApi.Source.COMMAND));
        ctx.await(
                "chambers found",
                60,
                () -> !SearchScheduler.isSearching(ctx.mc().player.getUUID()));
        ctx.waitTicks(10);
        BlockPos at = WindGuide.target().pos();
        ctx.onServerDo(p -> p.teleportTo(p.serverLevel(), at.getX() + 90, 200, at.getZ(), 0, 0));
        ctx.await("a way in", 60, () -> entrance() != null);
        check(WindGuide.target().pos().getY() < 40, "not led down: " + WindGuide.target());
        try {
            ctx.onClient(() -> ClientConfig.LEAD_UNDERGROUND.set(false));
            ctx.await("led above it instead", 20, () -> entrance() == null);
            BlockPos above = WindGuide.target().pos();
            check(above.getY() > 50, "still led down: " + above);
            ctx.onServerDo(p -> p.teleportTo(p.serverLevel(), above.getX() + 0.5, above.getY(), above.getZ(), 0, 0));
            ctx.await("arrived on the ground", 20, () -> !WindGuide.active());
        } finally {
            ctx.onClient(() -> ClientConfig.LEAD_UNDERGROUND.set(true));
        }
        ctx.waitTicks(25); // the server is told
    }

    private static Object entrance() {
        Object journey = field(WindGuide.class, null, "journey");
        return field(journey.getClass(), journey, "entrance");
    }

    /** Experience points of a player below level 16. */
    private static int points(ServerPlayer p) {
        int l = p.experienceLevel;
        return l * l + 6 * l + Math.round(p.experienceProgress * p.getXpNeededForNextLevel());
    }

    @ClientTest(value = "a journey drains experience, only with the compass in hand", order = 19)
    public static void drain(ClientTestContext ctx) {
        int interval = ServerConfig.HOLD_DRAIN_INTERVAL.get();
        ctx.setGameMode(GameType.SURVIVAL);
        try {
            compass(ctx);
            ctx.onServerDo(p -> {
                ServerConfig.HOLD_DRAIN_INTERVAL.set(20);
                p.setExperienceLevels(5);
                p.setExperiencePoints(0);
            });
            journey(ctx);
            int before = ctx.onServer(RobustnessClientTests::points);
            ctx.waitTicks(100);
            int lost = before - ctx.onServer(RobustnessClientTests::points);
            check(lost >= 4 && lost <= 6, "5 points expected over 5 drains, lost " + lost);
            ctx.giveMainHand(() -> ItemStack.EMPTY);
            int put = ctx.onServer(RobustnessClientTests::points);
            ctx.waitTicks(60);
            check(ctx.onServer(RobustnessClientTests::points) == put, "drained without the compass in hand");
            compass(ctx);
            ctx.onServerDo(p -> {
                p.setExperienceLevels(0);
                p.setExperiencePoints(0);
            });
            ctx.await("no experience left: the journey ends", 10, () -> !WindGuide.active());
        } finally {
            ctx.onServerDo(p -> {
                ServerConfig.HOLD_DRAIN_INTERVAL.set(interval);
                GuidingWindApi.stop(p);
            });
            ctx.setGameMode(GameType.CREATIVE);
        }
    }

    @ClientTest(value = "searches: the last choice wins, the border holds, the sky is no obstacle", order = 24)
    public static void searches(ClientTestContext ctx) {
        var mc = ctx.mc();
        String name = "gwsearch" + System.currentTimeMillis();
        onceRead(ctx, () -> {
            mc.level.disconnect();
            mc.disconnect(new GenericMessageScreen(Component.literal("next")));
        });
        ctx.await("world left", 60, () -> mc.level == null && mc.getSingleplayerServer() == null);
        onceRead(ctx, () -> mc.createWorldOpenFlows()
                .createFreshLevel(
                        name,
                        new LevelSettings(
                                name,
                                GameType.CREATIVE,
                                false,
                                Difficulty.PEACEFUL,
                                true,
                                new GameRules(),
                                WorldDataConfiguration.DEFAULT),
                        new WorldOptions(12345L, true, false),
                        r -> r.registryOrThrow(Registries.WORLD_PRESET)
                                .getHolderOrThrow(WorldPresets.NORMAL)
                                .value()
                                .createWorldDimensions(),
                        mc.screen));
        ctx.await("joined", 170, () -> mc.player != null && mc.level != null && mc.screen == null);
        ctx.waitTicks(20);
        compass(ctx);
        // stopped: the compass rests
        var stopped = ctx.onServer(p -> {
            GuidingWindApi.searchAndGuide(p, VILLAGE, GuidingWindApi.Source.COMMAND);
            GuidingWindApi.stop(p);
            return p.getMainHandItem().get(ModRegistry.COMPASS_DATA.get());
        });
        check(
                stopped == null || stopped.state() != CompassData.State.SEARCHING,
                "a stopped search leaves the compass searching");
        // another goal chosen during a search
        ctx.onServerDo(p -> {
            GuidingWindApi.searchAndGuide(p, VILLAGE, GuidingWindApi.Source.COMMAND);
            GuidingWindApi.guideTo(
                    p,
                    GlobalPos.of(p.level().dimension(), new BlockPos(-3000, 64, 77)),
                    GuidingWindApi.Source.COMMAND,
                    null);
        });
        ctx.await("search over", 60, () -> !SearchScheduler.isSearching(mc.player.getUUID()));
        ctx.waitTicks(10);
        GlobalPos t = WindGuide.target();
        check(t != null && t.pos().getZ() == 77, "led to " + t + ", not to the last choice");
        // above the build height
        ctx.onServerDo(p -> {
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.teleportTo(p.serverLevel(), 0, 420, 0, 0, 0);
        });
        ctx.waitTicks(10);
        var high = search(ctx, new CompassTarget(CompassTarget.Kind.BIOME, rl("minecraft:plains")));
        check(high.state() == CompassData.State.FOUND, "no plains found from y 420: " + high);
        buried(ctx);
        // the world border
        ctx.onServerDo(p -> p.serverLevel().getWorldBorder().setSize(120));
        try {
            var d = search(ctx, VILLAGE);
            check(
                    ctx.onServer(p -> d.found().isEmpty()
                            || p.serverLevel()
                                    .getWorldBorder()
                                    .isWithinBounds(d.found().get().pos())),
                    "led outside the border: " + d);
        } finally {
            ctx.onServerDo(p -> p.serverLevel().getWorldBorder().setSize(5.9e7));
        }
    }

    /**
     * Leaves or makes a world once the resources are read. Leaving drops what the game still had to do, making one puts it off: in
     * both cases a reading under way never ends, and the game stays stuck. A guide or a wind deleted by a test before has them
     * read again a little later.
     */
    static void onceRead(ClientTestContext ctx, Runnable action) {
        ctx.await("the resources are read", 60, () -> {
            if (ctx.mc().getOverlay() != null) return false;
            action.run();
            return true;
        });
    }

    /** On firm ground in the open: the test before left the player high above a sea, where no creature leads. */
    public static void ground(ClientTestContext ctx) {
        ctx.onServerDo(p -> {
            for (BlockPos b : BlockPos.betweenClosed(-12, 200, -12, 40, 200, 12))
                p.serverLevel().setBlockAndUpdate(b, Blocks.STONE.defaultBlockState());
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(p.serverLevel(), 0.5, 201, 0.5, -90, 0);
        });
        ctx.await(
                "on the ground",
                20,
                () -> ctx.mc().player.onGround() && ctx.mc().player.getY() > 200);
    }

    /** What the guide and the wind hold, to understand a failure. */
    static String state(ClientTestContext ctx) {
        return ctx.onClient(() -> {
            var p = ctx.mc().player;
            StringBuilder out = new StringBuilder(" [player " + p.position() + ", holds " + p.getMainHandItem()
                    + ", screen " + ctx.mc().screen + ", chosen " + GuideDef.chosen());
            hold(MobGuide.class, null, out);
            hold(WindSource.class, null, out);
            hold(WindGuide.class, null, out);
            for (Object part : List.of(
                    field(WindGuide.class, null, "journey"),
                    field(MobGuide.class, null, "way"),
                    field(MobGuide.class, null, "progress"))) hold(part.getClass(), part, out);
            return out.append(']').toString();
        });
    }

    /** The values of an object, or those of a class (null). */
    private static void hold(Class<?> c, @Nullable Object from, StringBuilder out) {
        for (Field f : c.getDeclaredFields())
            if (Modifier.isStatic(f.getModifiers()) == (from == null) && !Modifier.isFinal(f.getModifiers()))
                try {
                    f.setAccessible(true);
                    String v = String.valueOf(f.get(from));
                    out.append(", ").append(f.getName()).append('=').append(v, 0, Math.min(60, v.length()));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
    }

    /** Breaks the drawing of foxes for good: after every test that needs one. */
    @ClientTest(value = "a creature that another mod fails to draw does not stop the game", order = 90)
    public static void renderer(ClientTestContext ctx) {
        var mc = ctx.mc();
        ground(ctx);
        compass(ctx);
        int[] tried = {0};
        EntityRenderer<?> failing = ctx.onClient(() -> {
            var d = mc.getEntityRenderDispatcher();
            return new FoxRenderer(new EntityRendererProvider.Context(
                    d,
                    mc.getItemRenderer(),
                    mc.getBlockRenderer(),
                    d.getItemInHandRenderer(),
                    mc.getResourceManager(),
                    mc.getEntityModels(),
                    mc.font)) {
                @Override
                public void render(Fox f, float a, float b, PoseStack p, MultiBufferSource m, int l) {
                    tried[0]++;
                    p.pushPose(); // left open, as a renderer that fails half way does
                    throw new IllegalStateException("a mod's renderer fails");
                }
            };
        });
        ctx.onClient(() -> {
            ClientConfig.GUIDE.set("minecraft:fox");
            ClientConfig.SPEC.save();
        });
        try {
            journey(ctx);
            try {
                ctx.await("the failing renderer is asked", 30, () -> {
                    drawFoxesWith(failing); // again: the game makes its own anew when it reloads the resources
                    return tried[0] > 0;
                });
            } catch (AssertionError e) {
                throw new AssertionError(e.getMessage() + state(ctx), e);
            }
            ctx.waitTicks(100);
            check(mc.level != null && mc.player != null, "the game stopped");
        } finally {
            ctx.onClient(() -> {
                ClientConfig.GUIDE.set("");
                ClientConfig.SPEC.save();
            });
            ctx.onServerDo(GuidingWindApi::stop);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void drawFoxesWith(EntityRenderer<?> renderer) {
        var dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        try {
            Field f = EntityRenderDispatcher.class.getDeclaredField("renderers");
            f.setAccessible(true);
            Map copy = new HashMap((Map) f.get(dispatcher));
            copy.put(EntityType.FOX, renderer);
            f.set(dispatcher, copy);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
