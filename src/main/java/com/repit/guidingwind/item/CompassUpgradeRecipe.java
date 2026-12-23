package com.repit.guidingwind.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.repit.guidingwind.registry.ModRegistry;
import java.util.Locale;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/**
 * Upgrades the Guiding Compass in a crafting table: the compass in the centre, surrounded by 8 of
 * the {@code ring} ingredient, gains {@code feature}. It stays the same compass: its other upgrades
 * and its target are kept, so upgrades add up in any order.
 * The mod itself uses bookmarks now; this stays for the packs that want a recipe around the compass.
 * JSON: {"type": "guidingwind:compass_upgrade", "feature": "nether", "ring": {"item": "minecraft:blaze_rod"}}.
 */
public class CompassUpgradeRecipe extends CustomRecipe {
    private final CompassFeature feature;
    private final Ingredient ring;

    public CompassUpgradeRecipe(CraftingBookCategory category, CompassFeature feature, Ingredient ring) {
        super(category);
        this.feature = feature;
        this.ring = ring;
    }

    public CompassFeature feature() {
        return feature;
    }

    public Ingredient ring() {
        return ring;
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        if (input.width() != 3 || input.height() != 3) return false;
        ItemStack centre = input.getItem(1, 1);
        if (!centre.is(ModRegistry.GUIDING_COMPASS.get()) || CompassFeature.has(centre, feature)) return false;
        for (int y = 0; y < 3; y++)
            for (int x = 0; x < 3; x++) {
                if (x == 1 && y == 1) continue;
                if (!ring.test(input.getItem(x, y))) return false;
            }
        return true;
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        ItemStack out = input.getItem(1, 1).copyWithCount(1);
        CompassFeature.add(out, feature);
        return out;
    }

    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        ItemStack out = new ItemStack(ModRegistry.GUIDING_COMPASS.get());
        out.set(ModRegistry.BOOK.get(), 1);
        CompassFeature.add(out, feature);
        return out;
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width >= 3 && height >= 3;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return ModRegistry.COMPASS_UPGRADE.get();
    }

    public static final class Serializer implements RecipeSerializer<CompassUpgradeRecipe> {
        private static final Codec<CompassFeature> FEATURE =
                Codec.STRING.xmap(s -> CompassFeature.valueOf(s.toUpperCase(Locale.ROOT)), f -> f.name()
                        .toLowerCase(Locale.ROOT));
        private static final MapCodec<CompassUpgradeRecipe> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                        CraftingBookCategory.CODEC
                                .fieldOf("category")
                                .orElse(CraftingBookCategory.EQUIPMENT)
                                .forGetter(CustomRecipe::category),
                        FEATURE.fieldOf("feature").forGetter(r -> r.feature),
                        Ingredient.CODEC_NONEMPTY.fieldOf("ring").forGetter(r -> r.ring))
                .apply(i, CompassUpgradeRecipe::new));
        private static final StreamCodec<RegistryFriendlyByteBuf, CompassUpgradeRecipe> STREAM_CODEC =
                StreamCodec.composite(
                        CraftingBookCategory.STREAM_CODEC,
                        CustomRecipe::category,
                        ByteBufCodecs.VAR_INT.map(o -> CompassFeature.values()[o], Enum::ordinal),
                        r -> r.feature,
                        Ingredient.CONTENTS_STREAM_CODEC,
                        r -> r.ring,
                        CompassUpgradeRecipe::new);

        @Override
        public MapCodec<CompassUpgradeRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, CompassUpgradeRecipe> streamCodec() {
            return STREAM_CODEC;
        }
    }
}
