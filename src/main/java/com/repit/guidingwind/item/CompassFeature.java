package com.repit.guidingwind.item;

import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.registry.ModRegistry;
import java.util.Locale;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

/**
 * Upgrades of the Guiding Compass. There is one compass; each upgrade is added to it, in any order,
 * and they add up: Nether (8 blaze rods around it), Bestiary (8 rotten flesh around it), Caves
 * (a lantern in the anvil), Stars (a nether star in the anvil: the rune in the night sky, echo fragments). Stored on the stack as a bit mask ({@link ModRegistry#UPGRADES}).
 * See {@link CommonConfig} to switch a feature off, or to give every feature to every compass.
 */
public enum CompassFeature {
    NETHER,
    BESTIARY,
    CAVES,
    STARS,
    GROUPS,
    ATLAS,
    DIVINATION,
    AIRCRAFT; // a bit each on the compass: only ever add at the end

    /** Chapters every compass opened before bookmarks had to be collected: a compass of that time keeps them. */
    private static final int BEFORE = 1 << 4 | 1 << 5 | 1 << 6 | 1 << 7;

    public static CompassFeature byName(String name) {
        for (CompassFeature f : values()) if (f.id().equals(name)) return f;
        return null;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The chapter of the book its bookmark opens. */
    public String chapter() {
        return switch (this) {
            case CAVES -> "cave_map";
            case STARS -> "astronomy";
            default -> id();
        };
    }

    /** Its bookmark can be made and found: bookmarks are wanted, the feature is on, and the mod it needs is there. */
    public boolean offered() {
        String mod =
                switch (this) {
                    case BESTIARY -> "fieldguide";
                    case ATLAS -> "surveyor";
                    case AIRCRAFT -> "simulated";
                    default -> null;
                };
        return CommonConfig.REQUIRE_UPGRADES.get()
                && enabled()
                && (mod == null || ModList.get().isLoaded(mod));
    }

    public static int offeredMask() {
        int m = 0;
        for (CompassFeature f : values()) if (f.offered()) m |= 1 << f.ordinal();
        return m;
    }

    public boolean enabled() {
        return switch (this) {
            case NETHER -> CommonConfig.NETHER.get();
            case BESTIARY -> CommonConfig.BESTIARY.get();
            case CAVES -> CommonConfig.CAVES.get();
            case STARS -> CommonConfig.ASTRONOMY.get();
            case GROUPS -> CommonConfig.GROUPS.get();
            case ATLAS -> CommonConfig.ATLAS.get();
            case DIVINATION -> CommonConfig.DIVINATION.get();
            case AIRCRAFT -> CommonConfig.AERONAUTICS.get();
        };
    }

    /** Can this player use the feature right now (enabled, and a compass in hand that has the upgrade, when required)? */
    public boolean allowedFor(Player player) {
        if (!enabled()) return false;
        if (!CommonConfig.REQUIRE_UPGRADES.get()) return true;
        // Creative: any Guiding Compass in hand has every enabled feature (tiers still have to be unlocked).
        if (player.getAbilities().instabuild
                && (player.getMainHandItem().getItem() instanceof GuidingCompassItem
                        || player.getOffhandItem().getItem() instanceof GuidingCompassItem)) return true;
        return has(player.getMainHandItem(), this) || has(player.getOffhandItem(), this);
    }

    public static int mask(ItemStack stack) {
        if (!(stack.getItem() instanceof GuidingCompassItem)) return 0;
        return stack.getOrDefault(ModRegistry.UPGRADES.get(), 0) | (stack.has(ModRegistry.BOOK.get()) ? 0 : BEFORE);
    }

    public static boolean has(ItemStack stack, CompassFeature f) {
        return f.in(mask(stack));
    }

    public static void add(ItemStack stack, CompassFeature f) {
        stack.set(ModRegistry.UPGRADES.get(), stack.getOrDefault(ModRegistry.UPGRADES.get(), 0) | (1 << f.ordinal()));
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
