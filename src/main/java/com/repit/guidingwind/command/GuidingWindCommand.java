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
                                .executes(context -> Quests.follow(
                                                context.getSource().getPlayerOrException(),
                                                ResourceLocationArgument.getId(context, "quest"))
                                        ? 1
                                        : gone(context.getSource()))))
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
                                            for (ServerPlayer player : EntityArgument.getPlayers(c, "players"))
                                                c.getSource()
                                                        .sendSystemMessage(Component.translatable(
                                                                "message.guidingwind.guides.list",
                                                                player.getDisplayName(),
                                                                String.join(", ", Guides.owned(player))));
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
    private static int journey(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String raw = StringArgumentType.getString(context, "journey").trim();
        JsonObject json;
        try {
            if (raw.startsWith("{")) json = JsonParser.parseString(raw).getAsJsonObject();
            else {
                var id = ResourceLocation.tryParse(raw);
                json = id == null ? null : JourneyFiles.get(id);
            }
        } catch (RuntimeException e) {
            // not readable: the player is told below
            json = null;
        }
        if (json == null) {
            context.getSource().sendFailure(Component.translatable("message.guidingwind.quest.unknown_journey", raw));
            return 0;
        }
        int n = 0;
        for (ServerPlayer player : EntityArgument.getPlayers(context, "players")) {
            String why = Quests.start(player, json, raw.startsWith("{") ? "command" : raw);
            if (why == null) n++;
            else
                context.getSource()
                        .sendFailure(Component.translatable(
                                "message.guidingwind.quest.cannot", player.getDisplayName(), why));
        }
        return n;
    }

    private static int unlock(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        String key = StringArgumentType.getString(context, "chapter");
        var chapter = Tiers.Chapter.byKey(key);
        if (chapter == null) {
            context.getSource().sendFailure(Component.translatable("message.guidingwind.unknown", key));
            return 0;
        }
        Collection<ServerPlayer> players = EntityArgument.getPlayers(context, "players");
        players.forEach(p -> Tiers.unlock(p, chapter, IntegerArgumentType.getInteger(context, "tier")));
        return players.size();
    }

    /** Gives or takes a guide. */
    private static int guides(CommandContext<CommandSourceStack> context, boolean give) throws CommandSyntaxException {
        String guide = ResourceLocationArgument.getId(context, "guide").toString();
        int n = 0;
        for (ServerPlayer p : EntityArgument.getPlayers(context, "players"))
            if (give ? GuidingWindApi.giveGuide(p, guide) : GuidingWindApi.takeGuide(p, guide)) n++;
        int done = n;
        context.getSource()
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
            for (var target : TargetCatalog.get(level).all()) {
                if (target.kind() != CompassTarget.Kind.BIOME) continue;
                src.sendSystemMessage(Component.literal(target.id() + " : " + XpEconomy.cost(level, target) + " lvl"));
                shown++;
            }
            return shown;
        }
        var list = new ArrayList<>(AutoPricing.structures().entrySet());
        list.sort(Comparator.comparingDouble(e -> e.getValue().lootValue()));
        for (var entry : list) {
            if (!entry.getKey().toString().contains(filter)) continue;
            var info = entry.getValue();
            int price = XpEconomy.structureCost(entry.getKey());
            String line = String.format(
                    "%s : %d lvl (auto %d, loot %.0f, every ~%.0f m, %s, %d tables)",
                    entry.getKey(),
                    price,
                    info.price(),
                    info.lootValue(),
                    info.meanDistance(),
                    info.source(),
                    info.tables().size());
            src.sendSystemMessage(Component.literal(line));
            GuidingWind.LOGGER.info("[prices] {}", line);
            shown++;
        }
        return shown;
    }

    private static <T> int guide(
            CommandContext<CommandSourceStack> context,
            ResourceKey<Registry<T>> registry,
            CompassTarget.Kind single,
            CompassTarget.Kind tag)
            throws CommandSyntaxException {
        var result = ResourceOrTagKeyArgument.getResourceOrTagKey(context, "target", registry, INVALID);
        CompassTarget target = result.unwrap()
                .map(
                        key -> new CompassTarget(single, key.location()),
                        tagKey -> new CompassTarget(tag, tagKey.location()));
        Collection<ServerPlayer> players = EntityArgument.getPlayers(context, "players");
        players.forEach(p -> GuidingWindApi.searchAndGuide(p, target, GuidingWindApi.Source.COMMAND));
        return players.size();
    }

    private static int guidePos(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var pos = BlockPosArgument.getBlockPos(context, "pos");
        Collection<ServerPlayer> players = EntityArgument.getPlayers(context, "players");
        players.forEach(p -> GuidingWindApi.guideTo(
                p, GlobalPos.of(p.level().dimension(), pos), GuidingWindApi.Source.COMMAND, null));
        return players.size();
    }

    private GuidingWindCommand() {}
}
