package com.repit.guidingwind.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.screen.Bookmark;
import com.repit.guidingwind.client.wind.GroundWindParticle;
import com.repit.guidingwind.client.wind.WindFolder;
import com.repit.guidingwind.client.wind.WindPacks;
import com.repit.guidingwind.client.wind.WindPacksConfigScreen;
import com.repit.guidingwind.compat.livingwind.LivingWindLink;
import com.repit.guidingwind.item.BookmarkItem;
import com.repit.guidingwind.item.CapturedGuideItem;
import com.repit.guidingwind.item.CompassData;
import com.repit.guidingwind.registry.ModRegistry;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.CompassItemPropertyFunction;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;

/**
 * Client entry point: keys, particles, item colours, screens and client events.
 */
@Mod(value = GuidingWind.MODID, dist = Dist.CLIENT)
public final class GuidingWindClient {
    private static boolean attackHeld;

    public static final KeyMapping GUST_KEY = new KeyMapping(
            "key.guidingwind.gust", InputConstants.Type.KEYSYM, InputConstants.KEY_G, "key.categories.guidingwind");

    public GuidingWindClient(IEventBus modBus, ModContainer container) {
        ClientConfig.readFormer();
        container.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);
        // "Config" button in the NeoForge mod list: every setting (client + server, in singleplayer) editable in game.
        container.registerExtensionPoint(
                IConfigScreenFactory.class, WindPacksConfigScreen::new); // wind packs first, then every setting
        modBus.addListener((RegisterColorHandlersEvent.Item e) -> e.register(
                (stack, layer) -> { // the leather takes the dye of its chapter
                    var f = BookmarkItem.chapter(stack);
                    return layer != 0 ? -1 : Bookmark.dye(f == null ? "" : f.chapter());
                },
                ModRegistry.BOOKMARK.get()));
        modBus.addListener(
                (RegisterClientReloadListenersEvent e) -> e.registerReloadListener(WindPacks.INSTANCE)); // wind packs
        modBus.addListener(WindFolder::addPack); // the player's wind folder, always on
        modBus.addListener((ModelEvent.RegisterAdditional e) -> { // imported Blockbench models of wind packs
            Minecraft.getInstance()
                    .getResourceManager()
                    .listResources("models/guidingwind", p -> p.getPath().endsWith(".json"))
                    .keySet()
                    .forEach(f -> {
                        String path = f.getPath();
                        e.register(ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(
                                f.getNamespace(), path.substring("models/".length(), path.length() - 5))));
                    });
        });
        modBus.addListener((RegisterClientTooltipComponentFactoriesEvent e) -> e.register(
                CapturedGuideItem.Picture.class,
                CapturedPicture::new)); // the creature in the tooltip of a packaged poster
        modBus.addListener((RegisterParticleProvidersEvent e) -> {
            e.registerSpriteSet(
                    ModRegistry.WIND_STREAK.get(),
                    s -> new WindStreakParticle.Provider(s, WindStreakParticle.Style.OWN));
            e.registerSpriteSet(
                    ModRegistry.FIREFLY.get(),
                    s -> new WindStreakParticle.Provider(s, WindStreakParticle.Style.FIREFLY));
            e.registerSpriteSet(
                    ModRegistry.BUBBLE.get(), s -> new WindStreakParticle.Provider(s, WindStreakParticle.Style.BUBBLE));
            if (ModRegistry.WINDY_STREAK != null) {
                e.registerSpriteSet(
                        ModRegistry.WINDY_STREAK.get(),
                        s -> new WindStreakParticle.Provider(s, WindStreakParticle.Style.WINDY));
            }
            e.registerSpriteSet(
                    ModRegistry.WIND_STREAK_FIRE.get(),
                    s -> new WindStreakParticle.Provider(s, WindStreakParticle.Style.OWN_FIRE));
            e.registerSpriteSet(ModRegistry.FOOTPRINT.get(), FootprintParticle.Provider::new);
            e.registerSpriteSet(ModRegistry.DUST_BALL.get(), s -> new GroundWindParticle.Provider(s, false));
            e.registerSpriteSet(ModRegistry.MIST.get(), s -> new GroundWindParticle.Provider(s, true));
            if (ModRegistry.WINDY_STREAK_FIRE != null) {
                e.registerSpriteSet(
                        ModRegistry.WINDY_STREAK_FIRE.get(),
                        s -> new WindStreakParticle.Provider(s, WindStreakParticle.Style.WINDY_FIRE));
            }
        });
        // Windy installed: its sprites recoloured to fire in memory (never written to disk nor shipped).
        if (ModRegistry.WINDY_STREAK_FIRE != null) modBus.addListener(FireRecolorPack::addPack);
        modBus.addListener((RegisterKeyMappingsEvent e) -> e.register(GUST_KEY));
        modBus.addListener(
                (FMLClientSetupEvent e) -> LivingWindLink.init()); // Living Wind, either edition: found by name
        modBus.addListener((FMLClientSetupEvent e) -> e.enqueueWork(() -> {
            // Same 32-frame needle as the vanilla compass, pointing at the found target.
            for (var item : List.of(ModRegistry.GUIDING_COMPASS)) {
                ItemProperties.register(
                        item.get(),
                        ResourceLocation.withDefaultNamespace("angle"),
                        new CompassItemPropertyFunction((level, stack, entity) -> {
                            CompassData data = stack.get(ModRegistry.COMPASS_DATA.get());
                            if (data != null && data.found().isPresent())
                                return data.found().get();
                            return WindGuide.target();
                        }));
            }
        }));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            if (!Minecraft.getInstance().options.keyAttack.isDown()) attackHeld = false;
            WindGuide.tick();
        });
        NeoForge.EVENT_BUS.addListener(SoulGhosts::render); // soul lantern spectrogram
        NeoForge.EVENT_BUS.addListener(SkyGuide::render); // astronomy: the guiding stars, drawn with the sky
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> WindGuide.reset());
        NeoForge.EVENT_BUS.addListener(
                (InputEvent.InteractionKeyMappingTriggered e) -> { // left-click with the compass: a gust
                    var p = Minecraft.getInstance().player;
                    if (!e.isAttack()
                            || p == null
                            || !p.getItemInHand(e.getHand()).is(ModRegistry.GUIDING_COMPASS.get())) return;
                    e.setCanceled(true); // no block breaking or hitting with the compass
                    if (!attackHeld && WindGuide.active()) WindGuide.requestGust();
                    attackHeld = true; // held down on a block, the game asks again every tick: one press, one gust
                });
        NeoForge.EVENT_BUS.addListener((LevelEvent.Load e) -> {
            if (e.getLevel().isClientSide()) WindGuide.newLevel();
        });
    }
}
