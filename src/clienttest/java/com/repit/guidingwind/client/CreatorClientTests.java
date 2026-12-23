package com.repit.guidingwind.client;

import static io.github.peterbax117.modtestharness.client.ClientTestContext.check;

import com.google.gson.JsonParser;
import com.repit.guidingwind.client.wind.*;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.quest.Quests;
import com.repit.guidingwind.registry.ModRegistry;
import io.github.peterbax117.modtestharness.client.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** The example pack of the wiki ("For creators"), installed as a player would. */
@ClientTestHolder
public final class CreatorClientTests {
    private static final String PACK = "file/wiki_example";

    private static Path example() {
        for (Path d = Path.of("").toAbsolutePath(); d != null; d = d.getParent())
            if (Files.isDirectory(d.resolve("docs/examples/pack"))) return d.resolve("docs/examples/pack");
        throw new AssertionError("docs/examples/pack not found");
    }

    private static void delete(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (var all = Files.walk(dir)) {
            for (Path p : all.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    private static void select(ClientTestContext ctx, boolean on) {
        var done = ctx.onClient(() -> {
            var repo = ctx.mc().getResourcePackRepository();
            repo.reload();
            List<String> ids = new ArrayList<>(repo.getSelectedIds());
            ids.remove(PACK);
            if (on) ids.add(PACK);
            repo.setSelected(ids);
            check(!on || repo.getSelectedIds().contains(PACK), "the game does not see the pack");
            return ctx.mc().reloadResourcePacks();
        });
        ctx.await("resources loaded", 60, done::isDone);
        ctx.await("loading screen gone", 20, () -> ctx.mc().getOverlay() == null);
        ctx.waitTicks(5);
    }

    private static void begin(ClientTestContext ctx, String look) {
        String why = ctx.onServer(p -> Quests.start(
                p,
                JsonParser.parseString("{\"target\":[600,-60,0]," + look + "}").getAsJsonObject(),
                "test"));
        check(why == null, "did not begin: " + why);
        ctx.await("journey started", WindGuide::active);
    }

    private static void end(ClientTestContext ctx) {
        ctx.onServerDo(GuidingWindApi::stop);
        ctx.await("journey over", 10, () -> !WindGuide.active());
    }

    @ClientTest(value = "the example pack of the wiki works as it says", order = 25)
    public static void pack(ClientTestContext ctx) throws IOException {
        Path from = example(), to = ctx.mc().getResourcePackDirectory().resolve("wiki_example");
        delete(to);
        try (var all = Files.walk(from)) {
            for (Path p : all.toList()) {
                Path t = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(t);
                else Files.copy(p, t);
            }
        }
        try {
            select(ctx, true);
            ctx.giveMainHand(() -> {
                ItemStack s = new ItemStack(ModRegistry.GUIDING_COMPASS.get());
                s.set(ModRegistry.BOOK.get(), 1);
                return s;
            });
            ctx.onClient(() -> {
                for (String id : List.of("mypack:sakura", "mypack:old_fox", "mypack:spirit"))
                    check(WindPacks.all().containsKey(ResourceLocation.parse(id)), id + " is not loaded");
                check(
                        WindPacks.customs().contains("custom_mypack_sakura")
                                && WindPacks.name("custom_mypack_sakura")
                                        .getString()
                                        .equals("Sakura"),
                        "the new wind is not in the player's list: " + WindPacks.customs());
                check(WindPacks.of("own").tint() == 0xFFE9A8, "the mod's wind keeps its colour");
                check(
                        "minecraft:hay_block".equals(WindObjects.usable(WindPacks.of("tumbleweed"))),
                        "what tumbles did not change");
                var fox = GuideDef.of("mypack:old_fox");
                check(
                        fox != null && fox.size() == 1.4 && fox.holds().equals("minecraft:lantern"),
                        "the guide of the pack: " + fox);
                check(
                        GuideAccess.fits("mypack:old_fox", "cave") && !GuideAccess.fits("mypack:old_fox", "water"),
                        "its places");
                check(
                        "model:mypack:guidingwind/spirit"
                                .equals(GuideDef.of("mypack:spirit").usable()),
                        "the model is not used: " + GuideDef.of("mypack:spirit").usable());
            });
            RobustnessClientTests.ground(ctx);
            begin(ctx, "\"wind\":\"mypack:sakura\"");
            ctx.look(-90, 5);
            ctx.waitTicks(60);
            ctx.onClient(() -> check(
                    "custom_quest".equals(WindGuide.styleNow(ctx.mc().level)),
                    "a quest does not find the wind: " + WindGuide.styleNow(ctx.mc().level)));
            ctx.screenshot("creators_wind");
            end(ctx);
            for (String g : List.of("old_fox", "spirit")) {
                begin(ctx, "\"guide\":\"mypack:" + g + "\"");
                ctx.await(g + " leads", 20, MobGuide::leads);
                ctx.look(-90, 15);
                ctx.waitTicks(50);
                ctx.screenshot("creators_" + g);
                end(ctx);
            }
        } finally {
            if (WindGuide.active()) end(ctx);
            select(ctx, false);
            delete(to);
        }
    }
}
