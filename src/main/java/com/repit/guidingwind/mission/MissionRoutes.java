package com.repit.guidingwind.mission;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.guide.XpEconomy;
import com.repit.guidingwind.quest.JourneyRequest;
import com.repit.guidingwind.quest.QuestTarget;
import com.repit.guidingwind.quest.Quests;
import com.repit.guidingwind.search.BiomeSearchJob;
import com.repit.guidingwind.search.StructureSearchJob;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.target.CompassTarget;
import com.repit.guidingwind.value.BiomePreview;
import com.repit.guidingwind.value.RouteIndex;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.StructureTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.jetbrains.annotations.Nullable;

/** The ways to reach what a mission asks for: a creature nearby, a place where it lives, a chest that holds it, a bounty board. */
public final class MissionRoutes {
    /**
     * Server-side route: label, price, and what to do (receives the refund, or null). The price is in
     * XP levels, or in health points (1 = half a heart) when {@code hearts} (Bestiary tracking).
     */
    public record Route(Component label, int cost, Consumer<@Nullable Runnable> run, boolean hearts, String view) {
        Route(Component label, int cost, Consumer<@Nullable Runnable> run) {
            this(label, cost, run, false, "");
        }

        Route showing(String view) {
            return new Route(label, cost, run, hearts, view);
        }
    }

    private static final int MAX_NAMES = 2;

    static final String BOARDS_TAG = GuidingWind.MODID + ":bounty_boards";

    /** "1½" for 3 health points. */
    public static String hearts(int hp) {
        return (hp / 2 == 0 ? "" : String.valueOf(hp / 2)) + (hp % 2 == 1 ? "½" : "");
    }

    /** Living mobs are looked for this far around the player (blocks), in loaded chunks only. */
    static final int ALIVE_RADIUS = 128, ALIVE_COST = 1;

    /** Toward this very creature, followed while it is loaded. */
    static Route aliveRoute(ServerPlayer player, Entity alive, GuidingWindApi.Source src, int cost) {
        Component name = alive.getType().getDescription();
        return new Route(
                        Component.translatable(
                                "screen.guidingwind.route.alive", (int) Math.sqrt(player.distanceToSqr(alive))),
                        cost,
                        refund -> {
                            if (!alive.isAlive()) { // died between the list and the click
                                if (refund != null) refund.run();
                                player.displayClientMessage(
                                        Component.translatable("message.guidingwind.not_found", name), true);
                                return;
                            }
                            player.displayClientMessage(
                                    Component.translatable("message.guidingwind.found", name, (int)
                                            Math.sqrt(player.distanceToSqr(alive))),
                                    true);
                            GuideManager.startEntity(player, alive, src);
                        })
                .showing("mob:" + BuiltInRegistries.ENTITY_TYPE.getKey(alive.getType()));
    }

    static boolean isHereRoute(Route route) {
        return route.cost() == 0
                && route.label().getContents() instanceof TranslatableContents t
                && t.getKey().equals("screen.guidingwind.route.here");
    }

    /** One pass over the loaded entities around the player: the nearest living one of each wanted type. */
    static Map<EntityType<?>, Entity> nearestAlive(ServerPlayer player, Set<EntityType<?>> wanted) {
        Map<EntityType<?>, Entity> best = new HashMap<>();
        Map<EntityType<?>, Double> bestD = new HashMap<>();
        var box = player.getBoundingBox().inflate(ALIVE_RADIUS, ALIVE_RADIUS / 2.0, ALIVE_RADIUS);
        for (var entity : player.serverLevel()
                .getEntitiesOfClass(
                        LivingEntity.class, box, e -> e != player && e.isAlive() && wanted.contains(e.getType()))) {
            double d = player.distanceToSqr(entity);
            Double old = bestD.get(entity.getType());
            if (old == null || d < old) {
                bestD.put(entity.getType(), d);
                best.put(entity.getType(), entity);
            }
        }
        return best;
    }

    /** As many ways as the page of a mission shows; as many creatures of a tag as are looked for. */
    static final int MAX_WAYS = 4, MAX_KINDS = 6;

    public static List<Route> questRoutes(ServerPlayer player, Quests.Way w) {
        return routes(player, w.target(), JourneyRequest.of(w.journey(), w.quest(), w.step(), true));
    }

    /**
     * The ways to what a quest names, best first. Free: the quest is asking, not the player.
     * Each carries what the quest wants of the journey: its guide, its wind, its messages.
     */
    public static List<Route> routes(ServerPlayer player, QuestTarget target, JourneyRequest ask) {
        ServerLevel level = player.serverLevel();
        TargetCatalog catalog = TargetCatalog.get(level);
        List<Route> out = new ArrayList<>();
        switch (target) {
            case QuestTarget.Place p -> placeRoute(player, catalog, p.target(), out);
            case QuestTarget.Position position -> {
                if (position.dimension() == null
                        || position.dimension().equals(level.dimension().location()))
                    out.add(new Route(
                            Component.translatable("screen.guidingwind.route.quest", target.describe()),
                            0,
                            refund -> GuidingWindApi.guideTo(
                                    player,
                                    GlobalPos.of(level.dimension(), position.pos()),
                                    GuidingWindApi.Source.QUEST,
                                    null)));
            }
            case QuestTarget.World world -> { // what usually opens the way, from the Overworld
                if (level.dimension() != Level.OVERWORLD) break;
                var way = world.id().equals(Level.NETHER.location())
                        ? StructureTags.RUINED_PORTAL
                        : world.id().equals(Level.END.location()) ? StructureTags.EYE_OF_ENDER_LOCATED : null;
                if (way != null)
                    placeRoute(
                            player, catalog, new CompassTarget(CompassTarget.Kind.STRUCTURE_TAG, way.location()), out);
            }
            case QuestTarget.Creature c -> {
                List<EntityType<?>> kinds = kinds(BuiltInRegistries.ENTITY_TYPE, c.id());
                nearestAlive(player, new HashSet<>(kinds)).values().stream()
                        .min(Comparator.comparingDouble(player::distanceToSqr))
                        .ifPresent(e -> out.add(aliveRoute(player, e, GuidingWindApi.Source.QUEST, 0)));
                for (var kind : kinds)
                    if (out.size() < MAX_WAYS)
                        mobRoutes(player, level, kind, kind.getDescription(), out, GuidingWindApi.Source.QUEST);
            }
            case QuestTarget.Thing t -> {
                List<Item> items = kinds(BuiltInRegistries.ITEM, t.id());
                if (!items.isEmpty()) itemRoutes(player, level, items, out);
            }
        }
        // "It lives right here" goes last: it leads nowhere.
        out.sort(Comparator.comparing(r -> !leads(r)));
        out.replaceAll(route -> new Route(
                route.label(),
                0,
                refund -> {
                    if (leads(route)) GuideManager.NEXT.put(player.getUUID(), ask);
                    try {
                        route.run().accept(refund);
                    } finally {
                        GuideManager.NEXT.remove(player.getUUID()); // not used after all
                    }
                },
                false,
                route.view()));
        return out;
    }

    /** What an id or a "#tag" names, a few at most. */
    private static <T> List<T> kinds(Registry<T> registry, String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id.startsWith("#") ? id.substring(1) : id);
        List<T> out = new ArrayList<>();
        if (rl == null) return out;
        if (!id.startsWith("#")) registry.getOptional(rl).ifPresent(out::add);
        else
            for (Holder<T> h : registry.getTagOrEmpty(TagKey.create(registry.key(), rl)))
                if (out.size() < MAX_KINDS) out.add(h.value());
        return out;
    }

    private static void placeRoute(ServerPlayer player, TargetCatalog catalog, CompassTarget target, List<Route> out) {
        if (catalog.contains(target)) // reachable from this dimension
        out.add(new Route(
                        Component.translatable("screen.guidingwind.route.quest", target.displayName()),
                        0,
                        refund -> GuidingWindApi.searchAndGuide(
                                player, target, GuidingWindApi.Source.QUEST, null, refund))
                .showing(view(target)));
    }

    /** It goes somewhere, unlike "it lives right here". */
    public static boolean leads(Route r) {
        return !isHereRoute(r);
    }

    static void mobRoutes(
            ServerPlayer player,
            ServerLevel level,
            EntityType<?> type,
            Component mobName,
            List<Route> routes,
            GuidingWindApi.Source src) {
        List<Holder<Structure>> structures = RouteIndex.structuresWithMob(level, type);
        if (!structures.isEmpty()) routes.add(structureRoute(player, level, structures, src));
        List<Holder<Biome>> biomes = RouteIndex.biomesWithMob(level, type);
        if (!biomes.isEmpty()) routes.add(biomeRoute(player, level, biomes, mobName, src));
    }

    static void itemRoutes(ServerPlayer player, ServerLevel level, List<Item> items, List<Route> routes) {
        var reg = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Set<ResourceLocation> ids = new HashSet<>();
        Set<EntityType<?>> mobs = new LinkedHashSet<>();
        for (Item item : items) {
            ids.addAll(RouteIndex.structuresWithItem(item));
            mobs.addAll(RouteIndex.mobsDropping(item));
        }
        TargetCatalog catalog = TargetCatalog.get(level);
        List<Holder<Structure>> structures = new ArrayList<>();
        for (ResourceLocation id : ids) {
            // not in this dimension
            if (!catalog.contains(new CompassTarget(CompassTarget.Kind.STRUCTURE, id))) continue;
            reg.getHolder(ResourceKey.create(Registries.STRUCTURE, id)).ifPresent(structures::add);
        }
        if (!structures.isEmpty()) routes.add(structureRoute(player, level, structures, GuidingWindApi.Source.MISSION));
        for (EntityType<?> mob : mobs) { // the first mob that lives in this dimension
            List<Holder<Biome>> biomes = RouteIndex.biomesWithMob(level, mob);
            if (!biomes.isEmpty()) {
                routes.add(biomeRoute(player, level, biomes, mob.getDescription(), GuidingWindApi.Source.MISSION));
                break;
            }
        }
    }

    /** "Toward the nearest of these structures": one search over all of them, price of the cheapest. */
    private static Route structureRoute(
            ServerPlayer player, ServerLevel level, List<Holder<Structure>> structures, GuidingWindApi.Source src) {
        structures.sort(Comparator.comparing(
                h -> h.unwrapKey().map(k -> k.location().toString()).orElse("")));
        int cost = Integer.MAX_VALUE;
        List<Component> names = new ArrayList<>();
        for (Holder<Structure> h : structures) {
            ResourceLocation id = h.unwrapKey().map(ResourceKey::location).orElse(null);
            if (id == null) continue;
            CompassTarget t = new CompassTarget(CompassTarget.Kind.STRUCTURE, id);
            cost = Math.min(cost, XpEconomy.cost(level, t));
            names.add(t.displayName());
        }
        Component list = names(names, structures.size());
        int price = cost == Integer.MAX_VALUE ? 0 : cost;
        return new Route(
                        Component.translatable("screen.guidingwind.route.structure", list),
                        price,
                        refund -> GuidingWindApi.searchAndGuide(
                                player,
                                new StructureSearchJob(
                                        level,
                                        player.blockPosition(),
                                        structures,
                                        ServerConfig.STRUCTURE_MAX_RADIUS.get()),
                                Optional.empty(),
                                list,
                                src,
                                null,
                                refund))
                .showing(viewOf(CompassTarget.Kind.STRUCTURE, structures));
    }

    /** "Toward the nearest biome where it lives": free and instant if the player already stands in one. */
    private static Route biomeRoute(
            ServerPlayer player,
            ServerLevel level,
            List<Holder<Biome>> biomes,
            Component mobName,
            GuidingWindApi.Source src) {
        if (biomes.contains(level.getBiome(player.blockPosition()))) {
            return new Route(
                            Component.translatable("screen.guidingwind.route.here", mobName),
                            0,
                            refund -> player.displayClientMessage(
                                    Component.translatable("message.guidingwind.mission_here", mobName), true))
                    .showing(viewOf(CompassTarget.Kind.BIOME, List.of(level.getBiome(player.blockPosition()))));
        }
        int cost = Integer.MAX_VALUE;
        List<Component> names = new ArrayList<>();
        for (Holder<Biome> h : biomes) {
            ResourceLocation id = h.unwrapKey().map(ResourceKey::location).orElse(null);
            if (id == null) continue;
            CompassTarget t = new CompassTarget(CompassTarget.Kind.BIOME, id);
            cost = Math.min(cost, XpEconomy.cost(level, t));
            names.add(t.displayName());
        }
        Set<Holder<Biome>> set = new HashSet<>(biomes);
        Component label =
                Component.translatable("screen.guidingwind.route.biome", mobName, names(names, biomes.size()));
        int price = cost == Integer.MAX_VALUE ? 0 : cost;
        return new Route(
                        label,
                        price,
                        refund -> GuidingWindApi.searchAndGuide(
                                player,
                                new BiomeSearchJob(
                                        level,
                                        player.blockPosition(),
                                        set::contains,
                                        ServerConfig.BIOME_SAMPLE_STEP.get(),
                                        ServerConfig.BIOME_MAX_RADIUS.get()),
                                Optional.empty(),
                                Component.translatable("screen.guidingwind.route.biome_short", mobName),
                                src,
                                null,
                                refund))
                .showing(viewOf(CompassTarget.Kind.BIOME, biomes));
    }

    /** What the book draws for a place, as {@link com.repit.guidingwind.value.StructurePreview} names it; nothing for a group. */
    private static String view(CompassTarget t) {
        return t.kind().isTag() ? "" : (t.kind().isBiome() ? BiomePreview.PREFIX : "") + t.id();
    }

    /** The first of several places: the one its label names first. */
    private static <T> String viewOf(CompassTarget.Kind kind, List<Holder<T>> places) {
        return places.stream()
                .flatMap(h -> h.unwrapKey().stream())
                .findFirst()
                .map(k -> view(new CompassTarget(kind, k.location())))
                .orElse("");
    }

    /** Back to the nearest bounty board this player used in this dimension: free, the way is known. */
    static void boardRoute(ServerPlayer player, List<Route> routes) {
        ResourceKey<Level> dim = player.level().dimension();
        GlobalPos best = null;
        double bestD = Double.MAX_VALUE;
        for (GlobalPos g : boards(player)) {
            if (!g.dimension().equals(dim)) continue;
            double d = player.distanceToSqr(
                    g.pos().getX() + 0.5, g.pos().getY(), g.pos().getZ() + 0.5);
            if (d < bestD) {
                bestD = d;
                best = g;
            }
        }
        if (best == null) return;
        GlobalPos target = best;
        routes.add(new Route(
                        Component.translatable("screen.guidingwind.route.board", (int) Math.sqrt(bestD)),
                        0,
                        refund -> GuidingWindApi.guideTo(player, target, GuidingWindApi.Source.MISSION, null))
                .showing("item:" + board(player, target.pos())));
    }

    /** The board's own block, as it stands there; Bountiful's usual one if that place is not loaded. */
    private static String board(ServerPlayer player, BlockPos pos) {
        var item = player.level().isLoaded(pos)
                ? player.level().getBlockState(pos).getBlock().asItem()
                : Items.AIR;
        return item == Items.AIR
                ? "bountiful:bountyboard"
                : BuiltInRegistries.ITEM.getKey(item).toString();
    }

    static List<GlobalPos> boards(ServerPlayer player) {
        List<GlobalPos> out = new ArrayList<>();
        for (Tag tag : player.getPersistentData().getList(BOARDS_TAG, Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) tag;
            ResourceLocation dim = ResourceLocation.tryParse(c.getString("dim"));
            if (dim != null)
                out.add(GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dim), BlockPos.of(c.getLong("pos"))));
        }
        return out;
    }

    /** "A, B +3" */
    private static Component names(List<Component> names, int total) {
        var c = Component.empty();
        for (int i = 0; i < Math.min(MAX_NAMES, names.size()); i++) {
            if (i > 0) c.append(", ");
            c.append(names.get(i));
        }
        if (total > MAX_NAMES) c.append(" +" + (total - MAX_NAMES));
        return c;
    }

    private MissionRoutes() {}
}
