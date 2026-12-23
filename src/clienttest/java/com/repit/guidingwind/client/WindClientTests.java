package com.repit.guidingwind.client;

import static io.github.peterbax117.modtestharness.client.ClientTestContext.check;

import com.repit.guidingwind.client.screen.CompassScreen;
import com.repit.guidingwind.compat.livingwind.LivingWindLink;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.registry.ModRegistry;
import io.github.peterbax117.modtestharness.client.*;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.fml.ModList;
import org.lwjgl.opengl.GL20;

/** The wind, seen by a real client. */
@ClientTestHolder
public final class WindClientTests {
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

    private static double[] windy(ClientTestContext ctx) {
        return ctx.onClient(() -> {
            for (var t : BuiltInRegistries.PARTICLE_TYPE)
                if (BuiltInRegistries.PARTICLE_TYPE.getKey(t).getNamespace().equals("windy")
                        && t instanceof ParticleOptions o)
                    return WindySteer.heading(
                            o, ctx.mc().player.getX(), ctx.mc().player.getZ());
            throw new AssertionError("no Windy particle");
        });
    }

    @ClientTest(value = "right click with the compass opens the book", order = 1)
    public static void book(ClientTestContext ctx) {
        compass(ctx);
        ctx.look(0, -30);
        ctx.clickUse();
        ctx.awaitScreen(CompassScreen.class);
        ctx.waitTicks(40);
        ctx.screenshot("book");
    }

    @ClientTest(value = "Windy: toward the goal, but left alone when a creature guides alone", order = 2)
    public static void windyWithCreature(ClientTestContext ctx) {
        check(ModList.get().isLoaded("windy"), "Windy is not installed");
        if (LivingWindLink.present()) return; // Living Wind is the pilot then
        compass(ctx);
        journey(ctx);
        double[] h = windy(ctx);
        check(h != null && h[0] > 0.9, "Windy does not blow to the goal with a wind guide");
        try {
            ctx.onClient(() -> {
                ClientConfig.GUIDE.set("minecraft:fox");
                ClientConfig.GUIDE_WIND.set(false);
                ClientConfig.SPEC.save();
            });
            ctx.await("the fox leads", MobGuide::leads);
            check(windy(ctx) == null, "Windy still blows to the goal with a creature alone");
            ctx.waitTicks(80);
            ctx.screenshot("fox_alone");
            ctx.onClient(() -> {
                ClientConfig.GUIDE_WIND.set(true);
                ClientConfig.SPEC.save();
            });
            check(windy(ctx) != null, "Windy ignores 'Wind too'");
        } finally {
            ctx.onClient(() -> {
                ClientConfig.GUIDE.set("");
                ClientConfig.GUIDE_WIND.set(false);
                ClientConfig.SPEC.save();
            });
            ctx.onServerDo(GuidingWindApi::stop);
        }
    }

    /** Only with Interactive Foliage, Sway, Sodium and Sable (which brings Veil) in run/clienttest/mods. */
    @ClientTest(value = "Living Wind: plants still follow it when Veil recompiles the shaders", order = 98)
    public static void plantsBendWithVeil(ClientTestContext ctx) {
        if (!LivingWindLink.present()
                || !ModList.get().isLoaded("veil")
                || !ModList.get().isLoaded("mc2_interactivefoliage")) return;
        ctx.waitTicks(100); // Veil compiles in the background
        int[] seen = ctx.onClient(() -> {
            int plain = 0, wind = 0, veil = 0;
            for (int id = 1; id < 6000; id++) {
                if (!GL20.glIsProgram(id)) continue;
                int[] n = new int[1], shaders = new int[8];
                GL20.glGetAttachedShaders(id, n, shaders);
                for (int i = 0; i < n[0]; i++) {
                    String text = GL20.glGetShaderSource(shaders[i]);
                    if (!text.contains("WIND_LEAN")) continue;
                    if (text.contains("livingwind")) wind++;
                    else plain++;
                    if (!text.startsWith("#version 150")) veil++;
                }
            }
            return new int[] {plain, wind, veil};
        });
        check(
                seen[1] > 0 && seen[0] == 0,
                "foliage shaders without Living Wind's wind: " + seen[0] + ", with it: " + seen[1]);
        check(seen[2] > 0, "Veil could not compile the foliage shader");
    }

    @ClientTest(value = "Living Wind: natural again as soon as the world is left", order = 99)
    public static void livingWindNextWorld(ClientTestContext ctx) {
        if (System.getProperty("guidingwind.test.livingwind", "").isEmpty()) return;
        check(LivingWindLink.present(), "Living Wind is not installed");
        check(LivingWindLink.working(), "link broken: " + LivingWindLink.broken());
        compass(ctx);
        journey(ctx);
        ctx.await("Living Wind steered", 10, LivingWindLink::steering);
        ctx.waitTicks(80);
        ctx.screenshot("living_wind");
        float d = ctx.onClient(LivingWindLink::windHeading);
        check(Math.abs(d - 270) < 45, "it does not blow east, toward the goal: " + d);
        var mc = ctx.mc();
        ctx.onClient(() -> {
            mc.level.disconnect();
            mc.disconnect(new GenericMessageScreen(Component.literal("next world")));
        });
        ctx.await("world left", 30, () -> mc.level == null && mc.getSingleplayerServer() == null);
        check(!LivingWindLink.steering(), "still steered in the menu");
        // not ctx.onClient: a slow computer needs longer to make a world than that call waits
        mc.execute(() -> {
            var s = new LevelSettings(
                    "clienttest-b-" + System.currentTimeMillis(),
                    GameType.CREATIVE,
                    false,
                    Difficulty.PEACEFUL,
                    true,
                    new GameRules(),
                    WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows()
                    .createFreshLevel(
                            s.levelName(),
                            s,
                            new WorldOptions(0L, false, false),
                            r -> r.registryOrThrow(Registries.WORLD_PRESET)
                                    .getHolderOrThrow(WorldPresets.FLAT)
                                    .value()
                                    .createWorldDimensions(),
                            mc.screen);
        });
        ctx.await("next world joined", 120, () -> mc.player != null && mc.level != null && mc.screen == null);
        for (int i = 0; i < 20; i++) {
            check(!LivingWindLink.steering(), "still steered in the next world");
            ctx.waitTicks(2);
        }
    }
}
