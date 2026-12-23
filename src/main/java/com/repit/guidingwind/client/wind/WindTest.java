package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.Palette;
import com.repit.guidingwind.client.WindGuide;
import com.repit.guidingwind.client.WindStreakParticle;
import com.repit.guidingwind.registry.ModRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/**
 * The workshop's test wind: a wind of the chosen style blown toward a made-up point about 30 blocks ahead of the player,
 * on the real ground, for a few seconds. Never during a real hunt. The debug overlay shows the live particles, the
 * cost of this test per tick and per frame, and the distance to the test point.
 */
@EventBusSubscriber(modid = GuidingWind.MODID, value = Dist.CLIENT)
public final class WindTest {
    private static String style;
    private static Vec3 target;
    private static int ticksLeft;
    private static double acc;
    private static long costNs;
    public static boolean debug;
    private static int step;

    /** Starts (or restarts) a test of this style toward 30 blocks ahead. False during a real hunt. */
    public static boolean start(String s) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || WindGuide.active()) return false;
        Vec3 look = mc.player.getLookAngle().multiply(1, 0, 1);
        if (look.lengthSqr() < 1e-4) look = new Vec3(1, 0, 0);
        Vec3 p = mc.player.position().add(look.normalize().scale(30));
        int y = mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(p.x), (int) Math.floor(p.z));
        target = new Vec3(p.x, y + 1, p.z);
        style = s;
        ticksLeft = 20 * 8;
        step = 0;
        return true;
    }

    public static void stop() {
        ticksLeft = 0;
    }

    public static boolean running() {
        return ticksLeft > 0;
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (ticksLeft <= 0) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || WindGuide.active()) {
            ticksLeft = 0;
            return;
        }
        ticksLeft--;
        long t0 = System.nanoTime();
        WindDef def = WindPacks.of(style);
        if (style.equals("footprint")) { // a walk of prints toward the test point, on the ground, left and right
            if (ticksLeft % 4 == 0) {
                Vec3 base = mc.player.position(), dir2 = target.subtract(base).multiply(1, 0, 1);
                double l2 = dir2.length();
                if (l2 > 1) {
                    dir2 = dir2.scale(1 / l2);
                    double along = 1.5 + (step % 40) * 0.7;
                    int side = step % 2 == 0 ? 1 : -1;
                    Vec3 at = base.add(dir2.scale(along)).add(-dir2.z * 0.25 * side, 0, dir2.x * 0.25 * side);
                    int gy = mc.level.getHeight(
                            Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(at.x), (int) Math.floor(at.z));
                    mc.level.addParticle(ModRegistry.FOOTPRINT.get(), at.x, gy + 0.02, at.z, dir2.x, side, dir2.z);
                    step++;
                }
            }
            costNs = (costNs * 7 + (System.nanoTime() - t0)) / 8;
            return;
        }
        Vec3 from = mc.player.getEyePosition();
        Vec3 dir = target.subtract(from);
        double len = dir.length();
        if (len < 1) {
            ticksLeft = 0;
            return;
        }
        dir = dir.scale(1 / len);
        acc += 0.6 * def.density();
        var rnd = mc.level.random;
        boolean slow = style.equals("firefly") || style.equals("bubble");
        while (acc >= 1) { // every family through the same spawner as the real guide
            acc--;
            double t = 2 + rnd.nextDouble() * Math.min(28, len - 2);
            Vec3 at = from.add(dir.scale(t))
                    .add(rnd.nextGaussian() * 1.5, rnd.nextGaussian() * 0.8, rnd.nextGaussian() * 1.5);
            double sp = slow ? 0.03 : 0.12;
            WindSpawner.spawn(mc.level, style, at.x, at.y, at.z, dir.x * sp, dir.y * sp * 0.3, dir.z * sp);
        }
        costNs = (costNs * 7 + (System.nanoTime() - t0)) / 8;
    }

    @SubscribeEvent
    public static void onHud(RenderGuiEvent.Post e) {
        if (!debug) return;
        var mc = Minecraft.getInstance();
        var graphics = e.getGuiGraphics();
        int x = graphics.guiWidth() - 170, y = 6;
        int fps = Math.max(1, mc.getFps());
        String dist = target != null && mc.player != null && running()
                ? String.format("%.1f", Math.sqrt(mc.player.distanceToSqr(target)))
                : "-";
        String[] lines = {
            Component.translatable("screen.guidingwind.workshop.debug.particles", WindStreakParticle.live())
                    .getString(),
            Component.translatable("screen.guidingwind.workshop.debug.cost", String.format("%.3f", costNs / 1e6))
                    .getString(),
            Component.translatable("screen.guidingwind.workshop.debug.frame", String.format("%.1f", 1000.0 / fps))
                    .getString(),
            Component.translatable("screen.guidingwind.workshop.debug.distance", dist)
                    .getString()
        };
        graphics.fill(x - 4, y - 3, x + 166, y + lines.length * 10 + 1, 0x90000000);
        for (int i = 0; i < lines.length; i++)
            graphics.drawString(mc.font, lines[i], x, y + i * 10, Palette.TEXT, false);
    }

    private WindTest() {}
}
