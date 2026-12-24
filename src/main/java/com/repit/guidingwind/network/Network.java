package com.repit.guidingwind.network;

import com.repit.guidingwind.client.ClientHooks;
import com.repit.guidingwind.guide.Astronomy;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.guide.Guides;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.guide.GustCost;
import com.repit.guidingwind.mission.Missions;
import com.repit.guidingwind.quest.Quests;
import com.repit.guidingwind.search.Dimensions;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Registers every packet and names who answers it: {@link ServerRequests} on the server, {@link ClientHooks} on the
 * client. A new packet is one line here and one method there.
 */
public final class Network {
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        toClient(registrar);
        askedByClient(registrar);
        toServer(registrar);
    }

    private static void toClient(PayloadRegistrar registrar) {
        registrar.playToClient(
                WindRulesPayload.TYPE, WindRulesPayload.STREAM_CODEC, (p, ctx) -> ClientHooks.onWindRules(p));
        registrar.playToClient(
                OpenCompassPayload.TYPE, OpenCompassPayload.STREAM_CODEC, (p, ctx) -> ClientHooks.openCompass(p));
        registrar.playToClient(GuidePayload.TYPE, GuidePayload.STREAM_CODEC, (p, ctx) -> ClientHooks.onGuide(p));
        registrar.playToClient(
                ExitRoutePayload.TYPE, ExitRoutePayload.STREAM_CODEC, (p, ctx) -> ClientHooks.onExitRoute(p.route()));
        registrar.playToClient(
                SoulTrailsPayload.TYPE, SoulTrailsPayload.STREAM_CODEC, (p, ctx) -> ClientHooks.onSouls(p));
        registrar.playToClient(
                GuideAccessPayload.TYPE, GuideAccessPayload.STREAM_CODEC, (p, ctx) -> ClientHooks.onGuideAccess(p));
        registrar.playToClient(
                DimensionPlacesPayload.TYPE, DimensionPlacesPayload.STREAM_CODEC, (p, ctx) -> ClientHooks.onPlaces(p));
    }

    /** Both ways: asked by the client, answered by the server. */
    private static void askedByClient(PayloadRegistrar registrar) {
        bothWays(
                registrar,
                WindSharePayload.TYPE,
                WindSharePayload.STREAM_CODEC,
                ServerRequests::shareWind,
                p -> ClientHooks.onSharedWind(p));
        bothWays(
                registrar,
                StructurePreviewPayload.TYPE,
                StructurePreviewPayload.STREAM_CODEC,
                ServerRequests::preview,
                p -> ClientHooks.onPreview(p));
        bothWays(
                registrar,
                GroupMembersPayload.TYPE,
                GroupMembersPayload.STREAM_CODEC,
                ServerRequests::members,
                p -> ClientHooks.onMembers(p));
    }

    private static void toServer(PayloadRegistrar registrar) {
        toServer(
                registrar.optional(), // a server with an older version does not know it
                LeadUndergroundPayload.TYPE,
                LeadUndergroundPayload.STREAM_CODEC,
                (p, player) -> GuideManager.leadUnderground(player, p.yes()));
        toServer(
                registrar,
                QuestChoicePayload.TYPE,
                QuestChoicePayload.STREAM_CODEC,
                (p, player) -> Quests.choose(player.getUUID(), new Quests.Choice(p.most(), p.takeover())));
        toServer(registrar, BoardRequestPayload.TYPE, BoardRequestPayload.STREAM_CODEC, ServerRequests::board);
        toServer(
                registrar,
                GuideEditPayload.TYPE,
                GuideEditPayload.STREAM_CODEC,
                (p, player) -> Guides.act(player, p.action(), p.key(), p.data()));
        toServer(
                registrar,
                DimensionRequestPayload.TYPE,
                DimensionRequestPayload.STREAM_CODEC,
                (p, player) -> Dimensions.send(player, p.dimension()));
        toServer(registrar, RevealPreviewPayload.TYPE, RevealPreviewPayload.STREAM_CODEC, ServerRequests::reveal);
        toServer(registrar, UnlockTierPayload.TYPE, UnlockTierPayload.STREAM_CODEC, ServerRequests::unlockTier);
        toServer(registrar, ExitRequestPayload.TYPE, ExitRequestPayload.STREAM_CODEC, ServerRequests::exitRoute);
        toServer(registrar, GustPayload.TYPE, GustPayload.STREAM_CODEC, (p, player) -> GustCost.request(player));
        toServer(
                registrar,
                ConstellationFoundPayload.TYPE,
                ConstellationFoundPayload.STREAM_CODEC,
                (p, player) -> Astronomy.constellation(player, p.name()));
        toServer(
                registrar,
                EchoObservedPayload.TYPE,
                EchoObservedPayload.STREAM_CODEC,
                (p, player) -> Astronomy.observed(player));
        toServer(
                registrar,
                InsertBookmarkPayload.TYPE,
                InsertBookmarkPayload.STREAM_CODEC,
                ServerRequests::insertBookmark);
        toServer(
                registrar,
                StopGuidePayload.TYPE,
                StopGuidePayload.STREAM_CODEC,
                (p, player) -> GuidingWindApi.stop(player));
        toServer(
                registrar,
                UseEchoPayload.TYPE,
                UseEchoPayload.STREAM_CODEC,
                (p, player) -> Astronomy.use(player, p.name()));
        toServer(registrar, AtlasRoutePayload.TYPE, AtlasRoutePayload.STREAM_CODEC, ServerRequests::atlasRoute);
        toServer(registrar, DivinePayload.TYPE, DivinePayload.STREAM_CODEC, ServerRequests::divine);
        toServer(
                registrar,
                SelectMissionRoutePayload.TYPE,
                SelectMissionRoutePayload.STREAM_CODEC,
                (p, player) -> Missions.select(player, p.mission(), p.route()));
        toServer(registrar, SelectTargetPayload.TYPE, SelectTargetPayload.STREAM_CODEC, ServerRequests::selectTarget);
    }

    private static <T extends CustomPacketPayload> void toServer(
            PayloadRegistrar r,
            CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
            BiConsumer<T, ServerPlayer> answer) {
        r.playToServer(type, codec, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) answer.accept(p, player);
        });
    }

    private static <T extends CustomPacketPayload> void bothWays(
            PayloadRegistrar r,
            CustomPacketPayload.Type<T> type,
            StreamCodec<? super RegistryFriendlyByteBuf, T> codec,
            BiConsumer<T, ServerPlayer> server,
            Consumer<T> client) {
        r.playBidirectional(type, codec, (p, ctx) -> {
            if (ctx.player() instanceof ServerPlayer player) server.accept(p, player);
            else client.accept(p);
        });
    }

    private Network() {}
}
