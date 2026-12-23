package com.repit.guidingwind.registry;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.block.SoulLanternBlock;
import com.repit.guidingwind.block.SoulLanternBlockEntity;
import com.repit.guidingwind.item.BookmarkItem;
import com.repit.guidingwind.item.Captured;
import com.repit.guidingwind.item.CapturedGuideItem;
import com.repit.guidingwind.item.CompassData;
import com.repit.guidingwind.item.CompassUpgradeRecipe;
import com.repit.guidingwind.item.GuidingCompassItem;
import com.repit.guidingwind.item.RandomBookmark;
import com.repit.guidingwind.item.SoulFlaskItem;
import com.repit.guidingwind.item.UpgradeEnabledCondition;
import com.repit.guidingwind.item.WindLassoItem;
import java.util.List;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Everything the mod adds to the game's registries: items, blocks, particles, sounds, item data.
 * These names are saved in worlds: never rename one.
 */
public final class ModRegistry {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(GuidingWind.MODID);
    private static final DeferredRegister<DataComponentType<?>> COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, GuidingWind.MODID);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(GuidingWind.MODID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, GuidingWind.MODID);
    /** Soul lantern post (placeholder model). */
    public static final DeferredBlock<SoulLanternBlock> SOUL_LANTERN = BLOCKS.register(
            "soul_lantern_post",
            () -> new SoulLanternBlock(BlockBehaviour.Properties.of()
                    .strength(2.0f)
                    .lightLevel(s -> 10)
                    .noOcclusion()
                    .sound(SoundType.LANTERN)));

    public static final DeferredItem<BlockItem> SOUL_LANTERN_ITEM = ITEMS.registerSimpleBlockItem(SOUL_LANTERN);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SoulLanternBlockEntity>> SOUL_LANTERN_BE =
            BLOCK_ENTITIES.register("soul_lantern_post", () -> BlockEntityType.Builder.of(
                            SoulLanternBlockEntity::new, SOUL_LANTERN.get())
                    .build(null));
    private static final DeferredRegister<ParticleType<?>> PARTICLES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, GuidingWind.MODID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<CompassData>> COMPASS_DATA =
            COMPONENTS.register("compass_data", () -> DataComponentType.<CompassData>builder()
                    .persistent(CompassData.CODEC)
                    .networkSynchronized(CompassData.STREAM_CODEC)
                    .build());

    /** Upgrades added to the compass (bit mask of item/CompassFeature): Nether, Bestiary, Caves. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> UPGRADES =
            COMPONENTS.register("upgrades", () -> DataComponentType.<Integer>builder()
                    .persistent(Codec.INT)
                    .networkSynchronized(ByteBufCodecs.VAR_INT)
                    .build());

    /** A compass made since bookmarks are collected (its value: the version of the book). One without it keeps every chapter it opened before. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> BOOK =
            COMPONENTS.register("book", () -> DataComponentType.<Integer>builder()
                    .persistent(Codec.INT)
                    .networkSynchronized(ByteBufCodecs.VAR_INT)
                    .build());
    /** The chapter written on a bookmark (CompassFeature's name, lower case). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<String>> CHAPTER =
            COMPONENTS.register("chapter", () -> DataComponentType.<String>builder()
                    .persistent(Codec.STRING)
                    .networkSynchronized(ByteBufCodecs.STRING_UTF8)
                    .build());

    public static final DeferredItem<BookmarkItem> BOOKMARK = ITEMS.register(
            "bookmark",
            () -> new BookmarkItem(new Item.Properties().stacksTo(16).rarity(Rarity.UNCOMMON)));
    private static final DeferredRegister<LootItemFunctionType<?>> LOOT_FUNCTIONS =
            DeferredRegister.create(Registries.LOOT_FUNCTION_TYPE, GuidingWind.MODID);
    public static final DeferredHolder<LootItemFunctionType<?>, LootItemFunctionType<RandomBookmark>> RANDOM_BOOKMARK =
            LOOT_FUNCTIONS.register("random_bookmark", () -> new LootItemFunctionType<>(RandomBookmark.CODEC));

    private static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, GuidingWind.MODID);
    /** Crafting-table upgrade of the compass (item/CompassUpgradeRecipe). */
    public static final DeferredHolder<RecipeSerializer<?>, CompassUpgradeRecipe.Serializer> COMPASS_UPGRADE =
            RECIPE_SERIALIZERS.register("compass_upgrade", CompassUpgradeRecipe.Serializer::new);

    /** Soul held by a soul flask (divination). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> SOUL =
            COMPONENTS.register("soul", () -> DataComponentType.<Integer>builder()
                    .persistent(Codec.INT)
                    .networkSynchronized(ByteBufCodecs.VAR_INT)
                    .build());
    /** Echo fragments kept on the compass (astronomy). */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> ECHO =
            COMPONENTS.register("echo", () -> DataComponentType.<Integer>builder()
                    .persistent(Codec.INT)
                    .networkSynchronized(ByteBufCodecs.VAR_INT)
                    .build());
    /** The constellations that gave those fragments, oldest first. A fragment won before they were written has none: {@link #ECHO} is the count. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<List<String>>> ECHO_NAMES =
            COMPONENTS.register("echo_names", () -> DataComponentType.<List<String>>builder()
                    .persistent(Codec.STRING.listOf())
                    .networkSynchronized(ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()))
                    .build());

    public static final DeferredItem<SwordItem> RITUAL_KNIFE = ITEMS.register(
            "ritual_knife",
            () -> new SwordItem(
                    Tiers.IRON, new Item.Properties().attributes(SwordItem.createAttributes(Tiers.IRON, 1, -1.8f))));
    public static final DeferredItem<SoulFlaskItem> SOUL_FLASK =
            ITEMS.register("soul_flask", () -> new SoulFlaskItem(new Item.Properties().stacksTo(1)));

    /** A captured creature: its entity id, its own name if it had one, and what it looked like. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Captured>> CAPTURED =
            COMPONENTS.register("captured", () -> DataComponentType.<Captured>builder()
                    .persistent(Captured.CODEC)
                    .networkSynchronized(Captured.STREAM_CODEC)
                    .build());

    public static final DeferredItem<WindLassoItem> WIND_LASSO =
            ITEMS.register("wind_lasso", () -> new WindLassoItem(new Item.Properties().stacksTo(16)));
    public static final DeferredItem<CapturedGuideItem> CAPTURED_GUIDE = ITEMS.register(
            "captured_guide",
            () -> new CapturedGuideItem(new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)));

    public static final DeferredItem<GuidingCompassItem> GUIDING_COMPASS = ITEMS.register(
            "guiding_compass",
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
            ModList.get().isLoaded("windy")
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

    private static final DeferredRegister<MapCodec<? extends ICondition>> CONDITIONS =
            DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS, GuidingWind.MODID);

    static {
        CONDITIONS.register("upgrade_enabled", () -> UpgradeEnabledCondition.CODEC);
    }

    private static final DeferredRegister<SoundEvent> SOUNDS =
            DeferredRegister.create(Registries.SOUND_EVENT, GuidingWind.MODID);
    /** The gust: a calm, long breath of wind (assets/guidingwind/sounds/gust.ogg). */
    public static final DeferredHolder<SoundEvent, SoundEvent> GUST_SOUND =
            SOUNDS.register("gust", () -> SoundEvent.createVariableRangeEvent(GuidingWind.id("gust")));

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
