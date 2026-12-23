package com.repit.guidingwind.client;

import com.repit.guidingwind.client.wind.WindPacks;
import com.repit.guidingwind.client.wind.WindSkin;
import com.repit.guidingwind.client.wind.WindSpawner;
import com.repit.guidingwind.client.wind.WindTest;
import com.repit.guidingwind.compat.livingwind.LivingWindLink;
import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.guide.HuntGlow;
import com.repit.guidingwind.item.CompassData;
import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.item.GuidingCompassItem;
import com.repit.guidingwind.network.ExitRequestPayload;
import com.repit.guidingwind.network.GustPayload;
import com.repit.guidingwind.network.StopGuidePayload;
import com.repit.guidingwind.quest.JourneyLook;
import com.repit.guidingwind.registry.ModRegistry;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Client-side wind guide. Holds only the target position and spawns a few wind streaks that drift
 * toward it: a gentle ambient breeze, a strong gust on demand, and a whirl on arrival.
 * All streaks are ordinary particles, batched by the vanilla particle engine.
 */
public final class WindGuide {

    /** What one journey knows. A new journey, or the end of one, replaces the whole object: nothing is left from the last. */
    private static final class Journey {
        /** Where it leads (null: no journey). */
        @Nullable
        GlobalPos target;
        /** "Find the cave exit": client-only guide toward the nearest opening to the sky. */
        boolean wayOut;
        /** Bestiary guide: drawn as red footprints ({@link FootprintTrail}) instead of wind. */
        boolean tracks;
        /** Cave entrance of a buried structure (first point of the entry route): the wind leads here, fireflies take over inside. */
        @Nullable
        BlockPos entrance;
        /** The way in of a buried structure, first point outside (empty: none). It stays while looking for the way out. */
        List<BlockPos> entry = List.of();
        /** The journey left aside while looking for the way out of a cave: it goes on once outside. */
        @Nullable
        Aside aside;
    }

    private record Aside(GlobalPos target, boolean tracks, boolean dark, String name, JourneyLook look) {}

    private static Journey journey = new Journey();

    private static @Nullable BlockPos arrivalPos;
    private static int gustTicks, gustCooldown, arrivalTicks;
    private static boolean visible;

    /** The server's answer: the way in of the journey's structure (it ends there), or the way out of this cave. */
    static void route(List<BlockPos> route) {
        GlobalPos goal = journey.wayOut ? journey.aside == null ? null : journey.aside.target() : journey.target;
        BlockPos last = route.isEmpty() ? null : route.get(route.size() - 1);
        boolean in = goal != null
                && last != null
                && last.closerThan(goal.pos(), 48)
                && last.distSqr(goal.pos()) <= route.get(0).distSqr(goal.pos());
        if (in) journey.entry = List.copyOf(route);
        if (journey.wayOut) {
            if (!in) WindField.setRoute(route);
        } else if (in) {
            WindField.setRoute(route);
            journey.entrance = route.get(0);
        }
    }

    /** Divination: the wind is black, and so is its arrival whirl, after the end of the journey. */
    static boolean dark;

    /** The server refined the target (real structure centre, with depth), or a tracked mob moved. No gust. */
    static void update(GlobalPos pos, boolean footprints, boolean black) {
        if (journey.wayOut) { // the way out first
            Aside a = journey.aside;
            if (a != null) journey.aside = new Aside(pos, footprints, black, a.name(), a.look());
            return;
        }
        dark = black;
        journey.target = pos;
        journey.entrance = null;
        journey.tracks = footprints;
    }

    /** Any guide running: server hunt or client cave exit. */
    public static boolean active() {
        return journey.target != null;
    }

    public static boolean exitMode() {
        return journey.wayOut;
    }

    private static BlockPos routeFrom = BlockPos.ZERO;

    /** Asks the server for the seed-predicted route (needs the mod on the server too). */
    private static void requestRoute(BlockPos from) {
        routeFrom = from;
        PacketDistributor.sendToServer(new ExitRequestPayload());
    }

    /** Starts the cave-exit guide (free, no server search: the client explores the air around). */
    public static void startExit() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (!CompassFeature.CAVES.allowedFor(mc.player)) {
            mc.player.displayClientMessage(Component.translatable("message.guidingwind.need_cave_guide"), true);
            return;
        }
        if (mc.player.level().dimensionType().hasCeiling()) { // no sky to reach in the Nether
            mc.player.displayClientMessage(Component.translatable("message.guidingwind.exit_no_sky"), true);
            return;
        }
        if (mc.player.level().canSeeSky(BlockPos.containing(mc.player.getEyePosition()))) {
            mc.player.displayClientMessage(Component.translatable("message.guidingwind.exit_outside"), true);
            return;
        }
        if (!journey.wayOut && journey.target != null)
            journey.aside = new Aside(journey.target, journey.tracks, dark, leadingTo, JourneyStyle.now());
        journey.target = GlobalPos.of(mc.player.level().dimension(), mc.player.blockPosition());
        journey.wayOut = true;
        journey.entrance = null;
        WindField.clearRoute();
        leadingTo = "";
        JourneyStyle.clear();
        dark = false;
        journey.tracks = false;
        requestRoute(mc.player.blockPosition());
        playGust();
        mc.player.displayClientMessage(Component.translatable("message.guidingwind.exit_start"), true);
    }

    private static double ambientAcc, gustAcc;
    private static final BlockPos.MutableBlockPos CHECK = new BlockPos.MutableBlockPos();

    /** Where the wind leads now: the cave entrance of a buried structure while outside, else the target (null: none). */
    public static @Nullable BlockPos aim() {
        if (journey.target == null || journey.wayOut) return null;
        return leadsTo(journey.target);
    }

    /** Outdoors toward a buried structure: its cave entrance first. */
    private static BlockPos leadsTo(GlobalPos target) {
        return journey.entrance != null && !WindField.underground() ? journey.entrance : target.pos();
    }

    /** The gust asked with the key is blowing. */
    public static boolean gusting() {
        return gustTicks > 0;
    }

    public static @Nullable GlobalPos target() {
        return journey.wayOut ? null : journey.target;
    }

    /** The name of where one is led: what was chosen in the book, if the journey comes from there. */
    private static String expected = "", leadingTo = "";

    private static long expectedAt;

    public static void expect(String name) {
        expected = name;
        expectedAt = System.currentTimeMillis();
    }

    public static String leadingTo() {
        return leadingTo;
    }

    /** The player ends the journey. */
    public static void end() {
        Journey ended = journey;
        stop();
        if (ended.wayOut) resume(ended);
        else PacketDistributor.sendToServer(StopGuidePayload.INSTANCE);
    }

    /** Out of the cave, or no longer looking for the way out: the journey left aside goes on. */
    private static void resume(Journey wayOut) {
        Aside a = wayOut.aside;
        if (a == null) return;
        journey.target = a.target();
        journey.tracks = a.tracks();
        dark = a.dark();
        leadingTo = a.name();
        JourneyStyle.set(a.look());
        if (!wayOut.entry.isEmpty()) route(wayOut.entry);
    }

    /** The server ends its journey: the way out of a cave, which is ours, goes on. */
    static void stoppedByServer() {
        if (!journey.wayOut) {
            stop();
            return;
        }
        journey.aside = null;
        journey.entry = List.of();
    }

    /** What belonged to the last world or dimension. */
    static void newLevel() {
        WindStreakParticle.resetCount();
        HuntReveal.forget();
        SoulGhosts.forget();
        CapturedPicture.forget();
        SkyGuide.reset();
    }

    static void start(GlobalPos pos, boolean footprints) {
        journey = new Journey();
        journey.target = pos;
        journey.tracks = footprints;
        WindField.clearRoute();
        leadingTo = System.currentTimeMillis() - expectedAt < 120_000 ? expected : ""; // a search may take a while
        expected = "";
        MobGuide.present();
        FootprintTrail.reset();
        if (!footprints) playGust(); // the wind rises when a target is found (free); a track starts silently
    }

    static void stop() {
        MobGuide.present();
        JourneyStyle.clear(); // chosen for that journey only
        journey = new Journey();
        WindField.clearRoute();
        gustTicks = 0;
        dark = false;
    }

    static void arrived(GlobalPos pos) {
        MobGuide.present();
        boolean tracks = journey.tracks;
        journey = new Journey();
        WindField.clearRoute();
        gustTicks = 0;
        arrivalPos = pos.pos();
        LivingWindLink.arrived();
        boolean led = MobGuide.leads();
        if (!tracks) MobGuide.arrived();
        JourneyStyle.clear(); // chosen for that journey only
        arrivalTicks = tracks || led ? 0 : 80; // the whirl of wind only ends a wind guide
        // ring, crimson climb, glow
        if (tracks && Minecraft.getInstance().level != null) HuntReveal.start(Minecraft.getInstance().level, pos.pos());
        if (dark) HuntReveal.darkRing(pos.pos()); // divination: a black line circling the sensed area
    }

    static void reset() {
        MobGuide.present();
        MobGuide.forget();
        JourneyStyle.left();
        journey = new Journey();
        newLevel();
        FireflyLights.forget();
        dark = false;
        if (ModList.get().isLoaded("spyglass_astronomy")) SpyglassBridge.reset();
        HuntGlow.clear(); // entity ids are reused in the next world
        FootprintTrail.reset();
        WindField.reset();
        LivingWindLink.reset();
        arrivalPos = null;
        gustTicks = arrivalTicks = gustCooldown = 0;
    }

    /** Wind is only shown while the player holds a Guiding Compass (main or off hand). */
    public static boolean visible() {
        return visible || WindTest.running(); // the workshop's test needs no compass
    }

    private static boolean caveHintShown;
    private static boolean digHint;

    /** The compass in hand may guide here: the Nether needs the Nether feature, a track the Bestiary one, the cave exit the cave one. */
    private static boolean featuresAllow(LocalPlayer player, ClientLevel level) {
        if (CompassFeature.netherLike(level) && !CompassFeature.NETHER.allowedFor(player)) return false;
        if (journey.tracks && !CompassFeature.BESTIARY.allowedFor(player)) return false;
        return !journey.wayOut || CompassFeature.CAVES.allowedFor(player);
    }

    /** The compass in hand still looks for the place (true when none is in hand: unknown). */
    private static boolean searching(LocalPlayer player) {
        for (var hand : InteractionHand.values()) {
            var data = player.getItemInHand(hand).get(ModRegistry.COMPASS_DATA.get());
            if (data != null) return data.state() == CompassData.State.SEARCHING;
        }
        return true;
    }

    private static boolean holdsCompass(LocalPlayer p) {
        return p.getMainHandItem().getItem() instanceof GuidingCompassItem
                || p.getOffhandItem().getItem() instanceof GuidingCompassItem;
    }

    /** Asks the server for a gust: it costs XP, so the server decides (it answers with a GUST guide action). */
    static void requestGust() {
        Minecraft mc = Minecraft.getInstance();
        if (MobGuide.leads()
                && !journey.tracks
                && journey.target != null
                && gustCooldown <= 0
                && mc.player != null
                && holdsCompass(mc.player)) { // a creature leads: sent away, then called back, free
            gustCooldown = 12;
            MobGuide.call(mc.player);
            return;
        }
        if (!CommonConfig.GUSTS.get()) return;
        if (journey.target == null || gustCooldown > 0 || mc.player == null || !holdsCompass(mc.player)) return;
        if (journey.wayOut) { // cave exit: local and free
            gustCooldown = 30;
            playGust();
            return;
        }
        if (journey.tracks) { // a track: a fresh walk from here, free
            gustCooldown = 30;
            FootprintTrail.reset();
            return;
        }
        gustCooldown = 30;
        PacketDistributor.sendToServer(new GustPayload());
    }

    static void playGust() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        gustTicks = 60;
        if (ClientConfig.GUST_SOUND.get()) {
            mc.player
                    .level()
                    .playLocalSound(
                            mc.player.getX(),
                            mc.player.getY(),
                            mc.player.getZ(),
                            ModRegistry.GUST_SOUND.get(),
                            SoundSource.PLAYERS,
                            0.6f,
                            1.15f,
                            false); // a light, airy breath of wind
        }
    }

    private static String steady = "outdoor";
    private static int other;

    /** The kind of place where the player has been for two seconds: the guide does not change under each tree. */
    static String steadyPlace() {
        return steady;
    }

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        ClientLevel level = mc.level;
        if (player == null || level == null || mc.isPaused()) return;
        tickAlways(level, player);
        ParticleStatus particles = mc.options.particles().get();
        // Living Wind's wind toward the target, ours lighter beside it (never in caves: there only ours leads)
        LivingWindLink.tick();
        double density = ClientConfig.DENSITY.get()
                * (particles == ParticleStatus.DECREASED ? 0.5 : 1.0)
                * WindPacks.of(styleNow(level)).density();
        double ours = LivingWindLink.steering() && !WindField.underground() ? LivingWindLink.trailFactor() : 1;
        tickArrival(level, density);

        boolean free = JourneyStyle.withoutBook() && !journey.wayOut; // a quest may lead without the compass
        visible = free || holdsCompass(player) && featuresAllow(player, level);
        if (!visible) { // compass put away (or not the right one): the guiding wind falls
            gustTicks = 0;
            return;
        }
        if (!journey.wayOut) digHint = false;
        else if (!tickWayOut(level, player)) return;
        GlobalPos target = journey.target;
        if (target != null && !target.dimension().equals(level.dimension())) target = null;
        long t0 = Perf.ON ? System.nanoTime() : 0;
        WindField.tick(level, player, target, journey.wayOut);
        if (Perf.ON) Perf.field(System.nanoTime() - t0);
        if (target == null) return;

        BlockPos aim = leadsTo(target);
        // the guiding constellation
        if (CommonConfig.ASTRONOMY.get() && !journey.wayOut) StarGuide.tick(level, player, aim, true);
        Heading heading = Heading.toward(aim, player);
        if (heading.far < 1.0E-3 && !journey.wayOut) return;
        if (needsCaveGuide(level, player, free)) {
            gustTicks = 0;
            return;
        }
        if (journey.tracks) { // Bestiary: red footprints on the ground instead of wind
            if (particles != ParticleStatus.MINIMAL) FootprintTrail.tick(level, player, aim, heading.dx, heading.dz);
            return;
        }
        if (MobGuide.leads()) { // a creature instead of the wind: never both
            gustTicks = 0;
            leadCreature(level, player, aim, heading);
            if (!JourneyStyle.windToo()) return; // the creature alone, unless the wind is asked for too
        }
        blowGust(level, player, heading, density, ours);
        if (particles != ParticleStatus.MINIMAL && ClientConfig.AMBIENT.get())
            blowBreeze(level, player, heading, density, ours);
    }

    /** What goes on with or without a journey, the compass in hand or not. */
    private static void tickAlways(ClientLevel level, LocalPlayer player) {
        JourneyStyle.tell(player);
        String here = placeNow(level, player);
        if (here.equals(steady)) other = 0;
        else if (++other >= 40) {
            steady = here;
            other = 0;
        }
        if (Perf.ON) Perf.tick();
        HuntReveal.tick(level);
        SkyGuide.clear(); // lit again by the tick as long as the stars show the way
        FireflyLights.tick(level, player); // the fireflies light the cave around them
        if (level.getGameTime() % 100 == 0 && CommonConfig.ASTRONOMY.get() && SpyglassBridge.available())
            SpyglassBridge.checkDiscoveries();
        while (GuidingWindClient.GUST_KEY.consumeClick()) requestGust();
        if (gustCooldown > 0) gustCooldown--;
        // refused, or nothing found: not the name of the next journey
        if (!expected.isEmpty() && System.currentTimeMillis() - expectedAt > 3000 && !searching(player)) expected = "";
    }

    /** The whirl of wind where the journey ended. */
    private static void tickArrival(ClientLevel level, double density) {
        if (arrivalTicks <= 0 || arrivalPos == null) return;
        arrivalTicks--;
        if (roomForWind() && level.random.nextFloat() < 0.6 * density) spawnWhirl(level, level.random);
        if (arrivalTicks == 0 && journey.target == null) dark = false; // the black wind of a divination ends with it
    }

    /** Looking for the way out of a cave. False once outside: that journey is over. */
    private static boolean tickWayOut(ClientLevel level, LocalPlayer player) {
        if (level.canSeeSky(BlockPos.containing(player.getEyePosition()))) { // out in the open: done
            Journey done = journey;
            arrived(GlobalPos.of(level.dimension(), player.blockPosition()));
            resume(done);
            player.displayClientMessage(Component.translatable("message.guidingwind.exit_done"), true);
            return false;
        }
        // far from the last prediction
        if (player.blockPosition().distManhattan(routeFrom) > 48) requestRoute(player.blockPosition());
        // climbed: a higher start may lead to a better exit
        if (player.blockPosition().getY() - routeFrom.getY() >= 6) requestRoute(player.blockPosition());
        if (!WindField.digging()) digHint = false;
        else if (!digHint) {
            digHint = true;
            player.displayClientMessage(Component.translatable("message.guidingwind.exit_dig"), true);
        }
        return true;
    }

    /** The direction toward a place, mostly horizontal ({@code dx}, {@code dz}: one block long), and how far it is. */
    private record Heading(double dx, double dz, double slope, double far) {
        static Heading toward(BlockPos aim, LocalPlayer player) {
            double dx = aim.getX() + 0.5 - player.getX(), dz = aim.getZ() + 0.5 - player.getZ();
            double far = Math.sqrt(dx * dx + dz * dz);
            double slope = aim.getY() == 0
                    ? 0
                    : Math.max(-0.25, Math.min(0.25, (aim.getY() - player.getY()) / Math.max(far, 32)));
            return far < 1.0E-3 ? new Heading(1, 0, slope, far) : new Heading(dx / far, dz / far, slope, far);
        }
    }

    /**
     * Underground or under water, only the Cave Guide leads (fireflies, bubbles, cave wind): the player is told once.
     * A track is the Bestiary's: it follows its mob anywhere, the Cave upgrade is not needed for it.
     */
    private static boolean needsCaveGuide(ClientLevel level, LocalPlayer player, boolean free) {
        boolean inside = WindField.deepInside(level, BlockPos.containing(player.getEyePosition()));
        if (!inside) caveHintShown = false;
        if (!inside || journey.wayOut || journey.tracks || free || CompassFeature.CAVES.allowedFor(player))
            return false;
        if (!caveHintShown) {
            caveHintShown = true;
            player.displayClientMessage(
                    Component.translatable(
                            CompassFeature.CAVES.enabled()
                                    ? "message.guidingwind.need_cave_guide"
                                    : "message.guidingwind.no_cave_guidance"),
                    true);
        }
        return true;
    }

    private static void leadCreature(ClientLevel level, LocalPlayer player, BlockPos aim, Heading heading) {
        // in a cave: the end of the path found through the air
        BlockPos cave = WindField.underground() && !WindField.water() ? WindField.pathEnd() : null;
        if (cave != null) MobGuide.lead(level, player, cave, true);
        else MobGuide.lead(level, player, aim, heading.far < 40);
    }

    private static boolean roomForWind() {
        return WindStreakParticle.live() < ClientConfig.MAX_STREAKS.get();
    }

    private static void blowGust(ClientLevel level, LocalPlayer player, Heading heading, double density, double ours) {
        if (gustTicks <= 0) {
            gustAcc = 0;
            return;
        }
        RandomSource rand = level.random;
        double dx = heading.dx, dz = heading.dz;
        gustTicks--;
        gustAcc += 0.7 * density * ours;
        while (gustAcc >= 1 && roomForWind()) {
            gustAcc--;
            if (WindField.underground()) {
                spawnCave(level, rand, 0.35);
                continue;
            }
            if (journey.wayOut) continue;
            // Born on both sides of the player (never in the middle of the view), rushing toward the target.
            double side = (2.5 + rand.nextDouble() * 7) * (rand.nextBoolean() ? 1 : -1);
            double back = -3 + rand.nextDouble() * 8;
            double x = player.getX() + dx * back - dz * side;
            double z = player.getZ() + dz * back + dx * side;
            double y = player.getEyeY() - 1.5 + rand.nextDouble() * 4.0;
            double speed = 0.45 + rand.nextDouble() * 0.2;
            spawn(level, x, y, z, dx * speed, heading.slope * speed + 0.01, dz * speed);
        }
    }

    /** Steady flow (accumulator, not dice): about 2 streaks/s standing still, 3.5/s while walking. */
    private static void blowBreeze(
            ClientLevel level, LocalPlayer player, Heading heading, double density, double ours) {
        boolean moving = player.getDeltaMovement().horizontalDistanceSqr() > 0.004;
        ambientAcc += (moving ? 0.175 : 0.1) * density * ours;
        int guard = 0;
        while (ambientAcc >= 1 && guard++ < 4 && roomForWind()) {
            ambientAcc--;
            spawnAmbient(level, player, level.random, heading.dx, heading.dz, heading.slope);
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
        if (journey.wayOut) return; // exit guide: only along the cave path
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
        String chosen = WindPacks.now(place(level)); // a wind picked for this place flows along the same path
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

    private static void spawnWhirl(ClientLevel level, RandomSource rand) {
        double angle = rand.nextDouble() * Math.PI * 2;
        double r = 3 + rand.nextDouble() * 4;
        Minecraft mc = Minecraft.getInstance();
        double cy = mc.player != null ? mc.player.getEyeY() : arrivalPos.getY();
        double x = arrivalPos.getX() + 0.5 + Math.cos(angle) * r;
        double z = arrivalPos.getZ() + 0.5 + Math.sin(angle) * r;
        double y = cy - 1 + rand.nextDouble() * 4;
        // Tangential velocity with a slight rise: a whirl that climbs then fades.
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

    /** Where the player is, for the wind choice: water, hot (ultrawarm dimension), cave (underground) or outdoor. */
    public static String place(ClientLevel level) {
        if (WindField.water()) return "water";
        if (level.dimensionType().ultraWarm()) return "hot";
        return WindField.underground() ? "cave" : "outdoor";
    }

    /** The style the guide draws here and now (its wind pack gives the density). */
    public static String styleNow(ClientLevel level) {
        return styleIn(level, place(level));
    }

    /** What the mod picks in this kind of place when the player chose nothing (in an ordinary dimension). */
    public static String automatic(String place) {
        if (place.equals("hot")) return WindSkin.draw("own_fire");
        return place.equals("water") ? "bubble" : place.equals("cave") ? "firefly" : WindSkin.draw("own");
    }

    /** The kind of place where this player is. */
    public static String placeNow(ClientLevel level, LocalPlayer player) {
        if (journey.target != null && visible) return place(level);
        BlockPos eye = BlockPos.containing(player.getEyePosition());
        return player.isEyeInFluid(FluidTags.WATER)
                ? "water"
                : level.dimensionType().ultraWarm()
                        ? "hot"
                        : !level.dimensionType().hasCeiling() && !level.canSeeSky(eye) ? "cave" : "outdoor";
    }

    private static String styleIn(ClientLevel level, String place) {
        boolean water = place.equals("water"), below = water || place.equals("cave");
        String chosen = WindPacks.now(place); // the player's wind for this place
        if (chosen != null && !chosen.equals("footprint")) return chosen;
        if (below && !level.dimensionType().hasCeiling()) return water ? "bubble" : "firefly";
        return WindSkin.draw(level.dimensionType().ultraWarm() ? "own_fire" : "own");
    }

    private static boolean spawn(ClientLevel level, double x, double y, double z, double vx, double vy, double vz) {
        CHECK.set(x, y, z);
        String chosen = WindPacks.now(place(level));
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

    private WindGuide() {}
}
