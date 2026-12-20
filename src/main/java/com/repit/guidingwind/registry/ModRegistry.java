package com.repit.guidingwind.registry;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.item.CompassData;
import com.repit.guidingwind.item.GuidingCompassItem;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModRegistry {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(GuidingWind.MODID);
    private static final DeferredRegister<DataComponentType<?>> COMPONENTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, GuidingWind.MODID);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(GuidingWind.MODID);
    private static final DeferredRegister<net.minecraft.world.level.block.entity.BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, GuidingWind.MODID);
    /** Soul lantern post (M8, placeholder model). */
    public static final net.neoforged.neoforge.registries.DeferredBlock<com.repit.guidingwind.block.SoulLanternBlock> SOUL_LANTERN = BLOCKS.register("soul_lantern_post",
            () -> new com.repit.guidingwind.block.SoulLanternBlock(net.minecraft.world.level.block.state.BlockBehaviour.Properties.of()
                    .strength(2.0f).lightLevel(s -> 10).noOcclusion().sound(net.minecraft.world.level.block.SoundType.LANTERN)));
    public static final DeferredItem<net.minecraft.world.item.BlockItem> SOUL_LANTERN_ITEM = ITEMS.registerSimpleBlockItem(SOUL_LANTERN);
    public static final DeferredHolder<net.minecraft.world.level.block.entity.BlockEntityType<?>, net.minecraft.world.level.block.entity.BlockEntityType<com.repit.guidingwind.block.SoulLanternBlockEntity>> SOUL_LANTERN_BE =
            BLOCK_ENTITIES.register("soul_lantern_post", () -> net.minecraft.world.level.block.entity.BlockEntityType.Builder.of(
                    com.repit.guidingwind.block.SoulLanternBlockEntity::new, SOUL_LANTERN.get()).build(null));
    private static final DeferredRegister<ParticleType<?>> PARTICLES = DeferredRegister.create(Registries.PARTICLE_TYPE, GuidingWind.MODID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<CompassData>> COMPASS_DATA =
            COMPONENTS.register("compass_data", () -> DataComponentType.<CompassData>builder()
                    .persistent(CompassData.CODEC)
                    .networkSynchronized(CompassData.STREAM_CODEC)
                    .build());

    /** Upgrades added to the compass (bit mask of item/CompassFeature): Nether, Bestiary, Caves. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> UPGRADES =
            COMPONENTS.register("upgrades", () -> DataComponentType.<Integer>builder()
                    .persistent(com.mojang.serialization.Codec.INT)
                    .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.VAR_INT)
                    .build());

    /** A compass made since bookmarks are collected (its value: the version of the book). One without it keeps every chapter it opened before. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> BOOK =
            COMPONENTS.register("book", () -> DataComponentType.<Integer>builder().persistent(com.mojang.serialization.Codec.INT)
                    .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    /** The chapter written on a bookmark (CompassFeature's name, lower case). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> CHAPTER =
            COMPONENTS.register("chapter", () -> DataComponentType.<String>builder().persistent(com.mojang.serialization.Codec.STRING)
                    .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.STRING_UTF8).build());
    public static final DeferredItem<com.repit.guidingwind.item.BookmarkItem> BOOKMARK = ITEMS.register("bookmark",
            () -> new com.repit.guidingwind.item.BookmarkItem(new Item.Properties().stacksTo(16).rarity(Rarity.UNCOMMON)));
    private static final DeferredRegister<net.minecraft.world.level.storage.loot.functions.LootItemFunctionType<?>> LOOT_FUNCTIONS =
            DeferredRegister.create(Registries.LOOT_FUNCTION_TYPE, GuidingWind.MODID);
    public static final DeferredHolder<net.minecraft.world.level.storage.loot.functions.LootItemFunctionType<?>, net.minecraft.world.level.storage.loot.functions.LootItemFunctionType<com.repit.guidingwind.item.RandomBookmark>> RANDOM_BOOKMARK =
            LOOT_FUNCTIONS.register("random_bookmark", () -> new net.minecraft.world.level.storage.loot.functions.LootItemFunctionType<>(com.repit.guidingwind.item.RandomBookmark.CODEC));

    private static final DeferredRegister<net.minecraft.world.item.crafting.RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, GuidingWind.MODID);
    /** Crafting-table upgrade of the compass (item/CompassUpgradeRecipe). */
    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>, com.repit.guidingwind.item.CompassUpgradeRecipe.Serializer> COMPASS_UPGRADE =
            RECIPE_SERIALIZERS.register("compass_upgrade", com.repit.guidingwind.item.CompassUpgradeRecipe.Serializer::new);

    /** Soul held by a soul flask (divination, M6). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> SOUL =
            COMPONENTS.register("soul", () -> DataComponentType.<Integer>builder().persistent(com.mojang.serialization.Codec.INT)
                    .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    /** Echo fragments kept on the compass (astronomy, M9). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> ECHO =
            COMPONENTS.register("echo", () -> DataComponentType.<Integer>builder().persistent(com.mojang.serialization.Codec.INT)
                    .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.VAR_INT).build());
    /** The constellations that gave those fragments, oldest first. A fragment won before they were written has none: {@link #ECHO} is the count. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<java.util.List<String>>> ECHO_NAMES =
            COMPONENTS.register("echo_names", () -> DataComponentType.<java.util.List<String>>builder().persistent(com.mojang.serialization.Codec.STRING.listOf())
                    .networkSynchronized(net.minecraft.network.codec.ByteBufCodecs.STRING_UTF8.apply(net.minecraft.network.codec.ByteBufCodecs.list())).build());
    public static final DeferredItem<net.minecraft.world.item.SwordItem> RITUAL_KNIFE = ITEMS.register("ritual_knife",
            () -> new net.minecraft.world.item.SwordItem(net.minecraft.world.item.Tiers.IRON, new Item.Properties()
                    .attributes(net.minecraft.world.item.SwordItem.createAttributes(net.minecraft.world.item.Tiers.IRON, 1, -1.8f))));
    public static final DeferredItem<com.repit.guidingwind.item.SoulFlaskItem> SOUL_FLASK = ITEMS.register("soul_flask",
            () -> new com.repit.guidingwind.item.SoulFlaskItem(new Item.Properties().stacksTo(1)));

    /** A captured creature: its entity id, its own name if it had one, and what it looked like. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<com.repit.guidingwind.item.Captured>> CAPTURED =
            COMPONENTS.register("captured", () -> DataComponentType.<com.repit.guidingwind.item.Captured>builder().persistent(com.repit.guidingwind.item.Captured.CODEC)
                    .networkSynchronized(com.repit.guidingwind.item.Captured.STREAM_CODEC).build());
    public static final DeferredItem<com.repit.guidingwind.item.WindLassoItem> WIND_LASSO = ITEMS.register("wind_lasso",
            () -> new com.repit.guidingwind.item.WindLassoItem(new Item.Properties().stacksTo(16)));
    public static final DeferredItem<com.repit.guidingwind.item.CapturedGuideItem> CAPTURED_GUIDE = ITEMS.register("captured_guide",
            () -> new com.repit.guidingwind.item.CapturedGuideItem(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)));

    public static final DeferredItem<GuidingCompassItem> GUIDING_COMPASS = ITEMS.register("guiding_compass",
            () -> new GuidingCompassItem(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC)));

    /** Wind streak. Velocity arguments carry the wind direction and speed. */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> WIND_STREAK =
            PARTICLES.register("wind_streak", () -> new SimpleParticleType(true));

    /** Glowing firefly, an alternative look for the guide (caves especially). */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> FIREFLY =
            PARTICLES.register("firefly", () -> new SimpleParticleType(true));

    /** Vanilla bubble sprites, for guides under water. */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> BUBBLE =
            PARTICLES.register("bubble", () -> new SimpleParticleType(true));
    /** Wind pack families: a dust ball rolling on the ground, a low mist wisp hovering over it. */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> DUST_BALL =
            PARTICLES.register("dust_ball", () -> new SimpleParticleType(true));
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> MIST =
            PARTICLES.register("mist", () -> new SimpleParticleType(true));

    /** Same streak drawn with Windy's own sprites. Registered only when Windy is installed (null otherwise). */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> WINDY_STREAK =
            net.neoforged.fml.ModList.get().isLoaded("windy")
                    ? PARTICLES.register("windy_streak", () -> new SimpleParticleType(true))
                    : null;

    /** Ablaze wind streak, used in hot dimensions (dimension type ultrawarm: the Nether and modded ones). */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> WIND_STREAK_FIRE =
            PARTICLES.register("wind_streak_fire", () -> new SimpleParticleType(true));

    /** Windy's sprites recoloured to fire at runtime (client/FireRecolorPack). Only when Windy is installed. */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> WINDY_STREAK_FIRE =
            WINDY_STREAK != null ? PARTICLES.register("windy_streak_fire", () -> new SimpleParticleType(true)) : null;

    /** Red footprint lying on the ground (Bestiary guides). Velocity x/z = heading, y = foot (+1 right, -1 left). */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> FOOTPRINT =
            PARTICLES.register("footprint", () -> new SimpleParticleType(true));

    private static final DeferredRegister<com.mojang.serialization.MapCodec<? extends net.neoforged.neoforge.common.conditions.ICondition>> CONDITIONS =
            DeferredRegister.create(net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.CONDITION_CODECS, GuidingWind.MODID);
    static {
        CONDITIONS.register("upgrade_enabled", () -> com.repit.guidingwind.item.UpgradeEnabledCondition.CODEC);
    }

    private static final DeferredRegister<net.minecraft.sounds.SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, GuidingWind.MODID);
    /** The gust: a calm, long breath of wind (assets/guidingwind/sounds/gust.ogg). */
    public static final net.neoforged.neoforge.registries.DeferredHolder<net.minecraft.sounds.SoundEvent, net.minecraft.sounds.SoundEvent> GUST_SOUND =
            SOUNDS.register("gust", () -> net.minecraft.sounds.SoundEvent.createVariableRangeEvent(GuidingWind.id("gust")));

    public static void register(IEventBus modBus) {
        SOUNDS.register(modBus);
        CONDITIONS.register(modBus);
        RECIPE_SERIALIZERS.register(modBus);
        LOOT_FUNCTIONS.register(modBus);
        ITEMS.register(modBus);
        BLOCKS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        COMPONENTS.register(modBus);
        PARTICLES.register(modBus);
    }

    private ModRegistry() {}
}
