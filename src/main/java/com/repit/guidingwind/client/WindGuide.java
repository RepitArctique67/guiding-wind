package com.repit.guidingwind.client;

import com.repit.guidingwind.client.wind.WindPacks;
import com.repit.guidingwind.client.wind.WindSkin;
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
import net.minecraft.world.InteractionHand;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Client-side wind guide. Holds the journey and, each tick, decides who shows the way: the wind
 * ({@link WindSource}), a creature ({@link MobGuide}) or footprints ({@link FootprintTrail}).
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
            journey.entry = List.of();
            return;
        }
        dark = black;
        journey.target = pos;
        if (journey.entrance != null) WindField.clearRoute(); // the way in is asked again
        journey.entrance = null;
        journey.entry = List.of();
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

    /** Asks the server for the way out (needs the mod on the server too). */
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
        if (journey.wayOut && !tickWayOut(level, player)) return;
        GlobalPos target = journey.target;
        if (target != null && !target.dimension().equals(level.dimension())) target = null;
        long t0 = Perf.ON ? System.nanoTime() : 0;
        WindField.tick(level, player, target, journey.wayOut);
        if (Perf.ON) Perf.field(System.nanoTime() - t0);
        if (target == null) return;
        tellToDig(player);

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
        if (gustTicks > 0) {
            gustTicks--;
            WindSource.gust(level, player, heading, density, ours);
        } else WindSource.gustOver();
        if (particles != ParticleStatus.MINIMAL && ClientConfig.AMBIENT.get())
            WindSource.breeze(level, player, heading, density, ours);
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
        WindSource.whirl(level, arrivalPos, density);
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
        return true;
    }

    /** Said once, when the way goes on behind the rock. */
    private static void tellToDig(LocalPlayer player) {
        if (!WindField.digging()) digHint = false;
        else if (!digHint) {
            digHint = true;
            player.displayClientMessage(
                    Component.translatable(
                            journey.wayOut ? "message.guidingwind.exit_dig" : "message.guidingwind.way_in_dig"),
                    true);
        }
    }

    /** The direction toward a place, mostly horizontal ({@code dx}, {@code dz}: one block long), and how far it is. */
    record Heading(double dx, double dz, double slope, double far) {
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

    private WindGuide() {}
}
