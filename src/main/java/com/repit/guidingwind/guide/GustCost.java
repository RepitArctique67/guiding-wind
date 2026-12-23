package com.repit.guidingwind.guide;

import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.item.GuidingCompassItem;
import com.repit.guidingwind.network.GuidePayload;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * A gust costs XP POINTS, not levels: by default 16 points, which is exactly the price of the
 * first two levels (7 + 9). A fixed point cost stays cheap at any level, unlike a level cost.
 */
public final class GustCost {
    private static final Map<UUID, Long> LAST = new ConcurrentHashMap<>();

    public static void request(ServerPlayer player) {
        GuideManager.Guide guide = GuideManager.get(player);
        if (guide == null) return;
        if (!CommonConfig.GUSTS.get()) return;
        if (!(player.getMainHandItem().getItem() instanceof GuidingCompassItem)
                && !(player.getOffhandItem().getItem() instanceof GuidingCompassItem)) return;
        long now = player.serverLevel().getGameTime();
        Long last = LAST.get(player.getUUID());
        if (last != null && now - last < 25) return; // anti-spam, matches the client cooldown
        int cost = ServerConfig.GUST_XP_COST.get();
        if (!player.getAbilities().instabuild && cost > 0) {
            if (totalPoints(player) < cost) {
                player.displayClientMessage(Component.translatable("message.guidingwind.no_xp", cost), true);
                return;
            }
            player.giveExperiencePoints(-cost);
        }
        LAST.put(player.getUUID(), now);
        PacketDistributor.sendToPlayer(player, new GuidePayload(GuidePayload.Action.GUST, guide.pos()));
    }

    /** XP points the player currently has (all levels plus the progress bar). */
    static int totalPoints(ServerPlayer player) {
        if (player.experienceLevel > 5000) return Integer.MAX_VALUE; // beyond what can be counted
        int points = 0;
        for (int lvl = 0; lvl < player.experienceLevel; lvl++) points += costOfLevel(lvl);
        return points + Math.round(player.experienceProgress * costOfLevel(player.experienceLevel));
    }

    private static int costOfLevel(int lvl) { // vanilla Player#getXpNeededForNextLevel
        return lvl >= 30 ? 112 + (lvl - 30) * 9 : lvl >= 15 ? 37 + (lvl - 15) * 5 : 7 + lvl * 2;
    }

    public static void forget(UUID player) {
        LAST.remove(player);
    }

    private GustCost() {}
}
