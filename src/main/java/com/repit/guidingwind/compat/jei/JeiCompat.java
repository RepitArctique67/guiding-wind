package com.repit.guidingwind.compat.jei;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.item.CompassCrafting;
import com.repit.guidingwind.item.CompassUpgradeRecipe;
import com.repit.guidingwind.registry.ModRegistry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.RecipeTypes;
import mezz.jei.api.recipe.vanilla.IJeiAnvilRecipe;
import mezz.jei.api.registration.IRecipeRegistration;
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
 * Optional JEI compat, loaded by JEI only (never touched without it). Shows the compass upgrades that JEI cannot read by itself:
 * the crafting-table rings (custom recipe type, read from the loaded recipes, so data packs and the config are followed)
 * and the anvil upgrades (CompassCrafting.ANVIL_UPGRADES).
 */
@JeiPlugin
public final class JeiCompat implements IModPlugin {
    private static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath(GuidingWind.MODID, "jei");

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        ItemStack compass = new ItemStack(ModRegistry.GUIDING_COMPASS.get());

        // Crafting table: the compass in the middle, the ring material all around.
        List<RecipeHolder<CraftingRecipe>> rings = new ArrayList<>();
        var level = Minecraft.getInstance().level;
        if (level != null) {
            for (var holder : level.getRecipeManager().getRecipes()) {
                if (!(holder.value() instanceof CompassUpgradeRecipe r)) continue;
                NonNullList<Ingredient> grid = NonNullList.withSize(9, r.ring());
                grid.set(4, Ingredient.of(compass));
                var shown = new ShapedRecipe("", CraftingBookCategory.EQUIPMENT, new ShapedRecipePattern(3, 3, grid, java.util.Optional.empty()),
                        r.getResultItem(level.registryAccess()));
                rings.add(new RecipeHolder<>(holder.id(), shown));
            }
        }
        registration.addRecipes(RecipeTypes.CRAFTING, rings);

        // Anvil: the compass on the left, the material on the right.
        List<IJeiAnvilRecipe> anvil = new ArrayList<>();
        var factory = registration.getVanillaRecipeFactory();
        for (CompassCrafting.AnvilUpgrade u : CompassCrafting.ANVIL_UPGRADES) {
            if (!u.active()) continue;
            anvil.add(factory.createAnvilRecipe(compass, Arrays.asList(u.material().getItems()), List.of(u.result(compass)),
                    ResourceLocation.fromNamespaceAndPath(GuidingWind.MODID, "anvil/" + u.feature().name().toLowerCase(Locale.ROOT))));
        }
        registration.addRecipes(RecipeTypes.ANVIL, anvil);
        GuidingWind.LOGGER.info("JEI: {} compass ring recipe(s), {} anvil upgrade(s) shown", rings.size(), anvil.size());
    }
}
