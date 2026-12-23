package com.repit.guidingwind.value;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.config.ServerConfig;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;

/** Who waits for which preview: built in the background, the latest request of each player first. */
public final class PreviewQueue {
    /**
     * Builds previews off the server thread (one at a time), then answers on the server thread.
     * Structures and biomes each have their own background thread: a slow structure never makes a biome wait.
     */
    private static final ExecutorService WORKER = worker("GuidingWind-preview"),
            BIOME_WORKER = worker("GuidingWind-biome-preview");

    /** Each player's latest request: an older one still waiting is dropped (that page was left; it is asked again on return). */
    private static final Map<UUID, String> LATEST = new ConcurrentHashMap<>();

    private static ExecutorService worker(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, name);
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        });
    }

    private static final ScheduledExecutorService DELAY = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "GuidingWind-preview-queue");
        t.setDaemon(true);
        return t;
    });

    private static final Map<UUID, ArrayDeque<Long>> BUILDS = new ConcurrentHashMap<>();

    /** One more new build for this player, if their last minute allows it. */
    private static boolean takeBuild(UUID player) {
        var times = BUILDS.computeIfAbsent(player, k -> new ArrayDeque<>());
        synchronized (times) {
            long now = System.currentTimeMillis();
            while (!times.isEmpty() && now - times.peekFirst() > 60_000) times.pollFirst();
            int max;
            try {
                max = ServerConfig.MAX_BUILDS.get();
            } catch (IllegalStateException e) {
                max = 30;
            }
            if (times.size() >= max) return false;
            times.addLast(now);
            return true;
        }
    }

    /** A player left: forget their latest request. */
    public static void forget(UUID player) {
        LATEST.remove(player);
        BUILDS.remove(player);
    }

    /** Builds a preview off the server thread, then answers on the server thread. {@code player} may be null (no dropping). */
    public static void request(MinecraftServer server, String id, UUID player, Consumer<List<Long>> done) {
        if (player != null) LATEST.put(player, id);
        queue(server, id, player, done);
    }

    private static void queue(MinecraftServer server, String id, UUID player, Consumer<List<Long>> done) {
        // the world closed, or the player moved on while it waited
        if (!server.isRunning() || player != null && !id.equals(LATEST.get(player))) return;
        var exec = id.startsWith(BiomePreview.PREFIX) ? BIOME_WORKER : WORKER;
        // Per-player quota of new builds per minute: past it the request waits (a page left meanwhile is dropped).
        if (player != null && !StructurePreview.CACHE.containsKey(id) && !takeBuild(player)) {
            DELAY.schedule(() -> queue(server, id, player, done), 2, TimeUnit.SECONDS);
            return;
        }
        exec.execute(() -> {
            // the player moved on
            if (player != null && !id.equals(LATEST.get(player)) && !StructurePreview.CACHE.containsKey(id)) return;
            List<Long> v;
            try {
                v = StructurePreview.of(server, id);
            } catch (RuntimeException | LinkageError e) {
                GuidingWind.LOGGER.debug("No preview of {}: {}", id, e.toString());
                v = List.of();
            }
            List<Long> result = v;
            server.execute(() -> done.accept(result));
        });
    }

    private PreviewQueue() {}
}
