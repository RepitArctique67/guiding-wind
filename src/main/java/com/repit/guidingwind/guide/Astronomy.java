package com.repit.guidingwind.guide;

import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.item.GuidingCompassItem;
import com.repit.guidingwind.registry.ModRegistry;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.target.CompassTarget;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Astronomy, server side: echo fragments are earned by discovering the guiding constellation
 * (once per night) and kept on the compass; spending one sends the wind to a valuable place: one of
 * the five most valuable structures of this dimension (auto-pricing), found and guided for free.
 */
public final class Astronomy {
    private static final String LAST_NIGHT = "guidingwind:echo_night";

    public static void observed(ServerPlayer player) {
        if (!CommonConfig.ASTRONOMY.get()) return;
        if (!CompassFeature.STARS.allowedFor(player)) return;
        long day = player.level().getDayTime() / 24000;
        if (!night(player)) return;
        if (!player.isScoping()) return;
        if (player.getPersistentData().getLong(LAST_NIGHT) == day + 1) return; // already this night
        ItemStack compass = compass(player);
        if (compass == null) return;
        player.getPersistentData().putLong(LAST_NIGHT, day + 1);
        give(compass, RUNE);
        player.displayClientMessage(
                Component.translatable("message.guidingwind.echo_gained", compass.get(ModRegistry.ECHO.get())), true);
    }

    /** Night, under the open sky. */
    private static boolean night(ServerPlayer player) {
        long t = player.level().getDayTime() % 24000;
        return t > 13000
                && t < 23000
                && player.level().canSeeSky(player.blockPosition().above());
    }

    /** Most fragments won in one night by naming constellations. */
    private static final int NAMED_PER_NIGHT = 3;

    /** Spyglass Astronomy: a constellation named for the first time gives a fragment (once per name, at most one per 20 s). */
    public static void constellation(ServerPlayer player, String said) {
        if (!CommonConfig.ASTRONOMY.get() || said.isBlank() || said.length() > 200) return;
        String name = said.length() > 48 ? said.substring(0, 48) : said;
        if (!CompassFeature.STARS.allowedFor(player) || !night(player)) return;
        var data = player.getPersistentData();
        long now = player.level().getGameTime(), night = player.level().getDayTime() / 24000 + 1;
        if (now >= data.getLong("guidingwind:echo_last") && now - data.getLong("guidingwind:echo_last") < 400) return;
        int tonight = data.getLong("guidingwind:echo_names_night") == night ? data.getInt("guidingwind:echo_names") : 0;
        if (tonight >= NAMED_PER_NIGHT) return;
        var names = data.getList("guidingwind:constellations", Tag.TAG_STRING);
        for (var t : names) if (t.getAsString().equals(name)) return;
        ItemStack compass = null;
        for (ItemStack stack : player.getInventory().items)
            if (stack.getItem() instanceof GuidingCompassItem) {
                compass = stack;
                break;
            }
        if (compass == null) compass = compass(player);
        if (compass == null) return;
        names.add(StringTag.valueOf(name));
        while (names.size() > 256) names.remove(0);
        data.putLong("guidingwind:echo_names_night", night);
        data.putInt("guidingwind:echo_names", tonight + 1);
        data.put("guidingwind:constellations", names);
        data.putLong("guidingwind:echo_last", now);
        give(compass, name);
        player.displayClientMessage(
                Component.translatable(
                        "message.guidingwind.echo_constellation", name, compass.get(ModRegistry.ECHO.get())),
                true);
    }

    public static int echoes(ServerPlayer player) {
        ItemStack c = compass(player);
        return c == null ? 0 : c.getOrDefault(ModRegistry.ECHO.get(), 0);
    }

    /** The name kept for a fragment won with the rune of the wind (the book translates it). */
    public static final String RUNE = "guidingwind:rune";

    /** One more fragment; without a name if there is none to give. */
    public static void give(ItemStack compass, String name) {
        compass.set(ModRegistry.ECHO.get(), compass.getOrDefault(ModRegistry.ECHO.get(), 0) + 1);
        if (name.isEmpty()) return;
        List<String> names = new ArrayList<>(compass.getOrDefault(ModRegistry.ECHO_NAMES.get(), List.of()));
        names.add(name);
        compass.set(ModRegistry.ECHO_NAMES.get(), List.copyOf(names));
    }

    /** Takes the fragment of this name; if there is none, one without a name, else any. The name of the one taken, null: none left. */
    public static String take(ItemStack compass, String name) {
        int count = compass.getOrDefault(ModRegistry.ECHO.get(), 0);
        if (count <= 0) return null;
        List<String> names = new ArrayList<>(compass.getOrDefault(ModRegistry.ECHO_NAMES.get(), List.of()));
        String taken = name;
        if (name.isEmpty() || !names.remove(name)) taken = names.size() < count ? "" : names.remove(0);
        compass.set(ModRegistry.ECHO.get(), count - 1);
        compass.set(ModRegistry.ECHO_NAMES.get(), List.copyOf(names));
        return taken;
    }

    /** The names of the fragments on the compass, never more than there are fragments. */
    public static List<String> names(ServerPlayer player) {
        ItemStack c = compass(player);
        List<String> l = c == null ? List.of() : c.getOrDefault(ModRegistry.ECHO_NAMES.get(), List.of());
        return l.subList(0, Math.min(l.size(), echoes(player)));
    }

    public static void use(ServerPlayer player, String name) {
        if (!CommonConfig.ASTRONOMY.get()) return;
        if (!CompassFeature.STARS.allowedFor(player)) {
            player.displayClientMessage(Component.translatable("message.guidingwind.need_stars"), true);
            return;
        }
        ItemStack compass = compass(player);
        if (compass == null || compass.getOrDefault(ModRegistry.ECHO.get(), 0) <= 0) {
            player.displayClientMessage(Component.translatable("message.guidingwind.echo_none"), true);
            return;
        }
        var level = player.serverLevel();
        List<CompassTarget> structures = new ArrayList<>();
        for (CompassTarget t : TargetCatalog.get(level).all())
            if (t.kind() == CompassTarget.Kind.STRUCTURE) structures.add(t);
        if (structures.isEmpty()) return;
        structures.sort(Comparator.comparingInt((CompassTarget t) -> XpEconomy.cost(level, t))
                .reversed());
        CompassTarget pick = structures.get(player.getRandom().nextInt(Math.min(5, structures.size())));
        String taken = take(compass, name);
        player.displayClientMessage(Component.translatable("message.guidingwind.echo_used"), true);
        GuidingWindApi.searchAndGuide(
                player,
                pick,
                GuidingWindApi.Source.COMPASS,
                null,
                () -> GuidingWindApi.giveBack(
                        player,
                        p -> giveBack(p, compass, taken))); // nothing found, or interrupted: the fragment comes back
    }

    /** On the compass it was taken from if the player still has it, else on another one of theirs. */
    private static void giveBack(ServerPlayer player, ItemStack from, String name) {
        ItemStack to = from;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack == from) {
                to = from;
                break;
            }
            if (to == from && stack.getItem() instanceof GuidingCompassItem) to = stack;
        }
        give(to, name);
    }

    private static ItemStack compass(ServerPlayer player) {
        if (player.getMainHandItem().getItem() instanceof GuidingCompassItem) return player.getMainHandItem();
        if (player.getOffhandItem().getItem() instanceof GuidingCompassItem) return player.getOffhandItem();
        return null;
    }

    private Astronomy() {}
}
