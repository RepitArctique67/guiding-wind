package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.compat.aeronautics.AeronauticsCompat;
import com.repit.guidingwind.compat.surveyor.SurveyorCompat;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.guide.Divination;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.guide.StructureVisits;
import com.repit.guidingwind.guide.Tiers;
import com.repit.guidingwind.guide.XpEconomy;
import com.repit.guidingwind.item.BookmarkItem;
import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.item.GuidingCompassItem;
import com.repit.guidingwind.search.CaveExitPlanner;
import com.repit.guidingwind.search.SearchScheduler;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.value.PreviewQueue;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * What the server does when a client asks for something. Never trust the client: check everything again here
 * (bookmark, price, dimension, server rules) before acting.
 */
public final class ServerRequests {
    private static final Map<UUID, Long> EXIT_REQUESTS = new ConcurrentHashMap<>();

    /** A guided player shares their wind: relay it nearby. */
    static void shareWind(WindSharePayload p, ServerPlayer player) {
        if (!ServerConfig.WINDS_SHARED.get()
                || ServerConfig.WIND_BLACKLIST.get().contains(p.style())) return;
        var out = new WindSharePayload(player.getUUID(), p.style(), p.x(), p.y(), p.z());
        for (var other : player.serverLevel().players())
            if (other != player && other.distanceToSqr(player) < 64 * 64) PacketDistributor.sendToPlayer(other, out);
    }

    /** The book opens again, up to date. */
    static void board(BoardRequestPayload p, ServerPlayer player) {
        if (!(player.getMainHandItem().getItem() instanceof GuidingCompassItem)
                && !(player.getOffhandItem().getItem() instanceof GuidingCompassItem)) return;
        if (!netherAllowed(player)) return;
        ServerLevel level = player.serverLevel();
        PacketDistributor.sendToPlayer(player, OpenCompassPayload.create(player, level, TargetCatalog.get(level)));
    }

    /** Pay to see a structure not visited yet. */
    static void reveal(RevealPreviewPayload p, ServerPlayer player) {
        boolean paid = StructureVisits.buyReveal(player, p.structure()); // answered either way: the book never waits
        PreviewQueue.request(player.server, p.structure(), player.getUUID(), v -> {
            if (!player.hasDisconnected())
                PacketDistributor.sendToPlayer(
                        player, new StructurePreviewPayload(p.structure(), v, !paid, StructureVisits.revealCost()));
        });
    }

    /** Buy the next tier of a chapter, then refresh the open book. */
    static void unlockTier(UnlockTierPayload p, ServerPlayer player) {
        var chapters = Tiers.Chapter.values();
        if (p.chapter() < 0 || p.chapter() >= chapters.length) return;
        if (Tiers.buyNext(player, chapters[p.chapter()])) { // refresh the open grimoire
            ServerLevel level = player.serverLevel();
            PacketDistributor.sendToPlayer(player, OpenCompassPayload.create(player, level, TargetCatalog.get(level)));
        }
    }

    /** The way out of a cave. */
    static void exitRoute(ExitRequestPayload p, ServerPlayer player) {
        if (!CompassFeature.CAVES.allowedFor(player)) return;
        long now = player.serverLevel().getGameTime(); // rate limit: one plan per player every 2 s
        if (!exitAllowed(player.getUUID(), now)) return;
        ServerLevel level = player.serverLevel();
        BlockPos from = player.blockPosition();
        // Planned on the background search thread, answer on the server thread.
        var chunks = CaveExitPlanner.loaded(level, from);
        SearchScheduler.executor().execute(() -> {
            var route = CaveExitPlanner.plan(level, from, chunks);
            level.getServer().execute(() -> PacketDistributor.sendToPlayer(player, new ExitRoutePayload(route)));
        });
    }

    /** A bookmark put in from the book, which opens again with it. */
    static void insertBookmark(InsertBookmarkPayload p, ServerPlayer player) {
        if (!BookmarkItem.insertFromBook(player, p.chapter())) return;
        PacketDistributor.sendToPlayer(
                player,
                OpenCompassPayload.create(player, player.serverLevel(), TargetCatalog.get(player.serverLevel())));
    }

    /** The way to a landmark of the map, or to a remembered aircraft. */
    static void atlasRoute(AtlasRoutePayload payload, ServerPlayer player) {
        if (!netherAllowed(player)) return;
        boolean craft = payload.mark().startsWith(AeronauticsCompat.AIRCRAFT_MARK + "/");
        if (!bookmarked(player, craft ? CompassFeature.AIRCRAFT : CompassFeature.ATLAS)) return;
        if (craft) { // to a remembered aircraft
            AeronauticsCompat.guideToAircraft(player, payload.mark());
            return;
        }
        for (var m : SurveyorCompat.marks(player)) {
            if (!m.id().equals(payload.mark())) continue;
            player.displayClientMessage(Component.translatable("message.guidingwind.atlas_route", m.name()), true);
            GuidingWindApi.guideTo(
                    player, GlobalPos.of(player.level().dimension(), m.pos()), GuidingWindApi.Source.COMPASS, null);
            return;
        }
    }

    /** The voxels of a structure, built off the server thread. */
    static void preview(StructurePreviewPayload payload, ServerPlayer player) {
        if (payload.structure().startsWith(AeronauticsCompat.AIRCRAFT_MARK)) { // it changes as it is built: never kept
            PacketDistributor.sendToPlayer(
                    player,
                    new StructurePreviewPayload(
                            payload.structure(), AeronauticsCompat.plan(player, payload.structure()), false, 0));
            return;
        }
        // built off the server thread
        PreviewQueue.request(player.server, payload.structure(), player.getUUID(), v -> {
            if (!player.hasDisconnected())
                PacketDistributor.sendToPlayer(
                        player,
                        new StructurePreviewPayload(
                                payload.structure(),
                                v,
                                StructureVisits.locked(player, payload.structure()),
                                StructureVisits.revealCost()));
        });
    }

    /** Divination: a player to sense. */
    static void divine(DivinePayload p, ServerPlayer player) {
        if (bookmarked(player, CompassFeature.DIVINATION)) Divination.divine(player, p.target());
    }

    /** What a group holds. */
    static void members(GroupMembersPayload p, ServerPlayer player) {
        PacketDistributor.sendToPlayer(
                player, new GroupMembersPayload(p.group(), TargetCatalog.members(player.serverLevel(), p.group())));
    }

    /** A target chosen in the book: checked, paid for, then searched. */
    static void selectTarget(SelectTargetPayload payload, ServerPlayer player) {
        // Never trust the client: the target must exist in the player's current dimension.
        if (!TargetCatalog.get((ServerLevel) player.level()).contains(payload.target())) {
            GuidingWind.LOGGER.warn(
                    "Rejected unknown target {} from {}",
                    payload.target(),
                    player.getGameProfile().getName());
            return;
        }
        if (!netherAllowed(player) || payload.target().kind().isTag() && !bookmarked(player, CompassFeature.GROUPS))
            return;
        // Tiers: the target's tier in its chapter must be open for this player.
        int tier = Tiers.targetTier((ServerLevel) player.level(), payload.target());
        if (tier > Tiers.unlocked(player, Tiers.Chapter.of(payload.target()))) {
            player.displayClientMessage(Component.translatable("message.guidingwind.tier_locked", tier), true);
            return;
        }
        // Hunting board: pay the price in levels now, refund if nothing is found.
        int cost = XpEconomy.cost((ServerLevel) player.level(), payload.target());
        boolean free = player.getAbilities().instabuild || cost <= 0;
        if (!free && player.experienceLevel < cost) {
            player.displayClientMessage(Component.translatable("message.guidingwind.no_levels", cost), true);
            return;
        }
        Runnable refund = null;
        if (!free) {
            player.giveExperienceLevels(-cost);
            if (ServerConfig.REFUND_IF_NOT_FOUND.get())
                refund = () -> GuidingWindApi.giveBack(player, back -> back.giveExperienceLevels(cost));
        }
        GuidingWindApi.searchAndGuide(player, payload.target(), GuidingWindApi.Source.COMPASS, null, refund);
    }

    /** One cave exit request every 2 s; one refused does not delay the next, and an older clock (another world) does not count. */
    public static boolean exitAllowed(UUID player, long now) {
        Long last = EXIT_REQUESTS.get(player);
        if (last != null && now >= last && now - last < 40) return false;
        EXIT_REQUESTS.put(player, now);
        return true;
    }

    public static void forget(UUID player) {
        EXIT_REQUESTS.remove(player);
    }

    /** The book in hand has this chapter (never trust the client); says what is missing otherwise. */
    private static boolean bookmarked(ServerPlayer player, CompassFeature feature) {
        if (feature.allowedFor(player)) return true;
        player.displayClientMessage(
                Component.translatable("message.guidingwind.need_bookmark", BookmarkItem.name(feature)), true);
        return false;
    }

    /** The Nether (and any roofed or hot dimension) needs the Nether feature: Nether Guide in hand, unless configured otherwise. */
    public static boolean netherAllowed(ServerPlayer player) {
        if (!CompassFeature.netherLike(player.level())) return true;
        if (CompassFeature.NETHER.allowedFor(player)) return true;
        player.displayClientMessage(
                Component.translatable(
                        CompassFeature.NETHER.enabled()
                                ? "message.guidingwind.need_nether_guide"
                                : "message.guidingwind.no_nether_guidance"),
                true);
        return false;
    }

    private ServerRequests() {}
}
