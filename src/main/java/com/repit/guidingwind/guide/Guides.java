package com.repit.guidingwind.guide;

import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.item.Captured;
import com.repit.guidingwind.network.GuideAccessPayload;
import com.repit.guidingwind.registry.ModRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The guides a player has: posters on the board of the book's Guides tab. Each holds a creature (its entity id, or a
 * model in creative), what it looked like when captured, and what the player gave it: a name, a story, a price (not used
 * yet), its settings, an item to hold. Made in creative, or by capturing a creature; packaged into an item to give or
 * sell, and back on the board when that item is used. Kept in the player's data, across deaths.
 */
public final class Guides {
    private static final String TAG = "guidingwind_guides";
    /** Longest name, story and settings accepted from a player. */
    private static final int NAME = 32, LORE = 400, SETTINGS = 4000;

    private static ListTag list(ServerPlayer player) {
        ListTag list = player.getPersistentData().getList(TAG, Tag.TAG_COMPOUND);
        // earned before posters had keys
        for (Tag t : list) if (t instanceof CompoundTag c && !c.contains("key")) c.putString("key", key());
        return list;
    }

    private static void save(ServerPlayer player, ListTag l) {
        player.getPersistentData().put(TAG, l);
        sync(player);
    }

    private static String key() {
        return Long.toString(ThreadLocalRandom.current().nextLong() & Long.MAX_VALUE, 36);
    }

    /** The creatures of the posters, each once. */
    public static List<String> owned(ServerPlayer player) {
        List<String> out = new ArrayList<>();
        for (Tag t : list(player))
            if (t instanceof CompoundTag c && !out.contains(c.getString("id"))) out.add(c.getString("id"));
        return out;
    }

    public static boolean has(ServerPlayer player, String id) {
        return owned(player).contains(id);
    }

    private static CompoundTag find(ListTag l, String key) {
        for (Tag t : l) if (t instanceof CompoundTag c && c.getString("key").equals(key)) return c;
        return null;
    }

    /** A new poster for this creature; returns its key. */
    public static String give(ServerPlayer player, String id, String name, CompoundTag look) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        if (!name.isEmpty()) tag.putString("name", name);
        if (!look.isEmpty()) tag.put("look", look);
        return add(player, tag);
    }

    /** A poster back on the board (from a package), under a new key. */
    public static String add(ServerPlayer player, CompoundTag poster) {
        CompoundTag tag = poster.copy();
        tag.putString("key", key());
        ListTag l = list(player);
        l.add(tag);
        save(player, l);
        return tag.getString("key");
    }

    public static boolean take(ServerPlayer player, String id) {
        ListTag owned = list(player);
        List<CompoundTag> gone = new ArrayList<>();
        for (Tag t : owned)
            if (t instanceof CompoundTag tag
                    && (tag.getString("id").equals(id) || tag.getString("key").equals(id))) gone.add(tag);
        if (gone.isEmpty()) return false;
        owned.removeAll(gone);
        save(player, owned);
        gone.forEach(c -> giveBack(player, held(player, c)));
        return true;
    }

    /** What the book asks for a poster: create (creative), edit, hold, pack, delete. */
    public static void act(ServerPlayer player, String action, String key, CompoundTag data) {
        boolean creative = player.getAbilities().instabuild;
        ListTag owned = list(player);
        if (action.equals("create")) {
            if (creative) give(player, "minecraft:fox", "", new CompoundTag());
            return;
        }
        CompoundTag tag = find(owned, key);
        if (tag == null) return;
        switch (action) {
            case "edit" -> {
                if (data.contains("name")) tag.putString("name", clip(data.getString("name"), NAME));
                if (data.contains("lore")) tag.putString("lore", clip(data.getString("lore"), LORE));
                if (data.contains("price")) tag.putInt("price", Math.max(0, data.getInt("price")));
                if (data.contains("guide")) tag.putString("guide", clip(data.getString("guide"), SETTINGS));
                if (data.contains("places")) { // where it may lead; none named: everywhere
                    List<String> ok = new ArrayList<>();
                    for (String p : data.getString("places").split(","))
                        if (PLACES.contains(p.trim()) && !ok.contains(p.trim())) ok.add(p.trim());
                    if (ok.isEmpty() || ok.size() == PLACES.size()) tag.remove("places");
                    else tag.putString("places", String.join(",", ok));
                }
                // another creature or a model: creative only
                if (data.contains("id") && creative && ResourceLocation.tryParse(data.getString("id")) != null) {
                    tag.putString("id", data.getString("id"));
                    tag.remove("look");
                }
            }
            case "hold" -> hold(player, tag, data, creative);
            case "pack" -> {
                owned.remove(tag);
                ItemStack out = new ItemStack(ModRegistry.CAPTURED_GUIDE.get());
                out.set(
                        ModRegistry.CAPTURED.get(),
                        new Captured(tag.getString("id"), tag.getString("name"), tag.getCompound("look"), tag));
                if (!player.getInventory().add(out)) player.drop(out, false);
            }
            case "delete" -> {
                if (unknownHeld(player, tag)) return;
                owned.remove(tag);
                giveBack(player, held(player, tag));
            }
            default -> {
                return;
            }
        }
        save(player, owned);
    }

    /** It holds an item of a mod that is not installed now: kept as it is, so that it comes back with the mod. */
    private static boolean unknownHeld(ServerPlayer player, CompoundTag tag) {
        if (!tag.contains("held")
                || tag.getCompound("held").isEmpty()
                || !held(player, tag).isEmpty()
                || player.getAbilities().instabuild) return false;
        player.displayClientMessage(
                Component.translatable(
                        "message.guidingwind.guide_holds_missing",
                        tag.getCompound("held").getString("id")),
                true);
        return true;
    }

    private static ItemStack held(ServerPlayer player, CompoundTag tag) {
        return tag.contains("held")
                ? ItemStack.parseOptional(player.registryAccess(), tag.getCompound("held"))
                : ItemStack.EMPTY;
    }

    /** The item a guide held returns to the player (in creative it was only a copy). */
    private static void giveBack(ServerPlayer player, ItemStack item) {
        if (!player.getAbilities().instabuild
                && !item.isEmpty()
                && !player.getInventory().add(item)) player.drop(item, false);
    }

    /** An item to hold: in survival given from the inventory (the one held before comes back), in creative any item. */
    private static void hold(ServerPlayer player, CompoundTag tag, CompoundTag data, boolean creative) {
        var reg = player.registryAccess();
        if (unknownHeld(player, tag)) return;
        ItemStack before = held(player, tag);
        ItemStack now = ItemStack.EMPTY;
        if (data.contains("slot")) {
            int slot = data.getInt("slot");
            if (slot < 0 || slot >= player.getInventory().getContainerSize()) return;
            ItemStack from = player.getInventory().getItem(slot);
            if (from.isEmpty()) return;
            now = creative ? from.copyWithCount(1) : from.split(1);
        } else if (data.contains("item") && creative) {
            ResourceLocation id = ResourceLocation.tryParse(data.getString("item"));
            if (id != null) now = new ItemStack(BuiltInRegistries.ITEM.get(id));
        }
        giveBack(player, before);
        if (now.isEmpty()) tag.remove("held");
        else tag.put("held", now.save(reg));
    }

    /** The four kinds of place a guide may be kept to. */
    public static final List<String> PLACES = List.of("outdoor", "cave", "water", "hot");

    private static final String STARTERS = "guidingwind_starters";

    /**
     * The first time a player joins: four guides to begin with, one for each kind of place, to show how they work. A fox on
     * the ground, an allay under a roof (it lights the dark), a dolphin in the water, a strider in the Nether (it walks on lava).
     */
    public static void starters(ServerPlayer player) {
        var data = player.getPersistentData();
        if (data.getBoolean(STARTERS)) return;
        data.putBoolean(STARTERS, true);
        starter(
                player,
                "minecraft:fox",
                "outdoor",
                "starter.fox",
                "{\"nearest\":4.0,\"farthest\":12.0,\"faster\":1.15,\"liveliness\":1.2,\"size\":1.0}");
        starter(
                player,
                "minecraft:allay",
                "cave",
                "starter.allay",
                "{\"moves\":[\"glide\"],\"nearest\":3.0,\"farthest\":10.0,\"faster\":1.1,\"liveliness\":1.4,\"size\":1.2,\"light\":12}");
        starter(
                player,
                "minecraft:dolphin",
                "water",
                "starter.dolphin",
                "{\"moves\":[\"swim\"],\"nearest\":4.0,\"farthest\":14.0,\"faster\":1.3,\"liveliness\":1.6,\"size\":0.8}");
        starter(
                player,
                "minecraft:strider",
                "hot",
                "starter.strider",
                "{\"moves\":[\"lava_walk\"],\"nearest\":4.0,\"farthest\":12.0,\"faster\":1.05,\"liveliness\":0.8,\"size\":0.7}");
    }

    private static void starter(ServerPlayer player, String id, String place, String key, String settings) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        // named on the server: in its language
        tag.putString(
                "name", Component.translatable("guidingwind." + key + ".name").getString());
        tag.putString(
                "lore", Component.translatable("guidingwind." + key + ".lore").getString());
        tag.putString("places", place);
        tag.putString("guide", settings);
        tag.putString("key", key());
        ListTag l = list(player);
        l.add(tag);
        player.getPersistentData().put(TAG, l);
    }

    private static String clip(String s, int most) {
        return s.length() > most ? s.substring(0, most) : s;
    }

    /** The player's side learns its posters, and what it may show. */
    public static void sync(ServerPlayer player) {
        List<CompoundTag> posters = new ArrayList<>();
        for (Tag t : list(player)) if (t instanceof CompoundTag tag) posters.add(tag);
        PacketDistributor.sendToPlayer(
                player,
                new GuideAccessPayload(
                        posters,
                        List.copyOf(ServerConfig.FREE_GUIDES.get()),
                        List.copyOf(ServerConfig.LOCKED_GUIDES.get()),
                        ServerConfig.GUIDE_TWEAKS.get()));
    }

    private Guides() {}
}
