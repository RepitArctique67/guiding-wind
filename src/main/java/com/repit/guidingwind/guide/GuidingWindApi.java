package com.repit.guidingwind.guide;

import com.google.gson.JsonObject;
import com.repit.guidingwind.compat.aeronautics.AeronauticsCompat;
import com.repit.guidingwind.compat.surveyor.SurveyorCompat;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.item.CompassData;
import com.repit.guidingwind.item.GuidingCompassItem;
import com.repit.guidingwind.quest.JourneyRequest;
import com.repit.guidingwind.quest.Quests;
import com.repit.guidingwind.registry.ModRegistry;
import com.repit.guidingwind.search.BiomeSearchJob;
import com.repit.guidingwind.search.SearchJob;
import com.repit.guidingwind.search.SearchScheduler;
import com.repit.guidingwind.search.StructureSearchJob;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.target.CompassTarget;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.jetbrains.annotations.Nullable;

/** Public entry points: other mods (and our QuestLog compat) only need this class. */
public final class GuidingWindApi {

    /** Where a guide comes from. BESTIARY guides (a mob scanned in Field Guide) are drawn as red footprints. */
    public enum Source {
        COMPASS,
        COMMAND,
        QUEST,
        MISSION,
        BESTIARY,
        DIVINATION
    }

    public static void searchAndGuide(ServerPlayer player, CompassTarget target, Source source) {
        searchAndGuide(player, target, source, null);
    }

    /**
     * Chooses who will show the way on the player's next journey, whatever their own choice: {@code wind}, the id of a
     * creature, a model ({@code gecko:...}, {@code model:...}) or a guide of a resource pack. Only an image, on the player's side.
     */
    public static void guideWith(ServerPlayer player, String who) {
        GuideManager.NEXT.put(player.getUUID(), JourneyRequest.who(who));
    }

    /**
     * Begins a journey written as the quests write it (see the wiki, "Journey format"), e.g.
     * {@code {"target": "#minecraft:village", "guide": {"subject": "minecraft:fox", "size": 1.5}}}.
     * The player's own journey, if any, comes back when it ends.
     *
     * @return null when it begins, else why it cannot
     */
    public static @Nullable String startJourney(ServerPlayer player, JsonObject journey) {
        return Quests.start(player, journey, "asked by another mod");
    }

    /** Gives the player a guide to choose in survival (an entity id, or a pack guide the server locks). False if already had. */
    public static boolean giveGuide(ServerPlayer player, String guide) {
        if (Guides.has(player, guide)) return false;
        Guides.give(player, guide, "", new CompoundTag());
        return true;
    }

    public static boolean takeGuide(ServerPlayer player, String guide) {
        return Guides.take(player, guide);
    }

    public static boolean hasGuide(ServerPlayer player, String guide) {
        return Guides.has(player, guide);
    }

    /** Searches the nearest target around the player, then starts the wind guide toward it. */
    public static void searchAndGuide(
            ServerPlayer player, CompassTarget target, Source source, @Nullable ResourceLocation questId) {
        searchAndGuide(player, target, source, questId, null);
    }

    /** Same, with a callback when nothing is found or the search is interrupted (used to refund the hunting board price). */
    public static void searchAndGuide(
            ServerPlayer player,
            CompassTarget target,
            Source source,
            @Nullable ResourceLocation questId,
            @Nullable Runnable onNotFound) {
        SearchJob job = createJob(player.serverLevel(), player.blockPosition(), target, source == Source.COMMAND);
        if (job == null) {
            GuideManager.NEXT.remove(player.getUUID());
            if (onNotFound != null) onNotFound.run();
            player.displayClientMessage(
                    Component.translatable(
                            "message.guidingwind.unknown", target.id().toString()),
                    true);
            return;
        }
        searchAndGuide(player, job, Optional.of(target), target.displayName(), source, questId, onNotFound);
    }

    /**
     * Runs any search job (e.g. "the nearest of these biomes", built for a mission), then guides
     * toward the result. {@code name} is what the messages call it.
     */
    public static void searchAndGuide(
            ServerPlayer asker,
            SearchJob job,
            Optional<CompassTarget> target,
            Component name,
            Source source,
            @Nullable ResourceLocation questId,
            @Nullable Runnable onNotFound) {
        ServerLevel level = asker.serverLevel();
        var who = GuideManager.NEXT.remove(
                asker.getUUID()); // asked for this journey only, not for another one started meanwhile
        asker.displayClientMessage(Component.translatable("message.guidingwind.searching", name), true);
        SearchScheduler.submit(
                asker.getUUID(),
                job,
                pos -> {
                    ServerPlayer player = current(asker);
                    if (player.hasDisconnected()) return;
                    if (pos == null) {
                        if (onNotFound != null) onNotFound.run();
                        updateCompasses(
                                player, d -> new CompassData(target, CompassData.State.NOT_FOUND, Optional.empty()));
                        player.displayClientMessage(
                                Component.translatable("message.guidingwind.not_found", name), true);
                        return;
                    }
                    GlobalPos gp = GlobalPos.of(level.dimension(), pos);
                    SurveyorCompat.markFound(level, player, pos, name); // M1: on the Antique Atlas map
                    updateCompasses(player, d -> new CompassData(target, CompassData.State.FOUND, Optional.of(gp)));
                    int dist = (int) Math.sqrt(player.distanceToSqr(pos.getX(), player.getY(), pos.getZ()));
                    player.displayClientMessage(Component.translatable("message.guidingwind.found", name, dist), true);
                    if (who != null) GuideManager.NEXT.put(player.getUUID(), who);
                    GuideManager.start(
                            player,
                            gp,
                            source,
                            questId,
                            job instanceof StructureSearchJob sj ? sj.resultKey() : null,
                            target);
                },
                radius -> current(asker)
                        .displayClientMessage(
                                Component.translatable("message.guidingwind.progress", name, radius), true),
                () -> { // interrupted: the compass no longer looks for anything
                    if (onNotFound != null) onNotFound.run();
                    updateCompasses(
                            current(asker),
                            d -> d.state() == CompassData.State.SEARCHING
                                    ? new CompassData(d.target(), CompassData.State.IDLE, Optional.empty())
                                    : d);
                });
        updateCompasses(
                asker,
                d -> new CompassData(
                        target,
                        CompassData.State.SEARCHING,
                        Optional.empty())); // after the search it replaces has let go of it
    }

    /** What to give back to players who are dead for now: anything given before they come back is lost with the body. */
    private static final Map<UUID, List<Consumer<ServerPlayer>>> OWED = new ConcurrentHashMap<>();

    /** Gives a price back to the player, at once or when they respawn. */
    public static void giveBack(ServerPlayer player, Consumer<ServerPlayer> what) {
        ServerPlayer now = current(player);
        if (now.isDeadOrDying())
            OWED.computeIfAbsent(now.getUUID(), k -> new ArrayList<>()).add(what);
        else what.accept(now);
    }

    public static void onRespawn(ServerPlayer player) {
        var owed = OWED.remove(player.getUUID());
        if (owed != null) owed.forEach(w -> w.accept(player));
    }

    static void forgetOwed() {
        OWED.clear();
    }

    /** The player as they are now: after a death the game makes a new one, and what is given to the old one is lost. */
    public static ServerPlayer current(ServerPlayer player) {
        ServerPlayer now = player.server.getPlayerList().getPlayer(player.getUUID());
        return now == null ? player : now;
    }

    /** Guides straight to a known position (no search). A search still running is given up: it would take this journey's place. */
    public static void guideTo(ServerPlayer player, GlobalPos pos, Source source, @Nullable ResourceLocation questId) {
        SearchScheduler.cancel(player.getUUID());
        GuideManager.start(player, pos, source, questId);
    }

    public static void stop(ServerPlayer player) {
        SearchScheduler.cancel(player.getUUID());
        GuideManager.stop(player);
    }

    public static @Nullable SearchJob createJob(ServerLevel level, BlockPos origin, CompassTarget target) {
        return createJob(level, origin, target, false);
    }

    /** {@code all}: a group is searched whole (commands), else without what the server's blacklist hides. */
    private static @Nullable SearchJob createJob(
            ServerLevel level, BlockPos origin, CompassTarget target, boolean all) {
        var access = level.registryAccess();
        var catalog = TargetCatalog.get(level);
        if (target.kind().isBiome()) {
            var registry = access.registryOrThrow(Registries.BIOME);
            Predicate<Holder<Biome>> matcher;
            if (target.kind().isTag()) {
                TagKey<Biome> tag = TagKey.create(Registries.BIOME, target.id());
                var members = registry.getTag(tag).orElse(null);
                if (members == null) return null;
                Set<Holder<Biome>> wanted = new HashSet<>();
                members.forEach(h -> {
                    if (all || catalog.contains(CompassTarget.Kind.BIOME, h)) wanted.add(h);
                });
                if (wanted.isEmpty()) return null;
                matcher = wanted::contains;
            } else {
                ResourceKey<Biome> key = ResourceKey.create(Registries.BIOME, target.id());
                if (!registry.containsKey(key)) return null;
                matcher = h -> h.is(key);
            }
            return new BiomeSearchJob(
                    level, origin, matcher, ServerConfig.BIOME_SAMPLE_STEP.get(), ServerConfig.BIOME_MAX_RADIUS.get());
        }
        var registry = access.registryOrThrow(Registries.STRUCTURE);
        List<Holder<Structure>> holders = new ArrayList<>();
        if (target.kind().isTag()) {
            registry.getTag(TagKey.create(Registries.STRUCTURE, target.id()))
                    .ifPresent(set -> set.forEach(h -> {
                        if (all || catalog.contains(CompassTarget.Kind.STRUCTURE, h)) holders.add(h);
                    }));
        } else {
            registry.getHolder(ResourceKey.create(Registries.STRUCTURE, target.id()))
                    .ifPresent(holders::add);
        }
        if (holders.isEmpty()) return null;
        return new StructureSearchJob(level, origin, holders, ServerConfig.STRUCTURE_MAX_RADIUS.get());
    }

    public static void updateCompasses(ServerPlayer player, UnaryOperator<CompassData> fn) {
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.getItem() instanceof GuidingCompassItem) {
                stack.set(
                        ModRegistry.COMPASS_DATA.get(),
                        fn.apply(stack.getOrDefault(ModRegistry.COMPASS_DATA.get(), CompassData.EMPTY)));
            }
        }
        ItemStack table = AeronauticsCompat.tableCompass(player); // the compass in a Navigation Table
        if (table != null)
            table.set(
                    ModRegistry.COMPASS_DATA.get(),
                    fn.apply(table.getOrDefault(ModRegistry.COMPASS_DATA.get(), CompassData.EMPTY)));
    }

    private GuidingWindApi() {}
}
