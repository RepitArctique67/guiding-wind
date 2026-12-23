package com.repit.guidingwind.search;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.config.ServerConfig;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import org.jetbrains.annotations.Nullable;

/**
 * Runs at most one search per player, without ever stalling the server thread:
 * <ul>
 *   <li>async mode (default): the job loops on a low-priority background thread;</li>
 *   <li>tick mode (config, or fallback after an error): the job steps on the server thread
 *       inside a fixed time budget per tick, shared between all running searches.</li>
 * </ul>
 * Results are always delivered on the server thread.
 */
public final class SearchScheduler {

    private static final Map<UUID, Running> RUNNING = new ConcurrentHashMap<>();
    private static ExecutorService executor;

    private static final class Running {
        final SearchJob job;
        final Consumer<@Nullable BlockPos> onDone;
        final IntConsumer onProgress;
        final @Nullable Runnable onCancel;
        volatile boolean cancelled, finished, tickMode;
        int ticks;

        Running(
                SearchJob job,
                Consumer<@Nullable BlockPos> onDone,
                IntConsumer onProgress,
                @Nullable Runnable onCancel) {
            this.job = job;
            this.onDone = onDone;
            this.onProgress = onProgress;
            this.onCancel = onCancel;
        }
    }

    /** Starts a search for a player, cancelling any previous one. Callbacks run on the server thread. */
    public static void submit(UUID player, SearchJob job, Consumer<@Nullable BlockPos> onDone, IntConsumer onProgress) {
        submit(player, job, onDone, onProgress, null);
    }

    /** Same, with what to do if it is interrupted before its end (another search, dimension left, game left): give the price back. */
    public static void submit(
            UUID player,
            SearchJob job,
            Consumer<@Nullable BlockPos> onDone,
            IntConsumer onProgress,
            @Nullable Runnable onCancel) {
        cancel(player);
        Running run = new Running(job, onDone, onProgress, onCancel);
        RUNNING.put(player, run);
        if (ServerConfig.ASYNC_SEARCH.get()) {
            executor().execute(() -> {
                try {
                    while (!run.cancelled && !job.step()) {
                        /* one candidate per step */
                    }
                    run.finished = true;
                } catch (Throwable t) {
                    GuidingWind.LOGGER.warn("Background search failed, continuing on the server thread", t);
                    run.tickMode = true;
                }
            });
        } else {
            run.tickMode = true;
        }
    }

    public static boolean isSearching(UUID player) {
        return RUNNING.containsKey(player);
    }

    public static void cancel(UUID player) {
        Running old = RUNNING.remove(player);
        if (old == null) return;
        old.cancelled = true;
        if (old.onCancel != null) old.onCancel.run();
    }

    public static void tick(MinecraftServer server) {
        if (RUNNING.isEmpty()) return;
        long budget = (long) (ServerConfig.TICK_BUDGET_MS.get() * 1_000_000);
        long deadline = System.nanoTime() + budget;
        for (Iterator<Map.Entry<UUID, Running>> it = RUNNING.entrySet().iterator(); it.hasNext(); ) {
            Running run = it.next().getValue();
            if (run.tickMode && !run.finished) {
                try {
                    while (System.nanoTime() < deadline) {
                        if (run.job.step()) {
                            run.finished = true;
                            break;
                        }
                    }
                } catch (Throwable t) {
                    GuidingWind.LOGGER.error("Search failed", t);
                    run.finished = true;
                }
            }
            if (run.finished) {
                it.remove();
                run.onDone.accept(run.job.result());
            } else if (++run.ticks % 40 == 0) {
                run.onProgress.accept(run.job.radius());
            }
        }
    }

    public static void shutdown() {
        // the players are saved after this: their price is given back
        List.copyOf(RUNNING.keySet()).forEach(SearchScheduler::cancel);
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    public static synchronized ExecutorService executor() {
        if (executor == null) {
            executor = Executors.newFixedThreadPool(2, r -> {
                Thread thread = new Thread(r, "GuidingWind-Search");
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                return thread;
            });
        }
        return executor;
    }

    private SearchScheduler() {}
}
