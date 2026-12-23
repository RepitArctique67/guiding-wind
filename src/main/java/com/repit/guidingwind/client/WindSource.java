package com.repit.guidingwind.client;

import com.repit.guidingwind.client.wind.WindPacks;
import com.repit.guidingwind.client.wind.WindSpawner;
import com.repit.guidingwind.registry.ModRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Where the guide's wind appears around the player: a gentle breeze, a strong gust on demand, a whirl on arrival, and the
 * flow along the path of a cave. {@link WindGuide} says when; {@link WindSpawner} makes each streak, an ordinary particle.
 */
final class WindSource {
    /** What is left to spawn, in streaks: a part of one is kept for the next tick. */
    private static double ambientAcc, gustAcc;

    private static final BlockPos.MutableBlockPos CHECK = new BlockPos.MutableBlockPos();

    /** No gust now: the next one starts from nothing. */
    static void gustOver() {
        gustAcc = 0;
    }

    private static boolean roomForWind() {
        return WindStreakParticle.live() < ClientConfig.MAX_STREAKS.get();
    }

    /** One tick of a gust: a rush toward the target, on both sides of the player. */
    static void gust(ClientLevel level, LocalPlayer player, WindGuide.Heading heading, double density, double ours) {
        RandomSource rand = level.random;
        double dx = heading.dx(), dz = heading.dz();
        gustAcc += 0.7 * density * ours;
        while (gustAcc >= 1 && roomForWind()) {
            gustAcc--;
            if (WindField.underground()) {
                spawnCave(level, rand, 0.35);
                continue;
            }
            if (WindGuide.exitMode()) continue;
            // Born on both sides of the player (never in the middle of the view), rushing toward the target.
            double side = (2.5 + rand.nextDouble() * 7) * (rand.nextBoolean() ? 1 : -1);
            double back = -3 + rand.nextDouble() * 8;
            double x = player.getX() + dx * back - dz * side;
            double z = player.getZ() + dz * back + dx * side;
            double y = player.getEyeY() - 1.5 + rand.nextDouble() * 4.0;
            double speed = 0.45 + rand.nextDouble() * 0.2;
            spawn(level, x, y, z, dx * speed, heading.slope() * speed + 0.01, dz * speed);
        }
    }

    /** Steady flow (accumulator, not dice): about 2 streaks/s standing still, 3.5/s while walking. */
    static void breeze(ClientLevel level, LocalPlayer player, WindGuide.Heading heading, double density, double ours) {
        boolean moving = player.getDeltaMovement().horizontalDistanceSqr() > 0.004;
        ambientAcc += (moving ? 0.175 : 0.1) * density * ours;
        int guard = 0;
        while (ambientAcc >= 1 && guard++ < 4 && roomForWind()) {
            ambientAcc--;
            spawnAmbient(level, player, level.random, heading.dx(), heading.dz(), heading.slope());
        }
        ambientAcc = Math.min(ambientAcc, 2);
    }

    /**
     * Ambient breeze spread evenly over the player's view: a uniform horizontal angle across the
     * field of view (85%) or anywhere around (15%, so turning around also shows wind), a uniform
     * screen elevation, 12-40 blocks away, kept 1+ block above the ground and in open air.
     */
    private static void spawnAmbient(
            ClientLevel level, LocalPlayer player, RandomSource rand, double dx, double dz, double slope) {
        if (WindField.underground()) {
            spawnCave(level, rand, 0.1);
            return;
        }
        if (WindGuide.exitMode()) return; // exit guide: only along the cave path
        Minecraft mc = Minecraft.getInstance();
        double vfov = Math.toRadians(mc.options.fov().get());
        double aspect =
                mc.getWindow().getWidth() / (double) Math.max(1, mc.getWindow().getHeight());
        double halfH = Math.atan(Math.tan(vfov / 2) * aspect), halfV = vfov / 2;
        double yaw = Math.toRadians(player.getYRot()), pitch = Math.toRadians(player.getXRot());
        double lookX = -Math.sin(yaw), lookZ = Math.cos(yaw);
        for (int attempt = 0; attempt < 3; attempt++) {
            double rel = rand.nextFloat() < 0.85
                    ? (rand.nextDouble() * 2 - 1) * halfH * 0.95
                    : rand.nextDouble() * Math.PI * 2;
            double cos = Math.cos(rel), sin = Math.sin(rel);
            double ox = lookX * cos - lookZ * sin, oz = lookX * sin + lookZ * cos;
            double dist = 12 + rand.nextDouble() * 28;
            double x = player.getX() + ox * dist, z = player.getZ() + oz * dist;
            // Uniform elevation on screen around the view pitch (pitch > 0 = looking down).
            double elev = -pitch + (rand.nextDouble() * 2 - 1) * halfV * 0.8;
            double y = player.getEyeY() + Math.tan(Mth.clamp(elev, -1.2, 1.2)) * dist;
            // Ground below: the heightmap outdoors; under a ceiling (Nether) it would be the bedrock roof,
            // so the floor is read straight down from that spot instead.
            int ground = level.dimensionType().hasCeiling()
                    ? floorBelow(level, x, y, z)
                    : level.getHeight(Heightmap.Types.MOTION_BLOCKING, Mth.floor(x), Mth.floor(z));
            if (ground <= level.getMinBuildHeight()) continue; // chunk not loaded, or no floor / inside rock
            if (y < ground + 1) y = ground + 1 + rand.nextDouble() * 3;
            y = Math.min(y, ground + 24);
            // Skip spots where we would look straight along the wind: the streak would be seen edge-on.
            double rx = x - player.getX(), ry = y - player.getEyeY(), rz = z - player.getZ();
            double along = (rx * dx + rz * dz) / Math.sqrt(rx * rx + ry * ry + rz * rz);
            if (Math.abs(along) > 0.94) continue;
            double speed = 0.07 + rand.nextDouble() * 0.07;
            if (spawn(level, x, y, z, dx * speed, slope * speed, dz * speed)) return;
        }
    }

    /** Underground: spawn on the cave path found by {@link WindField}, flowing to the next cell. */
    private static void spawnCave(ClientLevel level, RandomSource rand, double speed) {
        Vec3[] trail = WindField.trail();
        String chosen = WindPacks.now(WindGuide.place(level)); // a wind picked for this place flows along the same path
        boolean beam = chosen == null || chosen.equals("firefly") || chosen.equals("bubble");
        if (beam && !level.dimensionType().hasCeiling() && trail != null && trail.length >= 4) {
            // Firefly beam: born near the start of the path, they flow along it (see WindStreakParticle).
            double s0 = rand.nextDouble() * Math.min(3, trail.length - 2);
            Vec3 p = trail[(int) s0];
            WindStreakParticle.nextTrail(trail, s0, speed > 0.2 ? 0.28 : 0.15);
            level.addParticle(
                    WindField.water() ? ModRegistry.BUBBLE.get() : ModRegistry.FIREFLY.get(), p.x, p.y, p.z, 0, 0, 0);
            WindStreakParticle.nextTrail(null, 0, 0);
            return;
        }
        BlockPos cell = WindField.randomPathCell(rand);
        if (cell == null) return;
        BlockPos next = WindField.next(cell);
        double vx = 0, vy = 0, vz = 0;
        if (next != null) {
            vx = next.getX() - cell.getX();
            vy = next.getY() - cell.getY();
            vz = next.getZ() - cell.getZ();
        }
        spawn(
                level,
                cell.getX() + 0.5 + (rand.nextDouble() - 0.5) * 0.6,
                cell.getY() + 0.5,
                cell.getZ() + 0.5 + (rand.nextDouble() - 0.5) * 0.6,
                vx * speed,
                vy * speed,
                vz * speed);
    }

    /** One tick of the whirl where a journey ended: it climbs, then fades. */
    static void whirl(ClientLevel level, BlockPos center, double density) {
        RandomSource rand = level.random;
        if (!roomForWind() || rand.nextFloat() >= 0.6 * density) return;
        double angle = rand.nextDouble() * Math.PI * 2;
        double r = 3 + rand.nextDouble() * 4;
        Minecraft mc = Minecraft.getInstance();
        double cy = mc.player != null ? mc.player.getEyeY() : center.getY();
        double x = center.getX() + 0.5 + Math.cos(angle) * r;
        double z = center.getZ() + 0.5 + Math.sin(angle) * r;
        double y = cy - 1 + rand.nextDouble() * 4;
        // Tangential velocity with a slight rise.
        spawn(level, x, y, z, -Math.sin(angle) * 0.25, 0.04, Math.cos(angle) * 0.25);
    }

    /** First solid floor within 24 blocks under (x, y, z), or the minimum build height if inside rock or none. */
    private static int floorBelow(ClientLevel level, double x, double y, double z) {
        CHECK.set(x, y, z);
        if (!WindField.passable(level, CHECK)) return level.getMinBuildHeight();
        for (int i = 0; i < 24; i++) {
            CHECK.move(0, -1, 0);
            if (!WindField.passable(level, CHECK)) return CHECK.getY() + 1;
        }
        return level.getMinBuildHeight();
    }

    private static boolean spawn(ClientLevel level, double x, double y, double z, double vx, double vy, double vz) {
        CHECK.set(x, y, z);
        String chosen = WindPacks.now(WindGuide.place(level));
        // Only in open air: the wind is part of the world (under water, the wind picked for water).
        if (!level.getBlockState(CHECK).isAir()
                && !(chosen != null && WindField.water() && WindField.swimmable(level, CHECK))) return false;
        if (chosen != null && !chosen.equals("footprint")) return WindSpawner.spawn(level, chosen, x, y, z, vx, vy, vz);
        // Never fireflies under a ceiling (the Nether): there the guide is always the wind.
        if (!level.dimensionType().hasCeiling() && WindField.underground())
            return WindSpawner.spawn(level, "firefly", x, y, z, vx * 0.6, vy * 0.6, vz * 0.6); // fireflies drift gently
        // Hot dimensions (ultrawarm: the Nether, and any modded one that sets it): the wind is ablaze.
        return WindSpawner.spawn(level, level.dimensionType().ultraWarm() ? "own_fire" : "own", x, y, z, vx, vy, vz);
    }

    private WindSource() {}
}
