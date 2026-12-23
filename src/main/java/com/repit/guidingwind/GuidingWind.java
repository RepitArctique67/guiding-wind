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
        NeoForge.EVENT_BUS.addListener(StructureVisits::onTick); // structures visited: their preview opens
        NeoForge.EVENT_BUS.addListener(
                StructureVisits::onClone); // every guidingwind key of the player data survives death

        NeoForge.EVENT_BUS.addListener(Missions::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(
                Divination::onDeath); // soul harvested by the ritual knife // remembers bounty boards for the Missions
        // tab
        NeoForge.EVENT_BUS.addListener(
                WindLassoItem::onInteract); // capture, before the creature answers (a villager trades)
        NeoForge.EVENT_BUS.addListener(
                (AddReloadListenerEvent e) -> e.addListener(new JourneyFiles())); // journeys of quests written in files
        NeoForge.EVENT_BUS.addListener(Quests::onArrived);
        NeoForge.EVENT_BUS.addListener(Quests::onCaptured);
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> GuidingWindCommand.register(e.getDispatcher()));
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> {
            PresenceHistory.tick(e.getServer());
            SearchScheduler.tick(e.getServer());
            GuideManager.tick(e.getServer());
            Quests.tick(e.getServer());
            XpEconomy.tick(e.getServer());
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> { // the server's wind pack rules
            if (e.getEntity() instanceof ServerPlayer p)
                PacketDistributor.sendToPlayer(
                        p,
                        new WindRulesPayload(
                                ServerConfig.WINDS_SHARED.get(),
                                List.copyOf(ServerConfig.WIND_BLACKLIST.get()),
                                ServerConfig.MAX_WIND_DENSITY.get()));
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            PreviewQueue.forget(e.getEntity().getUUID());
            if (e.getEntity() instanceof ServerPlayer p) {
                SearchScheduler.cancel(p.getUUID());
                GuideManager.forget(p.getUUID());
                ServerRequests.forget(p.getUUID());
                Quests.forget(p.getUUID());
                Missions.forget(p.getUUID());
                GustCost.forget(p.getUUID());
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) {
                GuideManager.resync(p);
                Guides.starters(p); // the first time: four guides to begin with
                Guides.sync(p); // which guides it may choose
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) GuidingWindApi.onRespawn(p);
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) SearchScheduler.cancel(p.getUUID());
        });
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> AutoPricing.start(e.getServer(), true));
        NeoForge.EVENT_BUS.addListener((OnDatapackSyncEvent e) -> {
            if (e.getPlayer() != null) return;
            StructurePreview.clear();
            AutoPricing.start(
                    e.getPlayerList().getServer(), false); // /reload: files may have changed, always recompute
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> {
            SearchScheduler.shutdown();
            AutoPricing.clear();
            Quests.clear();
            CaveExitPlanner.clearCache();
            StructureSearchJob.clearCache();
            TargetCatalog.clear();
            GuideManager.clear();
            PresenceHistory.clear();
            StructurePreview.clear();
        });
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
