package com.repit.guidingwind.guide;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
        return com.repit.guidingwind.config.ServerConfig.REVEAL_COST.get();
    }

    /** Whether the preview is locked for this player (not visited, and locking is on in the server config). */
    public static boolean locked(ServerPlayer player, String id) {
        return com.repit.guidingwind.config.ServerConfig.LOCK_PREVIEWS.get() && !visited(player, id);
    }

    public static boolean visited(ServerPlayer player, String id) {
        return list(player).contains(StringTag.valueOf(id));
    }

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
        var manager = level.structureManager();
        var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (Structure s : manager.getAllStructuresAt(pos).keySet()) {
            ResourceLocation id = registry.getKey(s);
            if (id == null || visited(player, id.toString())) continue;
            if (!manager.getStructureWithPieceAt(pos, s).isValid()) continue;
            add(player, id.toString());
        }
        // The biome the player stands in: its floating-island preview opens (same lock as the structures).
        level.getBiome(pos).unwrapKey().ifPresent(k -> {
            String id = com.repit.guidingwind.value.BiomePreview.PREFIX + k.location();
            if (visited(player, id)) return;
            add(player, id);
        });
    }

    /**
     * Keeps all of Guiding Wind's player data after death (the player's data is not copied by default): visited
     * structures, tiers, bounty boards, constellations... every key starting with "guidingwind".
     */
    public static void onClone(PlayerEvent.Clone e) {
        CompoundTag old = e.getOriginal().getPersistentData(), now = e.getEntity().getPersistentData();
        for (String key : old.getAllKeys()) if (key.startsWith(com.repit.guidingwind.GuidingWind.MODID) && !now.contains(key)) now.put(key, old.get(key).copy());
    }

    /** The player pays to see a structure not visited yet. True if paid (creative pays too, like the tiers). */
    public static boolean buyReveal(ServerPlayer player, String id) {
        if (visited(player, id)) return true;
        var inv = player.getInventory();
        if (inv.countItem(Items.EMERALD) < revealCost()) {
            player.displayClientMessage(Component.translatable("message.guidingwind.reveal_no_emeralds", revealCost()), true);
            return false;
        }
        int left = revealCost();
        for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.is(Items.EMERALD)) continue;
            int take = Math.min(left, s.getCount());
            s.shrink(take);
            left -= take;
        }
        add(player, id);
        return true;
    }

    private StructureVisits() {}
}
