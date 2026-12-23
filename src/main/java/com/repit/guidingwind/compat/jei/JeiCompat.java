package com.repit.guidingwind.compat.jei;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.item.CompassUpgradeRecipe;
import com.repit.guidingwind.registry.ModRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.registration.ISubtypeRegistration;
import net.minecraft.client.Minecraft;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;

/**
 * Optional JEI compat, loaded by JEI only (never touched without it): tells the bookmarks apart, and shows the recipes around the
 * compass that a pack may add (custom recipe type, read from the loaded recipes, so data packs and the config are followed).
 */
@JeiPlugin
public final class JeiCompat implements IModPlugin {
    private static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath(GuidingWind.MODID, "jei");

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    /** Each bookmark is a thing of its own, with its own recipe. */
    @Override
    public void registerItemSubtypes(ISubtypeRegistration registration) {
        registration.registerSubtypeInterpreter(
                ModRegistry.BOOKMARK.get(), (stack, context) -> stack.getOrDefault(ModRegistry.CHAPTER.get(), ""));
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        ItemStack compass = new ItemStack(ModRegistry.GUIDING_COMPASS.get());

        // Crafting table: the compass in the middle, the ring material all around.
        List<RecipeHolder<CraftingRecipe>> rings = new ArrayList<>();
        var level = Minecraft.getInstance().level;
        if (level != null) {
            for (var holder : level.getRecipeManager().getRecipes()) {
                if (!(holder.value() instanceof CompassUpgradeRecipe recipe)) continue;
                NonNullList<Ingredient> grid = NonNullList.withSize(9, recipe.ring());
                grid.set(4, Ingredient.of(compass));
                var shown = new ShapedRecipe(
                        "",
                        CraftingBookCategory.EQUIPMENT,
                        new ShapedRecipePattern(3, 3, grid, Optional.empty()),
                        recipe.getResultItem(level.registryAccess()));
                rings.add(new RecipeHolder<>(holder.id(), shown));
            }
        }
        registration.addRecipes(RecipeTypes.CRAFTING, rings);

        GuidingWind.LOGGER.info("JEI: {} compass ring recipe(s) shown", rings.size());
    }
}
