package com.repit.guidingwind.guide;

import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.network.SoulTrailsPayload;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.Tags;
import org.jetbrains.annotations.Nullable;

/**
 * Where players and notable mobs went over the last minutes (server memory only), for the soul lantern.
 * Five samples per second each (position and facing); notable = bosses (any mod, c:bosses tag) and named
 * mobs. Test option: pigs count as players ({@link ServerConfig#DEBUG_PIGS_AS_PLAYERS}).
 */
public final class PresenceHistory {
    private record Sample(long time, ResourceKey<Level> dim, double x, double y, double z, float yaw) {}

    private record Track(String type, UUID uuid, String name, ArrayDeque<Sample> samples) {}

    private static final Map<UUID, Track> HISTORY = new HashMap<>();
    /** Ghost frames drawn for one passage, at most. */
    private static final int MAX_FRAMES = 32;
    /** A sample every 4 ticks (5 per second): a running player leaves a ghost every block or so. */
    private static final int SAMPLE_TICKS = 4;

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % SAMPLE_TICKS != 0) return;
        long keep = ServerConfig.LANTERN_HISTORY_MINUTES.get() * 1200L;
        for (ServerLevel level : server.getAllLevels()) {
            long now = level.getGameTime();
            for (Entity entity : level.getAllEntities()) {
                if (!tracked(entity)) continue;
                Track t = HISTORY.computeIfAbsent(
                        entity.getUUID(),
                        k -> new Track(
                                BuiltInRegistries.ENTITY_TYPE
                                        .getKey(entity.getType())
                                        .toString(),
                                entity.getUUID(),
                                entity.getName().getString(),
                                new ArrayDeque<>()));
                ArrayDeque<Sample> h = t.samples();
                Sample last = h.peekLast();
                if (last == null
                        || !last.dim.equals(level.dimension())
                        || Math.abs(last.x - entity.getX())
                                        + Math.abs(last.y - entity.getY())
                                        + Math.abs(last.z - entity.getZ())
                                > 0.3) {
                    h.addLast(new Sample(
                            now, level.dimension(), entity.getX(), entity.getY(), entity.getZ(), entity.getYRot()));
                }
            }
        }
        prune(server.overworld().getGameTime(), keep); // every dimension shares this clock
    }

    /** Forgets what is older than {@code keep} ticks, for everyone: also those who left, died or are not loaded. */
    public static void prune(long now, long keep) {
        for (Track t : HISTORY.values())
            while (!t.samples().isEmpty() && now - t.samples().peekFirst().time > keep)
                t.samples().removeFirst();
        HISTORY.values().removeIf(t -> t.samples().isEmpty());
    }

    private static boolean tracked(Entity entity) {
        if (entity instanceof Player p) return !p.isSpectator();
        if (!(entity instanceof LivingEntity) || !entity.isAlive()) return false;
        if (ServerConfig.DEBUG_PIGS_AS_PLAYERS.get() && entity.getType() == EntityType.PIG) return true;
        return entity.getType().is(Tags.EntityTypes.BOSSES) || entity.hasCustomName();
    }

    /**
     * The most recent passage through the lantern's zone: of all tracked entities, the last run of
     * consecutive samples inside the zone (entry to exit, or to now if still inside), as up to
     * {@link #MAX_FRAMES} ghost frames from entry to exit. A new entry replaces the previous capture.
     */
    public static @Nullable SoulTrailsPayload.Passage latestPassage(ServerLevel level, BlockPos pos, int radius) {
        double cx = pos.getX() + 0.5, cz = pos.getZ() + 0.5, r2 = (double) radius * radius;
        Track bestTrack = null;
        List<Sample> bestRun = null;
        long bestEnd = Long.MIN_VALUE;
        for (Track track : HISTORY.values()) {
            List<Sample> run = null, current = null;
            for (Sample sample : track.samples()) {
                boolean in = sample.dim.equals(level.dimension())
                        && Math.abs(sample.y - pos.getY()) < 8
                        && (sample.x - cx) * (sample.x - cx) + (sample.z - cz) * (sample.z - cz) <= r2;
                if (in) {
                    if (current == null) current = new ArrayList<>();
                    current.add(sample);
                } else if (current != null) {
                    run = current;
                    current = null;
                }
            }
            if (current != null) run = current; // still inside
            if (run == null || run.isEmpty()) continue;
            long end = run.get(run.size() - 1).time;
            if (end > bestEnd) {
                bestEnd = end;
                bestRun = run;
                bestTrack = track;
            }
        }
        if (bestRun == null) return null;
        List<SoulTrailsPayload.Frame> frames = new ArrayList<>();
        int n = bestRun.size(), k = Math.min(MAX_FRAMES, n);
        for (int i = 0; i < k; i++) {
            Sample s = bestRun.get(k == 1 ? 0 : Math.round(i * (n - 1) / (float) (k - 1))); // entry ... exit, evenly
            frames.add(new SoulTrailsPayload.Frame((float) s.x, (float) s.y, (float) s.z, s.yaw));
        }
        return new SoulTrailsPayload.Passage(bestTrack.type(), bestTrack.uuid(), bestTrack.name(), frames);
    }

    /** Number of entities with a recorded passage (tests). */
    public static int size() {
        return HISTORY.size();
    }

    public static void clear() {
        HISTORY.clear();
    }

    private PresenceHistory() {}
}
