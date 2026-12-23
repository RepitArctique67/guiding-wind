package com.repit.guidingwind.client.wind;

import com.mojang.brigadier.StringReader;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.mixin.ParticleAccess;
import com.repit.guidingwind.mixin.ParticleEngineAccess;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.commands.arguments.ParticleArgument;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Turns an entry of a mix into a particle, for any type of the game or of a mod. An entry is written like in the
 * {@code /particle} command: an id, followed by its settings when the type needs some, e.g.
 * {@code minecraft:dust{color:[1.0,0.5,0.0],scale:1.0}}. A type that needs settings and got none borrows those it was
 * last seen with in the world, else some found by {@link ParticleSettings}. When nothing works, {@link #problem} says why, for the player.
 */
public final class WindParticles {
    private enum Fail {
        MISSING,
        DATA
    }

    /** Entry to its options, or to the reason there are none. */
    private static final Map<String, Object> CACHE = new HashMap<>();

    private static final Map<ParticleType<?>, ParticleOptions> SEEN = new HashMap<>();
    /** Entries whose particle cannot be built (error), and those that work in the world but not in the workshop's window. */
    private static final Set<String> BROKEN = new HashSet<>(), HIDDEN = new HashSet<>();

    private static ClientLevel world;

    static void reloaded() {
        CACHE.clear();
        BROKEN.clear();
        HIDDEN.clear();
    }

    /** A particle with settings was just made for the world: keep them as an example for its type. */
    public static void seen(ParticleOptions options) {
        if (!(options instanceof SimpleParticleType)) SEEN.put(options.getType(), options);
    }

    static ResourceLocation id(String entry) {
        int data = entry.indexOf('{');
        return ResourceLocation.tryParse(data < 0 ? entry : entry.substring(0, data));
    }

    private static Object read(String entry) {
        var level = Minecraft.getInstance().level;
        if (level != world) { // settings may name things of the world's registries
            world = level;
            CACHE.clear();
            ParticleSettings.clear();
        }
        if (CACHE.size() > 500) CACHE.clear(); // a slider makes many
        return CACHE.computeIfAbsent(entry, text -> {
            ResourceLocation id = id(text);
            if (id == null || !BuiltInRegistries.PARTICLE_TYPE.containsKey(id)) return Fail.MISSING;
            if (BuiltInRegistries.PARTICLE_TYPE.get(id) instanceof SimpleParticleType t) return t;
            try {
                return level == null
                        ? Fail.DATA
                        : ParticleArgument.readParticle(new StringReader(text), level.registryAccess());
            } catch (Exception x) {
                // not a particle, or wrong settings: the workshop says so
                return Fail.DATA;
            }
        });
    }

    /** What to build for this entry, or null. */
    public static ParticleOptions options(String entry) {
        Object o = read(entry);
        if (o instanceof ParticleOptions p) return p;
        if (o == Fail.MISSING || entry.indexOf('{') >= 0 || world == null) return null;
        ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.get(id(entry)); // no settings given: some that work
        if (SEEN.containsKey(type)) return SEEN.get(type);
        var v = ParticleSettings.defaults(type, world);
        return v == null ? null : new ParticleSettings(type, world).options(v);
    }

    /** Why this entry shows nothing, in the player's words, or null if it works. */
    static Component problem(String entry) {
        String key = options(entry) == null
                ? read(entry) == Fail.MISSING ? "missing" : entry.indexOf('{') >= 0 ? "wrong" : "data"
                : BROKEN.contains(entry) ? "broken" : HIDDEN.contains(entry) ? "none" : null;
        ResourceLocation id = id(entry);
        return key == null
                ? null
                : Component.translatable(
                        "screen.guidingwind.workshop.preview." + key, id == null ? entry : id.toString());
    }

    /** This entry draws nothing in the workshop's window. */
    static void hidden(String entry, RuntimeException why) {
        if (HIDDEN.add(entry) && why != null)
            GuidingWind.LOGGER.warn("Wind particle {} cannot be shown in the workshop", entry, why);
    }

    /** Lets a particle play its next moment. False: it is over, or cannot go further out of its own setting; it stays as it is. */
    static boolean play(Particle particle, double vx, double vy, double vz) {
        if (!particle.isAlive()) return false;
        particle.setParticleSpeed(vx, vy, vz);
        try {
            particle.tick();
            return true;
        } catch (RuntimeException e) {
            // a particle of another mod that breaks when it moves: the caller drops it
            return false;
        }
    }

    /** The particle of this entry, not added to the world; null if it cannot be built. */
    static Particle make(String entry, double x, double y, double z, double vx, double vy, double vz) {
        ParticleOptions options = options(entry);
        if (options == null || BROKEN.contains(entry)) return null;
        try {
            if (!AIMED.computeIfAbsent(options.getType(), t -> aimed(options)))
                return build(options, x, y, z, vx, vy, vz);
            Particle particle = build(options, 0, 0, 0, vx, vy, vz);
            if (particle == null) return null;
            particle.setPos(x, y, z);
            var a = (ParticleAccess) particle;
            a.guidingwind$xo(x);
            a.guidingwind$yo(y);
            a.guidingwind$zo(z);
            return particle;
        } catch (RuntimeException
                | OutOfMemoryError
                | StackOverflowError e) { // settings far too big, or a type made for its own use only
            BROKEN.add(entry);
            GuidingWind.LOGGER.warn("Wind particle {} cannot be used", entry, e);
            return null;
        }
    }

    private static Particle build(ParticleOptions o, double x, double y, double z, double vx, double vy, double vz) {
        return ((ParticleEngineAccess) Minecraft.getInstance().particleEngine).guidingwind$make(o, x, y, z, vx, vy, vz);
    }

    /** Types that read the speed they are given as a place to reach, and draw all the way there. */
    private static final Map<ParticleType<?>, Boolean> AIMED = new HashMap<>();

    /**
     * Some types take the speed for a target: built far from the world's centre, they grow with the distance until the
     * memory is full. Found by measuring what one costs near the centre, then a little further: they are then always
     * built at the centre and moved.
     */
    private static boolean aimed(ParticleOptions options) {
        if (!(ManagementFactory.getThreadMXBean() instanceof ThreadMXBean memory)) return false;
        long near = 0;
        // the first one only loads its classes; small steps: it may double at each
        for (double far : new double[] {0.5, 0.5, 1, 2, 3, 4, 6, 8, 12, 16}) {
            long before = memory.getCurrentThreadAllocatedBytes();
            Particle particle = build(options, far, 0, 0, 0.1, 0, 0);
            long cost = memory.getCurrentThreadAllocatedBytes() - before;
            if (particle != null) particle.remove();
            if (far == 0.5) near = cost;
            else if (cost > 20_000 && cost > 4 * near) return true;
        }
        return false;
    }

    /** What to write in a mix for this type: its id, with the settings it was seen with if it needs some. */
    static String entry(ResourceLocation id) {
        var level = Minecraft.getInstance().level;
        if (read(id.toString()) != Fail.DATA || level == null) return id.toString();
        var v = settings(id.toString());
        return v == null ? id.toString() : id + v.toString();
    }

    /** Type and settings of an entry, for the editor: those written, else those seen, else some that work; null: none found. */
    static CompoundTag settings(String entry) {
        var level = Minecraft.getInstance().level;
        if (level == null) return null;
        int data = entry.indexOf('{');
        if (data >= 0)
            try {
                return TagParser.parseTag(entry.substring(data));
            } catch (Exception ignored) {
                // settings that cannot be read: those of the particle itself are used below
            }
        ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.get(id(entry));
        ParticleOptions o = SEEN.get(type);
        var v = o == null ? null : new ParticleSettings(type, level).write(o);
        return v != null ? v : ParticleSettings.defaults(type, level);
    }

    /** True if this entry's type has settings of its own. */
    static boolean hasSettings(String entry) {
        ResourceLocation id = id(entry);
        return id != null
                && Minecraft.getInstance().level != null
                && BuiltInRegistries.PARTICLE_TYPE.containsKey(id)
                && !(BuiltInRegistries.PARTICLE_TYPE.get(id) instanceof SimpleParticleType)
                && !new ParticleSettings(BuiltInRegistries.PARTICLE_TYPE.get(id), Minecraft.getInstance().level)
                        .names()
                        .isEmpty();
    }

    private WindParticles() {}
}
