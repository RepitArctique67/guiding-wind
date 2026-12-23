package com.repit.guidingwind.guide;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.target.CompassTarget;
import com.repit.guidingwind.value.BiomePreview;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Structures the player has stood in: their 3D preview in the book is open; the others show a black silhouette with a
 * lock (no spoilers), which can be opened for emeralds. Any structure of any mod: read from the world's own structure
 * starts at the player's position, once a second. Kept in the player's data, across deaths.
 */
public final class StructureVisits {
    private static final String TAG = "guidingwind_visited";

    public static int revealCost() {
        return ServerConfig.REVEAL_COST.get();
    }

    /** Whether the preview is locked for this player (not visited, and locking is on in the server config). */
    public static boolean locked(ServerPlayer player, String id) {
        return ServerConfig.LOCK_PREVIEWS.get() && !visited(player, id);
    }

    public static boolean visited(ServerPlayer player, String id) {
        return list(player).contains(StringTag.valueOf(id));
    }

    /** This dimension has been visited. Before 1.26.1 nobody wrote it down: a biome of it, that the Overworld has not, tells. */
    public static boolean visited(ServerPlayer player, ServerLevel level) {
        if (level.dimension() == Level.OVERWORLD || level == player.level() || !ServerConfig.LOCK_PREVIEWS.get())
            return true;
        if (visited(player, DIMENSION + level.dimension().location())) return true;
        var home = TargetCatalog.get(player.server.overworld());
        return TargetCatalog.get(level).all().stream()
                .anyMatch(t -> t.kind() == CompassTarget.Kind.BIOME
                        && !home.contains(t)
                        && visited(player, BiomePreview.PREFIX + t.id()));
    }

    private static final String DIMENSION = "dimension:";

    private static ListTag list(Player player) {
        return player.getPersistentData().getList(TAG, Tag.TAG_STRING);
    }

    private static void add(ServerPlayer player, String id) {
        ListTag l = list(player);
        l.add(StringTag.valueOf(id));
        player.getPersistentData().put(TAG, l);
    }

    /** Once a second, silently: a structure whose piece the player stands in becomes known (no message: it interrupted play). */
    public static void onTick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer player) || player.tickCount % 20 != 0) return;
        var level = player.serverLevel();
        var pos = player.blockPosition();
        String here = DIMENSION + level.dimension().location();
        if (!visited(player, here)) add(player, here);
        var manager = level.structureManager();
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (Structure structure : manager.getAllStructuresAt(pos).keySet()) {
            ResourceLocation id = registry.getKey(structure);
            if (id == null || visited(player, id.toString())) continue;
            if (!manager.getStructureWithPieceAt(pos, structure).isValid()) continue;
            add(player, id.toString());
        }
        // The biome the player stands in: its floating-island preview opens (same lock as the structures).
        level.getBiome(pos).unwrapKey().ifPresent(k -> {
            String id = BiomePreview.PREFIX + k.location();
            if (visited(player, id)) return;
            add(player, id);
        });
    }

    /**
     * Keeps all of Guiding Wind's player data after death (the player's data is not copied by default): visited
     * structures, tiers, bounty boards, constellations... every key starting with "guidingwind".
     */
    public static void onClone(PlayerEvent.Clone e) {
        CompoundTag old = e.getOriginal().getPersistentData(),
                now = e.getEntity().getPersistentData();
        for (String key : old.getAllKeys())
            if (key.startsWith(GuidingWind.MODID) && !now.contains(key))
                now.put(key, old.get(key).copy());
    }

    /** A structure or biome of this server: nothing else is worth paying for, or remembering. */
    private static boolean exists(ServerPlayer player, String id) {
        boolean biome = id.startsWith(BiomePreview.PREFIX);
        ResourceLocation rl = ResourceLocation.tryParse(biome ? id.substring(BiomePreview.PREFIX.length()) : id);
        return rl != null
                && player.registryAccess()
                        .registryOrThrow(biome ? Registries.BIOME : Registries.STRUCTURE)
                        .containsKey(rl);
    }

    /** The player pays to see a structure not visited yet. True if paid (in creative it takes what there is, and asks for nothing more). */
    public static boolean buyReveal(ServerPlayer player, String id) {
        if (visited(player, id)) return true;
        if (!exists(player, id)) return false;
        var inv = player.getInventory();
        if (!player.getAbilities().instabuild && inv.countItem(Items.EMERALD) < revealCost()) {
            player.displayClientMessage(
                    Component.translatable("message.guidingwind.reveal_no_emeralds", revealCost()), true);
            return false;
        }
        int left = revealCost();
        for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (!stack.is(Items.EMERALD)) continue;
            int take = Math.min(left, stack.getCount());
            stack.shrink(take);
            left -= take;
        }
        add(player, id);
        return true;
    }

    private StructureVisits() {}
}
