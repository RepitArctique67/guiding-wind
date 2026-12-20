package com.repit.guidingwind.command;

import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.target.CompassTarget;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceOrTagKeyArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;

/**
 * /guidingwind guide &lt;players&gt; structure|biome &lt;id or #tag&gt;
 * /guidingwind guide &lt;players&gt; pos &lt;x y z&gt;
 * /guidingwind stop &lt;players&gt;
 * Usable from QuestLog's "questlog:command" reward with no code dependency.
 */
public final class GuidingWindCommand {

    private static final DynamicCommandExceptionType INVALID =
            new DynamicCommandExceptionType(id -> Component.translatable("message.guidingwind.unknown", String.valueOf(id)));

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("guidingwind")
                .requires(s -> s.hasPermission(2))
                .then(Commands.literal("guide")
                        .then(Commands.argument("players", EntityArgument.players())
                                .then(Commands.literal("structure")
                                        .then(Commands.argument("target", ResourceOrTagKeyArgument.resourceOrTagKey(Registries.STRUCTURE))
                                                .executes(c -> guide(c, Registries.STRUCTURE, CompassTarget.Kind.STRUCTURE, CompassTarget.Kind.STRUCTURE_TAG))))
                                .then(Commands.literal("biome")
                                        .then(Commands.argument("target", ResourceOrTagKeyArgument.resourceOrTagKey(Registries.BIOME))
                                                .executes(c -> guide(c, Registries.BIOME, CompassTarget.Kind.BIOME, CompassTarget.Kind.BIOME_TAG))))
                                .then(Commands.literal("pos")
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(GuidingWindCommand::guidePos)))))
                .then(Commands.literal("guides")
                        .then(Commands.literal("give").then(Commands.argument("players", EntityArgument.players()).then(Commands.argument("guide", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                .executes(c -> guides(c, true)))))
                        .then(Commands.literal("take").then(Commands.argument("players", EntityArgument.players()).then(Commands.argument("guide", net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                .executes(c -> guides(c, false)))))
                        .then(Commands.literal("list").then(Commands.argument("players", EntityArgument.players()).executes(c -> {
                            for (ServerPlayer p : EntityArgument.getPlayers(c, "players"))
                                c.getSource().sendSystemMessage(Component.translatable("message.guidingwind.guides.list", p.getDisplayName(), String.join(", ", com.repit.guidingwind.guide.Guides.owned(p))));
                            return 1;
                        }))))
                .then(Commands.literal("prices")
                        .executes(c -> prices(c.getSource(), ""))
                        .then(Commands.argument("filter", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                                .executes(c -> prices(c.getSource(), com.mojang.brigadier.arguments.StringArgumentType.getString(c, "filter")))))
                .then(Commands.literal("stop")
                        .then(Commands.argument("players", EntityArgument.players())
                                .executes(c -> {
                                    Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
                                    players.forEach(GuidingWindApi::stop);
                                    return players.size();
                                }))));
    }

    /** Gives or takes a guide. */
    private static int guides(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, boolean give) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        String guide = net.minecraft.commands.arguments.ResourceLocationArgument.getId(c, "guide").toString();
        int n = 0;
        for (ServerPlayer p : EntityArgument.getPlayers(c, "players")) if (give ? GuidingWindApi.giveGuide(p, guide) : GuidingWindApi.takeGuide(p, guide)) n++;
        int done = n;
        c.getSource().sendSuccess(() -> Component.translatable(give ? "message.guidingwind.guides.given" : "message.guidingwind.guides.taken", guide, done), true);
        return n;
    }

    /** Lists hunting-board prices (structures, or "biomes"), with how they were computed. */
    private static int prices(CommandSourceStack src, String filter) {
        if (!com.repit.guidingwind.value.AutoPricing.ready()) {
            src.sendSystemMessage(Component.literal("Auto-pricing still computing..."));
            return 0;
        }
        var level = src.getLevel();
        int shown = 0;
        if (filter.startsWith("biome")) {
            for (var t : com.repit.guidingwind.search.TargetCatalog.get(level).all()) {
                if (t.kind() != CompassTarget.Kind.BIOME) continue;
                src.sendSystemMessage(Component.literal(t.id() + " : " + com.repit.guidingwind.guide.XpEconomy.cost(level, t) + " lvl"));
                shown++;
            }
            return shown;
        }
        var list = new java.util.ArrayList<>(com.repit.guidingwind.value.AutoPricing.structures().entrySet());
        list.sort(java.util.Comparator.comparingDouble(e -> e.getValue().lootValue()));
        for (var e : list) {
            if (!e.getKey().toString().contains(filter)) continue;
            var i = e.getValue();
            int price = com.repit.guidingwind.guide.XpEconomy.structureCost(e.getKey());
            String line = String.format("%s : %d lvl (auto %d, loot %.0f, every ~%.0f m, %s, %d tables)",
                    e.getKey(), price, i.price(), i.lootValue(), i.meanDistance(), i.source(), i.tables().size());
            src.sendSystemMessage(Component.literal(line));
            com.repit.guidingwind.GuidingWind.LOGGER.info("[prices] {}", line);
            shown++;
        }
        return shown;
    }

    private static <T> int guide(CommandContext<CommandSourceStack> c, ResourceKey<Registry<T>> registry,
                                 CompassTarget.Kind single, CompassTarget.Kind tag) throws CommandSyntaxException {
        var result = ResourceOrTagKeyArgument.getResourceOrTagKey(c, "target", registry, INVALID);
        CompassTarget target = result.unwrap().map(
                key -> new CompassTarget(single, key.location()),
                tagKey -> new CompassTarget(tag, tagKey.location()));
        Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
        players.forEach(p -> GuidingWindApi.searchAndGuide(p, target, GuidingWindApi.Source.COMMAND));
        return players.size();
    }

    private static int guidePos(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        var pos = BlockPosArgument.getBlockPos(c, "pos");
        Collection<ServerPlayer> players = EntityArgument.getPlayers(c, "players");
        players.forEach(p -> GuidingWindApi.guideTo(p, GlobalPos.of(p.level().dimension(), pos), GuidingWindApi.Source.COMMAND, null));
        return players.size();
    }

    private GuidingWindCommand() {}
}
