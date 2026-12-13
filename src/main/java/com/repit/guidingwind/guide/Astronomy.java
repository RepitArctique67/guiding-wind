package com.repit.guidingwind.guide;

import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.item.GuidingCompassItem;
import com.repit.guidingwind.registry.ModRegistry;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.target.CompassTarget;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Astronomy (M9), server side: echo fragments are earned by discovering the guiding constellation
 * (once per night) and kept on the compass; spending one sends the wind to a valuable place: one of
 * the five most valuable structures of this dimension (auto-pricing), found and guided for free.
 */
public final class Astronomy {
    private static final String LAST_NIGHT = "guidingwind:echo_night";

    public static void observed(ServerPlayer player) {
        if (!CommonConfig.ASTRONOMY.get()) return;
        if (!com.repit.guidingwind.item.CompassFeature.STARS.allowedFor(player)) return;
        long t = player.level().getDayTime() % 24000, day = player.level().getDayTime() / 24000;
        if (t <= 13000 || t >= 23000 || !player.level().canSeeSky(player.blockPosition().above())) return;
        if (!player.isScoping()) return;
        if (player.getPersistentData().getLong(LAST_NIGHT) == day + 1) return; // already this night
        ItemStack compass = compass(player);
        if (compass == null) return;
        player.getPersistentData().putLong(LAST_NIGHT, day + 1);
        compass.set(ModRegistry.ECHO.get(), compass.getOrDefault(ModRegistry.ECHO.get(), 0) + 1);
        player.displayClientMessage(Component.translatable("message.guidingwind.echo_gained", compass.get(ModRegistry.ECHO.get())), true);
    }

    /** Spyglass Astronomy: a constellation named for the first time gives a fragment (once per name, at most one per 20 s). */
    public static void constellation(ServerPlayer player, String name) {
        if (!CommonConfig.ASTRONOMY.get() || name.isBlank()) return;
        var data = player.getPersistentData();
        long now = player.level().getGameTime();
        if (now - data.getLong("guidingwind:echo_last") < 400) return;
        var names = data.getList("guidingwind:constellations", net.minecraft.nbt.Tag.TAG_STRING);
        for (var t : names) if (t.getAsString().equals(name)) return;
        ItemStack compass = null;
        for (ItemStack s : player.getInventory().items) if (s.getItem() instanceof GuidingCompassItem) { compass = s; break; }
        if (compass == null) compass = compass(player);
        if (compass == null) return;
        names.add(net.minecraft.nbt.StringTag.valueOf(name));
        data.put("guidingwind:constellations", names);
        data.putLong("guidingwind:echo_last", now);
        compass.set(ModRegistry.ECHO.get(), compass.getOrDefault(ModRegistry.ECHO.get(), 0) + 1);
        player.displayClientMessage(Component.translatable("message.guidingwind.echo_constellation", name, compass.get(ModRegistry.ECHO.get())), true);
    }

    public static int echoes(ServerPlayer player) {
        ItemStack c = compass(player);
        return c == null ? 0 : c.getOrDefault(ModRegistry.ECHO.get(), 0);
    }

    public static void use(ServerPlayer player) {
        if (!CommonConfig.ASTRONOMY.get()) return;
        if (!com.repit.guidingwind.item.CompassFeature.STARS.allowedFor(player)) {
            player.displayClientMessage(Component.translatable("message.guidingwind.need_stars"), true);
            return;
        }
        ItemStack c = compass(player);
        if (c == null || c.getOrDefault(ModRegistry.ECHO.get(), 0) <= 0) {
            player.displayClientMessage(Component.translatable("message.guidingwind.echo_none"), true);
            return;
        }
        var level = player.serverLevel();
        List<CompassTarget> structures = new ArrayList<>();
        for (CompassTarget t : TargetCatalog.get(level).all()) if (t.kind() == CompassTarget.Kind.STRUCTURE) structures.add(t);
        if (structures.isEmpty()) return;
        structures.sort(Comparator.comparingInt((CompassTarget t) -> XpEconomy.cost(level, t)).reversed());
        CompassTarget pick = structures.get(player.getRandom().nextInt(Math.min(5, structures.size())));
        c.set(ModRegistry.ECHO.get(), c.get(ModRegistry.ECHO.get()) - 1);
        player.displayClientMessage(Component.translatable("message.guidingwind.echo_used"), true);
        GuidingWindApi.searchAndGuide(player, pick, GuidingWindApi.Source.COMPASS, null,
                () -> c.set(ModRegistry.ECHO.get(), c.getOrDefault(ModRegistry.ECHO.get(), 0) + 1)); // nothing found: the fragment comes back
    }

    private static ItemStack compass(ServerPlayer p) {
        if (p.getMainHandItem().getItem() instanceof GuidingCompassItem) return p.getMainHandItem();
        if (p.getOffhandItem().getItem() instanceof GuidingCompassItem) return p.getOffhandItem();
        return null;
    }

    private Astronomy() {}
}
