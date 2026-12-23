package com.repit.guidingwind.client;

import com.repit.guidingwind.GuidingWind;

/**
 * Dev-only performance counter (JVM property {@code guidingwind.perf=true}, set by the dev client run).
 * Logs every 10 s the average time per tick spent in the cave search and in our particles.
 * Off in normal play: every call is a single static boolean test.
 */
final class Perf {
    static final boolean ON = Boolean.getBoolean("guidingwind.perf");
    private static long fieldNs, particleNs;
    private static int ticks;

    static void field(long ns) {
        fieldNs += ns;
    }

    static void particle(long ns) {
        particleNs += ns;
    }

    /** Once per client tick. */
    static void tick() {
        if (++ticks < 200) return;
        GuidingWind.LOGGER.info(
                "[perf] cave search {} us/tick, particles {} us/tick, live particles {}",
                fieldNs / 1000 / ticks,
                particleNs / 1000 / ticks,
                WindStreakParticle.live());
        fieldNs = particleNs = 0;
        ticks = 0;
    }

    private Perf() {}
}
