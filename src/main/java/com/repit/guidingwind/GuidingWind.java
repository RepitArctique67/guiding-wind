package com.repit.guidingwind;

import com.mojang.logging.LogUtils;
import com.repit.guidingwind.command.GuidingWindCommand;
import com.repit.guidingwind.compat.aeronautics.AeronauticsCompat;
import com.repit.guidingwind.compat.ftbquests.FtbQuestsCompat;
import com.repit.guidingwind.compat.questlog.QuestlogCompat;
import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.guide.Divination;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.guide.Guides;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.guide.GustCost;
import com.repit.guidingwind.guide.PresenceHistory;
import com.repit.guidingwind.guide.StructureVisits;
import com.repit.guidingwind.guide.XpEconomy;
import com.repit.guidingwind.item.BookmarkItem;
import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.item.WindLassoItem;
import com.repit.guidingwind.mission.Missions;
import com.repit.guidingwind.network.Network;
import com.repit.guidingwind.network.ServerRequests;
import com.repit.guidingwind.network.WindRulesPayload;
import com.repit.guidingwind.quest.JourneyFiles;
import com.repit.guidingwind.quest.Quests;
import com.repit.guidingwind.registry.ModRegistry;
import com.repit.guidingwind.search.CaveExitPlanner;
import com.repit.guidingwind.search.SearchScheduler;
import com.repit.guidingwind.search.StructureSearchJob;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.value.AutoPricing;
import com.repit.guidingwind.value.PreviewQueue;
import com.repit.guidingwind.value.StructurePreview;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

/**
 * Entry point on both sides: registers items, configs and packets, starts the optional integrations,
 * and calls the server parts every tick. Client code starts in {@code client/GuidingWindClient}.
 */
@Mod(GuidingWind.MODID)
public final class GuidingWind {
    public static final String MODID = "guidingwind";
    public static final Logger LOGGER = LogUtils.getLogger();

    public GuidingWind(IEventBus modBus, ModContainer container) {
        AeronauticsCompat.init(modBus); // Navigation Table of Create Aeronautics, if installed
        ModRegistry.register(modBus);
        modBus.addListener(Network::register);
        modBus.addListener(GuidingWind::creativeTab);
        modBus.addListener(GuidingWind::commonSetup);
        container.registerConfig(ModConfig.Type.SERVER, ServerConfig.SPEC);
        container.registerConfig(ModConfig.Type.COMMON, CommonConfig.SPEC);
        worldEvents(NeoForge.EVENT_BUS);
        playerEvents(NeoForge.EVENT_BUS);
        serverEvents(NeoForge.EVENT_BUS);
    }

    /** What players do in the world. */
    private static void worldEvents(IEventBus bus) {
        bus.addListener(StructureVisits::onTick); // structures visited: their preview opens
        bus.addListener(Missions::onRightClickBlock); // remembers the bounty boards
        bus.addListener(Divination::onDeath); // soul harvested by the ritual knife
        bus.addListener(WindLassoItem::onInteract); // capture, before the creature answers (a villager trades)
        bus.addListener(Quests::onArrived);
        bus.addListener(Quests::onCaptured);
    }

    private static void playerEvents(IEventBus bus) {
        bus.addListener(StructureVisits::onClone); // every guidingwind key of the player data survives death
        bus.addListener(GuidingWind::onLogin);
        bus.addListener(GuidingWind::onLogout);
        bus.addListener((PlayerEvent.PlayerRespawnEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) GuidingWindApi.onRespawn(p);
        });
        bus.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) SearchScheduler.cancel(p.getUUID());
        });
    }

    private static void serverEvents(IEventBus bus) {
        bus.addListener((RegisterCommandsEvent e) -> GuidingWindCommand.register(e.getDispatcher()));
        // journeys of quests written in files
        bus.addListener((AddReloadListenerEvent e) -> e.addListener(new JourneyFiles()));
        bus.addListener((ServerStartedEvent e) -> AutoPricing.start(e.getServer(), true));
        bus.addListener(GuidingWind::onServerTick);
        bus.addListener(GuidingWind::onReload);
        bus.addListener(GuidingWind::onServerStopping);
    }

    private static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        PacketDistributor.sendToPlayer( // the server's wind pack rules
                player,
                new WindRulesPayload(
                        ServerConfig.WINDS_SHARED.get(),
                        List.copyOf(ServerConfig.WIND_BLACKLIST.get()),
                        ServerConfig.MAX_WIND_DENSITY.get()));
        GuideManager.resync(player);
        Guides.starters(player); // the first time: four guides to begin with
        Guides.sync(player); // which guides it may choose
    }

    private static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PreviewQueue.forget(event.getEntity().getUUID());
        if (event.getEntity() instanceof ServerPlayer p) {
            SearchScheduler.cancel(p.getUUID());
            GuideManager.forget(p.getUUID());
            ServerRequests.forget(p.getUUID());
            Quests.forget(p.getUUID());
            Missions.forget(p.getUUID());
            GustCost.forget(p.getUUID());
        }
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        PresenceHistory.tick(event.getServer());
        SearchScheduler.tick(event.getServer());
        GuideManager.tick(event.getServer());
        Quests.tick(event.getServer());
        XpEconomy.tick(event.getServer());
    }

    private static void onReload(OnDatapackSyncEvent event) {
        if (event.getPlayer() != null) return; // sent to one player who joins: nothing has changed
        StructurePreview.clear();
        // /reload: files may have changed, always recompute
        AutoPricing.start(event.getPlayerList().getServer(), false);
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        SearchScheduler.shutdown();
        AutoPricing.clear();
        Quests.clear();
        CaveExitPlanner.clearCache();
        StructureSearchJob.clearCache();
        TargetCatalog.clear();
        GuideManager.clear();
        PresenceHistory.clear();
        StructurePreview.clear();
    }

    private static void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            quests("questlog", () -> QuestlogCompat.init());
            quests("ftbquests", () -> FtbQuestsCompat.init());
        });
    }

    /** A quest mod may change: without it rather than without the game. */
    private static void quests(String mod, Runnable init) {
        if (!ModList.get().isLoaded(mod)) return;
        try {
            init.run();
        } catch (RuntimeException | LinkageError e) {
            LOGGER.warn("{} integration disabled (another version?)", mod, e);
        }
    }

    private static void creativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            var compass = new ItemStack(ModRegistry.GUIDING_COMPASS.get());
            compass.set(ModRegistry.BOOK.get(), 1);
            event.accept(compass);
            for (var f : CompassFeature.values()) event.accept(BookmarkItem.of(f));
            event.accept(ModRegistry.SOUL_LANTERN_ITEM.get());
            event.accept(ModRegistry.RITUAL_KNIFE.get());
            event.accept(ModRegistry.SOUL_FLASK.get());
            event.accept(ModRegistry.WIND_LASSO.get());
        }
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MODID, path);
    }
}
