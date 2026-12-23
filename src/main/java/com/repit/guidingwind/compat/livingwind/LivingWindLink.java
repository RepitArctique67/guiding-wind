package com.repit.guidingwind.compat.livingwind;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.JourneyStyle;
import com.repit.guidingwind.client.MobGuide;
import com.repit.guidingwind.client.WindGuide;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Steers Living Wind's wind (either edition) toward the target, for this player only. Both editions feed every effect
 * (leaves, grass, sounds, streaks, shaders, the player's push) from one client class, {@code ClientWindState}: a mixin
 * calls {@link #apply()} before its tick and after each new wind arrives, and the target values are written into its
 * fields. The world's wind on the server (mobs, boats, windmills, clouds) is never touched. Nothing of Living Wind is
 * shipped or compiled against: its fields are found by name, and if one is missing the link cuts itself off cleanly.
 */
public final class LivingWindLink {
    public enum Edition {
        NONE,
        SERVER,
        CLIENT
    }

    /** The version this link was written and tested against. */
    public static final String TESTED = "1.5.1";

    private static final String STATE = "com.macatmovie.livingwind.client.ClientWindState";

    private static Edition edition = Edition.NONE;
    private static String installed = "";
    /** Why the link is off although the mod is there (Living Wind changed its classes); empty: fine. */
    private static String broken = "";

    private static VarHandle strength, direction, turbulence, instability, gust, windy, playerPush, exposure, current;
    private static double cap = 2.0;
    /** Our particles that Living Wind must not blow about: they follow the path we give them. */
    private static final String[] IMMUNE = {
        "footprint",
        "wind_streak",
        "wind_streak_fire",
        "windy_streak",
        "windy_streak_fire",
        "firefly",
        "bubble",
        "dust_ball",
        "mist"
    };

    private static Object streakMin; // its client option "Minimum Streak Wind", read live

    // Computed on the client thread, written by apply() (which may run on the network thread).
    private static volatile boolean steering;
    private static volatile float weight, wStrength, wDirection, wTurbulence, wInstability, wGust;
    private static volatile boolean wWindy;
    // The natural wind, as Living Wind last wrote it (anything that differs from what we wrote).
    private static float nStrength, nDirection, nTurbulence, nInstability, nGust, nPush = 1;
    private static boolean nWindy;
    private static float lStrength = Float.NaN,
            lDirection = Float.NaN,
            lTurbulence = Float.NaN,
            lInstability = Float.NaN,
            lGust = Float.NaN,
            lPush = Float.NaN;
    private static boolean lWindy;

    // The journey.
    private static GlobalPos journey;
    private static double startDistance;
    private static int arrivalGust;
    private static Values last;

    private record Values(
            float strength, float direction, float turbulence, float instability, float gust, boolean windy) {}

    /** Called once at client setup. */
    public static void init() {
        var mods = ModList.get();
        String id = mods.isLoaded("livingwind")
                ? "livingwind"
                : mods.isLoaded("livingwind_client") ? "livingwind_client" : null;
        if (id == null) return;
        edition = id.equals("livingwind") ? Edition.SERVER : Edition.CLIENT;
        installed = mods.getModContainerById(id)
                .map(c -> c.getModInfo().getVersion().toString())
                .orElse("?");
        try {
            Class<?> type = Class.forName(STATE, false, LivingWindLink.class.getClassLoader());
            var look = MethodHandles.privateLookupIn(type, MethodHandles.lookup());
            strength = look.findStaticVarHandle(type, "targetStrength", float.class);
            direction = look.findStaticVarHandle(type, "targetDirection", float.class);
            turbulence = look.findStaticVarHandle(type, "turbulence", float.class);
            instability = look.findStaticVarHandle(type, "directionInstability", float.class);
            gust = look.findStaticVarHandle(type, "gustStrength", float.class);
            windy = look.findStaticVarHandle(type, "windyPeriod", boolean.class);
            playerPush = optional(look, type, "entityWindPlayerMultiplier", float.class);
            exposure = optional(look, type, "exposure", float.class);
            current = optional(look, type, "currentDirection", float.class);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = e.getClass().getSimpleName() + ": " + e.getMessage();
            GuidingWind.LOGGER.warn(
                    "Living Wind {} found, but its classes changed (written for {}): the wind will not be steered. {}",
                    installed,
                    TESTED,
                    broken);
            return;
        }
        try { // our particles keep the path we give them (also listed in its wind_immune tags, data and local)
            var immune = Class.forName("com.macatmovie.livingwind.api.ParticleWindApi")
                    .getMethod("registerImmune", String.class);
            for (String p : IMMUNE) immune.invoke(null, GuidingWind.MODID + ":" + p);
        } catch (Throwable e) { // the tags still do it
            GuidingWind.LOGGER.debug(
                    "Living Wind: ParticleWindApi.registerImmune not found ({}), relying on its tags", e.toString());
        }
        try { // Living Wind's own ceiling, never gone past
            Object v = Class.forName("com.macatmovie.livingwind.config.WindConfig")
                    .getField("MAX_EFFECTIVE_STRENGTH")
                    .get(null);
            if (v instanceof ModConfigSpec.DoubleValue d) cap = d.get();
        } catch (Throwable ignored) { // not loaded in this edition, or renamed: keep 2
        }
        try {
            streakMin = Class.forName("com.macatmovie.livingwind.config.ClientWindConfig")
                    .getField("WIND_STREAKS_MIN_STRENGTH")
                    .get(null);
        } catch (Throwable ignored) {
        }
        GuidingWind.LOGGER.info(
                "Living Wind {} ({} edition) found: the guiding wind steers it (written for {}).",
                installed,
                edition == Edition.SERVER ? "server" : "client",
                TESTED);
    }

    private static VarHandle optional(MethodHandles.Lookup look, Class<?> c, String name, Class<?> type) {
        try {
            return look.findStaticVarHandle(c, name, type);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    /** Living Wind's own ceiling on the strength (its server option), 2 if unknown. */
    static double cap() {
        return cap;
    }

    /** The least strength at which Living Wind draws its own streaks (its option, 0.4 by default), with a margin; 0 if unknown. */
    static double streakFloor() {
        try {
            if (streakMin instanceof ModConfigSpec.DoubleValue d) return d.get() + 0.1;
        } catch (RuntimeException ignored) { // config not loaded yet
        }
        return 0;
    }

    public static Edition edition() {
        return edition;
    }

    public static boolean present() {
        return edition != Edition.NONE;
    }

    public static boolean working() {
        return present() && broken.isEmpty();
    }

    public static String installed() {
        return installed;
    }

    public static String broken() {
        return broken;
    }

    /** Where Living Wind's wind blows now (its convention, degrees), as every effect sees it; NaN if unknown. */
    public static float windHeading() {
        if (!working() || current == null) return Float.NaN;
        try {
            return (float) current.get();
        } catch (RuntimeException e) {
            // not a number: the caller leaves the setting alone
            return Float.NaN;
        }
    }

    /** True while the world's wind is (or is still turning back from) the guiding wind. */
    public static boolean steering() {
        return steering;
    }

    /** How many of our own streaks to keep beside Living Wind's: 1 all, 0.35 light, 0 none. */
    public static double trailFactor() {
        if (!working() || !ClientConfig.LW_ENABLED.get()) return 1;
        return switch (ClientConfig.LW_TRAILS.get()) {
            case FULL -> 1;
            case LIGHT -> 0.35;
            case OFF -> 0;
        };
    }

    /** The guide ended at the target: one last gust, then the natural wind comes back. */
    public static void arrived() {
        if (steering) arrivalGust = 30;
    }

    /** Leaving the world: the natural wind at once, nothing of this journey blows in the next world. */
    public static void reset() {
        boolean was = steering;
        steering = false;
        weight = 0;
        journey = null;
        last = null;
        arrivalGust = 0;
        if (!was || !working()) return;
        try { // only what is still ours is put back
            if ((float) strength.get() == lStrength) strength.set(nStrength);
            if ((float) direction.get() == lDirection) direction.set(nDirection);
            if ((float) turbulence.get() == lTurbulence) turbulence.set(nTurbulence);
            if ((float) instability.get() == lInstability) instability.set(nInstability);
            if ((float) gust.get() == lGust) gust.set(nGust);
            if ((boolean) windy.get() == lWindy) windy.set(nWindy);
            restorePush();
        } catch (RuntimeException | LinkageError e) {
            GuidingWind.LOGGER.debug("Living Wind: the natural wind was not put back ({})", e.toString());
        }
        lStrength = lDirection = lTurbulence = lInstability = lGust = Float.NaN;
    }

    /** Once per client tick. */
    public static void tick() {
        if (!working()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || mc.isPaused()) return;
        GlobalPos target = WindGuide.target();
        double returnTicks = ClientConfig.LW_RETURN.get() * 20;
        float w = weight;
        if (guides(mc.level, target)) {
            w = Math.min(1, w + 1 / 40f); // two seconds to turn toward the target
            blowToward(player, target, w);
        } else if (arrivalGust > 0 && last != null) {
            arrivalGust--;
            last = new Values(last.strength(), last.direction(), last.turbulence(), last.instability(), 1.2f, false);
            if (arrivalGust == 0) journey = null;
        } else {
            journey = null;
            w = (float) Math.max(0, w - 1 / returnTicks); // back to the natural wind, softly
        }
        if (last == null || w <= 0) {
            if (steering) restorePush();
            steering = false;
            weight = 0;
            return;
        }
        wStrength = last.strength();
        wDirection = last.direction();
        wTurbulence = last.turbulence();
        wInstability = last.instability();
        wGust = last.gust();
        wWindy = last.windy();
        weight = w;
        steering = true;
    }

    /** Living Wind's wind shows the way now: a journey here, not over yet, and led by the wind. */
    private static boolean guides(ClientLevel level, GlobalPos target) {
        return ClientConfig.LW_ENABLED.get()
                && target != null
                && target.dimension().equals(level.dimension())
                && arrivalGust == 0
                && (!MobGuide.leads()
                        || JourneyStyle.windToo()); // a creature guide alone, unless the wind is asked for
    }

    /** The wind wanted on this tick of the journey, stronger as the target comes near, and its push on the player. */
    private static void blowToward(LocalPlayer player, GlobalPos target, float w) {
        BlockPos aim = WindGuide.aim();
        if (aim == null) aim = target.pos();
        double dx = aim.getX() + 0.5 - player.getX(),
                dz = aim.getZ() + 0.5 - player.getZ(),
                distance = Math.sqrt(dx * dx + dz * dz);
        if (journey == null
                || !journey.dimension().equals(target.dimension())
                || journey.pos().distSqr(target.pos()) > 64 * 64) startDistance = distance; // a new journey
        journey = target;
        float heading = distance < 1 && last != null ? last.direction() : LivingWindProfile.heading(dx, dz);
        var values = profile(distance, heading);
        float g = values.gust();
        if (WindGuide.gusting()) g = Math.max(g, 1.0f); // the gust key: the world's wind rushes too
        last = new Values(
                values.strength(),
                values.directionDegrees(),
                values.turbulence(),
                values.instability(),
                g,
                values.windyPeriod());
        push(player, heading, values.strength(), w);
    }

    /** The chosen strength (a preset, or the player's own settings) at this distance from the target. */
    private static LivingWindProfile.Values profile(double distance, float heading) {
        var preset = ClientConfig.LW_PRESET.get();
        boolean custom = preset == LivingWindProfile.Preset.CUSTOM;
        double far = custom ? ClientConfig.LW_FAR.get() : preset.far,
                near = custom ? ClientConfig.LW_NEAR.get() : preset.near;
        // its streaks from the start of the journey
        if (preset == LivingWindProfile.Preset.NORMAL || preset == LivingWindProfile.Preset.STORM) {
            far = Math.max(far, streakFloor());
            near = Math.max(near, far);
        }
        return LivingWindProfile.at(
                LivingWindProfile.progress(startDistance, distance, ClientConfig.LW_FULL_AT.get()),
                heading,
                far,
                near,
                custom ? ClientConfig.LW_GUSTS.get() : preset.gusts,
                ClientConfig.LW_WINDY_NEAR.get(),
                cap);
    }

    /** A light push toward the target (our own, the same in both editions); Living Wind's own push of the player waits meanwhile. */
    private static void push(LocalPlayer player, float heading, float windStrength, float w) {
        double amount = ClientConfig.LW_PUSH.get();
        if (amount <= 0
                || player.isPassenger()
                || player.getAbilities().flying
                || player.isSpectator()
                || player.isFallFlying()
                || player.isShiftKeyDown()) return;
        float shelter = exposure == null ? 1 : (float) exposure.get();
        double a = 0.004 * amount * Math.min(windStrength, 2) * shelter * w * (player.onGround() ? 1 : 0.5);
        double rad = Math.toRadians(heading);
        player.setDeltaMovement(player.getDeltaMovement().add(-Math.sin(rad) * a, 0, Math.cos(rad) * a));
    }

    private static void restorePush() {
        if (playerPush != null && !Float.isNaN(lPush) && (float) playerPush.get() == lPush) playerPush.set(nPush);
        lPush = Float.NaN;
    }

    /** From the mixin: before Living Wind's tick and after each new wind. Writes the guiding wind over the natural one. */
    public static void apply() {
        if (!steering) return;
        try {
            float strengthNow = (float) strength.get(),
                    directionNow = (float) direction.get(),
                    turbulenceNow = (float) turbulence.get(),
                    i = (float) instability.get(),
                    gustNow = (float) gust.get();
            boolean windyNow = (boolean) windy.get();
            if (strengthNow != lStrength) nStrength = strengthNow; // Living Wind wrote a new natural value
            if (directionNow != lDirection) nDirection = directionNow;
            if (turbulenceNow != lTurbulence) nTurbulence = turbulenceNow;
            if (i != lInstability) nInstability = i;
            if (gustNow != lGust) nGust = gustNow;
            if (windyNow != lWindy) nWindy = windyNow;
            float w = weight;
            strength.set(lStrength = LivingWindProfile.mix(nStrength, wStrength, w));
            direction.set(lDirection = LivingWindProfile.mixDegrees(nDirection, wDirection, w));
            turbulence.set(lTurbulence = LivingWindProfile.mix(nTurbulence, wTurbulence, w));
            instability.set(lInstability = LivingWindProfile.mix(nInstability, wInstability, w));
            gust.set(lGust = LivingWindProfile.mix(nGust, wGust, w));
            windy.set(lWindy = w > 0.5 ? wWindy : nWindy);
            if (playerPush != null) {
                float p = (float) playerPush.get();
                if (p != lPush) nPush = p;
                playerPush.set(lPush = nPush * (1 - w));
            }
        } catch (RuntimeException | LinkageError e) {
            broken = e.getClass().getSimpleName() + ": " + e.getMessage();
            steering = false;
            GuidingWind.LOGGER.warn("Living Wind {}: steering its wind failed, the link is off. {}", installed, broken);
        }
    }

    private LivingWindLink() {}
}
