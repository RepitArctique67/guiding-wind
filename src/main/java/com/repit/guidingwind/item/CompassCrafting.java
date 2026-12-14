package com.repit.guidingwind.item;

import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.registry.ModRegistry;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.event.AnvilUpdateEvent;

/**
 * Anvil upgrades of the Guiding Compass: the compass on the left, a material on the right. Same compass, its upgrades and target kept.
 * The list is also read by the JEI plugin (compat/JeiCompat), so a new entry here shows up there by itself.
 */
public final class CompassCrafting {
    public static final int CAVE_UPGRADE_LEVELS = 5;

    /** One anvil upgrade: the feature it adds, the material, the level cost. */
    public record AnvilUpgrade(CompassFeature feature, Ingredient material, int levels) {
        /** False when the upgrades are off in the config: then the anvil does nothing and JEI shows nothing. */
        public boolean active() {
            return CommonConfig.REQUIRE_UPGRADES.get() && feature.enabled();
        }

        public ItemStack result(ItemStack compass) {
            ItemStack out = compass.copyWithCount(1);
            CompassFeature.add(out, feature);
            return out;
        }
    }

    public static final List<AnvilUpgrade> ANVIL_UPGRADES = List.of(
            new AnvilUpgrade(CompassFeature.STARS, Ingredient.of(Items.NETHER_STAR), 10),               // the rune appears in the night sky
            new AnvilUpgrade(CompassFeature.CAVES, Ingredient.of(Items.LANTERN, Items.SOUL_LANTERN), CAVE_UPGRADE_LEVELS));

    public static void onAnvil(AnvilUpdateEvent e) {
        ItemStack left = e.getLeft();
        if (!left.is(ModRegistry.GUIDING_COMPASS.get())) return;
        for (AnvilUpgrade u : ANVIL_UPGRADES) {
            if (!u.active() || CompassFeature.has(left, u.feature()) || !u.material().test(e.getRight())) continue;
            e.setOutput(u.result(left));
            e.setCost(u.levels());
            e.setMaterialCost(1);
            return;
        }
    }

    private CompassCrafting() {}
}
