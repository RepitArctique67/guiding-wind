package com.repit.guidingwind.mission;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.compat.fieldguide.FieldGuideCompat;
import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.guide.Tiers;
import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.network.OpenCompassPayload;
import com.repit.guidingwind.network.ServerRequests;
import com.repit.guidingwind.quest.Quests;
import com.repit.guidingwind.value.RouteIndex;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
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

    record Mission(String key, Component title, ItemStack icon, Component source, List<MissionRoutes.Route> routes) {}

    private static final int MAX_BOARDS = 8;
    static final ResourceLocation BOUNTY_OBJECTIVES = ResourceLocation.fromNamespaceAndPath("bountiful", "objects");

    // ------------------------------------------------------------------ public entry points

    /** What the grimoire shows (network form). */
    public static List<OpenCompassPayload.MissionEntry> entries(ServerPlayer player) {
        List<Mission> now = collect(player);
        Map<String, List<String>> shown = new HashMap<>();
        for (Mission m : now)
            shown.put(
                    m.key(), m.routes().stream().map(MissionRoutes.Route::view).toList());
        SHOWN.put(player.getUUID(), shown);
        return network(now);
    }

    /** What each route of the open book leads to: the world may change (a creature leaves, a biome is entered) before the click. */
    private static final Map<UUID, Map<String, List<String>>> SHOWN = new ConcurrentHashMap<>();

    public static void forget(UUID player) {
        SHOWN.remove(player);
    }

    /** The route the player saw at this place in the list, as it is now; null: gone. */
    private static @Nullable MissionRoutes.Route seen(ServerPlayer player, Mission mission, int index) {
        List<MissionRoutes.Route> routes = mission.routes();
        List<String> views = SHOWN.getOrDefault(player.getUUID(), Map.of()).get(mission.key());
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
        for (Mission mission : missions) {
            out.add(new OpenCompassPayload.MissionEntry(
                    mission.key(),
                    mission.title(),
                    mission.icon(),
                    mission.source(),
                    mission.routes().stream()
                            .map(r -> new OpenCompassPayload.RouteEntry(r.label(), r.cost(), r.hearts(), r.view()))
                            .toList(),
                    tierOf(mission.key())));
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
        if (!ServerRequests.netherAllowed(player)) return;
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
        for (Mission mission : candidates) {
            if (!mission.key().equals(key)) continue;
            MissionRoutes.Route route = seen(player, mission, index);
            if (route == null) {
                player.displayClientMessage(
                        Component.translatable("message.guidingwind.not_found", mission.title()), true);
                return;
            }
            int cost = route.cost();
            if (route.hearts()) {
                payInHearts(player, route);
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
            route.run().accept(refund);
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
    private static void payInHearts(ServerPlayer player, MissionRoutes.Route route) {
        int hp = route.cost();
        boolean free = player.getAbilities().instabuild || hp <= 0 || !ServerConfig.ECONOMY_ENABLED.get();
        if (!free && player.getHealth() - hp < 1) {
            player.displayClientMessage(
                    Component.translatable("message.guidingwind.no_hearts", MissionRoutes.hearts(hp)), true);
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
        route.run().accept(refund);
    }

    /** Remembers every bounty board the player uses (any mod's: a block whose id names a bounty board). */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(
                player.level().getBlockState(event.getPos()).getBlock());
        String path = id.getPath();
        if (!path.contains("board") || !path.contains("bount")) return;
        GlobalPos here = GlobalPos.of(player.level().dimension(), event.getPos().immutable());
        List<GlobalPos> boards = MissionRoutes.boards(player);
        boards.remove(here);
        boards.add(0, here);
        while (boards.size() > MAX_BOARDS) boards.remove(boards.size() - 1);
        ListTag list = new ListTag();
        for (GlobalPos g : boards) {
            CompoundTag tag = new CompoundTag();
            tag.putString("dim", g.dimension().location().toString());
            tag.putLong("pos", g.pos().asLong());
            list.add(tag);
        }
        player.getPersistentData().put(MissionRoutes.BOARDS_TAG, list);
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
            if (CommonConfig.MISSIONS.get() && ModList.get().isLoaded("bountiful")) Bounties.bountiful(player, out);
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

    /** One row per discovered mob: the nearest living one if loaded nearby, else where it spawns. */
    static void bestiary(ServerPlayer player, List<EntityType<?>> mobs, List<Mission> out) {
        if (mobs.isEmpty()) return;
        ServerLevel level = player.serverLevel();
        Map<EntityType<?>, Entity> nearest = MissionRoutes.nearestAlive(player, new HashSet<>(mobs));
        Component source = Component.translatable("screen.guidingwind.mission.source.fieldguide");
        for (EntityType<?> type : mobs) {
            List<MissionRoutes.Route> routes = new ArrayList<>();
            var alive = nearest.get(type);
            if (alive != null) {
                routes.add(MissionRoutes.aliveRoute(
                        player, alive, GuidingWindApi.Source.BESTIARY, MissionRoutes.ALIVE_COST));
            }
            MissionRoutes.mobRoutes(player, level, type, type.getDescription(), routes, GuidingWindApi.Source.BESTIARY);
            // Tracking a mob is paid in health, by the value of what it drops (same for every route);
            // "it lives right here" stays free.
            int hp = ServerConfig.ECONOMY_ENABLED.get() && ServerConfig.TRACKING_HEALTH.get()
                    ? RouteIndex.trackingCost(type)
                    : 0;
            routes.replaceAll(r ->
                    MissionRoutes.isHereRoute(r) ? r : new MissionRoutes.Route(r.label(), hp, r.run(), true, r.view()));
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

    /** Quests of every quest mod: one row per quest, with a way to each objective that leads somewhere. */
    private static void quests(ServerPlayer player, List<Mission> out) {
        Map<ResourceLocation, List<Quests.Way>> byQuest = new LinkedHashMap<>();
        for (var w : Quests.ways(player))
            byQuest.computeIfAbsent(w.quest(), k -> new ArrayList<>()).add(w);
        byQuest.forEach((id, ways) -> {
            List<MissionRoutes.Route> routes = new ArrayList<>();
            for (var w : ways)
                if (routes.size() < MissionRoutes.MAX_WAYS) routes.addAll(MissionRoutes.questRoutes(player, w));
            // A place in another dimension is still shown, without a way; a creature or an item found nowhere is not.
            if (routes.isEmpty() && ways.stream().noneMatch(w -> w.target().place())) return;
            Component source = Quests.sourceName(id);
            out.add(new Mission(
                    "quest:" + id,
                    ways.get(0).title(),
                    new ItemStack(Items.WRITABLE_BOOK),
                    source == null ? Component.empty() : source,
                    routes.size() > MissionRoutes.MAX_WAYS
                            ? new ArrayList<>(routes.subList(0, MissionRoutes.MAX_WAYS))
                            : routes));
        });
    }

    /** The Missions page shows it (see {@link #collect}). */
    public static boolean lists(ServerPlayer player, String key) {
        return collect(player).stream().anyMatch(m -> m.key().equals(key));
    }

    public static void run(MissionRoutes.Route r) {
        r.run().accept(null);
    }

    private Missions() {}
}
