package com.repit.guidingwind.guide;

import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.network.OpenCompassPayload;
import com.repit.guidingwind.registry.ModRegistry;
import com.repit.guidingwind.value.RouteIndex;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * Divination: a mob killed with the ritual knife fills a soul flask the killer carries, by the
 * value of the mob (its Bestiary tracking price; bosses x {@link ServerConfig#BOSS_SOUL_MULTIPLIER}).
 * The book then spends ALL the soul carried to sense a player: the more soul, the smaller the circle
 * the black wind leads to. The coordinates are never shown. Test option: pigs count as players.
 */
public final class Divination {
    public static final int MAX_SOUL = 10_000;

    /** A kill with the knife in hand fills the first soul flask in the killer's inventory. */
    public static void onDeath(LivingDeathEvent event) {
        if (!CommonConfig.DIVINATION.get() || !(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        if (!player.getMainHandItem().is(ModRegistry.RITUAL_KNIFE.get())) return;
        LivingEntity mob = event.getEntity();
        if (mob instanceof ServerPlayer) return; // no soul harvested from players
        int soul = RouteIndex.trackingCost(mob.getType());
        if (RouteIndex.isBoss(mob.getType())) soul *= ServerConfig.BOSS_SOUL_MULTIPLIER.get();
        for (ItemStack stack : player.getInventory().items) {
            if (!stack.is(ModRegistry.SOUL_FLASK.get())) continue;
            int now = Math.min(MAX_SOUL, stack.getOrDefault(ModRegistry.SOUL.get(), 0) + soul);
            stack.set(ModRegistry.SOUL.get(), now);
            player.displayClientMessage(Component.translatable("message.guidingwind.soul_gained", soul, now), true);
            return;
        }
    }

    public static int carried(ServerPlayer player) {
        int sum = 0;
        for (ItemStack s : player.getInventory().items)
            if (s.is(ModRegistry.SOUL_FLASK.get())) sum += s.getOrDefault(ModRegistry.SOUL.get(), 0);
        return sum;
    }

    /** Radius (blocks) of the circle the wind leads to, for this much soul: 512 / sqrt(soul), from 16 to 512. */
    public static int radius(int soul) {
        return (int) Math.max(16, Math.min(512, ServerConfig.DIVINE_BASE_RADIUS.get() / Math.sqrt(Math.max(1, soul))));
    }

    /** Who can be sensed from here: other players (any dimension), and nearby pigs in test mode. */
    public static List<OpenCompassPayload.DivinationTarget> targets(ServerPlayer player) {
        List<OpenCompassPayload.DivinationTarget> out = new ArrayList<>();
        if (!CommonConfig.DIVINATION.get()) return out;
        for (ServerPlayer p : player.server.getPlayerList().getPlayers()) {
            if (p != player && !p.isSpectator())
                out.add(new OpenCompassPayload.DivinationTarget(
                        p.getUUID(), p.getGameProfile().getName()));
        }
        if (ServerConfig.DEBUG_PIGS_AS_PLAYERS.get()) {
            for (Entity entity : player.serverLevel()
                    .getEntities(EntityType.PIG, player.getBoundingBox().inflate(256), x -> true)) {
                if (out.size() >= 24) break;
                out.add(new OpenCompassPayload.DivinationTarget(entity.getUUID(), "Pig #" + entity.getId()));
            }
        }
        return out;
    }

    /** The player asked the book: spend every soul carried, then the black wind leads near the target. */
    public static void divine(ServerPlayer player, UUID target) {
        if (!CommonConfig.DIVINATION.get()) return;
        Entity found = null;
        for (ServerLevel level : player.server.getAllLevels()) {
            Entity entity = level.getEntity(target);
            if (entity != null) {
                found = entity;
                break;
            }
        }
        boolean valid = found instanceof ServerPlayer
                || (found != null && ServerConfig.DEBUG_PIGS_AS_PLAYERS.get() && found.getType() == EntityType.PIG);
        if (!valid || found == player) {
            player.displayClientMessage(Component.translatable("message.guidingwind.divine_lost"), true);
            return;
        }
        int soul = carried(player);
        if (soul <= 0) {
            player.displayClientMessage(Component.translatable("message.guidingwind.divine_no_soul"), true);
            return;
        }
        if (!found.level().dimension().equals(player.level().dimension())) {
            player.displayClientMessage(Component.translatable("message.guidingwind.divine_elsewhere"), true);
            return; // the soul is kept: nothing could be sensed
        }
        for (ItemStack s : player.getInventory().items)
            if (s.is(ModRegistry.SOUL_FLASK.get())) s.set(ModRegistry.SOUL.get(), 0);
        int radius = radius(soul);
        double a = player.getRandom().nextDouble() * Math.PI * 2,
                d = Math.sqrt(player.getRandom().nextDouble()) * radius * 0.8;
        BlockPos guess =
                BlockPos.containing(found.getX() + Math.cos(a) * d, found.getY(), found.getZ() + Math.sin(a) * d);
        player.displayClientMessage(
                Component.translatable("message.guidingwind.divine_sensed", found.getName(), radius), true);
        GuidingWindApi.guideTo(
                player, GlobalPos.of(player.level().dimension(), guess), GuidingWindApi.Source.DIVINATION, null);
    }

    private Divination() {}
}
