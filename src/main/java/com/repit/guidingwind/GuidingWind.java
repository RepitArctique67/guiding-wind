package com.repit.guidingwind;

import com.repit.guidingwind.command.GuidingWindCommand;
import com.repit.guidingwind.quest.Quests;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.network.Network;
import com.repit.guidingwind.registry.ModRegistry;
import com.repit.guidingwind.search.SearchScheduler;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

@Mod(GuidingWind.MODID)
public final class GuidingWind {
    public static final String MODID = "guidingwind";
    public static final Logger LOGGER = LogUtils.getLogger();

    public GuidingWind(IEventBus modBus, ModContainer container) {
        com.repit.guidingwind.compat.aeronautics.AeronauticsCompat.init(modBus); // M10: Navigation Table of Create Aeronautics, if installed
        ModRegistry.register(modBus);
        modBus.addListener(Network::register);
        modBus.addListener(GuidingWind::creativeTab);
        modBus.addListener(GuidingWind::commonSetup);
        container.registerConfig(ModConfig.Type.SERVER, ServerConfig.SPEC);
        container.registerConfig(ModConfig.Type.COMMON, com.repit.guidingwind.config.CommonConfig.SPEC);
        NeoForge.EVENT_BUS.addListener(com.repit.guidingwind.guide.StructureVisits::onTick); // structures visited: their preview opens
        NeoForge.EVENT_BUS.addListener(com.repit.guidingwind.guide.StructureVisits::onClone); // every guidingwind key of the player data survives death

        NeoForge.EVENT_BUS.addListener(com.repit.guidingwind.mission.Missions::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(com.repit.guidingwind.guide.Divination::onDeath); // soul harvested by the ritual knife // remembers bounty boards for the Missions tab
        NeoForge.EVENT_BUS.addListener(com.repit.guidingwind.item.WindLassoItem::onInteract); // capture, before the creature answers (a villager trades)
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.AddReloadListenerEvent e) -> e.addListener(new com.repit.guidingwind.quest.JourneyFiles())); // journeys of quests written in files
        NeoForge.EVENT_BUS.addListener(Quests::onArrived);
        NeoForge.EVENT_BUS.addListener(Quests::onCaptured);
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e) -> GuidingWindCommand.register(e.getDispatcher()));
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> {
            com.repit.guidingwind.guide.PresenceHistory.tick(e.getServer());
            SearchScheduler.tick(e.getServer());
            GuideManager.tick(e.getServer());
            Quests.tick(e.getServer());
            com.repit.guidingwind.guide.XpEconomy.tick(e.getServer());
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> { // the server's wind pack rules
            if (e.getEntity() instanceof ServerPlayer p)
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p, new com.repit.guidingwind.network.WindRulesPayload(
                        com.repit.guidingwind.config.ServerConfig.WINDS_SHARED.get(), java.util.List.copyOf(com.repit.guidingwind.config.ServerConfig.WIND_BLACKLIST.get()),
                        com.repit.guidingwind.config.ServerConfig.MAX_WIND_DENSITY.get()));
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> {
            com.repit.guidingwind.value.StructurePreview.forget(e.getEntity().getUUID());
            if (e.getEntity() instanceof ServerPlayer p) {
                SearchScheduler.cancel(p.getUUID());
                GuideManager.forget(p.getUUID());
                Network.forget(p.getUUID());
                Quests.forget(p.getUUID());
                com.repit.guidingwind.mission.Missions.forget(p.getUUID());
                com.repit.guidingwind.guide.GustCost.forget(p.getUUID());
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) {
                GuideManager.resync(p);
                com.repit.guidingwind.guide.Guides.starters(p); // the first time: four guides to begin with
                com.repit.guidingwind.guide.Guides.sync(p); // which guides it may choose
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerRespawnEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) com.repit.guidingwind.guide.GuidingWindApi.onRespawn(p);
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer p) SearchScheduler.cancel(p.getUUID());
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStartedEvent e) -> com.repit.guidingwind.value.AutoPricing.start(e.getServer(), true));
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.OnDatapackSyncEvent e) -> {
            if (e.getPlayer() != null) return;
            com.repit.guidingwind.value.StructurePreview.clear();
            com.repit.guidingwind.value.AutoPricing.start(e.getPlayerList().getServer(), false); // /reload: files may have changed, always recompute
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> {
            SearchScheduler.shutdown();
            com.repit.guidingwind.value.AutoPricing.clear();
            Quests.clear();
            com.repit.guidingwind.search.CaveExitPlanner.clearCache();
            com.repit.guidingwind.search.StructureSearchJob.clearCache();
            com.repit.guidingwind.search.TargetCatalog.clear();
            GuideManager.clear();
            com.repit.guidingwind.guide.PresenceHistory.clear();
            com.repit.guidingwind.value.StructurePreview.clear();
        });
    }

    private static void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            quests("questlog", () -> com.repit.guidingwind.compat.questlog.QuestlogCompat.init());
            quests("ftbquests", () -> com.repit.guidingwind.compat.ftbquests.FtbQuestsCompat.init());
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
            var compass = new net.minecraft.world.item.ItemStack(ModRegistry.GUIDING_COMPASS.get());
            compass.set(ModRegistry.BOOK.get(), 1);
            event.accept(compass);
            for (var f : com.repit.guidingwind.item.CompassFeature.values()) event.accept(com.repit.guidingwind.item.BookmarkItem.of(f));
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
