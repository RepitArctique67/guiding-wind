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
        ListTag l = player.getPersistentData().getList(TAG, Tag.TAG_COMPOUND);
        for (Tag t : l)
            if (t instanceof CompoundTag c && !c.contains("key"))
                c.putString("key", key()); // earned before posters had keys
        return l;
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
        CompoundTag c = new CompoundTag();
        c.putString("id", id);
        if (!name.isEmpty()) c.putString("name", name);
        if (!look.isEmpty()) c.put("look", look);
        return add(player, c);
    }

    /** A poster back on the board (from a package), under a new key. */
    public static String add(ServerPlayer player, CompoundTag poster) {
        CompoundTag c = poster.copy();
        c.putString("key", key());
        ListTag l = list(player);
        l.add(c);
        save(player, l);
        return c.getString("key");
    }

    public static boolean take(ServerPlayer player, String id) {
        ListTag l = list(player);
        List<CompoundTag> gone = new ArrayList<>();
        for (Tag t : l)
            if (t instanceof CompoundTag c
                    && (c.getString("id").equals(id) || c.getString("key").equals(id))) gone.add(c);
        if (gone.isEmpty()) return false;
        l.removeAll(gone);
        save(player, l);
        gone.forEach(c -> giveBack(player, held(player, c)));
        return true;
    }

    /** What the book asks for a poster: create (creative), edit, hold, pack, delete. */
    public static void act(ServerPlayer player, String action, String key, CompoundTag data) {
        boolean creative = player.getAbilities().instabuild;
        ListTag l = list(player);
        if (action.equals("create")) {
            if (creative) give(player, "minecraft:fox", "", new CompoundTag());
            return;
        }
        CompoundTag c = find(l, key);
        if (c == null) return;
        switch (action) {
            case "edit" -> {
                if (data.contains("name")) c.putString("name", clip(data.getString("name"), NAME));
                if (data.contains("lore")) c.putString("lore", clip(data.getString("lore"), LORE));
                if (data.contains("price")) c.putInt("price", Math.max(0, data.getInt("price")));
                if (data.contains("guide")) c.putString("guide", clip(data.getString("guide"), SETTINGS));
                if (data.contains("places")) { // where it may lead; none named: everywhere
                    List<String> ok = new ArrayList<>();
                    for (String p : data.getString("places").split(","))
                        if (PLACES.contains(p.trim()) && !ok.contains(p.trim())) ok.add(p.trim());
                    if (ok.isEmpty() || ok.size() == PLACES.size()) c.remove("places");
                    else c.putString("places", String.join(",", ok));
                }
                if (data.contains("id")
                        && creative
                        && ResourceLocation.tryParse(data.getString("id"))
                                != null) { // another creature or a model: creative only
                    c.putString("id", data.getString("id"));
                    c.remove("look");
                }
            }
            case "hold" -> hold(player, c, data, creative);
            case "pack" -> {
                l.remove(c);
                ItemStack out = new ItemStack(ModRegistry.CAPTURED_GUIDE.get());
                out.set(
                        ModRegistry.CAPTURED.get(),
                        new Captured(c.getString("id"), c.getString("name"), c.getCompound("look"), c));
                if (!player.getInventory().add(out)) player.drop(out, false);
            }
            case "delete" -> {
                if (unknownHeld(player, c)) return;
                l.remove(c);
                giveBack(player, held(player, c));
            }
            default -> {
                return;
            }
        }
        save(player, l);
    }

    /** It holds an item of a mod that is not installed now: kept as it is, so that it comes back with the mod. */
    private static boolean unknownHeld(ServerPlayer player, CompoundTag c) {
        if (!c.contains("held")
                || c.getCompound("held").isEmpty()
                || !held(player, c).isEmpty()
                || player.getAbilities().instabuild) return false;
        player.displayClientMessage(
                Component.translatable(
                        "message.guidingwind.guide_holds_missing",
                        c.getCompound("held").getString("id")),
                true);
        return true;
    }

    private static ItemStack held(ServerPlayer player, CompoundTag c) {
        return c.contains("held")
                ? ItemStack.parseOptional(player.registryAccess(), c.getCompound("held"))
                : ItemStack.EMPTY;
    }

    /** The item a guide held returns to the player (in creative it was only a copy). */
    private static void giveBack(ServerPlayer player, ItemStack item) {
        if (!player.getAbilities().instabuild
                && !item.isEmpty()
                && !player.getInventory().add(item)) player.drop(item, false);
    }

    /** An item to hold: in survival given from the inventory (the one held before comes back), in creative any item. */
    private static void hold(ServerPlayer player, CompoundTag c, CompoundTag data, boolean creative) {
        var reg = player.registryAccess();
        if (unknownHeld(player, c)) return;
        ItemStack before = held(player, c);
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
        if (now.isEmpty()) c.remove("held");
        else c.put("held", now.save(reg));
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
        CompoundTag c = new CompoundTag();
        c.putString("id", id);
        c.putString(
                "name",
                Component.translatable("guidingwind." + key + ".name")
                        .getString()); // named on the server: in its language
        c.putString(
                "lore", Component.translatable("guidingwind." + key + ".lore").getString());
        c.putString("places", place);
        c.putString("guide", settings);
        c.putString("key", key());
        ListTag l = list(player);
        l.add(c);
        player.getPersistentData().put(TAG, l);
    }

    private static String clip(String s, int most) {
        return s.length() > most ? s.substring(0, most) : s;
    }

    /** The player's side learns its posters, and what it may show. */
    public static void sync(ServerPlayer player) {
        List<CompoundTag> posters = new ArrayList<>();
        for (Tag t : list(player)) if (t instanceof CompoundTag c) posters.add(c);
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
