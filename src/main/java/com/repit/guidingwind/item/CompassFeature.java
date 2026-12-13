package com.repit.guidingwind.item;

import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.registry.ModRegistry;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * Upgrades of the Guiding Compass. There is one compass; each upgrade is added to it, in any order,
 * and they add up: Nether (8 blaze rods around it), Bestiary (8 rotten flesh around it), Caves
 * (a lantern in the anvil), Stars (a nether star in the anvil: the rune in the night sky, echo fragments). Stored on the stack as a bit mask ({@link ModRegistry#UPGRADES}).
 * See {@link CommonConfig} to switch a feature off, or to give every feature to every compass.
 */
public enum CompassFeature {
    NETHER, BESTIARY, CAVES, STARS;

    public boolean enabled() {
        return switch (this) {
            case NETHER -> CommonConfig.NETHER.get();
            case BESTIARY -> CommonConfig.BESTIARY.get();
            case CAVES -> CommonConfig.CAVES.get();
            case STARS -> CommonConfig.ASTRONOMY.get();
        };
    }

    /** Can this player use the feature right now (enabled, and a compass in hand that has the upgrade, when required)? */
    public boolean allowedFor(Player player) {
        if (!enabled()) return false;
        if (!CommonConfig.REQUIRE_UPGRADES.get()) return true;
        // Creative: any Guiding Compass in hand has every enabled feature (tiers still have to be unlocked).
        if (player.getAbilities().instabuild && (player.getMainHandItem().getItem() instanceof GuidingCompassItem
                || player.getOffhandItem().getItem() instanceof GuidingCompassItem)) return true;
        return has(player.getMainHandItem(), this) || has(player.getOffhandItem(), this);
    }

    public static int mask(ItemStack stack) {
        return stack.getItem() instanceof GuidingCompassItem ? stack.getOrDefault(ModRegistry.UPGRADES.get(), 0) : 0;
    }

    public static boolean has(ItemStack stack, CompassFeature f) {
        return f.in(mask(stack));
    }

    public static void add(ItemStack stack, CompassFeature f) {
        stack.set(ModRegistry.UPGRADES.get(), mask(stack) | (1 << f.ordinal()));
    }

    /** Bit mask of the features this player may use (sent to the grimoire). */
    public static int mask(Player player) {
        int m = 0;
        for (CompassFeature f : values()) if (f.allowedFor(player)) m |= 1 << f.ordinal();
        return m;
    }

    public boolean in(int mask) {
        return (mask & (1 << ordinal())) != 0;
    }

    /** The Nether and any roofed or hot dimension (modded ones included): needs the Nether feature. */
    public static boolean netherLike(Level level) {
        return level.dimensionType().hasCeiling() || level.dimensionType().ultraWarm();
    }
}
