package com.repit.guidingwind.mission;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.compat.fieldguide.FieldGuideCompat;
import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.guide.Tiers;
import com.repit.guidingwind.guide.XpEconomy;
import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.network.Network;
import com.repit.guidingwind.network.OpenCompassPayload;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.StructureTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The grimoire's Missions tab, server side. Missions come from optional sources (Bountiful
 * bounties in the inventory, QuestLog quests with a place objective); routes are DEDUCED from the
 * game's data, never written per mod: a mob → biomes / structures where it spawns, an item →
 * structures whose chests hold it or mobs that drop it, plus the way back to the bounty board.
 * <p>
 * Nothing is trusted from the client: on selection the missions are rebuilt from the player's
 * current state and the route is looked up again by key and index.
 */
public final class Missions {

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

    record Mission(String key, Component title, ItemStack icon, Component source, List<Route> routes) {}

    private static final int MAX_NAMES = 2, MAX_BOARDS = 8;
    private static final String BOARDS_TAG = GuidingWind.MODID + ":bounty_boards";
    private static final ResourceLocation BOUNTY_ITEM = ResourceLocation.fromNamespaceAndPath("bountiful", "bounty");
    private static final ResourceLocation BOUNTY_OBJECTIVES =
            ResourceLocation.fromNamespaceAndPath("bountiful", "objects");

    // ------------------------------------------------------------------ public entry points

    /** What the grimoire shows (network form). */
    public static List<OpenCompassPayload.MissionEntry> entries(ServerPlayer player) {
        List<Mission> now = collect(player);
        Map<String, List<String>> shown = new HashMap<>();
        for (Mission m : now)
            shown.put(m.key(), m.routes().stream().map(Route::view).toList());
        SHOWN.put(player.getUUID(), shown);
        return network(now);
    }

    /** What each route of the open book leads to: the world may change (a creature leaves, a biome is entered) before the click. */
    private static final Map<UUID, Map<String, List<String>>> SHOWN = new ConcurrentHashMap<>();

    public static void forget(UUID player) {
        SHOWN.remove(player);
    }

    /** The route the player saw at this place in the list, as it is now; null: gone. */
    private static @Nullable Route seen(ServerPlayer player, Mission m, int index) {
        List<Route> routes = m.routes();
        List<String> views = SHOWN.getOrDefault(player.getUUID(), Map.of()).get(m.key());
        if (views == null || index < 0 || index >= views.size())
            return index < 0 || index >= routes.size() ? null : routes.get(index);
        String view = views.get(index);
        if (index < routes.size() && routes.get(index).view().equals(view)) return routes.get(index);
        return routes.stream().filter(r -> r.view().equals(view)).findFirst().orElse(null);
    }

    /** Bestiary rows for these mobs (as if they were in the player's Field Guide). Used by the GameTests. */
    public static List<OpenCompassPayload.MissionEntry> bestiaryEntries(ServerPlayer player, List<EntityType<?>> mobs) {
        List<Mission> out = new ArrayList<>();
        bestiary(player, mobs, out);
        return network(out);
    }

    private static List<OpenCompassPayload.MissionEntry> network(List<Mission> missions) {
        List<OpenCompassPayload.MissionEntry> out = new ArrayList<>();
        for (Mission m : missions) {
            out.add(new OpenCompassPayload.MissionEntry(
                    m.key(),
                    m.title(),
                    m.icon(),
                    m.source(),
                    m.routes().stream()
                            .map(r -> new OpenCompassPayload.RouteEntry(r.label(), r.cost(), r.hearts(), r.view()))
                            .toList(),
                    tierOf(m.key())));
        }
        return out;
    }

    /** Bestiary rows are tiered by tracking price (Tiers.mobTier); missions are not (0). */
    private static int tierOf(String key) {
        if (!Tiers.enabled() || !key.startsWith(BESTIARY)) return 0;
        ResourceLocation id = ResourceLocation.tryParse(key.substring(BESTIARY.length()));
        return id == null
                ? 0
                : BuiltInRegistries.ENTITY_TYPE
                        .getOptional(id)
                        .map(Tiers::mobTier)
                        .orElse(0);
    }

    /** The player clicked a route: rebuild, check, pay, go. */
    public static void select(ServerPlayer player, String key, int index) {
        if (!Network.netherAllowed(player)) return;
        if (key.startsWith(BESTIARY)) {
            if (!CompassFeature.BESTIARY.allowedFor(player)) {
                player.displayClientMessage(Component.translatable("message.guidingwind.need_bestiary"), true);
                return;
            }
            int tier = tierOf(key);
            if (tier > Tiers.unlocked(player, Tiers.Chapter.BESTIARY)) {
                player.displayClientMessage(Component.translatable("message.guidingwind.tier_locked", tier), true);
                return;
            }
        } else if (!CommonConfig.MISSIONS.get()) return;
        List<Mission> candidates = key.startsWith(BESTIARY) ? bestiaryOne(player, key) : collect(player);
        for (Mission m : candidates) {
            if (!m.key().equals(key)) continue;
            Route r = seen(player, m, index);
            if (r == null) {
                player.displayClientMessage(Component.translatable("message.guidingwind.not_found", m.title()), true);
                return;
            }
            int cost = r.cost();
            if (r.hearts()) {
                payInHearts(player, r);
                return;
            }
            boolean free = player.getAbilities().instabuild || cost <= 0;
            if (!free && player.experienceLevel < cost) {
                player.displayClientMessage(Component.translatable("message.guidingwind.no_levels", cost), true);
                return;
            }
            Runnable refund = null;
            if (!free) {
                player.giveExperienceLevels(-cost);
                if (ServerConfig.REFUND_IF_NOT_FOUND.get())
                    refund = () -> GuidingWindApi.giveBack(player, p -> p.giveExperienceLevels(cost));
            }
            r.run().accept(refund);
            return;
        }
        GuidingWind.LOGGER.debug(
                "Mission {} no longer exists for {}",
                key,
                player.getGameProfile().getName());
    }

    /**
     * Bestiary tracking is paid in health, never down to death: the player must keep at least half a
     * heart. Refunded (healed back) if nothing is found. Free in creative or with the economy off.
     */
    private static void payInHearts(ServerPlayer player, Route r) {
        int hp = r.cost();
        boolean free = player.getAbilities().instabuild || hp <= 0 || !ServerConfig.ECONOMY_ENABLED.get();
        if (!free && player.getHealth() - hp < 1) {
            player.displayClientMessage(Component.translatable("message.guidingwind.no_hearts", hearts(hp)), true);
            return;
        }
        Runnable refund = null;
        if (!free) {
            player.setHealth(player.getHealth() - hp);
            player.level()
                    .playSound(
                            null,
                            player.blockPosition(),
                            SoundEvents.PLAYER_HURT_SWEET_BERRY_BUSH,
                            SoundSource.PLAYERS,
                            0.6f,
                            0.8f);
            if (ServerConfig.REFUND_IF_NOT_FOUND.get()) refund = () -> GuidingWindApi.giveBack(player, p -> p.heal(hp));
        }
        r.run().accept(refund);
    }

    /** "1½" for 3 health points. */
    public static String hearts(int hp) {
        return (hp / 2 == 0 ? "" : String.valueOf(hp / 2)) + (hp % 2 == 1 ? "½" : "");
    }

    /** Remembers every bounty board the player uses (any mod's: a block whose id names a bounty board). */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock e) {
        if (!(e.getEntity() instanceof ServerPlayer player)) return;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(
                player.level().getBlockState(e.getPos()).getBlock());
        String path = id.getPath();
        if (!path.contains("board") || !path.contains("bount")) return;
        GlobalPos here = GlobalPos.of(player.level().dimension(), e.getPos().immutable());
        List<GlobalPos> boards = boards(player);
        boards.remove(here);
        boards.add(0, here);
        while (boards.size() > MAX_BOARDS) boards.remove(boards.size() - 1);
        ListTag list = new ListTag();
        for (GlobalPos g : boards) {
            CompoundTag t = new CompoundTag();
            t.putString("dim", g.dimension().location().toString());
            t.putLong("pos", g.pos().asLong());
            list.add(t);
        }
        player.getPersistentData().put(BOARDS_TAG, list);
    }

    // ------------------------------------------------------------------ sources

    private static final Set<String> TOLD = new HashSet<>();

    /** Said once: the book is opened often. */
    private static void once(String what, Throwable e) {
        if (TOLD.add(what)) GuidingWind.LOGGER.warn("Could not read {} (format changed?)", what, e);
    }

    static List<Mission> collect(ServerPlayer player) {
        List<Mission> out = new ArrayList<>();
        try {
            if (CommonConfig.MISSIONS.get() && ModList.get().isLoaded("bountiful")) bountiful(player, out);
        } catch (RuntimeException e) {
            once("Bountiful bounties", e);
        }
        try {
            if (CommonConfig.MISSIONS.get()) quests(player, out);
        } catch (RuntimeException | LinkageError e) {
            once("the quests", e);
        }
        try {
            if (FieldGuideCompat.loaded() && CompassFeature.BESTIARY.allowedFor(player))
                bestiary(player, FieldGuideCompat.discovered(player), out);
        } catch (RuntimeException | LinkageError e) {
            once("Field Guide discoveries", e);
        }
        return out;
    }

    // ------------------------------------------------------------------ bestiary (Field Guide)

    /** Key prefix of the Bestiary rows: "bestiary:<entity id>". The grimoire shows them in their own tab. */
    public static final String BESTIARY = "bestiary:";
    /** Living mobs are looked for this far around the player (blocks), in loaded chunks only. */
    private static final int ALIVE_RADIUS = 128, ALIVE_COST = 1;

    /** One row per discovered mob: the nearest living one if loaded nearby, else where it spawns. */
    static void bestiary(ServerPlayer player, List<EntityType<?>> mobs, List<Mission> out) {
        if (mobs.isEmpty()) return;
        ServerLevel level = player.serverLevel();
        Map<EntityType<?>, Entity> nearest = nearestAlive(player, new HashSet<>(mobs));
        Component source = Component.translatable("screen.guidingwind.mission.source.fieldguide");
        for (EntityType<?> type : mobs) {
            List<Route> routes = new ArrayList<>();
            var alive = nearest.get(type);
            if (alive != null) {
                routes.add(aliveRoute(player, alive, GuidingWindApi.Source.BESTIARY, ALIVE_COST));
            }
            mobRoutes(player, level, type, type.getDescription(), routes, GuidingWindApi.Source.BESTIARY);
            // Tracking a mob is paid in health, by the value of what it drops (same for every route);
            // "it lives right here" stays free.
            int hp = ServerConfig.ECONOMY_ENABLED.get() && ServerConfig.TRACKING_HEALTH.get()
                    ? RouteIndex.trackingCost(type)
                    : 0;
            routes.replaceAll(r -> isHereRoute(r) ? r : new Route(r.label(), hp, r.run(), true, r.view()));
            SpawnEggItem egg = SpawnEggItem.byId(type);
            ItemStack icon = egg != null ? new ItemStack(egg) : new ItemStack(Items.SPYGLASS);
            out.add(new Mission(
                    BESTIARY + BuiltInRegistries.ENTITY_TYPE.getKey(type),
                    type.getDescription(),
                    icon,
                    source,
                    routes));
        }
    }

    /** Toward this very creature, followed while it is loaded. */
    private static Route aliveRoute(ServerPlayer player, Entity alive, GuidingWindApi.Source src, int cost) {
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

    private static boolean isHereRoute(Route r) {
        return r.cost() == 0
                && r.label().getContents() instanceof TranslatableContents t
                && t.getKey().equals("screen.guidingwind.route.here");
    }

    /** The clicked Bestiary row only (no need to rebuild every other mob). */
    private static List<Mission> bestiaryOne(ServerPlayer player, String key) {
        List<Mission> out = new ArrayList<>();
        try {
            ResourceLocation id = ResourceLocation.tryParse(key.substring(BESTIARY.length()));
            if (id == null) return out;
            List<EntityType<?>> mine = FieldGuideCompat.discovered(player); // must really be in the player's guide
            BuiltInRegistries.ENTITY_TYPE
                    .getOptional(id)
                    .filter(mine::contains)
                    .ifPresent(t -> bestiary(player, List.of(t), out));
        } catch (RuntimeException | LinkageError e) {
            once("Field Guide discoveries", e);
        }
        return out;
    }

    /** One pass over the loaded entities around the player: the nearest living one of each wanted type. */
    private static Map<EntityType<?>, Entity> nearestAlive(ServerPlayer player, Set<EntityType<?>> wanted) {
        Map<EntityType<?>, Entity> best = new HashMap<>();
        Map<EntityType<?>, Double> bestD = new HashMap<>();
        var box = player.getBoundingBox().inflate(ALIVE_RADIUS, ALIVE_RADIUS / 2.0, ALIVE_RADIUS);
        for (var e : player.serverLevel()
                .getEntitiesOfClass(
                        LivingEntity.class, box, e -> e != player && e.isAlive() && wanted.contains(e.getType()))) {
            double d = player.distanceToSqr(e);
            Double old = bestD.get(e.getType());
            if (old == null || d < old) {
                bestD.put(e.getType(), d);
                best.put(e.getType(), e);
            }
        }
        return best;
    }

    /**
     * Bountiful: every bounty item in the inventory. Its objectives are read through the component's
     * own codec as JSON (no dependency on Bountiful's classes): {content, logicName, amount}.
     */
    private static void bountiful(ServerPlayer player, List<Mission> out) {
        Item bountyItem = BuiltInRegistries.ITEM.getOptional(BOUNTY_ITEM).orElse(null);
        DataComponentType<?> objType = BuiltInRegistries.DATA_COMPONENT_TYPE.get(BOUNTY_OBJECTIVES);
        if (bountyItem == null || objType == null || objType.codec() == null) return;
        Component source = Component.translatable("screen.guidingwind.mission.source.bountiful");
        var inv = player.getInventory();
        for (int slot = 0; slot < inv.getContainerSize(); slot++) {
            ItemStack stack = inv.getItem(slot);
            if (!stack.is(bountyItem)) continue;
            JsonElement json = encode(
                    player.registryAccess().createSerializationContext(JsonOps.INSTANCE), objType, stack.get(objType));
            if (json == null || !json.isJsonArray()) continue;
            int idx = 0;
            for (JsonElement el : json.getAsJsonArray()) {
                if (!el.isJsonObject()) continue;
                JsonObject o = el.getAsJsonObject();
                String content = str(o, "content", "");
                String logic = str(o, "logicName", "item");
                logic = logic.substring(logic.indexOf(':') + 1);
                int amount = o.has("amount") && o.get("amount").isJsonPrimitive()
                        ? o.get("amount").getAsInt()
                        : 0;
                String key = "bountiful:" + slot + ":" + idx++ + ":" + content;
                Mission m = bountyObjective(player, key, logic, content, amount, source);
                if (m != null) out.add(m);
            }
        }
    }

    private static @Nullable Mission bountyObjective(
            ServerPlayer player, String key, String logic, String content, int amount, Component source) {
        ServerLevel level = player.serverLevel();
        String n = amount > 0 ? amount + " × " : "";
        List<Route> routes = new ArrayList<>();
        Component title;
        ItemStack icon;
        if (logic.equals("entity")) {
            ResourceLocation id = ResourceLocation.tryParse(content);
            EntityType<?> type = id == null
                    ? null
                    : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
            if (type == null) return null;
            title = Component.translatable("screen.guidingwind.mission.kill", n, type.getDescription());
            SpawnEggItem egg = SpawnEggItem.byId(type);
            icon = egg != null ? new ItemStack(egg) : new ItemStack(Items.IRON_SWORD);
            mobRoutes(player, level, type, type.getDescription(), routes, GuidingWindApi.Source.MISSION);
        } else if (logic.equals("item") || logic.equals("item_tag")) {
            List<Item> items = new ArrayList<>();
            if (content.startsWith("#")) {
                ResourceLocation tag = ResourceLocation.tryParse(content.substring(1));
                if (tag != null)
                    BuiltInRegistries.ITEM
                            .getTagOrEmpty(TagKey.create(Registries.ITEM, tag))
                            .forEach(h -> items.add(h.value()));
            } else {
                ResourceLocation id = ResourceLocation.tryParse(content);
                if (id != null) BuiltInRegistries.ITEM.getOptional(id).ifPresent(items::add);
            }
            if (items.isEmpty()) return null;
            Item main = items.get(0);
            Component itemName = content.startsWith("#") ? Component.literal(content) : main.getDescription();
            title = Component.translatable("screen.guidingwind.mission.fetch", n, itemName);
            icon = new ItemStack(main);
            itemRoutes(player, level, items, routes);
        } else {
            return null; // advancement criteria, commands: nothing to find in the world
        }
        boardRoute(player, routes);
        return new Mission(key, title, icon, source, routes);
    }

    /** Quests of every quest mod: one row per quest, with a way to each objective that leads somewhere. */
    private static void quests(ServerPlayer player, List<Mission> out) {
        Map<ResourceLocation, List<Quests.Way>> byQuest = new LinkedHashMap<>();
        for (var w : Quests.ways(player))
            byQuest.computeIfAbsent(w.quest(), k -> new ArrayList<>()).add(w);
        byQuest.forEach((id, ways) -> {
            List<Route> routes = new ArrayList<>();
            for (var w : ways) if (routes.size() < MAX_WAYS) routes.addAll(questRoutes(player, w));
            // A place in another dimension is still shown, without a way; a creature or an item found nowhere is not.
            if (routes.isEmpty() && ways.stream().noneMatch(w -> w.target().place())) return;
            Component source = Quests.sourceName(id);
            out.add(new Mission(
                    "quest:" + id,
                    ways.get(0).title(),
                    new ItemStack(Items.WRITABLE_BOOK),
                    source == null ? Component.empty() : source,
                    routes.size() > MAX_WAYS ? new ArrayList<>(routes.subList(0, MAX_WAYS)) : routes));
        });
    }

    /** As many ways as the page of a mission shows; as many creatures of a tag as are looked for. */
    private static final int MAX_WAYS = 4, MAX_KINDS = 6;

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
            case QuestTarget.Position p -> {
                if (p.dimension() == null
                        || p.dimension().equals(level.dimension().location()))
                    out.add(new Route(
                            Component.translatable("screen.guidingwind.route.quest", target.describe()),
                            0,
                            refund -> GuidingWindApi.guideTo(
                                    player,
                                    GlobalPos.of(level.dimension(), p.pos()),
                                    GuidingWindApi.Source.QUEST,
                                    null)));
            }
            case QuestTarget.World w -> { // what usually opens the way, from the Overworld
                if (level.dimension() != Level.OVERWORLD) break;
                var way = w.id().equals(Level.NETHER.location())
                        ? StructureTags.RUINED_PORTAL
                        : w.id().equals(Level.END.location()) ? StructureTags.EYE_OF_ENDER_LOCATED : null;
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
        out.replaceAll(r -> new Route(
                r.label(),
                0,
                refund -> {
                    if (leads(r)) GuideManager.NEXT.put(player.getUUID(), ask);
                    try {
                        r.run().accept(refund);
                    } finally {
                        GuideManager.NEXT.remove(player.getUUID()); // not used after all
                    }
                },
                false,
                r.view()));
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

    /** The Missions page shows it (see {@link #collect}). */
    public static boolean lists(ServerPlayer player, String key) {
        return collect(player).stream().anyMatch(m -> m.key().equals(key));
    }

    public static void run(Route r) {
        r.run().accept(null);
    }

    // ------------------------------------------------------------------ deduced routes

    private static void mobRoutes(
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

    private static void itemRoutes(ServerPlayer player, ServerLevel level, List<Item> items, List<Route> routes) {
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
            if (!catalog.contains(new CompassTarget(CompassTarget.Kind.STRUCTURE, id)))
                continue; // not in this dimension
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
    private static void boardRoute(ServerPlayer player, List<Route> routes) {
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

    // ------------------------------------------------------------------ helpers

    private static List<GlobalPos> boards(ServerPlayer player) {
        List<GlobalPos> out = new ArrayList<>();
        for (Tag t : player.getPersistentData().getList(BOARDS_TAG, Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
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

    @SuppressWarnings("unchecked")
    private static <T> @Nullable JsonElement encode(
            DynamicOps<JsonElement> ops, DataComponentType<T> type, @Nullable Object value) {
        if (value == null) return null;
        return type.codec().encodeStart(ops, (T) value).result().orElse(null);
    }

    private static String str(JsonObject o, String k, String def) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : def;
    }

    private Missions() {}
}
