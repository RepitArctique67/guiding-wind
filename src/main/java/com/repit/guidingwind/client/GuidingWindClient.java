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
import java.util.function.Supplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.item.CompassItemPropertyFunction;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.particles.SimpleParticleType;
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
import org.jetbrains.annotations.Nullable;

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
        // wind packs first, then every setting
        container.registerExtensionPoint(IConfigScreenFactory.class, WindPacksConfigScreen::new);
        looks(modBus);
        modBus.addListener((RegisterKeyMappingsEvent e) -> e.register(GUST_KEY));
        // Living Wind, either edition: found by name
        modBus.addListener((FMLClientSetupEvent e) -> LivingWindLink.init());
        modBus.addListener((FMLClientSetupEvent e) -> e.enqueueWork(GuidingWindClient::compassNeedle));
        gameEvents(NeoForge.EVENT_BUS);
    }

    /** Colours, wind packs, models, tooltips and particles. */
    private static void looks(IEventBus modBus) {
        modBus.addListener(GuidingWindClient::bookmarkColors);
        modBus.addListener((RegisterClientReloadListenersEvent e) -> e.registerReloadListener(WindPacks.INSTANCE));
        modBus.addListener(WindFolder::addPack); // the player's wind folder, always on
        modBus.addListener(GuidingWindClient::windPackModels);
        // the creature in the tooltip of a packaged poster
        modBus.addListener((RegisterClientTooltipComponentFactoriesEvent e) ->
                e.register(CapturedGuideItem.Picture.class, CapturedPicture::new));
        modBus.addListener(GuidingWindClient::particles);
        // Windy installed: its sprites recoloured to fire in memory (never written to disk nor shipped).
        if (ModRegistry.WINDY_STREAK_FIRE != null) modBus.addListener(FireRecolorPack::addPack);
    }

    private static void gameEvents(IEventBus bus) {
        bus.addListener((ClientTickEvent.Post e) -> {
            if (!Minecraft.getInstance().options.keyAttack.isDown()) attackHeld = false;
            WindGuide.tick();
        });
        bus.addListener(SoulGhosts::render); // soul lantern spectrogram
        bus.addListener(SkyGuide::render); // astronomy: the guiding stars, drawn with the sky
        bus.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> WindGuide.reset());
        bus.addListener(GuidingWindClient::gustOnLeftClick);
        bus.addListener((LevelEvent.Load e) -> {
            if (e.getLevel().isClientSide()) WindGuide.newLevel();
        });
    }

    /** The leather takes the dye of its chapter. */
    private static void bookmarkColors(RegisterColorHandlersEvent.Item event) {
        event.register(
                (stack, layer) -> {
                    var f = BookmarkItem.chapter(stack);
                    return layer != 0 ? -1 : Bookmark.dye(f == null ? "" : f.chapter());
                },
                ModRegistry.BOOKMARK.get());
    }

    /** Imported Blockbench models of wind packs. */
    private static void windPackModels(ModelEvent.RegisterAdditional event) {
        Minecraft.getInstance()
                .getResourceManager()
                .listResources("models/guidingwind", p -> p.getPath().endsWith(".json"))
                .keySet()
                .forEach(f -> {
                    String path = f.getPath();
                    event.register(ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(
                            f.getNamespace(), path.substring("models/".length(), path.length() - 5))));
                });
    }

    private static void particles(RegisterParticleProvidersEvent event) {
        streak(event, ModRegistry.WIND_STREAK, WindStreakParticle.Style.OWN);
        streak(event, ModRegistry.FIREFLY, WindStreakParticle.Style.FIREFLY);
        streak(event, ModRegistry.BUBBLE, WindStreakParticle.Style.BUBBLE);
        streak(event, ModRegistry.WINDY_STREAK, WindStreakParticle.Style.WINDY);
        streak(event, ModRegistry.WIND_STREAK_FIRE, WindStreakParticle.Style.OWN_FIRE);
        streak(event, ModRegistry.WINDY_STREAK_FIRE, WindStreakParticle.Style.WINDY_FIRE);
        event.registerSpriteSet(ModRegistry.FOOTPRINT.get(), FootprintParticle.Provider::new);
        event.registerSpriteSet(ModRegistry.DUST_BALL.get(), s -> new GroundWindParticle.Provider(s, false));
        event.registerSpriteSet(ModRegistry.MIST.get(), s -> new GroundWindParticle.Provider(s, true));
    }

    /** {@code particle} is null without Windy, for the two that use its sprites. */
    private static void streak(
            RegisterParticleProvidersEvent event,
            @Nullable Supplier<SimpleParticleType> particle,
            WindStreakParticle.Style style) {
        if (particle != null) event.registerSpriteSet(particle.get(), s -> new WindStreakParticle.Provider(s, style));
    }

    /** Same 32-frame needle as the vanilla compass, pointing at the found target. */
    private static void compassNeedle() {
        ItemProperties.register(
                ModRegistry.GUIDING_COMPASS.get(),
                ResourceLocation.withDefaultNamespace("angle"),
                new CompassItemPropertyFunction((level, stack, entity) -> {
                    CompassData data = stack.get(ModRegistry.COMPASS_DATA.get());
                    if (data != null && data.found().isPresent())
                        return data.found().get();
                    return WindGuide.target();
                }));
    }

    /** Left-click with the compass: a gust. */
    private static void gustOnLeftClick(InputEvent.InteractionKeyMappingTriggered event) {
        var player = Minecraft.getInstance().player;
        if (!event.isAttack()
                || player == null
                || !player.getItemInHand(event.getHand()).is(ModRegistry.GUIDING_COMPASS.get())) return;
        event.setCanceled(true); // no block breaking or hitting with the compass
        if (!attackHeld && WindGuide.active()) WindGuide.requestGust();
        attackHeld = true; // held down on a block, the game asks again every tick: one press, one gust
    }
}
