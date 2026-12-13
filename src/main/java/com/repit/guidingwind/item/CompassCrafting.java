package com.repit.guidingwind.item;

import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.registry.ModRegistry;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.AnvilUpdateEvent;

/** Cave upgrade: the Guiding Compass and a lantern (or soul lantern) in an anvil. Same compass, its upgrades and target kept. */
public final class CompassCrafting {
    public static final int CAVE_UPGRADE_LEVELS = 5;

    public static void onAnvil(AnvilUpdateEvent e) {
        if (stars(e)) return;
        if (!CommonConfig.REQUIRE_UPGRADES.get() || !CompassFeature.CAVES.enabled()) return;
        ItemStack left = e.getLeft(), right = e.getRight();
        if (!left.is(ModRegistry.GUIDING_COMPASS.get()) || CompassFeature.has(left, CompassFeature.CAVES)
                || !(right.is(Items.LANTERN) || right.is(Items.SOUL_LANTERN))) return;
        ItemStack out = left.copyWithCount(1);
        CompassFeature.add(out, CompassFeature.CAVES);
        e.setOutput(out);
        e.setCost(CAVE_UPGRADE_LEVELS);
        e.setMaterialCost(1);
    }

    /** Stars upgrade: the compass and a nether star in an anvil (10 levels): the rune appears in the night sky. */
    private static boolean stars(AnvilUpdateEvent e) {
        if (!CommonConfig.REQUIRE_UPGRADES.get() || !CompassFeature.STARS.enabled()) return false;
        ItemStack left = e.getLeft();
        if (!left.is(ModRegistry.GUIDING_COMPASS.get()) || CompassFeature.has(left, CompassFeature.STARS) || !e.getRight().is(Items.NETHER_STAR)) return false;
        ItemStack out = left.copyWithCount(1);
        CompassFeature.add(out, CompassFeature.STARS);
        e.setOutput(out);
        e.setCost(10);
        e.setMaterialCost(1);
        return true;
    }

    private CompassCrafting() {}
}
