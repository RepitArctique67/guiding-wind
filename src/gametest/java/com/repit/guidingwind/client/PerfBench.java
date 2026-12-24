package com.repit.guidingwind.client;

import com.repit.guidingwind.client.screen.CompassScreen;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.mission.Missions;
import com.repit.guidingwind.registry.ModRegistry;
import com.repit.guidingwind.value.PreviewBench;
import com.sun.management.ThreadMXBean;
import io.github.peterbax117.modtestharness.client.*;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordingFile;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * What the mod costs, in scenes that are the same every time: ./gradlew clientTest -Pbench, then build/bench.txt.
 * Compare two versions with several runs of each, one at a time: other programs change the numbers.
 */
@ClientTestHolder
public final class PerfBench {
    private static final ThreadMXBean THREADS = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final List<String> OUT = new ArrayList<>();
    private static final int TICKS = 300;

    /** Time and memory between the first and the last listener of an event: ours are in between. */
    private static final class Span {
        final List<Long> ns = new ArrayList<>();
        long bytes, t0, b0;

        void open() {
            b0 = THREADS.getCurrentThreadAllocatedBytes();
            t0 = System.nanoTime();
        }

        void close() {
            ns.add(System.nanoTime() - t0);
            bytes += THREADS.getCurrentThreadAllocatedBytes() - b0;
        }

        void clear() {
            ns.clear();
            bytes = 0;
        }

        void tell(String name) {
            tellTimes(name, ns, bytes);
        }
    }

    private static final Span TICK = new Span(), RENDER = new Span();
    private static final List<Long> PARTICLES = new ArrayList<>();
    private static long lastParticles;
    private static volatile boolean measuring;

    private static void tellTimes(String name, List<Long> ns, long bytes) {
        if (ns.isEmpty()) return;
        long[] a = ns.stream().mapToLong(Long::longValue).sorted().toArray();
        OUT.add(String.format(
                Locale.ROOT,
                "%-34s mean %8.1f us  median %8.1f  p99 %8.1f  %8d bytes  (%d)",
                name,
                Arrays.stream(a).average().orElse(0) / 1e3,
                a[a.length / 2] / 1e3,
                a[(int) (a.length * 0.99)] / 1e3,
                bytes / a.length,
                a.length));
    }

    private static long particles() {
        try {
            Field f = Perf.class.getDeclaredField("particleNs");
            f.setAccessible(true);
            return f.getLong(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void listen() {
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (ClientTickEvent.Post e) -> {
            if (measuring) TICK.open();
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (ClientTickEvent.Post e) -> {
            if (!measuring) return;
            TICK.close();
            long now = particles();
            PARTICLES.add(now >= lastParticles ? now - lastParticles : now);
            lastParticles = now;
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (RenderLevelStageEvent e) -> {
            if (measuring && e.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) RENDER.open();
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (RenderLevelStageEvent e) -> {
            if (measuring && e.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) RENDER.close();
        });
    }

    private static void scene(ClientTestContext ctx, String name) {
        ctx.waitTicks(100); // the wind settles, the code is compiled
        ctx.onClient(() -> {
            TICK.clear();
            RENDER.clear();
            PARTICLES.clear();
            lastParticles = particles();
            measuring = true;
        });
        ctx.waitTicks(TICKS);
        ctx.onClient(() -> {
            measuring = false;
            TICK.tell(name + ", tick");
            tellTimes(name + ", particles", PARTICLES, 0);
            RENDER.tell(name + ", frame");
        });
        ctx.screenshot("bench_" + name);
    }

    private static void journey(ClientTestContext ctx, BlockPos to) {
        ctx.onServerDo(p -> GuidingWindApi.guideTo(
                p, GlobalPos.of(p.level().dimension(), to), GuidingWindApi.Source.COMMAND, null));
        ctx.await("journey started", WindGuide::active);
    }

    /** A block of stone with a tunnel that turns, and side rooms that lead nowhere. */
    private static void cave(ClientTestContext ctx) {
        ctx.onServerDo(p -> {
            var level = p.serverLevel();
            var at = new BlockPos.MutableBlockPos();
            for (int x = 0; x <= 90; x++)
                for (int z = -24; z <= 24; z++)
                    for (int y = 0; y <= 22; y++) {
                        double line = 12 * Math.sin(x / 9.0), up = 8 + 4 * Math.sin(x / 13.0);
                        boolean tunnel = Math.hypot(z - line, y - up) < 3.2 && x > 2 && x < 88;
                        boolean room = Math.hypot(Math.hypot((x % 30) - 15, z), y - 8) < 7;
                        level.setBlock(
                                at.set(x + 200, y - 60, z),
                                (tunnel || room ? Blocks.CAVE_AIR : Blocks.STONE).defaultBlockState(),
                                2);
                    }
            p.teleportTo(level, 206.5, -53, 12 * Math.sin(6 / 9.0) + 0.5, -90, 0);
        });
        ctx.waitTicks(60);
    }

    @ClientTest(value = "what the mod costs", order = 1)
    public static void measure(ClientTestContext ctx) throws Exception {
        var mc = ctx.mc();
        Files.deleteIfExists(Path.of(System.getProperty("guidingwind.bench"))); // never read an old one by mistake
        ctx.giveMainHand(() -> {
            ItemStack s = new ItemStack(ModRegistry.GUIDING_COMPASS.get());
            s.set(ModRegistry.BOOK.get(), 1);
            s.set(ModRegistry.UPGRADES.get(), -1);
            return s;
        });
        ctx.onClient(() -> mc.options.framerateLimit().set(60));
        listen();
        Path jfr = Path.of(System.getProperty("guidingwind.bench") + ".jfr");
        try (var rec = new Recording()) {
            rec.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(5));
            rec.enable("jdk.ObjectAllocationSample").with("throttle", "2000/s");
            rec.start();
            ctx.look(-90, 0);
            scene(ctx, "nothing");
            journey(ctx, new BlockPos(3000, -60, 0));
            scene(ctx, "wind");
            ctx.onClient(() -> {
                ClientConfig.GUIDE.set("minecraft:fox");
                ClientConfig.SPEC.save();
            });
            ctx.await("the fox leads", MobGuide::leads);
            ctx.onClient(() -> mc.options.keyUp.setDown(true));
            scene(ctx, "fox_walking");
            ctx.onClient(() -> {
                mc.options.keyUp.setDown(false);
                ClientConfig.GUIDE.set("");
                ClientConfig.SPEC.save();
            });
            cave(ctx);
            scene(ctx, "cave");
            ctx.onServerDo(GuidingWindApi::stop);
            ctx.onServerDo(p -> p.teleportTo(p.serverLevel(), 0.5, -60, 0.5, 0, 0));
            ctx.waitTicks(20);
            book(ctx);
            server(ctx);
            rec.stop();
            rec.dump(jfr);
        }
        hot(jfr);
        Files.write(Path.of(System.getProperty("guidingwind.bench")), OUT);
    }

    /** Every chapter, drawn many times in a row. */
    private static void book(ClientTestContext ctx) throws Exception {
        var mc = ctx.mc();
        ctx.look(0, -60);
        ctx.clickUse();
        CompassScreen s = ctx.awaitScreen(CompassScreen.class);
        Field f = CompassScreen.class.getDeclaredField("tabs");
        f.setAccessible(true);
        List<?> tabs = (List<?>) f.get(s);
        var open = CompassScreen.class.getDeclaredMethod("openChapter", int.class);
        open.setAccessible(true);
        for (int i = 0; i < tabs.size(); i++) {
            int n = i;
            ctx.onClient(() -> {
                try {
                    open.invoke(s, n);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            ctx.waitTicks(30);
            ctx.onClient(() -> {
                var g = new GuiGraphics(mc, mc.renderBuffers().bufferSource());
                Consumer<Span> draw = span -> {
                    span.open();
                    s.render(g, 200, 120, 0);
                    g.flush();
                    span.close();
                };
                Span warm = new Span(), span = new Span();
                for (int k = 0; k < 60; k++) draw.accept(warm);
                for (int k = 0; k < 150; k++) draw.accept(span);
                span.tell("book, " + ((CompassScreen.Category) tabs.get(n)).key());
            });
        }
        ctx.onClient(() -> mc.setScreen(null));
    }

    private static void server(ClientTestContext ctx) {
        ctx.onServerDo(p -> {
            List<Long> ns = new ArrayList<>();
            for (int k = 0; k < 60; k++) {
                long t = System.nanoTime();
                Missions.entries(p);
                if (k >= 20) ns.add(System.nanoTime() - t);
            }
            tellTimes("server, missions", ns, 0);
        });
        PreviewBench.times(ctx.mc().getSingleplayerServer()).forEach((name, ns) -> tellTimes(name, ns, 0));
    }

    /** Where our own time and memory go: the first method of the mod found on the stack. */
    private static void hot(Path jfr) throws Exception {
        Map<String, Long> time = new HashMap<>(), memory = new HashMap<>();
        try (var file = new RecordingFile(jfr)) {
            while (file.hasMoreEvents()) {
                var e = file.readEvent();
                String type = e.getEventType().getName();
                boolean alloc = type.equals("jdk.ObjectAllocationSample");
                if (!alloc && !type.equals("jdk.ExecutionSample")) continue;
                var thread = alloc ? e.getThread() : e.getThread("sampledThread");
                if (e.getStackTrace() == null || thread == null || !"Render thread".equals(thread.getJavaName()))
                    continue;
                for (RecordedFrame fr : e.getStackTrace().getFrames()) {
                    String c = fr.getMethod().getType().getName();
                    if (!c.startsWith("com.repit.guidingwind.") || c.contains("PerfBench")) continue;
                    String where = c.substring(22) + "." + fr.getMethod().getName() + ":" + fr.getLineNumber();
                    if (alloc) memory.merge(where, e.getLong("weight") / 1024, Long::sum);
                    else time.merge(where, 1L, Long::sum);
                    break;
                }
            }
        }
        top("time, samples", time);
        top("memory, KB", memory);
    }

    private static void top(String title, Map<String, Long> count) {
        long all = count.values().stream().mapToLong(Long::longValue).sum();
        OUT.add("-- " + title + ", " + all + " in all");
        count.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(25)
                .forEach(e -> OUT.add(String.format("%8d  %s", e.getValue(), e.getKey())));
    }
}
