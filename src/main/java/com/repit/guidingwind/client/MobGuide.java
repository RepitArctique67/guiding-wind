package com.repit.guidingwind.client;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.wind.GhostBuffers;
import com.repit.guidingwind.client.wind.WindDef;
import com.repit.guidingwind.client.wind.WindObjects;
import com.repit.guidingwind.client.wind.WindParticles;
import com.repit.guidingwind.compat.geckolib.GeckoWinds;
import com.repit.guidingwind.guide.GuidePath;
import com.repit.guidingwind.guide.GuideRoute;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

/**
 * A creature that shows the way instead of the wind: it walks a few blocks ahead on a path that the player can take,
 * waits, looks back, and comes to fetch the player. Any living creature of the game or of a mod, by its id. Only an
 * image on this client: it is in no world, nothing can touch it.
 */
@EventBusSubscriber(modid = GuidingWind.MODID, value = Dist.CLIENT)
public final class MobGuide {
    private static final int AHEAD = 32;
    private static final long BUDGET_NS = 250_000L;

    private static @Nullable LivingEntity mob;
    private static @Nullable String mobId, shape;
    private static final Set<String> BROKEN = new HashSet<>();
    private static GuideDef def = GuideDef.parse("", new JsonObject());
    private static GuidePath.Can can = GuidePath.Can.SWIM;
    private static boolean glides;
    /** What it is doing, for its animation and its effects. */
    private static String motion = "idle";
    /** It went over to the other side, and waits for the player there. */
    private static boolean across;

    private static @Nullable Vec3 landing;
    private static @Nullable ClientLevel world;
    private static @Nullable GuideRoute search;
    /** Places found blocked on this journey. */
    private static final List<BlockPos> DEAD = new ArrayList<>();

    private static boolean searchExtends;
    /**
     * The way, smoothed, with the height of the ground and the length up to each point. The mob and the player both have a
     * place along it ({@code along}, {@code playerAlong}, in blocks): the mob always goes forward, between its nearest and its
     * farthest distance from the player.
     */
    private static List<Vec3> way = List.of();

    private static double[] length = {0};
    private static double along, playerAlong, playerSpeed, aside;
    private static int cutAt;
    /** Bursts: a little faster for a while, then calmer ({@code burstTo} is where {@code burst} is heading). */
    private static double burst, burstTo, sway, habit = 0.2, waitAt;

    private static int burstTicks;
    /** The way just ahead can be seen by the player: it does not stop behind a corner. */
    private static boolean openAhead = true;

    private static boolean wayEnds;
    /** The way must be changed from a little ahead of the mob on. */
    private static boolean turnOff;

    private static boolean leaving;
    private static BlockPos lastAim = BlockPos.ZERO;
    /** Blocks per tick along the way, never backward. */
    private static double speed, fall;
    /** How much it is gaining or losing speed, itself gradual. */
    private static double rise;

    private static boolean onGround, swimming;
    /** Under the surface with a diving player; how much it rose this tick (its body leans that way). */
    private static boolean deep;

    private static double climb;
    /** Ticks since the player last saw it. */
    private static int unseen;

    private static int driven, waiting, left, stuck, glance, greet, cooldown, farewell, still;
    private static float shown, shownO;
    private static Vec3 lastPlayer = Vec3.ZERO;
    private static double pace;

    /** A creature guides instead of the wind. */
    public static boolean on() {
        return GuideDef.of(GuideDef.chosen()) != null;
    }

    /** It is the one showing the way, once chosen; only divination keeps its black wind, and the way out of a cave its fireflies. */
    public static boolean leads() {
        return on() && !WindGuide.dark && !WindGuide.exitMode();
    }

    static boolean failed(String subject) {
        return BROKEN.contains(subject);
    }

    private static void broken(String why, Throwable e) {
        GuidingWind.LOGGER.warn("Guide {} {}: the next choice, or the wind, guides instead", shape, why, e);
        BROKEN.add(shape);
        forget();
    }

    private static void clearWay() {
        way = List.of();
        length = new double[] {0};
        along = playerAlong = playerSpeed = aside = 0;
    }

    /** Where it lights the place, and how much (0: not at all). */
    static int glow() {
        return mob == null || shown < 0.5f || !on() ? 0 : def.glow();
    }

    static @Nullable BlockPos lamp() {
        return mob == null
                ? null
                : BlockPos.containing(mob.getX(), mob.getY() + Math.min(1, mob.getBbHeight() * 0.7), mob.getZ());
    }

    static void forget() {
        mob = null;
        world = null;
        search = null;
        clearWay();
        shown = shownO = 0;
        driven = farewell = unseen = 0;
        DEAD.clear();
        across = cutBack = false;
        floatFrom = floatEnd = null;
        landing = null;
        lastAim = BlockPos.ZERO;
        bestLeft = Double.MAX_VALUE;
        noGain = atEdge = effort = 0;
        looked = -1;
    }

    /** Sent away for a while by the player: the journey goes on, and it waits for the next call. */
    private static boolean away;

    /** The compass is clicked: it shrinks and goes; clicked again, it is back at the player's side. */
    public static void call(LocalPlayer player) {
        away = !away;
        if (away && mob != null && shown > 0) vanish();
        player.displayClientMessage(
                Component.translatable(away ? "message.guidingwind.guide_away" : "message.guidingwind.guide_back"),
                true);
    }

    public static boolean away() {
        return away;
    }

    /** A journey begins or ends: it is there for the next one. */
    static void present() {
        away = false;
    }

    /** The journey is over: it stops, looks at the player, then fades. */
    static void arrived() {
        if (mob != null && shown > 0) farewell = 70;
    }

    /** This tick, lead toward {@code aim} ({@code exact}: that very place; else a direction, whatever the height). */
    static void lead(ClientLevel level, LocalPlayer player, BlockPos aim, boolean exact) {
        if (away) return;
        driven = 2;
        farewell = 0;
        if (aim.getY() == 0) exact = false; // a place whose height is not known
        GuideDef d = GuideDef.of(GuideDef.chosen());
        if (d == null) return;
        if (world == level
                && mob != null
                && shown > 0
                && !GuideDef.chosen().equals(mobId)) { // another one takes over: this one goes first
            if (!leaving) vanish();
            driven = 0;
            return;
        }
        if (world != level
                || mob == null
                || !GuideDef.chosen().equals(mobId)
                || !d.usable().equals(shape)) {
            if (!create(level, d)) return;
        }
        settings(d);
        if (aim.distSqr(lastAim) > 64) { // another target: the rest of the way changes, without stopping
            lastAim = aim;
            bestLeft = Double.MAX_VALUE;
            noGain = atEdge = effort = 0;
            looked = -1;
            DEAD.clear();
            search = null;
            turnOff = !way.isEmpty();
            wayEnds = false;
        }
        if (leaving && shown > 0) {
            driven = 0;
            return;
        }
        if (floatEnd != null) return;
        leaving = false;
        boolean hidden = shown <= 0;
        double far = hidden ? 0 : mob.position().distanceTo(player.position());
        if (across) { // on the other side: the player finds their own way, it watches and waits
            if (far < nearest() + 3) {
                across = false;
                clearWay();
                wayEnds = false;
            } else if (far > 64 + farthest()) vanish();
            return;
        }
        if (!hidden && mob.tickCount % 5 == 0) {
            unseen = far < 2.5 || sees(level, player, mob.getEyePosition()) ? 0 : unseen + 5;
            openAhead =
                    way.isEmpty() || sees(level, player, pointAt(along + 1.5).add(0, mob.getEyeHeight(), 0));
        }
        // Really lost (too far, gone another way, long out of sight while walking): it appears again ahead of the
        // player.
        boolean lost = !hidden
                && (flat(mob.position(), player.position()) > Math.max(24, farthest() + 10) + pace * 40
                        || Math.abs(mob.getY() - player.getY()) > 32
                        || !way.isEmpty() && aside > farthest() + pace * 10
                        || unseen > 60 && still == 0);
        left = lost ? left + 1 : 0;
        if (left > 30) {
            left = 0;
            vanish();
            return;
        }
        if (hidden && landing != null) { // appears there
            mob.moveTo(landing.x, landing.y, landing.z, yawTo(landing, player.position()), 0);
            mob.yBodyRot = mob.yBodyRotO = mob.yHeadRot = mob.yHeadRotO = mob.getYRot();
            landing = null;
            across = onGround = true;
            speed = fall = 0;
            unseen = left = 0;
            shown = shownO = 0.01f;
            return;
        }
        if (!hidden && !way.isEmpty()) watch(level, far, exact);
        plan(level, player, hidden, exact);
    }

    /** The nearest it has been to the destination, and how long ago. */
    private static double bestLeft = Double.MAX_VALUE;

    private static int noGain, atEdge;
    /** 0: as usual; 1: it looks for a way around, much further. */
    private static int effort;

    private static int looked = -1;

    /** It always gets there: stopped at an edge or going round in circles, it looks further around, then goes on from the other side. */
    private static void watch(ClientLevel level, double far, boolean exact) {
        double dx = lastAim.getX() + 0.5 - mob.getX(),
                dz = lastAim.getZ() + 0.5 - mob.getZ(),
                left = Math.sqrt(dx * dx + dz * dz);
        if (left < bestLeft - 3) {
            bestLeft = left;
            noGain = atEdge = effort = 0;
            looked = -1;
            return;
        }
        if (left < (exact ? 12 : 5)) return; // there, or just above it
        boolean edge = wayEnds && !there && length[length.length - 1] - along < 4 && speed < 0.02;
        if (edge) atEdge++;
        if (still == 0 && far < farthest() + 6) noGain++;
        if (atEdge == 40 && effort == 0) { // a wider search, from where it stands
            effort = 1;
            search = null;
            turnOff = false;
            wayEnds = false;
            cutBack = true;
        }
        if (looked < 0 && (atEdge > 45 || noGain > 300)) looked = 0;
        if (looked >= 0 && landing == null) {
            for (int tries = 0; tries < 3 && landing == null; tries++) {
                var s = GuideRoute.beyond(
                        level,
                        (x, z) -> level.getChunkSource().hasChunk(x >> 4, z >> 4),
                        can,
                        mob.blockPosition(),
                        lastAim,
                        looked++);
                if (s != null) landing = point(s);
                if (looked >= GuideRoute.PLACES) looked = 0; // again: the world may have loaded further
            }
            if (landing != null) {
                bestLeft = Double.MAX_VALUE;
                noGain = atEdge = effort = 0;
                looked = -1;
                if (def.across() || landing.distanceTo(mob.position()) > 48) vanish(); // it appears there
                else floatTo(level, landing);
            }
        }
    }

    /** No way on foot: it rises, floats over, and comes down on the other side. */
    private static @Nullable Vec3 floatFrom, floatEnd;

    private static double floated, floatTop;

    private static void floatTo(ClientLevel level, Vec3 to) {
        floatFrom = mob.position();
        floatEnd = to;
        floated = 0;
        landing = null;
        floatTop = Math.max(floatFrom.y, to.y) + 1; // above everything on its way
        for (double f = 0; f <= 1; f += 0.04) {
            Vec3 p = floatFrom.lerp(to, f);
            floatTop = Math.max(floatTop, GuideRoute.top(level, Mth.floor(p.x), Mth.floor(p.z)) + 1.2);
        }
        clearWay();
        search = null;
    }

    /** One tick of it: slowly at both ends, with a few motes of wind under it. */
    private static void floating(ClientLevel level) {
        Vec3 from = floatFrom, to = floatEnd;
        double far = flat(from, to), climb = floatTop - from.y, down = floatTop - to.y;
        floated = Math.min(1, floated + 0.22 / Math.max(6, far + climb + down));
        double s = floated * floated * (3 - 2 * floated),
                up = climb / Math.max(1, far + climb + down),
                over = 1 - down / Math.max(1, far + climb + down);
        double across = Mth.clamp((s - up) / Math.max(0.01, over - up), 0, 1),
                y =
                        s < up
                                ? from.y + climb * s / up
                                : s > over ? floatTop - down * (s - over) / Math.max(0.01, 1 - over) : floatTop;
        Vec3 p = new Vec3(from.x + (to.x - from.x) * across, y, from.z + (to.z - from.z) * across);
        mob.setPos(p.x, p.y, p.z);
        float yaw = yawTo(from, to);
        mob.setYRot(Mth.rotLerp(0.15f, mob.getYRot(), yaw));
        mob.yBodyRot = mob.yHeadRot = mob.getYRot();
        if (mob.tickCount % 2 == 0)
            level.addParticle(
                    ParticleTypes.CLOUD,
                    p.x + (mob.getRandom().nextDouble() - 0.5) * mob.getBbWidth(),
                    p.y,
                    p.z + (mob.getRandom().nextDouble() - 0.5) * mob.getBbWidth(),
                    0,
                    -0.04,
                    0);
        if (floated < 1) return;
        floatFrom = floatEnd = null;
        speed = fall = 0;
        onGround = true;
        wayEnds = false;
        across(); // it waits there for the player, who finds their own way
    }

    private static void across() {
        across = true;
        unseen = left = 0;
    }

    private static boolean cutBack, there;

    private static double nearest() {
        return def.nearest();
    }

    private static double farthest() {
        return Math.max(nearest() + 2, def.farthest());
    }

    private static boolean sees(ClientLevel level, LocalPlayer player, Vec3 point) {
        return level.clip(new ClipContext(
                                player.getEyePosition(),
                                point,
                                ClipContext.Block.VISUAL,
                                ClipContext.Fluid.NONE,
                                player))
                        .getType()
                == HitResult.Type.MISS;
    }

    /** It fades where it is; once gone, it appears again ahead of the player. */
    private static void vanish() {
        leaving = true;
        floatFrom = floatEnd = null;
        driven = 0;
    }

    private static boolean create(ClientLevel level, GuideDef d) {
        forget();
        mobId = GuideDef.chosen();
        shape = d.usable();
        // A model is carried by a creature that is never drawn: it only holds the place and the turns.
        EntityType<?> t = model() ? EntityType.PIG : GuideDef.creature(shape);
        try {
            if (t != null && t.create(level) instanceof LivingEntity le) mob = le;
            if (mob == null) throw new IllegalStateException("not a creature");
        } catch (RuntimeException | LinkageError e) {
            broken("cannot be created", e);
            return false;
        }
        var poster = GuideAccess.poster(mobId);
        if (poster != null) look(mob, poster.look());
        else if (!model()) look(mob, JourneyStyle.nbt(mobId));
        mob.setSilent(true);
        mob.noPhysics = true; // pushes nobody
        lives = !model();
        world = level;
        return true;
    }

    /** A captured creature looks as it did: its colour, its variant, young or not. Its name is not shown above it. */
    public static void look(LivingEntity mob, CompoundTag look) {
        if (look.isEmpty()) return;
        try {
            mob.load(look);
        } catch (RuntimeException e) {
            GuidingWind.LOGGER.debug("Guide look not applied: {}", e.toString());
        }
        mob.setCustomName(null);
        mob.setPos(0, 0, 0);
        mob.setDeltaMovement(Vec3.ZERO);
    }

    private static boolean model() {
        return shape != null && model(shape);
    }

    /** What it can do: the choice, else what the creature itself says (it flies, it stands on lava). */
    private static void settings(GuideDef d) {
        if (!d.holds().equals(def.holds()) || mob.tickCount == 0) mob.setItemSlot(EquipmentSlot.MAINHAND, d.held());
        def = d;
        glides = glides(d, mob, shape);
        can = can(d, mob, shape);
    }

    private static boolean model(String shape) {
        return shape.startsWith("gecko:") || shape.startsWith("model:");
    }

    public static boolean glides(GuideDef d, LivingEntity mob, String shape) {
        if (!d.moves().isEmpty() || model(shape)) return d.moves().contains("glide");
        return mob instanceof FlyingAnimal || mob instanceof FlyingMob || mob.isNoGravity();
    }

    public static GuidePath.Can can(GuideDef d, LivingEntity mob, String shape) {
        boolean auto = d.moves().isEmpty(), own = auto && !model(shape);
        return new GuidePath.Can(
                auto || d.moves().contains("swim"),
                glides(d, mob, shape)
                        || d.moves().contains("water_walk")
                        || own && mob.canStandOnFluid(Fluids.WATER.defaultFluidState()),
                d.moves().contains("lava_walk") || own && mob.canStandOnFluid(Fluids.LAVA.defaultFluidState()));
    }

    // ------------------------------------------------------------------ the way

    private static void plan(ClientLevel level, LocalPlayer player, boolean hidden, boolean exact) {
        if (search != null) {
            if (!search.work(
                    4000,
                    System.nanoTime()
                            + (way.isEmpty() || length[length.length - 1] - along < 14 + pace * 40
                                    ? 4 * BUDGET_NS
                                    : BUDGET_NS))) return;
            take(level, player, hidden);
            return;
        }
        if (cooldown > 0) {
            cooldown--;
            return;
        }
        if (cutBack) { // starts again from its feet
            cutBack = false;
            Vec3 keep = mob.position();
            clearWay();
            way = new ArrayList<>(List.of(keep, keep));
            length = new double[] {0, 0};
        }
        boolean none = way.isEmpty();
        double rest = length[length.length - 1] - along;
        if (!none
                && !turnOff
                && (wayEnds || rest > 22 + pace * 60)) { // the faster the player, the earlier it looks ahead
            if (wayEnds && rest < 4 && speed < 0.02 && ++stuck > 60) { // at the edge: something may have opened since
                stuck = 0;
                wayEnds = false;
            }
            return;
        }
        // From the player when it has to appear, else from where it is, else from a place ahead on the way it has.
        cutAt = none ? 0 : way.size() - 1;
        if (turnOff) while (cutAt > 1 && length[cutAt] > along + 3 + pace * 10) cutAt--;
        Vec3 from = hidden ? footing(level, player) : none ? mob.position() : way.get(cutAt);
        double[] span = water(level, from.x, from.y, from.z);
        if (span != null)
            from = new Vec3(from.x, span[1], from.z); // under water: its way is found at the surface above
        BlockPos start = BlockPos.containing(from.x, from.y + 0.1, from.z);
        searchExtends = !none && !hidden;
        search = new GuideRoute(
                level,
                (x, z) -> level.getChunkSource().hasChunk(x >> 4, z >> 4),
                can,
                start,
                lastAim,
                exact,
                AHEAD + Math.min(40, pace * 60),
                effort > 0,
                DEAD);
    }

    /** Where it can stand near the player: the ground below one who flies, the surface above one who dives. */
    private static Vec3 footing(ClientLevel level, LocalPlayer player) {
        Vec3 p = player.position();
        int top = GuideRoute.top(level, player.getBlockX(), player.getBlockZ());
        boolean above = p.y > top,
                dives =
                        player.isInWater()
                                && level.getFluidState(new BlockPos(player.getBlockX(), top - 1, player.getBlockZ()))
                                        .is(FluidTags.WATER);
        return above || dives ? new Vec3(p.x, top, p.z) : p;
    }

    private static void take(ClientLevel level, LocalPlayer player, boolean hidden) {
        GuidePath path = search.path();
        List<GuidePath.Step> steps = path.steps();
        boolean blocked = search.stuck();
        there = search.arrived();
        search = null;
        cooldown = 2;
        turnOff = false;
        if (steps.size() < 2 && !hidden) {
            wayEnds = true;
            cooldown = 10;
            return;
        }
        Vec3 here = steps.size() < 2
                ? footing(level, player)
                : null; // not one step from there: it still comes to the player's side, then floats over
        List<Vec3> found = here != null ? new ArrayList<>(List.of(here, here)) : smooth(steps, path);
        stuck = 0;
        wayEnds = blocked || there || here != null;
        if (searchExtends && cutAt < way.size()) { // joined to what it has; a piece behind is kept, to walk back on
            int first = 0;
            while (first < cutAt && length[first + 1] < Math.min(along, playerAlong) - 16) first++;
            double dropped = length[first];
            List<Vec3> joined = new ArrayList<>(way.subList(first, cutAt + 1));
            joined.addAll(found.subList(1, found.size()));
            int safe = 0; // where the two meet is rounded too, but not under its feet
            while (safe < joined.size() - 1
                    && length[Math.min(length.length - 1, first + safe)] < along + 1.5
                    && first + safe < cutAt) safe++;
            bend(joined, Math.max(safe, cutAt - first - 14), path);
            setWay(joined);
            along -= dropped;
            playerAlong -= dropped;
            return;
        }
        setWay(found);
        along = hidden ? Math.min(length[length.length - 1], 3) : 0;
        playerAlong = place(player.position(), 0, length[length.length - 1]);
        playerSpeed = 0;
        if (hidden) { // appears a little ahead of the player, on the way
            Vec3 p = pointAt(along);
            mob.moveTo(p.x, p.y, p.z, yawTo(player.position(), p), 0);
            mob.yBodyRot = mob.yBodyRotO = mob.yHeadRot = mob.yHeadRotO = mob.getYRot();
            speed = still > 0 ? 0 : pace; // joins a walk already begun; else a look at the player, then off it goes
            fall = 0;
            glance = greet = still > 0 ? 12 : 0;
            onGround = true;
            shown = shownO = 0.01f;
        }
    }

    private static void setWay(List<Vec3> points) {
        way = points;
        length = new double[points.size()];
        for (int i = 1; i < length.length; i++) length[i] = length[i - 1] + flat(points.get(i - 1), points.get(i));
    }

    private static int index(double at) {
        int i = Arrays.binarySearch(length, at);
        return Mth.clamp(i >= 0 ? i : -i - 2, 0, Math.max(0, length.length - 2));
    }

    private static Vec3 pointAt(double at) {
        if (way.size() < 2) return way.isEmpty() ? mob.position() : way.getFirst();
        int i = index(at);
        double l = length[i + 1] - length[i];
        return way.get(i).lerp(way.get(i + 1), l < 1.0E-6 ? 0 : Mth.clamp((at - length[i]) / l, 0, 1));
    }

    /** The place along the way nearest to this point, between two places. Also measures how far aside it is. */
    private static double place(Vec3 p, double from, double to) {
        double best = Double.MAX_VALUE, at = from;
        for (int i = index(Math.max(0, from)); i < way.size() - 1 && length[i] <= to; i++) {
            Vec3 a = way.get(i), b = way.get(i + 1);
            double dx = b.x - a.x,
                    dz = b.z - a.z,
                    l = dx * dx + dz * dz,
                    f = l < 1.0E-9 ? 0 : Mth.clamp(((p.x - a.x) * dx + (p.z - a.z) * dz) / l, 0, 1);
            double ex = a.x + dx * f - p.x, ez = a.z + dz * f - p.z, d = ex * ex + ez * ez;
            if (d < best) {
                best = d;
                at = length[i] + Math.sqrt(l) * f;
            }
        }
        aside = best == Double.MAX_VALUE ? 0 : Math.sqrt(best);
        return at;
    }

    /** From block to block to the curve that a creature would follow: straight where there is room, wide bends elsewhere. */
    static List<Vec3> smooth(List<GuidePath.Step> steps, GuidePath path) {
        if (steps.isEmpty()) return List.of();
        List<Vec3> pts = new ArrayList<>();
        int i = 0;
        pts.add(point(steps.getFirst()));
        while (i < steps.size() - 1) { // as far as it can go straight over even ground
            int j = i + 1;
            while (j + 1 < steps.size() && j - i < 24 && straight(point(steps.get(i)), point(steps.get(j + 1)), path))
                j++;
            pts.add(point(steps.get(j)));
            i = j;
        }
        List<Vec3> out = new ArrayList<>(); // a point every half block
        out.add(pts.getFirst());
        for (int k = 1; k < pts.size(); k++) {
            Vec3 a = pts.get(k - 1), b = pts.get(k);
            int n = (int) Math.max(1, Math.round(a.distanceTo(b) * 2));
            for (int q = 1; q <= n; q++) out.add(a.lerp(b, q / (double) n));
        }
        bend(out, 0, path);
        return out;
    }

    /** Opens the corners after this point: each place moves toward the middle of those around it, as long as there is room. */
    private static void bend(List<Vec3> p, int from, GuidePath path) {
        int n = p.size();
        for (int pass = 0; pass < 24; pass++) {
            for (int i = Math.max(1, from + 1); i < n - 1; i++) {
                int k = Math.min(5 - pass / 6, Math.min(i - from, n - 1 - i)); // wide first, then finer
                Vec3 a = p.get(i - k), b = p.get(i + k), c = p.get(i);
                double x = c.x + ((a.x + b.x) / 2 - c.x) * 0.5, z = c.z + ((a.z + b.z) / 2 - c.z) * 0.5;
                if (Math.abs(x - c.x) + Math.abs(z - c.z) > 0.002 && path.open(x, c.y, z))
                    p.set(i, new Vec3(x, c.y, z));
            }
        }
    }

    private static Vec3 point(GuidePath.Step s) {
        return new Vec3(s.pos().getX() + 0.5, s.floor(), s.pos().getZ() + 0.5);
    }

    /** Even, open ground all along the line between these two places. */
    private static boolean straight(Vec3 a, Vec3 b, GuidePath path) {
        if (Math.abs(a.y - b.y) > 0.01) return false;
        int n = (int) Math.ceil(flat(a, b) * 3);
        for (int i = 1; i < n; i++) {
            Vec3 p = a.lerp(b, i / (double) n);
            if (!path.open(p.x, p.y, p.z)) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ the walk

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        if (mob == null || mc.isPaused()) return;
        if (mc.level != world || mc.player == null) {
            forget();
            return;
        }
        Vec3 p = mc.player.position();
        double step = p.subtract(lastPlayer).horizontalDistance();
        if (step < 10) pace += (step - pace) * Math.min(0.5, 0.1 + pace * 0.1); // not a teleport
        still = pace < 0.02 ? still + 1 : 0;
        lastPlayer = p;
        shownO = shown;
        if (farewell > 0) farewell--;
        boolean wanted = driven > 0 && --driven > 0 || farewell > 10;
        if (shown > 0) {
            shown = Mth.clamp(shown + (wanted ? 0.1f : -0.1f), 0, 1);
            if (shown <= 0) {
                wayEnds = false;
                unseen = left = 0;
                clearWay();
                search = null;
                return;
            }
            try {
                walk(mc.level, mc.player);
            } catch (RuntimeException ex) { // a creature that cannot live out of a world
                broken("failed", ex);
            }
        }
    }

    private static void walk(ClientLevel level, LocalPlayer player) {
        LivingEntity g = mob;
        g.setOldPosAndRot();
        g.yBodyRotO = g.yBodyRot;
        g.yHeadRotO = g.yHeadRot;
        g.tickCount++;
        if (floatEnd != null) {
            floating(level);
            return;
        }
        Vec3 pos = g.position();
        double end = length[length.length - 1];
        if (!way.isEmpty()) { // where the player is along the way, and how fast they go along it
            double was = playerAlong, window = 3 + pace * 5;
            playerAlong = place(player.position(), was - window, was + window);
            if (g.tickCount % 10
                    == 0) { // a corner cut, a jump down: the player may be much further along than it seems
                double here0 = aside, found = place(player.position(), 0, end);
                if (aside < here0 - 1.5) playerAlong = found;
                else aside = here0;
            }
            playerSpeed += (Mth.clamp(playerAlong - was, -pace * 1.5, pace * 1.5) - playerSpeed) * 0.2;
        }
        double goal = 0,
                gap = Math.min(along - playerAlong, pos.distanceTo(player.position()) * 1.6 + 2),
                near = nearest() + pace * 3,
                most = farthest() + pace * 5; // more room at high speed
        if (greet > 0) greet--;
        else if (farewell == 0 && !way.isEmpty()) {
            double lively = def.liveliness();
            if (--burstTicks <= 0) { // like an animal on a path: trots for a while, then takes it easy
                boolean trot = burstTo <= 0;
                burstTo = trot
                        ? 0.15 + g.getRandom().nextDouble() * 0.25
                        : -0.12 * g.getRandom().nextDouble();
                burstTicks = trot
                        ? 25 + g.getRandom().nextInt(40)
                        : 60 + g.getRandom().nextInt(120);
            }
            burst += (burstTo * lively - burst) * 0.03;
            double walk = Math.max(playerSpeed, 0);
            if (still == 0) habit += (pace - habit) * 0.02;
            double calm = Mth.clamp(habit * 0.8, 0.09, 0.22); // its own pace, when the player gives none
            if (still
                    > 0) { // the player has stopped: it goes on to its farthest place, never round a corner, and waits
                // there
                if (waitAt <= 0) waitAt = farthest() - g.getRandom().nextDouble() * 2;
                else if (gap > waitAt - 0.5
                        && waitAt < farthest() + 1.5
                        && g.getRandom().nextInt(160) == 0) waitAt += 0.8 * lively; // a small step while waiting
                double left = waitAt - gap;
                goal = !openAhead || left < 0.3 ? 0 : Math.min(calm * (1 + burst * 0.5), 0.03 + left * 0.1);
            } else {
                waitAt = 0;
                double faster = walk * def.faster();
                if (gap < near)
                    goal = Math.max(faster, calm)
                            + (near - gap)
                                    * Math.max(0.05, pace * 0.25); // the closer the player, the faster: never passed
                else {
                    double ease =
                            Mth.clamp((most - gap) / 4, 0, 1); // close to its farthest place: the player's own speed
                    double b = gap < near + 1.5 ? Math.max(0, burst) : burst;
                    goal = Math.max(walk + (faster * (1 + b) - walk) * ease, ease > 0 ? calm * 0.7 * ease : 0);
                    if (gap > most) goal = Math.max(0, walk * (1 - (gap - most) * 0.08));
                    if (unseen > 10) goal = Math.min(goal, walk * 0.5); // round a corner: lets the player come
                    else if (gap > near + 1) { // a little slower before a step up or a sharp turn
                        Vec3 a = pointAt(along + 0.4), b1 = pointAt(along + 1.4), c = pointAt(along + 2.4);
                        double turn = Math.abs(Mth.wrapDegrees(yawTo(a, b1) - yawTo(b1, c)));
                        if (c.y - a.y > 0.6 || turn > 50) goal *= 0.85;
                    }
                }
            }
        }
        if (doorAhead(level)) { // a closed door: the player opens it
            goal = 0;
            speed = Math.min(speed, 0.03);
            rise = 0;
        }
        // Like a body: it gathers speed little by little, and eases off the same way. Quicker only when the player is
        // at its heels, or very fast.
        boolean urgent = gap < near * 0.5 && goal > speed;
        double most1 = (0.007 + pace * pace * 0.15) * (urgent ? 3 : 1),
                least = 0.012 + pace * pace * 0.15 + Math.max(0, speed - 0.3) * 0.2;
        double push = Mth.clamp((goal - speed) * Math.min(1, 0.1 + pace * pace * 0.3), -least, most1);
        rise += (push - rise) * Math.min(1, (urgent ? 0.4 : 0.15) + pace * pace * 0.3);
        speed = Math.max(0, speed + rise);
        if (goal == 0 && speed < 0.012) speed = rise = 0;
        double before = along;
        along = way.isEmpty() ? along : Mth.clamp(along + speed, 0, end);
        if (along == before) speed = 0;
        waiting = Math.abs(speed) > 0.01 ? 0 : waiting + 1;
        boolean go = waiting == 0;
        Vec3 move = Vec3.ZERO;
        if (!way.isEmpty()) {
            Vec3 to = pointAt(along);
            // Not quite on the line: a little to one side, then the other, where there is room.
            Vec3 a = pointAt(Math.max(0, along - 0.5)),
                    b = pointAt(Math.min(end, along + 0.5)),
                    dir = new Vec3(b.x - a.x, 0, b.z - a.z).normalize();
            double side = go ? drift(g.tickCount, 40) * 0.6 * def.liveliness() : sway;
            if (!roomAt(
                    level,
                    to.x - dir.z * (side + Math.signum(side) * 0.35),
                    to.y,
                    to.z + dir.x * (side + Math.signum(side) * 0.35),
                    pos.y)) side = 0;
            sway += Mth.clamp(side - sway, -0.03, 0.03);
            if (roomAt(level, to.x - dir.z * sway, to.y, to.z + dir.x * sway, pos.y))
                to = to.add(-dir.z * sway, 0, dir.x * sway);
            else sway *= 0.5;
            move = new Vec3(to.x - pos.x, 0, to.z - pos.z);
            double l = move.horizontalDistance(),
                    step = speed + 0.06; // joins the line smoothly when it is a little off it
            if (l > step) move = move.scale(step / l);
            if (go) { // turns like a body, toward where it will be in a moment
                Vec3 next = pointAt(Mth.clamp(along + 1 + speed * 3, 0, end));
                if (flat(next, pos) > 0.2)
                    g.yBodyRot += Mth.clamp(
                            Mth.wrapDegrees(yawTo(pos, next) - g.yBodyRot) * 0.18f,
                            -12 - (float) speed * 40,
                            12 + (float) speed * 40);
            }
        }
        double x = pos.x + move.x, z = pos.z + move.z, y = pos.y;
        double here = ground(level, x, y, z), ahead = here;
        if (move.horizontalDistance() > 1.0E-4) {
            double l = move.horizontalDistance();
            ahead = ground(level, x + move.x / l * 0.45, y, z + move.z / l * 0.45);
        }
        boolean wet = level.getFluidState(BlockPos.containing(x, here - 0.1, z)).is(FluidTags.WATER),
                hot =
                        !wet
                                && level.getFluidState(BlockPos.containing(x, here - 0.1, z))
                                        .is(FluidTags.LAVA);
        swimming = wet && !can.onWater();
        double line = way.isEmpty() ? here : pointAt(along).y,
                further = way.isEmpty() ? here : pointAt(Math.min(end, along + 1.2)).y;
        deep = false;
        climb = 0;
        if (swimming) {
            fall = 0;
            onGround = false;
            double[] span = water(level, x, y, z);
            if (span != null
                    && player.isUnderWater()) { // the player dives: so does it, to their depth, always in the water
                double want = Mth.clamp(player.getY() + 0.2, span[0] + 0.05, Math.max(span[0] + 0.05, span[1] - 0.55))
                        + Math.sin(g.tickCount * 0.1) * 0.05;
                double was = y;
                y += Mth.clamp((want - y) * 0.12, -0.22, 0.22); // eases down and up like a body in water
                climb = y - was;
                deep = y < span[1] - 0.3;
            } else { // at the surface, bobbing; back up gently from below
                double want = (span != null ? span[1] : here) + Math.sin(g.tickCount * 0.15) * 0.06;
                y += want < y - 0.3 ? (want - y) * 0.3 : Mth.clamp((want - y) * 0.3, -0.22, 0.22);
            }
        } else if (glides) { // half a block above the ground, over steps and small holes alike
            fall = 0;
            onGround = false;
            y += (Math.max(Math.max(here, ahead), Math.max(line, further))
                            + 0.5
                            + Math.sin(g.tickCount * 0.1) * 0.1
                            - y)
                    * 0.2;
            if (y < here) y = here;
        } else if (speed > 0.5) { // faster than any run: follows the ground, no hops
            y += (Math.max(Math.max(here, ahead), line - 0.1) - y) * 0.6;
            if (y < here) y = here;
            fall = 0;
            onGround = true;
        } else {
            if (onGround
                    && (ahead - y > 0.6
                            || ahead < y - 1.25
                                    && further > y - 0.7)) { // jumps, as any creature does: up a step, or over a hole
                fall = 0.42;
                onGround = false;
                speed = Math.max(speed, 0.15);
            }
            if (!onGround) {
                y += fall;
                fall = (fall - 0.08) * 0.98;
                if (fall <= 0 && y <= here) {
                    y = here;
                    fall = 0;
                    onGround = true;
                }
                if (y < here - 0.6) y = here - 0.6; // never inside the step
            } else if (here < y - 0.6) onGround = false; // a drop
            else y += (here - y) * 0.5; // slabs, snow, paths
        }
        motion = swimming
                ? "swim"
                : glides
                        ? go ? "glide" : "idle"
                        : !onGround && fall != 0
                                ? "jump"
                                : !go ? "idle" : wet ? "water_walk" : hot ? "lava_walk" : speed > 0.25 ? "run" : "walk";
        g.setPos(x, y, z);
        g.setOnGround(onGround);
        float legs = g.walkAnimation.position();
        if (lives) live(g);
        if (g.walkAnimation.position() == legs)
            g.walkAnimation.update(
                    glides && !(g instanceof FlyingAnimal) ? 0 : (float) Math.min(1, move.horizontalDistance() * 4),
                    0.4f);
        look(g, player, go);
        if (go) effects(level, g, move);
    }

    /** Its own life (wings, fins, tail, poses) runs too, out of the world, and may not move it. Off at the first error. */
    private static boolean lives;

    private static void live(LivingEntity g) {
        Vec3 at = g.position();
        double xo = g.xo, yo = g.yo, zo = g.zo;
        float body = g.yBodyRot,
                bodyO = g.yBodyRotO,
                head = g.yHeadRot,
                headO = g.yHeadRotO,
                yRot = g.getYRot(),
                yRotO = g.yRotO,
                xRot = g.getXRot(),
                xRotO = g.xRotO;
        int age = g.tickCount;
        try {
            g.tick();
        } catch (RuntimeException | LinkageError e) {
            lives = false;
            GuidingWind.LOGGER.info("Guide {}: only its legs will move ({})", shape, e.toString());
        }
        g.setPos(at);
        g.xo = g.xOld = xo;
        g.yo = g.yOld = yo;
        g.zo = g.zOld = zo;
        g.yBodyRot = body;
        g.yBodyRotO = bodyO;
        g.yHeadRot = head;
        g.yHeadRotO = headO;
        g.setYRot(yRot);
        g.yRotO = yRotO;
        g.setXRot(xRot);
        g.xRotO = xRotO;
        g.tickCount = age;
        g.setOnGround(onGround);
        g.setDeltaMovement(Vec3.ZERO);
        g.noPhysics = true;
        g.hurtTime = g.deathTime = 0;
    }

    /** What each motion leaves around it; the pack may choose other particles. */
    private static final Map<String, List<String>> EFFECTS = Map.of(
            "swim",
            List.of("minecraft:bubble", "minecraft:bubble", "minecraft:splash"),
            "water_walk",
            List.of("minecraft:splash", "minecraft:splash", "minecraft:fishing"),
            "lava_walk",
            List.of("minecraft:small_flame", "minecraft:smoke", "minecraft:lava"),
            "glide",
            List.of("minecraft:white_ash"));

    private static void effects(ClientLevel level, LivingEntity g, Vec3 move) {
        if (Minecraft.getInstance().options.particles().get() == ParticleStatus.MINIMAL) return;
        var r = g.getRandom();
        List<String> list = def.effects().getOrDefault(motion, EFFECTS.getOrDefault(motion, List.of()));
        double w = Math.min(0.8, g.getBbWidth() * 0.5 * shrink(g));
        Vec3 dir = move.horizontalDistance() > 1.0E-4 ? move.normalize() : Vec3.ZERO;
        if (list.isEmpty()) { // on foot: a little of the ground it steps on
            if (!onGround
                    || speed < 0.1
                    || g.tickCount % (speed > 0.25 ? 2 : 5) != 0
                    || def.effects().containsKey(motion)) return;
            BlockPos under = BlockPos.containing(g.getX(), g.getY() - 0.2, g.getZ());
            var s = level.getBlockState(under);
            if (s.getRenderShape() != RenderShape.INVISIBLE && !s.isAir())
                level.addParticle(
                        new BlockParticleOption(ParticleTypes.BLOCK, s),
                        g.getX() + (r.nextDouble() - 0.5) * w,
                        g.getY() + 0.1,
                        g.getZ() + (r.nextDouble() - 0.5) * w,
                        -dir.x * 0.5,
                        0.8,
                        -dir.z * 0.5);
            return;
        }
        for (int i = motion.equals("swim") ? 2 : 1; i > 0; i--) {
            if (motion.equals("glide") && r.nextInt(3) != 0) continue;
            String name = list.get(r.nextInt(list.size()));
            if (deep && name.equals("minecraft:splash")) continue; // no splashes far below the surface
            var o = WindParticles.options(name);
            if (o == null) continue;
            double front = motion.equals("swim")
                    ? w + 0.3
                    : -w * 0.3; // a burst of bubbles pushed forward; the others at its feet
            level.addParticle(
                    o,
                    g.getX() + dir.x * front + (r.nextDouble() - 0.5) * w * 1.6,
                    g.getY() + (motion.equals("swim") ? -0.1 + r.nextDouble() * 0.4 : 0.05),
                    g.getZ() + dir.z * front + (r.nextDouble() - 0.5) * w * 1.6,
                    dir.x * (speed + 0.1),
                    0.02,
                    dir.z * (speed + 0.1));
        }
    }

    /** A giant is brought down to two blocks, so that it fits where the player goes. */
    private static double shrink(Entity g) {
        return shrink(g, def, shape);
    }

    static double shrink(Entity g, GuideDef def, String shape) {
        return (model(shape) ? 1 : Math.min(1, 2.0 / Math.max(g.getBbHeight(), g.getBbWidth() * 1.2))) * def.size();
    }

    private static boolean doorAhead(ClientLevel level) {
        if (way.isEmpty()) return false;
        Vec3 p = pointAt(along + 1.1);
        var s = level.getBlockState(BlockPos.containing(p.x, p.y + 0.1, p.z));
        return s.getBlock() instanceof DoorBlock && !s.getValue(DoorBlock.OPEN);
    }

    /** A slow wander between -1 and 1, different for each mob. */
    private static double drift(int tick, int other) {
        double t = (tick + other + mob.getId() % 997 * 13) * 0.012;
        return (Math.sin(t * 2.1 + other) + Math.sin(t * 0.83 + 1.7) + 0.5 * Math.sin(t * 5.3)) / 2.5;
    }

    /** Even ground and free air here, like on the line beside it. */
    private static boolean roomAt(ClientLevel level, double x, double lineY, double z, double y) {
        BlockPos feet = BlockPos.containing(x, lineY + 0.1, z);
        return Math.abs(ground(level, x, y, z) - lineY) < 0.1
                && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                && level.getBlockState(feet.above())
                        .getCollisionShape(level, feet.above())
                        .isEmpty();
    }

    /** Where it looks: its way, and the player when it waits, and a glance back from time to time. */
    private static void look(LivingEntity g, LocalPlayer player, boolean go) {
        if (glance > 0) glance--;
        else if (go && g.getRandom().nextInt(120) == 0)
            glance = 15 + g.getRandom().nextInt(25);
        float yaw = g.yBodyRot, pitch = 0;
        boolean stopped = !go && wayEnds && farewell == 0 && left == 0 && length[length.length - 1] - along < 1;
        if (stopped && waiting % 140 > 50) { // no way on: it shows the direction, then looks back at the player
            yaw = (float)
                    Math.toDegrees(Math.atan2(-(lastAim.getX() + 0.5 - g.getX()), lastAim.getZ() + 0.5 - g.getZ()));
        } else if (!go && waiting > 8 || glance > 0) {
            Vec3 d = player.getEyePosition().subtract(g.getEyePosition());
            yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            pitch = (float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance()));
        }
        float turn = Mth.wrapDegrees(yaw - g.yBodyRot);
        if (!go && Math.abs(turn) > 50)
            g.yBodyRot = Mth.approachDegrees(g.yBodyRot, yaw, 7); // the body follows the head
        g.yHeadRot = Mth.approachDegrees(g.yHeadRot, g.yBodyRot + Mth.clamp(turn, -75, 75), 9);
        g.setYRot(g.yBodyRot);
        if (deep && go)
            pitch = (float)
                    -Math.toDegrees(Math.atan2(climb, Math.max(0.05, speed))); // leans the way it swims, up or down
        g.setXRot(Mth.approachDegrees(g.getXRot(), Mth.clamp(pitch, -40, 40), 5));
    }

    private static double flat(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static float yawTo(Vec3 from, Vec3 to) {
        return (float) Math.toDegrees(Math.atan2(-(to.x - from.x), to.z - from.z));
    }

    /** The water around this height: its lowest place for the feet and where they are when swimming at its surface; null if none. */
    private static double @Nullable [] water(ClientLevel level, double x, double y, double z) {
        var m = new BlockPos.MutableBlockPos(Mth.floor(x), Mth.floor(y + 0.5), Mth.floor(z));
        for (int i = 0; i < 3 && !wet(level, m); i++) m.move(0, -1, 0); // feet just above it, at the surface
        if (!wet(level, m)) return null;
        int start = m.getY(), top = start, bottom = start;
        while (top - start < 48 && wet(level, m.setY(top + 1))) top++;
        while (start - bottom < 48 && wet(level, m.setY(bottom - 1))) bottom--;
        return new double[] {bottom, top + 0.45};
    }

    private static boolean wet(ClientLevel level, BlockPos p) {
        return level.getFluidState(p).is(FluidTags.WATER);
    }

    /** The ground under (or just above) this height: the top of the first thing one can stand on, or the water's surface. */
    private static double ground(ClientLevel level, double x, double y, double z) {
        var m = new BlockPos.MutableBlockPos();
        for (int by = Mth.floor(y + 1.3); by > Mth.floor(y) - 14; by--) {
            m.set(Mth.floor(x), by, Mth.floor(z));
            var s = level.getBlockState(m);
            if (s.getFluidState().is(FluidTags.WATER)) return by + (can.onWater() ? 0.9 : 0.45);
            if (can.onLava() && s.getFluidState().is(FluidTags.LAVA)) return by + 0.9;
            var shape = s.getBlock() instanceof DoorBlock ? Shapes.empty() : s.getCollisionShape(level, m);
            if (!shape.isEmpty() && by + shape.max(Direction.Axis.Y) <= y + 1.3)
                return by + shape.max(Direction.Axis.Y);
        }
        return y;
    }

    // ------------------------------------------------------------------ the image

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES || mob == null || shown <= 0) return;
        var mc = Minecraft.getInstance();
        if (mc.level != world) return;
        Entity g = mob;
        float pt = e.getPartialTick().getGameTimeDeltaPartialTick(false), size = Mth.lerp(pt, shownO, shown);
        size *= (float) shrink(g); // it grows as it appears
        Vec3 cam = e.getCamera().getPosition();
        double x = Mth.lerp(pt, g.xo, g.getX()), y = Mth.lerp(pt, g.yo, g.getY()), z = Mth.lerp(pt, g.zo, g.getZ());
        PoseStack pose = e.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        PoseStack.Pose before = pose.last();
        pose.pushPose();
        pose.translate(x - cam.x, y - cam.y, z - cam.z);
        pose.scale(size, size, size);
        try {
            int light = mc.getEntityRenderDispatcher().getPackedLightCoords(g, pt);
            MultiBufferSource look = def.ghost() ? new GhostBuffers(buffers, 0.45f) : buffers;
            if (!model()) mc.getEntityRenderDispatcher().render(g, 0, 0, 0, g.getViewYRot(pt), pt, pose, look, light);
            else drawModel(shape, def, motion, speed, mob, pt, light, pose, look, buffers);
            buffers.endBatch();
        } catch (RuntimeException | LinkageError ex) {
            broken("cannot be drawn", ex);
        }
        SafeDraw.unwind(pose, before); // also what a failed renderer left there
    }

    /** An imported model, turned its way: GeckoLib plays the animation of its motion, a plain one rocks a little as it goes. */
    static void drawModel(
            String shape,
            GuideDef def,
            String motion,
            double speed,
            LivingEntity g,
            float pt,
            int light,
            PoseStack pose,
            MultiBufferSource look,
            MultiBufferSource.BufferSource buffers) {
        float yaw = Mth.rotLerp(pt, g.yBodyRotO, g.yBodyRot);
        if (shape.startsWith("gecko:")) {
            pose.mulPose(Axis.YP.rotationDegrees(180 - yaw));
            String id = shape.substring(6);
            double pace = motion.equals("idle") ? 1 : Mth.clamp(speed / 0.2, 0.5, 3);
            GeckoWinds.renderGuide(id, motion, pace, def.animations(), pose, look, light, pt);
            return;
        }
        pose.translate(0, 0.4, 0);
        pose.mulPose(Axis.YP.rotationDegrees(-yaw));
        pose.mulPose(Axis.ZP.rotationDegrees(
                (float) Math.sin(g.walkAnimation.position(pt) * 0.66f) * 7 * g.walkAnimation.speed(pt)));
        WindObjects.draw(shape, false, WindDef.neutral("ally"), 0, 1, 0, g.tickCount, pt, 1, 1, light, pose, buffers);
    }

    private MobGuide() {}
}
