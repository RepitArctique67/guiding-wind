package com.repit.guidingwind.network;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.search.TargetCatalog;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class Network {
    private static final java.util.Map<java.util.UUID, Long> EXIT_REQUESTS = new java.util.concurrent.ConcurrentHashMap<>();

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar r = event.registrar("1");
        r.playToClient(WindRulesPayload.TYPE, WindRulesPayload.STREAM_CODEC, (p, ctx) -> com.repit.guidingwind.client.wind.WindRules.apply(p.shared(), p.blacklist(), p.maxDensity()));
        r.playBidirectional(WindSharePayload.TYPE, WindSharePayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof net.minecraft.server.level.ServerPlayer sp) { // a guided player shares their wind: relay it nearby
                if (!com.repit.guidingwind.config.ServerConfig.WINDS_SHARED.get() || com.repit.guidingwind.config.ServerConfig.WIND_BLACKLIST.get().contains(p.style())) return;
                var out = new WindSharePayload(sp.getUUID(), p.style(), p.x(), p.y(), p.z());
                for (var other : sp.serverLevel().players())
                    if (other != sp && other.distanceToSqr(sp) < 64 * 64) net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(other, out);
            } else {
                com.repit.guidingwind.client.wind.WindRules.remote(p.player(), p.style(), new net.minecraft.world.phys.Vec3(p.x(), p.y(), p.z()));
            }
        });
        r.playToServer(QuestChoicePayload.TYPE, QuestChoicePayload.STREAM_CODEC, (p, ctx) -> com.repit.guidingwind.quest.Quests.choose(ctx.player().getUUID(), new com.repit.guidingwind.quest.Quests.Choice(p.most(), p.takeover())));
        r.playToClient(OpenCompassPayload.TYPE, OpenCompassPayload.STREAM_CODEC,
                (p, ctx) -> com.repit.guidingwind.client.ClientHooks.openCompass(p));
        r.playToClient(GuidePayload.TYPE, GuidePayload.STREAM_CODEC,
                (p, ctx) -> com.repit.guidingwind.client.ClientHooks.onGuide(p));
        r.playToClient(ExitRoutePayload.TYPE, ExitRoutePayload.STREAM_CODEC,
                (p, ctx) -> com.repit.guidingwind.client.ClientHooks.onExitRoute(p.route()));
        r.playToClient(SoulTrailsPayload.TYPE, SoulTrailsPayload.STREAM_CODEC,
                (p, ctx) -> com.repit.guidingwind.client.SoulGhosts.set(p.lantern(), p.passages()));
        r.playToServer(BoardRequestPayload.TYPE, BoardRequestPayload.STREAM_CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (!(player.getMainHandItem().getItem() instanceof com.repit.guidingwind.item.GuidingCompassItem)
                    && !(player.getOffhandItem().getItem() instanceof com.repit.guidingwind.item.GuidingCompassItem)) return;
            if (!netherAllowed(player)) return;
            ServerLevel level = player.serverLevel();
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, OpenCompassPayload.create(player, level, TargetCatalog.get(level)));
        });
        r.playToClient(GuideAccessPayload.TYPE, GuideAccessPayload.STREAM_CODEC, (p, ctx) -> com.repit.guidingwind.client.GuideAccess.set(p.posters(), p.free(), p.locked(), p.tweaks()));
        r.playToServer(GuideEditPayload.TYPE, GuideEditPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) com.repit.guidingwind.guide.Guides.act(player, p.action(), p.key(), p.data());
        });
        r.playToClient(DimensionPlacesPayload.TYPE, DimensionPlacesPayload.STREAM_CODEC, (p, ctx) -> com.repit.guidingwind.client.ClientHooks.onPlaces(p));
        r.playToServer(DimensionRequestPayload.TYPE, DimensionRequestPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) com.repit.guidingwind.search.Dimensions.send(player, p.dimension());
        });
        r.playToServer(RevealPreviewPayload.TYPE, RevealPreviewPayload.STREAM_CODEC, (p, ctx) -> { // pay to see a structure not visited yet
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            boolean paid = com.repit.guidingwind.guide.StructureVisits.buyReveal(player, p.structure()); // answered either way: the book never waits
            com.repit.guidingwind.value.StructurePreview.request(player.server, p.structure(), player.getUUID(), v -> {
                if (!player.hasDisconnected()) net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new StructurePreviewPayload(p.structure(), v, !paid, com.repit.guidingwind.guide.StructureVisits.revealCost()));
            });
        });
        r.playToServer(UnlockTierPayload.TYPE, UnlockTierPayload.STREAM_CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            var chapters = com.repit.guidingwind.guide.Tiers.Chapter.values();
            if (p.chapter() < 0 || p.chapter() >= chapters.length) return;
            if (com.repit.guidingwind.guide.Tiers.buyNext(player, chapters[p.chapter()])) { // refresh the open grimoire
                ServerLevel level = player.serverLevel();
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, OpenCompassPayload.create(player, level, TargetCatalog.get(level)));
            }
        });
        r.playToServer(ExitRequestPayload.TYPE, ExitRequestPayload.STREAM_CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            if (!com.repit.guidingwind.item.CompassFeature.CAVES.allowedFor(player)) return;
            long now = player.serverLevel().getGameTime(); // rate limit: one seed prediction per player every 2 s
            if (!exitAllowed(player.getUUID(), now)) return;
            ServerLevel level = player.serverLevel();
            net.minecraft.core.BlockPos from = player.blockPosition();
            // Seed prediction on the background search thread, answer on the server thread.
            com.repit.guidingwind.search.SearchScheduler.executor().execute(() -> {
                var route = com.repit.guidingwind.search.CaveExitPlanner.plan(level, from);
                level.getServer().execute(() -> net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new ExitRoutePayload(route)));
            });
        });
        r.playToServer(GustPayload.TYPE, GustPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) com.repit.guidingwind.guide.GustCost.request(player);
        });
        r.playToServer(ConstellationFoundPayload.TYPE, ConstellationFoundPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) com.repit.guidingwind.guide.Astronomy.constellation(player, p.name());
        });
        r.playToServer(EchoObservedPayload.TYPE, EchoObservedPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) com.repit.guidingwind.guide.Astronomy.observed(player);
        });
        r.playToServer(InsertBookmarkPayload.TYPE, InsertBookmarkPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player && com.repit.guidingwind.item.BookmarkItem.insertFromBook(player, p.chapter())) // the book opens again with it
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, OpenCompassPayload.create(player, player.serverLevel(), TargetCatalog.get(player.serverLevel())));
        });
        r.playToServer(StopGuidePayload.TYPE, StopGuidePayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) GuidingWindApi.stop(player);
        });
        r.playToServer(UseEchoPayload.TYPE, UseEchoPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) com.repit.guidingwind.guide.Astronomy.use(player, p.name());
        });
        r.playToServer(AtlasRoutePayload.TYPE, AtlasRoutePayload.STREAM_CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player) || !netherAllowed(player)) return;
            boolean craft = p.mark().startsWith(com.repit.guidingwind.compat.aeronautics.AeronauticsCompat.AIRCRAFT_MARK + "/");
            if (!bookmarked(player, craft ? com.repit.guidingwind.item.CompassFeature.AIRCRAFT : com.repit.guidingwind.item.CompassFeature.ATLAS)) return;
            if (craft) { // M10: to a remembered aircraft
                com.repit.guidingwind.compat.aeronautics.AeronauticsCompat.guideToAircraft(player, p.mark());
                return;
            }
            for (var m : com.repit.guidingwind.compat.surveyor.SurveyorCompat.marks(player)) {
                if (!m.id().equals(p.mark())) continue;
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.guidingwind.atlas_route", m.name()), true);
                GuidingWindApi.guideTo(player, net.minecraft.core.GlobalPos.of(player.level().dimension(), m.pos()), GuidingWindApi.Source.COMPASS, null);
                return;
            }
        });
        r.playBidirectional(StructurePreviewPayload.TYPE, StructurePreviewPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) { // request from a client: answer with the voxels
                if (p.structure().startsWith(com.repit.guidingwind.compat.aeronautics.AeronauticsCompat.AIRCRAFT_MARK)) { // it changes as it is built: never kept
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new StructurePreviewPayload(p.structure(), com.repit.guidingwind.compat.aeronautics.AeronauticsCompat.plan(player, p.structure()), false, 0));
                    return;
                }
                com.repit.guidingwind.value.StructurePreview.request(player.server, p.structure(), player.getUUID(), v -> { // built off the server thread
                    if (!player.hasDisconnected()) net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new StructurePreviewPayload(p.structure(), v,
                            com.repit.guidingwind.guide.StructureVisits.locked(player, p.structure()), com.repit.guidingwind.guide.StructureVisits.revealCost()));
                });
            } else {
                com.repit.guidingwind.client.screen.PreviewView.onPreview(p.structure(), p.voxels(), p.locked(), p.revealCost());
            }
        });
        r.playBidirectional(GroupMembersPayload.TYPE, GroupMembersPayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                    new GroupMembersPayload(p.group(), TargetCatalog.members(player.serverLevel(), p.group())));
            else com.repit.guidingwind.client.screen.PreviewView.onMembers(p.group(), p.members());
        });
        r.playToServer(DivinePayload.TYPE, DivinePayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player && bookmarked(player, com.repit.guidingwind.item.CompassFeature.DIVINATION)) com.repit.guidingwind.guide.Divination.divine(player, p.target());
        });
        r.playToServer(SelectMissionRoutePayload.TYPE, SelectMissionRoutePayload.STREAM_CODEC, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) com.repit.guidingwind.mission.Missions.select(player, p.mission(), p.route());
        });
        r.playToServer(SelectTargetPayload.TYPE, SelectTargetPayload.STREAM_CODEC, (p, ctx) -> {
            if (!(ctx.player() instanceof ServerPlayer player)) return;
            // Never trust the client: the target must exist in the player's current dimension.
            if (!TargetCatalog.get((ServerLevel) player.level()).contains(p.target())) {
                GuidingWind.LOGGER.warn("Rejected unknown target {} from {}", p.target(), player.getGameProfile().getName());
                return;
            }
            if (!netherAllowed(player) || p.target().kind().isTag() && !bookmarked(player, com.repit.guidingwind.item.CompassFeature.GROUPS)) return;
            // Tiers: the target's tier in its chapter must be open for this player.
            int tier = com.repit.guidingwind.guide.Tiers.targetTier((ServerLevel) player.level(), p.target());
            if (tier > com.repit.guidingwind.guide.Tiers.unlocked(player, com.repit.guidingwind.guide.Tiers.Chapter.of(p.target()))) {
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.guidingwind.tier_locked", tier), true);
                return;
            }
            // Hunting board: pay the price in levels now, refund if nothing is found.
            int cost = com.repit.guidingwind.guide.XpEconomy.cost((ServerLevel) player.level(), p.target());
            boolean free = player.getAbilities().instabuild || cost <= 0;
            if (!free && player.experienceLevel < cost) {
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.guidingwind.no_levels", cost), true);
                return;
            }
            Runnable refund = null;
            if (!free) {
                player.giveExperienceLevels(-cost);
                if (com.repit.guidingwind.config.ServerConfig.REFUND_IF_NOT_FOUND.get()) refund = () -> GuidingWindApi.giveBack(player, back -> back.giveExperienceLevels(cost));
            }
            GuidingWindApi.searchAndGuide(player, p.target(), GuidingWindApi.Source.COMPASS, null, refund);
        });
    }

    /** One cave exit request every 2 s; one refused does not delay the next, and an older clock (another world) does not count. */
    public static boolean exitAllowed(java.util.UUID player, long now) {
        Long last = EXIT_REQUESTS.get(player);
        if (last != null && now >= last && now - last < 40) return false;
        EXIT_REQUESTS.put(player, now);
        return true;
    }

    public static void forget(java.util.UUID player) {
        EXIT_REQUESTS.remove(player);
    }

    /** The book in hand has this chapter (never trust the client); says what is missing otherwise. */
    private static boolean bookmarked(ServerPlayer player, com.repit.guidingwind.item.CompassFeature f) {
        if (f.allowedFor(player)) return true;
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.guidingwind.need_bookmark", com.repit.guidingwind.item.BookmarkItem.name(f)), true);
        return false;
    }

    /** The Nether (and any roofed or hot dimension) needs the Nether feature: Nether Guide in hand, unless configured otherwise. */
    public static boolean netherAllowed(ServerPlayer player) {
        if (!com.repit.guidingwind.item.CompassFeature.netherLike(player.level())) return true;
        if (com.repit.guidingwind.item.CompassFeature.NETHER.allowedFor(player)) return true;
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(com.repit.guidingwind.item.CompassFeature.NETHER.enabled()
                ? "message.guidingwind.need_nether_guide" : "message.guidingwind.no_nether_guidance"), true);
        return false;
    }

    private Network() {}
}
