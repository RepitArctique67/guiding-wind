package com.repit.guidingwind.client.screen;

import com.repit.guidingwind.target.CompassTarget;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ItemLike;

/**
 * Icon for a target row. Keyword table on the id path, first match wins; extend with
 * {@link #register} (other mods or later features can add their own).
 */
public final class TargetIcons {
    private static final Map<String, ItemLike> KEYWORDS = new LinkedHashMap<>();

    static {
        register("village", Items.BELL);
        register("pillager", Items.CROSSBOW);
        register("mansion", Items.TOTEM_OF_UNDYING);
        register("monument", Items.PRISMARINE_SHARD);
        register("stronghold", Items.ENDER_EYE);
        register("fortress", Items.NETHER_BRICK);
        register("bastion", Items.GILDED_BLACKSTONE);
        register("end_city", Items.PURPUR_BLOCK);
        register("ancient_city", Items.SCULK_CATALYST);
        register("trial", Items.TRIAL_KEY);
        register("shipwreck", Items.OAK_BOAT);
        register("ruined_portal", Items.OBSIDIAN);
        register("igloo", Items.SNOW_BLOCK);
        register("pyramid", Items.SANDSTONE);
        register("temple", Items.MOSSY_COBBLESTONE);
        register("swamp_hut", Items.CAULDRON);
        register("mineshaft", Items.RAIL);
        register("trail_ruins", Items.BRUSH);
        register("ocean_ruin", Items.SUSPICIOUS_SAND);
        register("buried_treasure", Items.MAP);
        register("dungeon", Items.SPAWNER);
        register("tower", Items.STONE_BRICKS);
        register("ocean", Items.KELP);
        register("river", Items.WATER_BUCKET);
        register("beach", Items.SAND);
        register("desert", Items.CACTUS);
        register("badlands", Items.TERRACOTTA);
        register("jungle", Items.JUNGLE_SAPLING);
        register("cherry", Items.CHERRY_SAPLING);
        register("birch", Items.BIRCH_SAPLING);
        register("dark_forest", Items.DARK_OAK_SAPLING);
        register("taiga", Items.SPRUCE_SAPLING);
        register("forest", Items.OAK_SAPLING);
        register("savanna", Items.ACACIA_SAPLING);
        register("swamp", Items.LILY_PAD);
        register("mangrove", Items.MANGROVE_PROPAGULE);
        register("mushroom", Items.RED_MUSHROOM);
        register("snow", Items.SNOWBALL);
        register("frozen", Items.ICE);
        register("ice", Items.PACKED_ICE);
        register("peak", Items.STONE);
        register("mountain", Items.STONE);
        register("cave", Items.POINTED_DRIPSTONE);
        register("deep_dark", Items.SCULK);
        register("nether", Items.NETHERRACK);
        register("crimson", Items.CRIMSON_FUNGUS);
        register("warped", Items.WARPED_FUNGUS);
        register("soul", Items.SOUL_SAND);
        register("basalt", Items.BASALT);
        register("end", Items.END_STONE);
        register("plains", Items.SHORT_GRASS);
        register("meadow", Items.CORNFLOWER);
    }

    public static void register(String keyword, ItemLike icon) {
        KEYWORDS.put(keyword, icon);
    }

    public static ItemStack icon(CompassTarget target) {
        String path = target.id().getPath();
        for (Map.Entry<String, ItemLike> e : KEYWORDS.entrySet()) {
            if (path.contains(e.getKey())) return new ItemStack(e.getValue());
        }
        return new ItemStack(
                switch (target.kind()) {
                    case STRUCTURE -> Items.FILLED_MAP;
                    case STRUCTURE_TAG -> Items.BOOKSHELF;
                    case BIOME -> Items.GRASS_BLOCK;
                    case BIOME_TAG -> Items.MOSS_BLOCK;
                });
    }

    private TargetIcons() {}
}
