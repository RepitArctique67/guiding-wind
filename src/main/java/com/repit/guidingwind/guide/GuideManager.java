package com.repit.guidingwind.guide;

import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.network.ExitRoutePayload;
import com.repit.guidingwind.network.GuidePayload;
import com.repit.guidingwind.quest.Journey;
import com.repit.guidingwind.quest.JourneyEvent;
import com.repit.guidingwind.quest.JourneyLook;
import com.repit.guidingwind.quest.JourneyRequest;
import com.repit.guidingwind.search.CaveExitPlanner;
import com.repit.guidingwind.search.SearchScheduler;
import com.repit.guidingwind.target.CompassTarget;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * One active guide per player. The server tracks the target, detects arrival and, near a structure,
 * reads its real bounding box: if it is buried, the target becomes its centre (with depth), an entry
 * route is predicted from the seed (structure → surface, reversed) and sent to the client, so the
 * wind leads to the cave entrance and the fireflies lead inside. Arrival = inside the structure.
 */
public final class GuideManager {

    public static final class Guide {
        private GlobalPos pos;
        private final GuidingWindApi.Source source;
        private final @Nullable ResourceLocation questId;
        private final @Nullable ResourceKey<Structure> structure;
        private boolean refined, underground;
        private @Nullable BoundingBox box;
        /** A living mob being tracked (Bestiary): the target follows it while it is loaded. */
        private @Nullable UUID entity;
        /** Who shows the way on this journey (see {@link GuidingWindApi#guideWith}); empty: the player's choice. */
        private JourneyRequest ask = JourneyRequest.PLAIN;
        /** What was searched, when it was a place (for quests that wait for it). */
        private Optional<CompassTarget> target = Optional.empty();
        /** The player's own journey, set aside by a quest: it comes back when this one ends. */
        private @Nullable Guide before;

        Guide(
                GlobalPos pos,
                GuidingWindApi.Source source,
                @Nullable ResourceLocation questId,
                @Nullable ResourceKey<Structure> structure) {
            this.pos = pos;
            this.source = source;
            this.questId = questId;
            this.structure = structure;
            this.refined = structure == null;
        }

        public GlobalPos pos() {
            return pos;
        }

        public GuidingWindApi.Source source() {
            return source;
        }

        public @Nullable ResourceLocation questId() {
            return questId;
        }
        /** The quest that began it through {@link com.repit.guidingwind.quest.Quests}, or null; and which of its objectives. */
        public @Nullable ResourceLocation quest() {
            return ask.quest();
        }

        public String step() {
            return ask.step();
        }

        public JourneyLook look() {
            return ask.look();
        }

        public @Nullable Guide before() {
            return before;
        }

        public boolean underground() {
            return underground;
        }
        /** Drawn as red footprints instead of wind. */
        public boolean tracks() {
            return ask.trail().isEmpty()
                    ? source == GuidingWindApi.Source.BESTIARY
                    : ask.trail().equals("footprints");
        }
        /** Black wind. */
        boolean dark() {
            return ask.trail().isEmpty()
                    ? source == GuidingWindApi.Source.DIVINATION
                    : ask.trail().equals("dark");
        }
    }

    /** Reached a tracked mob at this distance (blocks), whatever the arrival radius of places. */
    private static final double MOB_ARRIVAL = 4.5;

    private static GuidePayload payload(GuidePayload.Action action, Guide g) {
        return new GuidePayload(action, g.pos, g.tracks(), g.dark(), g.ask.look());
    }

    /** Tracks a living mob: the guide follows it (positions refreshed twice a second while it is loaded). */
    public static void startEntity(ServerPlayer player, Entity mob, GuidingWindApi.Source source) {
        Guide g = new Guide(GlobalPos.of(mob.level().dimension(), mob.blockPosition()), source, null, null);
        g.entity = mob.getUUID();
        SearchScheduler.cancel(player.getUUID()); // an older search must not take its place
        begin(player, g);
    }

    /** Every journey begins here: with what was asked for it, and the one it interrupts kept aside when a quest takes the lead. */
    private static void begin(ServerPlayer player, Guide g) {
        var ask = NEXT.remove(player.getUUID());
        if (ask != null) g.ask = ask;
        Back waiting = BACK.remove(player.getUUID());
        Guide old = GUIDES.put(player.getUUID(), g);
        if (g.ask.aside())
            g.before = old == null ? waiting == null ? null : waiting.guide : old.ask.aside() ? old.before : old;
        PacketDistributor.sendToPlayer(player, payload(GuidePayload.Action.START, g));
        if (!g.ask.message().isEmpty()) player.sendSystemMessage(Journey.say(g.ask.message()));
    }

    /** Ends the journey going on; one set aside comes back in a moment. */
    public static void release(ServerPlayer player) {
        Guide g = GUIDES.get(player.getUUID());
        stop(player);
        if (g != null && g.before != null) BACK.put(player.getUUID(), new Back(g.before, 6));
    }

    /** A journey about to come back, in half-seconds: the end of the other one is seen first. */
    private record Back(Guide guide, int left) {}

    private static final Map<UUID, Back> BACK = new ConcurrentHashMap<>();

    private static void comeBack(MinecraftServer server) {
        BACK.forEach((uuid, b) -> {
            ServerPlayer p = server.getPlayerList().getPlayer(uuid);
            if (p == null || GUIDES.containsKey(uuid)) BACK.remove(uuid); // gone, or led elsewhere since
            else if (b.left > 0) BACK.put(uuid, new Back(b.guide, b.left - 1));
            else resume(p);
        });
    }

    /** The journey set aside comes back now. */
    public static void resume(ServerPlayer p) {
        Back b = BACK.remove(p.getUUID());
        if (b == null) return;
        GUIDES.put(p.getUUID(), b.guide);
        PacketDistributor.sendToPlayer(p, payload(GuidePayload.Action.START, b.guide));
        p.displayClientMessage(Component.translatable("message.guidingwind.quest.back"), true);
    }

    /** What the next journey of a player carries (asked just before its search). */
    public static final Map<UUID, JourneyRequest> NEXT = new ConcurrentHashMap<>();

    private static final Map<UUID, Guide> GUIDES = new ConcurrentHashMap<>();
    private static int tickCounter;

    public static void start(
            ServerPlayer player, GlobalPos pos, GuidingWindApi.Source source, @Nullable ResourceLocation questId) {
        start(player, pos, source, questId, null, Optional.empty());
    }

    public static void start(
            ServerPlayer player,
            GlobalPos pos,
            GuidingWindApi.Source source,
            @Nullable ResourceLocation questId,
            @Nullable ResourceKey<Structure> structure,
            Optional<CompassTarget> target) {
        Guide g = new Guide(pos, source, questId, structure);
        g.target = target;
        begin(player, g);
    }

    /** Ends everything, a journey set aside too. */
    public static void stop(ServerPlayer player) {
        BACK.remove(player.getUUID());
        Guide g = GUIDES.remove(player.getUUID());
        if (g != null) PacketDistributor.sendToPlayer(player, payload(GuidePayload.Action.STOP, g));
    }

    /** Stops the guide only if it was started for this quest. */
    public static void stopQuest(ServerPlayer player, ResourceLocation questId) {
        Guide g = GUIDES.get(player.getUUID());
        if (g != null && (questId.equals(g.questId) || questId.equals(g.quest()))) release(player);
    }

    public static @Nullable Guide get(ServerPlayer player) {
        return GUIDES.get(player.getUUID());
    }

    public static boolean isGuiding(ServerPlayer player) {
        return GUIDES.containsKey(player.getUUID());
    }

    public static void resync(ServerPlayer player) {
        Guide g = GUIDES.get(player.getUUID());
        if (g != null) PacketDistributor.sendToPlayer(player, payload(GuidePayload.Action.START, g));
    }

    public static void forget(UUID player) {
        GUIDES.remove(player);
        NEXT.remove(player);
        BACK.remove(player);
    }

    public static void clear() {
        GUIDES.clear();
        NEXT.clear();
        BACK.clear();
        GuidingWindApi.forgetOwed();
    }

    /** Twice a second: refine structure targets when close, then check arrival. */
    public static void tick(MinecraftServer server) {
        if (GUIDES.isEmpty() && BACK.isEmpty() || ++tickCounter % 10 != 0) return;
        comeBack(server);
        GUIDES.forEach((uuid, g) -> {
            ServerPlayer p = server.getPlayerList().getPlayer(uuid);
            if (p != null) step(p, g);
        });
    }

    /** Where this player stands on the way: closer, or there. */
    public static void step(ServerPlayer p) {
        Guide g = GUIDES.get(p.getUUID());
        if (g != null) step(p, g);
    }

    private static void step(ServerPlayer p, Guide g) {
        if (!p.level().dimension().equals(g.pos.dimension())) return;
        if (g.entity != null) follow(p, g);
        double dx = p.getX() - g.pos.pos().getX(), dz = p.getZ() - g.pos.pos().getZ();
        double h2 = dx * dx + dz * dz;
        long r = g.ask.arrival() > 0 ? g.ask.arrival() : ServerConfig.ARRIVAL_RADIUS.get();
        if (!g.refined && h2 < 160 * 160) refine(p, g);
        boolean arrived;
        if (g.entity != null) {
            double dy = p.getY() - g.pos.pos().getY();
            arrived = h2 + dy * dy <= MOB_ARRIVAL * MOB_ARRIVAL;
        } else if (g.underground && g.box != null) {
            arrived = g.box.isInside(p.blockPosition()); // inside the buried structure
        } else {
            arrived = h2 <= r * r;
        }
        if (arrived) {
            GUIDES.remove(p.getUUID());
            PacketDistributor.sendToPlayer(p, payload(GuidePayload.Action.ARRIVED, g));
            p.displayClientMessage(Component.translatable("message.guidingwind.arrived"), true);
            if (!g.ask.arrived().isEmpty()) p.sendSystemMessage(Journey.say(g.ask.arrived()));
            if (g.before != null) BACK.put(p.getUUID(), new Back(g.before, 8));
            NeoForge.EVENT_BUS.post(new JourneyEvent.Arrived(p, g.pos, g.target, g.quest(), g.step()));
        }
    }

    /** Tracked mob: move the target with it (only when it moved, to keep packets rare). Lost or dead: last known place. */
    private static void follow(ServerPlayer player, Guide g) {
        Entity e = player.serverLevel().getEntity(g.entity);
        if (e == null || !e.isAlive()) return;
        BlockPos now = e.blockPosition();
        if (now.distSqr(g.pos.pos()) < 2 * 2) return;
        g.pos = GlobalPos.of(g.pos.dimension(), now);
        PacketDistributor.sendToPlayer(player, payload(GuidePayload.Action.UPDATE, g));
    }

    /** Reads the real structure once its chunk is loaded; buried ones get an entry route from the seed. */
    private static void refine(ServerPlayer player, Guide g) {
        ServerLevel level = player.serverLevel();
        ChunkPos cp = new ChunkPos(g.pos.pos());
        if (!level.hasChunk(cp.x, cp.z)) return; // try again next time
        Structure s =
                level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(g.structure);
        if (s == null) {
            g.refined = true;
            return;
        }
        var chunk = level.getChunk(cp.x, cp.z);
        StructureStart start = level.structureManager().getStartForStructure(SectionPos.bottomOf(chunk), s, chunk);
        if (start == null || !start.isValid()) {
            g.refined = true;
            return;
        }
        BoundingBox box = start.getBoundingBox();
        BlockPos c = box.getCenter();
        if (!level.hasChunk(SectionPos.blockToSectionCoord(c.getX()), SectionPos.blockToSectionCoord(c.getZ())))
            return; // the ground over its middle is not known yet
        g.refined = true;
        int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE, c.getX(), c.getZ());
        g.box = box.inflatedBy(2); // arrival zone: the structure plus 2 blocks, computed once
        boolean underWater = level.getFluidState(new BlockPos(c.getX(), surface - 1, c.getZ()))
                .is(FluidTags.WATER);
        // Buried (top well below ground) or under the sea (water above it): led inside, arrival in the box.
        boolean ceiling =
                level.dimensionType().hasCeiling(); // Nether: the "surface" is the bedrock roof, nothing is buried
        g.underground = !ceiling && (box.maxY() < surface - 6 || (underWater && box.minY() < surface - 2));
        g.pos = GlobalPos.of(
                level.dimension(), g.underground || ceiling ? c : new BlockPos(c.getX(), surface, c.getZ()));
        PacketDistributor.sendToPlayer(player, payload(GuidePayload.Action.UPDATE, g));
        if (!g.underground) return;
        // Route from the structure up to the open sky, reversed: entrance first, structure last.
        SearchScheduler.executor().execute(() -> {
            List<BlockPos> route = new ArrayList<>(CaveExitPlanner.plan(level, c));
            Collections.reverse(route);
            level.getServer().execute(() -> {
                if (GUIDES.get(player.getUUID()) == g)
                    PacketDistributor.sendToPlayer(player, new ExitRoutePayload(route));
            });
        });
    }

    private GuideManager() {}
}
