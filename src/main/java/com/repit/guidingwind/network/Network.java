package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.ClientHooks;
import com.repit.guidingwind.client.GuideAccess;
import com.repit.guidingwind.client.SoulGhosts;
import com.repit.guidingwind.client.screen.PreviewView;
import com.repit.guidingwind.client.wind.WindRules;
import com.repit.guidingwind.compat.aeronautics.AeronauticsCompat;
import com.repit.guidingwind.compat.surveyor.SurveyorCompat;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.guide.Astronomy;
import com.repit.guidingwind.guide.Divination;
import com.repit.guidingwind.guide.Guides;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.guide.GustCost;
import com.repit.guidingwind.guide.StructureVisits;
import com.repit.guidingwind.guide.Tiers;
import com.repit.guidingwind.guide.XpEconomy;
import com.repit.guidingwind.item.BookmarkItem;
import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.item.GuidingCompassItem;
import com.repit.guidingwind.mission.Missions;
import com.repit.guidingwind.quest.Quests;
import com.repit.guidingwind.search.CaveExitPlanner;
import com.repit.guidingwind.search.Dimensions;
import com.repit.guidingwind.search.SearchScheduler;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.value.StructurePreview;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Registers every packet and says what happens when it arrives. A packet from a client is a request:
 * check it again here (bookmark, price, dimension, server rules) before acting.
 */
public final class Network {
    private static final Map<UUID, Long> EXIT_REQUESTS = new ConcurrentHashMap<>();

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToClient(
                WindRulesPayload.TYPE,
                WindRulesPayload.STREAM_CODEC,
                (p, ctx) -> WindRules.apply(p.shared(), p.blacklist(), p.maxDensity()));
        r.playBidirectional(WindSharePayload.TYPE, WindSharePayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) { // a guided player shares their wind: relay it nearby
                if (!ServerConfig.WINDS_SHARED.get()
                        || ServerConfig.WIND_BLACKLIST.get().contains(p.style())) return;
                var out = new WindSharePayload(sp.getUUID(), p.style(), p.x(), p.y(), p.z());
                for (var other : sp.serverLevel().players())
                    if (other != sp && other.distanceToSqr(sp) < 64 * 64) PacketDistributor.sendToPlayer(other, out);
            } else {
                WindRules.remote(p.player(), p.style(), new Vec3(p.x(), p.y(), p.z()));
            }
        });
        r.playToServer(
                QuestChoicePayload.TYPE,
                QuestChoicePayload.STREAM_CODEC,
                (p, ctx) -> Quests.choose(ctx.player().getUUID(), new Quests.Choice(p.most(), p.takeover())));
        r.playToClient(
                OpenCompassPayload.TYPE, OpenCompassPayload.STREAM_CODEC, (p, ctx) -> ClientHooks.openCompass(p));
        r.playToClient(GuidePayload.TYPE, GuidePayload.STREAM_CODEC, (p, ctx) -> ClientHooks.onGuide(p));
        r.playToClient(
                ExitRoutePayload.TYPE, ExitRoutePayload.STREAM_CODEC, (p, ctx) -> ClientHooks.onExitRoute(p.route()));
        r.playToClient(
                SoulTrailsPayload.TYPE,
                SoulTrailsPayload.STREAM_CODEC,
                (p, ctx) -> SoulGhosts.set(p.lantern(), p.passages()));
        r.playToServer(BoardRequestPayload.TYPE, BoardRequestPayload.STREAM_CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (!(player.getMainHandItem().getItem() instanceof GuidingCompassItem)
                    && !(player.getOffhandItem().getItem() instanceof GuidingCompassItem)) return;
            if (!netherAllowed(player)) return;
            ServerLevel level = player.serverLevel();
            PacketDistributor.sendToPlayer(player, OpenCompassPayload.create(player, level, TargetCatalog.get(level)));
        });
        r.playToClient(
                GuideAccessPayload.TYPE,
                GuideAccessPayload.STREAM_CODEC,
                (p, ctx) -> GuideAccess.set(p.posters(), p.free(), p.locked(), p.tweaks()));
        r.playToServer(GuideEditPayload.TYPE, GuideEditPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) Guides.act(player, p.action(), p.key(), p.data());
        });
        r.playToClient(
                DimensionPlacesPayload.TYPE, DimensionPlacesPayload.STREAM_CODEC, (p, ctx) -> ClientHooks.onPlaces(p));
        r.playToServer(DimensionRequestPayload.TYPE, DimensionRequestPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) Dimensions.send(player, p.dimension());
        });
        r.playToServer(
                RevealPreviewPayload.TYPE,
                RevealPreviewPayload.STREAM_CODEC,
                (p, ctx) -> { // pay to see a structure not visited yet
                    if (!(ctx.player() instanceof ServerPlayer player)) return;
                    boolean paid = StructureVisits.buyReveal(
                            player, p.structure()); // answered either way: the book never waits
                    StructurePreview.request(player.server, p.structure(), player.getUUID(), v -> {
                        if (!player.hasDisconnected())
                            PacketDistributor.sendToPlayer(
                                    player,
                                    new StructurePreviewPayload(p.structure(), v, !paid, StructureVisits.revealCost()));
                    });
                });
        r.playToServer(UnlockTierPayload.TYPE, UnlockTierPayload.STREAM_CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            var chapters = Tiers.Chapter.values();
            if (p.chapter() < 0 || p.chapter() >= chapters.length) return;
            if (Tiers.buyNext(player, chapters[p.chapter()])) { // refresh the open grimoire
                ServerLevel level = player.serverLevel();
                PacketDistributor.sendToPlayer(
                        player, OpenCompassPayload.create(player, level, TargetCatalog.get(level)));
            }
        });
        r.playToServer(ExitRequestPayload.TYPE, ExitRequestPayload.STREAM_CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (!CompassFeature.CAVES.allowedFor(player)) return;
            long now = player.serverLevel().getGameTime(); // rate limit: one seed prediction per player every 2 s
            if (!exitAllowed(player.getUUID(), now)) return;
            ServerLevel level = player.serverLevel();
            BlockPos from = player.blockPosition();
            // Seed prediction on the background search thread, answer on the server thread.
            SearchScheduler.executor().execute(() -> {
                var route = CaveExitPlanner.plan(level, from);
                level.getServer().execute(() -> PacketDistributor.sendToPlayer(player, new ExitRoutePayload(route)));
            });
        });
        r.playToServer(GustPayload.TYPE, GustPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) GustCost.request(player);
        });
        r.playToServer(ConstellationFoundPayload.TYPE, ConstellationFoundPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) Astronomy.constellation(player, p.name());
        });
        r.playToServer(EchoObservedPayload.TYPE, EchoObservedPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) Astronomy.observed(player);
        });
        r.playToServer(InsertBookmarkPayload.TYPE, InsertBookmarkPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player
                    && BookmarkItem.insertFromBook(player, p.chapter())) // the book opens again with it
            PacketDistributor.sendToPlayer(
                        player,
                        OpenCompassPayload.create(
                                player, player.serverLevel(), TargetCatalog.get(player.serverLevel())));
        });
        r.playToServer(StopGuidePayload.TYPE, StopGuidePayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) GuidingWindApi.stop(player);
        });
        r.playToServer(UseEchoPayload.TYPE, UseEchoPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) Astronomy.use(player, p.name());
        });
        r.playToServer(AtlasRoutePayload.TYPE, AtlasRoutePayload.STREAM_CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player) || !netherAllowed(player)) return;
            boolean craft = p.mark().startsWith(AeronauticsCompat.AIRCRAFT_MARK + "/");
            if (!bookmarked(player, craft ? CompassFeature.AIRCRAFT : CompassFeature.ATLAS)) return;
            if (craft) { // to a remembered aircraft
                AeronauticsCompat.guideToAircraft(player, p.mark());
                return;
            }
            for (var m : SurveyorCompat.marks(player)) {
                if (!m.id().equals(p.mark())) continue;
                player.displayClientMessage(Component.translatable("message.guidingwind.atlas_route", m.name()), true);
                GuidingWindApi.guideTo(
                        player, GlobalPos.of(player.level().dimension(), m.pos()), GuidingWindApi.Source.COMPASS, null);
                return;
            }
        });
        r.playBidirectional(StructurePreviewPayload.TYPE, StructurePreviewPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) { // request from a client: answer with the voxels
                if (p.structure()
                        .startsWith(AeronauticsCompat.AIRCRAFT_MARK)) { // it changes as it is built: never kept
                    PacketDistributor.sendToPlayer(
                            player,
                            new StructurePreviewPayload(
                                    p.structure(), AeronauticsCompat.plan(player, p.structure()), false, 0));
                    return;
                }
                StructurePreview.request(
                        player.server,
                        p.structure(),
                        player.getUUID(),
                        v -> { // built off the server thread
                            if (!player.hasDisconnected())
                                PacketDistributor.sendToPlayer(
                                        player,
                                        new StructurePreviewPayload(
                                                p.structure(),
                                                v,
                                                StructureVisits.locked(player, p.structure()),
                                                StructureVisits.revealCost()));
                        });
            } else {
                PreviewView.onPreview(p.structure(), p.voxels(), p.locked(), p.revealCost());
            }
        });
        r.playBidirectional(GroupMembersPayload.TYPE, GroupMembersPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player)
                PacketDistributor.sendToPlayer(
                        player,
                        new GroupMembersPayload(p.group(), TargetCatalog.members(player.serverLevel(), p.group())));
            else PreviewView.onMembers(p.group(), p.members());
        });
        r.playToServer(DivinePayload.TYPE, DivinePayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player && bookmarked(player, CompassFeature.DIVINATION))
                Divination.divine(player, p.target());
        });
        r.playToServer(SelectMissionRoutePayload.TYPE, SelectMissionRoutePayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) Missions.select(player, p.mission(), p.route());
        });
        r.playToServer(SelectTargetPayload.TYPE, SelectTargetPayload.STREAM_CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            // Never trust the client: the target must exist in the player's current dimension.
            if (!TargetCatalog.get((ServerLevel) player.level()).contains(p.target())) {
                GuidingWind.LOGGER.warn(
                        "Rejected unknown target {} from {}",
                        p.target(),
                        player.getGameProfile().getName());
                return;
            }
            if (!netherAllowed(player) || p.target().kind().isTag() && !bookmarked(player, CompassFeature.GROUPS))
                return;
            // Tiers: the target's tier in its chapter must be open for this player.
            int tier = Tiers.targetTier((ServerLevel) player.level(), p.target());
            if (tier > Tiers.unlocked(player, Tiers.Chapter.of(p.target()))) {
                player.displayClientMessage(Component.translatable("message.guidingwind.tier_locked", tier), true);
                return;
            }
            // Hunting board: pay the price in levels now, refund if nothing is found.
            int cost = XpEconomy.cost((ServerLevel) player.level(), p.target());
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
            GuidingWindApi.searchAndGuide(player, p.target(), GuidingWindApi.Source.COMPASS, null, refund);
        });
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
    private static boolean bookmarked(ServerPlayer player, CompassFeature f) {
        if (f.allowedFor(player)) return true;
        player.displayClientMessage(
                Component.translatable("message.guidingwind.need_bookmark", BookmarkItem.name(f)), true);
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

    private Network() {}
}
