package com.repit.guidingwind.command;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.guide.Guides;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.guide.Tiers;
import com.repit.guidingwind.guide.XpEconomy;
import com.repit.guidingwind.quest.JourneyFiles;
import com.repit.guidingwind.quest.Quests;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.target.CompassTarget;
import com.repit.guidingwind.value.AutoPricing;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.ResourceOrTagKeyArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * /guidingwind guide &lt;players&gt; structure|biome &lt;id or #tag&gt;
 * /guidingwind guide &lt;players&gt; pos &lt;x y z&gt;
 * /guidingwind journey &lt;players&gt; &lt;file id or JSON&gt;
 * /guidingwind unlock &lt;players&gt; &lt;chapter&gt; &lt;tier&gt;
 * /guidingwind stop &lt;players&gt;
 * /guidingwind follow [quest]: for every player, what a quest offered.
 * Usable from the command reward of any quest mod.
 */
public final class GuidingWindCommand {

    private static final DynamicCommandExceptionType INVALID = new DynamicCommandExceptionType(
            id -> Component.translatable("message.guidingwind.unknown", String.valueOf(id)));

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("guidingwind")
                .then(Commands.literal("follow") // what a quest offered in the chat: every player may accept
                        .executes(c -> Quests.follow(c.getSource().getPlayerOrException()) ? 1 : gone(c.getSource()))
                        .then(Commands.argument("quest", ResourceLocationArgument.id())
                                .executes(c -> Quests.follow(
                                                c.getSource().getPlayerOrException(),
                                                ResourceLocationArgument.getId(c, "quest"))
                                        ? 1
                                        : gone(c.getSource()))))
                .then(admin("journey")
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("journey", StringArgumentType.greedyString())
                                        .suggests((c, b) ->
                                                SharedSuggestionProvider.suggestResource(JourneyFiles.ids(), b))
                                        .executes(GuidingWindCommand::journey))))
                .then(admin("unlock")
                        .requires(s -> Tiers.enabled() && s.hasPermission(2))
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.argument("chapter", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                                Arrays.stream(Tiers.Chapter.values())
                                                        .map(Tiers.Chapter::key),
                                                b))
                                        .then(Commands.argument("tier", IntegerArgumentType.integer(1, Tiers.MAX))
                                                .executes(GuidingWindCommand::unlock)))))
                .then(admin("guide")
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.literal("structure")
                                        .then(Commands.argument(
                                                        "target",
                                                        ResourceOrTagKeyArgument.resourceOrTagKey(Registries.STRUCTURE))
                                                .executes(c -> guide(
                                                        c,
                                                        Registries.STRUCTURE,
                                                        CompassTarget.Kind.STRUCTURE,
                                                        CompassTarget.Kind.STRUCTURE_TAG))))
                                .then(Commands.literal("biome")
                                        .then(Commands.argument(
                                                        "target",
                                                        ResourceOrTagKeyArgument.resourceOrTagKey(Registries.BIOME))
                                                .executes(c -> guide(
                                                        c,
                                                        Registries.BIOME,
                                                        CompassTarget.Kind.BIOME,
                                                        CompassTarget.Kind.BIOME_TAG))))
                                .then(Commands.literal("pos")
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(GuidingWindCommand::guidePos)))))
                .then(admin("guides")
                        .then(Commands.literal("give")
                                .then(Commands.argument("players", EntityArgument.players())
                                        .then(Commands.argument("guide", ResourceLocationArgument.id())
                                                .executes(c -> guides(c, true)))))
                        .then(Commands.literal("take")
                                .then(Commands.argument("players", EntityArgument.players())
                                        .then(Commands.argument("guide", ResourceLocationArgument.id())
                                                .executes(c -> guides(c, false)))))
                        .then(Commands.literal("list")
                                .then(Commands.argument("players", EntityArgument.players())
                                        .executes(c -> {
                                            for (ServerPlayer p : EntityArgument.getPlayers(c, "players"))
                                                c.getSource()
                                                        .sendSystemMessage(Component.translatable(
                                                                "message.guidingwind.guides.list",
                                                                p.getDisplayName(),
                                                                String.join(", ", Guides.owned(p))));
                                            return 1;
                                        }))))
                .then(admin("prices")
                        .executes(c -> prices(c.getSource(), ""))
                        .then(Commands.argument("filter", StringArgumentType.greedyString())
                                .executes(c -> prices(c.getSource(), StringArgumentType.getString(c, "filter")))))
                .then(admin("stop")
                        .then(Commands.argument("players", EntityArgument.players())
                                .executes(c -> {
                                    Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
                                    players.forEach(GuidingWindApi::stop);
                                    return players.size();
                                }))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> admin(String name) {
        return Commands.literal(name).requires(s -> s.hasPermission(2));
    }

    private static int gone(CommandSourceStack src) {
        src.sendFailure(Component.translatable("message.guidingwind.quest.gone"));
        return 0;
    }

    /** Begins a journey written in a file (its id), or written here as JSON. */
    private static int journey(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        String raw = StringArgumentType.getString(c, "journey").trim();
        JsonObject j;
        try {
            if (raw.startsWith("{")) j = JsonParser.parseString(raw).getAsJsonObject();
            else {
                var id = ResourceLocation.tryParse(raw);
                j = id == null ? null : JourneyFiles.get(id);
            }
        } catch (RuntimeException e) {
            j = null;
        }
        if (j == null) {
            c.getSource().sendFailure(Component.translatable("message.guidingwind.quest.unknown_journey", raw));
            return 0;
        }
        int n = 0;
        for (ServerPlayer p : EntityArgument.getPlayers(c, "players")) {
            String why = Quests.start(p, j, raw.startsWith("{") ? "command" : raw);
            if (why == null) n++;
            else
                c.getSource()
                        .sendFailure(
                                Component.translatable("message.guidingwind.quest.cannot", p.getDisplayName(), why));
        }
        return n;
    }

    private static int unlock(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        String key = StringArgumentType.getString(c, "chapter");
        var chapter = Tiers.Chapter.byKey(key);
        if (chapter == null) {
            c.getSource().sendFailure(Component.translatable("message.guidingwind.unknown", key));
            return 0;
        }
        Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
        players.forEach(p -> Tiers.unlock(p, chapter, IntegerArgumentType.getInteger(c, "tier")));
        return players.size();
    }

    /** Gives or takes a guide. */
    private static int guides(CommandContext<CommandSourceStack> c, boolean give) throws CommandSyntaxException {
        String guide = ResourceLocationArgument.getId(c, "guide").toString();
        int n = 0;
        for (ServerPlayer p : EntityArgument.getPlayers(c, "players"))
            if (give ? GuidingWindApi.giveGuide(p, guide) : GuidingWindApi.takeGuide(p, guide)) n++;
        int done = n;
        c.getSource()
                .sendSuccess(
                        () -> Component.translatable(
                                give ? "message.guidingwind.guides.given" : "message.guidingwind.guides.taken",
                                guide,
                                done),
                        true);
        return n;
    }

    /** Lists hunting-board prices (structures, or "biomes"), with how they were computed. */
    private static int prices(CommandSourceStack src, String filter) {
        if (!AutoPricing.ready()) {
            src.sendSystemMessage(Component.literal("Auto-pricing still computing..."));
            return 0;
        }
        var level = src.getLevel();
        int shown = 0;
        if (filter.startsWith("biome")) {
            for (var t : TargetCatalog.get(level).all()) {
                if (t.kind() != CompassTarget.Kind.BIOME) continue;
                src.sendSystemMessage(Component.literal(t.id() + " : " + XpEconomy.cost(level, t) + " lvl"));
                shown++;
            }
            return shown;
        }
        var list = new ArrayList<>(AutoPricing.structures().entrySet());
        list.sort(Comparator.comparingDouble(e -> e.getValue().lootValue()));
        for (var e : list) {
            if (!e.getKey().toString().contains(filter)) continue;
            var i = e.getValue();
            int price = XpEconomy.structureCost(e.getKey());
            String line = String.format(
                    "%s : %d lvl (auto %d, loot %.0f, every ~%.0f m, %s, %d tables)",
                    e.getKey(),
                    price,
                    i.price(),
                    i.lootValue(),
                    i.meanDistance(),
                    i.source(),
                    i.tables().size());
            src.sendSystemMessage(Component.literal(line));
            GuidingWind.LOGGER.info("[prices] {}", line);
            shown++;
        }
        return shown;
    }

    private static <T> int guide(
            CommandContext<CommandSourceStack> c,
            ResourceKey<Registry<T>> registry,
            CompassTarget.Kind single,
            CompassTarget.Kind tag)
            throws CommandSyntaxException {
        var result = ResourceOrTagKeyArgument.getResourceOrTagKey(c, "target", registry, INVALID);
        CompassTarget target = result.unwrap()
                .map(
                        key -> new CompassTarget(single, key.location()),
                        tagKey -> new CompassTarget(tag, tagKey.location()));
        Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
        players.forEach(p -> GuidingWindApi.searchAndGuide(p, target, GuidingWindApi.Source.COMMAND));
        return players.size();
    }

    private static int guidePos(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var pos = BlockPosArgument.getBlockPos(c, "pos");
        Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
        players.forEach(p -> GuidingWindApi.guideTo(
                p, GlobalPos.of(p.level().dimension(), pos), GuidingWindApi.Source.COMMAND, null));
        return players.size();
    }

    private GuidingWindCommand() {}
}
