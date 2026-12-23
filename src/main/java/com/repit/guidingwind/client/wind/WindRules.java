package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.MobGuide;
import com.repit.guidingwind.client.WindGuide;
import com.repit.guidingwind.network.WindSharePayload;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The server's wind rules on this client (shared winds, banned winds, density cap), and the other players' shared winds
 * drawn here: each blows from that player toward their target for a moment after each message (one a second). A wind
 * this client does not have, or one that is banned, is drawn as the plain wind (the fallback).
 */
@EventBusSubscriber(modid = GuidingWind.MODID, value = Dist.CLIENT)
public final class WindRules {
    public static volatile boolean shared;
    public static volatile List<String> blacklist = List.of();
    public static volatile double maxDensity = 10;
    private static final Map<UUID, Object[]> REMOTE = new ConcurrentHashMap<>(); // {style, target, ticks left}
    private static int shareTicks;

    public static void apply(boolean s, List<String> b, double max) {
        shared = s;
        blacklist = List.copyOf(b);
        maxDensity = max;
    }

    /** A wind the server bans (by style or id). */
    public static boolean banned(String style) {
        WindDef wind = WindPacks.of(style);
        return blacklist.contains(style)
                || WindPacks.custom(style) && blacklist.contains("custom")
                || blacklist.contains("guidingwind:" + style)
                || blacklist.contains(wind.id().toString());
    }

    public static void remote(UUID player, String style, Vec3 target) {
        REMOTE.put(player, new Object[] {style, target, 30});
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            REMOTE.clear();
            return;
        }
        // Share my own wind, once a second, while guided (the server relays it only if its option is on).
        if (shared && WindGuide.active() && !MobGuide.leads() && ++shareTicks % 20 == 0) {
            var t = WindGuide.target();
            if (t != null && t.dimension() == mc.level.dimension())
                PacketDistributor.sendToServer(new WindSharePayload(
                        mc.player.getUUID(),
                        WindGuide.styleNow(mc.level),
                        t.pos().getX() + 0.5,
                        t.pos().getY() + 0.5,
                        t.pos().getZ() + 0.5));
        }
        for (var it = REMOTE.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            Object[] rule = en.getValue();
            int left = (int) rule[2] - 1;
            var other = mc.level.getPlayerByUUID(en.getKey());
            if (left <= 0 || other == null) {
                it.remove();
                continue;
            }
            rule[2] = left;
            final String sent = (String) rule[0];
            String style = sent;
            boolean known =
                    WindPacks.all().values().stream().anyMatch(d -> d.style().equals(sent));
            if (!known || banned(style) || style.equals("footprint")) style = "own"; // the fallback wind
            Vec3 from = other.getEyePosition(), dir = ((Vec3) rule[1]).subtract(from);
            double len = dir.length();
            if (len < 2) continue;
            dir = dir.scale(1 / len);
            var rnd = mc.level.random;
            if (rnd.nextFloat() < 0.5f * Math.min(1, WindPacks.of(style).density())) {
                double t = 2 + rnd.nextDouble() * Math.min(20, len - 2);
                Vec3 at = from.add(dir.scale(t)).add(rnd.nextGaussian(), rnd.nextGaussian() * 0.5, rnd.nextGaussian());
                WindSpawner.spawn(mc.level, style, at.x, at.y, at.z, dir.x * 0.12, 0, dir.z * 0.12);
            }
        }
    }

    private WindRules() {}
}
