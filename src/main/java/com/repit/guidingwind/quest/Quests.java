package com.repit.guidingwind.quest;

import com.google.gson.JsonObject;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.mission.MissionRoutes;
import com.repit.guidingwind.mission.Missions;
import com.repit.guidingwind.search.SearchScheduler;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import org.jetbrains.annotations.Nullable;

/**
 * The journeys of quests, the same for every quest mod: which one begins by itself, which one is offered, how it looks,
 * when it ends. A quest mod only says which quests are being worked on ({@link QuestSource}).
 */
public final class Quests {

    /** One objective that leads somewhere, with everything said about its journey. */
    public record Way(
            ResourceLocation quest,
            Component title,
            String step,
            QuestTarget target,
            Journey journey,
            boolean followed) {
        String key() {
            return quest + "|" + step + "|" + target;
        }
    }

    /** What a player accepts: the journeys of quests by themselves, only when asked, or never; and whether they may replace a journey. */
    public record Choice(Journey.Mode most, boolean takeover) {
        static final Choice ALL = new Choice(Journey.Mode.AUTO, true);
    }

    private static final int EVERY = 40;
    private static final Map<String, QuestSource> SOURCES = new LinkedHashMap<>();
    private static final Map<UUID, Choice> CHOICES = new ConcurrentHashMap<>();
    /** Offered by a reward: begun when the player accepts. */
    private static final Map<UUID, JsonObject> OFFERED = new ConcurrentHashMap<>();
    /** Begun or offered already: once per objective, never again and again. */
    private static final Map<UUID, Set<String>> DONE = new ConcurrentHashMap<>();

    private static int ticks;

    public static void add(String mod, QuestSource source) {
        SOURCES.put(mod, source);
    }

    /** A quest mod may change: without it rather than without the game. */
    private static void each(Consumer<QuestSource> work) {
        for (var e : List.copyOf(SOURCES.entrySet()))
            try {
                work.accept(e.getValue());
            } catch (RuntimeException | LinkageError x) {
                SOURCES.remove(e.getKey());
                GuidingWind.LOGGER.warn("{} integration disabled (another version?)", e.getKey(), x);
            }
    }

    public static void choose(UUID player, Choice c) {
        CHOICES.put(player, c);
    }

    public static void forget(UUID player) {
        CHOICES.remove(player); // what was begun stays known: coming back does not begin it again
    }

    /** Server stopping: another world has its own quests. */
    public static void clear() {
        CHOICES.clear();
        OFFERED.clear();
        DONE.clear();
    }

    // ------------------------------------------------------------------ what leads where

    /** Every journey the player's quests offer now, by quest; those that are off are left out. */
    public static List<Way> ways(ServerPlayer player) {
        List<Way> out = new ArrayList<>();
        each(s -> {
            for (var q : s.active(player)) out.addAll(ways(player, q));
        });
        return out;
    }

    public static List<Way> ways(ServerPlayer player, QuestSource.Active quest) {
        List<Way> out = new ArrayList<>();
        JsonObject whole = Journey.merge(JourneyFiles.of(quest.id(), ""), used(quest.settings()));
        boolean led = false;
        for (var step : quest.steps()) {
            JsonObject own = Journey.merge(
                    JourneyFiles.about(quest.id()) && !step.key().isEmpty()
                            ? JourneyFiles.of(quest.id(), step.key())
                            : null,
                    used(step.settings()));
            // said for the whole quest: one journey, whatever the objective
            if (!own.has("target") && whole.has("target")) {
                if (!led) add(out, quest, "", QuestTarget.written(whole, player.registryAccess()), whole);
                led = true;
                continue;
            }
            JsonObject under = whole;
            if (own.has("target")) {
                under = whole.deepCopy();
                for (String k : List.of("target", "target_type", "dimension")) under.remove(k);
            }
            JsonObject json = Journey.merge(under, own);
            add(
                    out,
                    quest,
                    step.key(),
                    own.has("target")
                            ? QuestTarget.written(json, player.registryAccess())
                            : QuestTarget.read(step.data()),
                    json);
        }
        if (quest.steps().isEmpty() && whole.has("target"))
            add(out, quest, "", QuestTarget.written(whole, player.registryAccess()), whole);
        return out;
    }

    private static void add(
            List<Way> out, QuestSource.Active q, String step, @Nullable QuestTarget target, JsonObject json) {
        if (target == null) {
            if (json.has("target"))
                Journey.once(q.id().toString(), "the target " + json.get("target") + " is not valid");
            return;
        }
        Journey journey = Journey.parse(json, q.id().toString());
        if (journey.mode() != Journey.Mode.OFF)
            out.add(new Way(q.id(), q.title(), step, target, journey, q.followed()));
    }

    /** Settings with the file they are built on ("use"), if they name one. */
    public static @Nullable JsonObject used(@Nullable JsonObject json) {
        if (json == null || !json.has("use")) return json;
        String name = QuestTarget.text(json, "use");
        ResourceLocation id = ResourceLocation.tryParse(name);
        JsonObject base = id == null || !name.contains(":") ? JourneyFiles.named(name) : JourneyFiles.get(id);
        if (base == null) Journey.once(name, "no such journey file");
        JsonObject out = Journey.merge(base, json);
        out.remove("use");
        return out;
    }

    /** How this journey begins for this player: what the quest asks, within what the server and the player accept. */
    static Journey.Mode mode(Way way, Choice choice, boolean server) {
        Journey.Mode m = way.journey().mode();
        if (m == null) m = way.followed() && way.target().place() ? Journey.Mode.AUTO : Journey.Mode.MANUAL;
        if (m == Journey.Mode.AUTO && !server) m = Journey.Mode.MANUAL;
        return m.ordinal() < choice.most().ordinal() ? choice.most() : m;
    }

    // ------------------------------------------------------------------ beginning and ending

    /** Every 2 s: ends the journey of a finished objective, then begins or offers what waits. */
    public static void tick(MinecraftServer server) {
        if (++ticks % EVERY != 0 || SOURCES.isEmpty()) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!CHOICES.containsKey(player.getUUID())) continue; // just arrived: what they accept is not known yet
            try {
                turn(player);
            } catch (RuntimeException e) {
                Journey.once(player.getUUID().toString(), "could not be led to a quest: " + e);
            }
        }
    }

    public static void turn(ServerPlayer player) {
        var ways = ways(player);
        var now = GuideManager.get(player);
        if (now != null
                && now.quest() != null
                && ways.stream()
                        .noneMatch(
                                w -> w.quest().equals(now.quest()) && w.step().equals(now.step()))) {
            GuideManager.release(player); // done, or no longer asked
            return;
        }
        if (SearchScheduler.isSearching(player.getUUID()) || player.isDeadOrDying()) return;
        Choice choice = CHOICES.getOrDefault(player.getUUID(), Choice.ALL);
        // (kept while offline: coming back does not begin it again)
        Set<String> done = DONE.computeIfAbsent(player.getUUID(), k -> new HashSet<>());
        done.retainAll(ways.stream().map(Way::key).toList()); // finished, unpinned: a quest taken again leads again
        Set<ResourceLocation> seen = new HashSet<>();
        for (Way way : ways) {
            if (!seen.add(way.quest())) continue; // the first objective left of each quest
            if (done.contains(way.key())) continue;
            Journey.Mode mode = mode(way, choice, ServerConfig.AUTO_GUIDE_QUESTS.get());
            if (mode != Journey.Mode.AUTO && mode != Journey.Mode.ASK) continue;
            // nothing to find from here for now
            if (MissionRoutes.questRoutes(player, way).stream().noneMatch(MissionRoutes::leads)) continue;
            if (mode == Journey.Mode.ASK) {
                done.add(way.key());
                offer(player, way);
            } else if (now == null || now.quest() == null && way.journey().takeover() && choice.takeover()) {
                done.add(way.key());
                begin(player, way);
                return;
            }
        }
    }

    /** Begins the journey of a quest; false: nothing leads there from here. */
    static boolean begin(ServerPlayer player, Way way) {
        for (var route : MissionRoutes.questRoutes(player, way)) {
            if (!MissionRoutes.leads(route)) continue;
            Missions.run(route);
            return true;
        }
        return false;
    }

    private static void offer(ServerPlayer player, Way way) {
        offer(
                player,
                Component.translatable(
                        "message.guidingwind.quest.offer",
                        way.title(),
                        way.target().describe()),
                "/guidingwind follow " + way.quest());
    }

    private static void offer(ServerPlayer player, MutableComponent what, String command) {
        player.sendSystemMessage(what.append(" ")
                .append(Component.translatable("message.guidingwind.quest.follow")
                        .withStyle(s -> s.withColor(ChatFormatting.GREEN)
                                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
                                .withHoverEvent(new HoverEvent(
                                        HoverEvent.Action.SHOW_TEXT,
                                        Component.translatable("message.guidingwind.quest.follow.hint"))))));
    }

    /** The player accepts the journey of one of their quests. */
    public static boolean follow(ServerPlayer player, ResourceLocation quest) {
        if (!CommonConfig.MISSIONS.get()) return false;
        for (Way w : ways(player)) if (w.quest().equals(quest) && begin(player, w)) return true;
        return false;
    }

    /** The player accepts what a reward offered. */
    public static boolean follow(ServerPlayer player) {
        JsonObject j = OFFERED.remove(player.getUUID());
        return j != null && start(player, j, "a reward") == null;
    }

    /** A reward: begins its journey, or offers it to a player who does not want to be led without asking. */
    public static void reward(ServerPlayer player, JsonObject settings, String where) {
        JsonObject json = used(settings);
        Choice choice = CHOICES.getOrDefault(player.getUUID(), Choice.ALL);
        Journey.Mode m = Journey.parse(json, where).mode();
        QuestTarget target = QuestTarget.written(json, player.registryAccess());
        boolean ask = m == Journey.Mode.ASK
                || choice.most() != Journey.Mode.AUTO
                || !ServerConfig.AUTO_GUIDE_QUESTS.get()
                || !choice.takeover() && GuideManager.isGuiding(player);
        if (target == null || !ask) {
            String why = start(player, json, where);
            if (target == null) Journey.once(where, why);
            return;
        }
        OFFERED.put(player.getUUID(), json);
        offer(
                player,
                Component.translatable("message.guidingwind.quest.offer_reward", target.describe()),
                "/guidingwind follow");
    }

    /**
     * Begins a journey at once: a command, another mod, an accepted offer. The journey going on comes back afterwards.
     *
     * @return why it cannot begin, or null when it does
     */
    public static @Nullable String start(ServerPlayer player, JsonObject settings, String where) {
        JsonObject json = used(settings);
        QuestTarget target = QuestTarget.written(json, player.registryAccess());
        if (target == null) return "no valid target";
        Journey journey = Journey.parse(json, where);
        for (var route : MissionRoutes.routes(player, target, JourneyRequest.of(journey, null, "", true))) {
            if (!MissionRoutes.leads(route)) continue;
            Missions.run(route);
            return null;
        }
        player.displayClientMessage(Component.translatable("message.guidingwind.not_found", target.describe()), true);
        return "nothing leads there from this place";
    }

    // ------------------------------------------------------------------ what quests can ask for

    public static void onArrived(JourneyEvent.Arrived e) {
        each(s -> s.arrived(e.getPlayer(), e));
    }

    public static void onCaptured(JourneyEvent.Captured e) {
        each(s -> s.captured(e.getPlayer(), e.getCreature()));
    }

    /** Is this creature the one asked for: "" any, an id, or "#tag". */
    public static boolean creature(String wanted, String id) {
        if (wanted.isBlank()) return true;
        ResourceLocation rl = ResourceLocation.tryParse(id),
                w = ResourceLocation.tryParse(wanted.trim().replaceFirst("^#", ""));
        if (rl == null || w == null) return false;
        if (!wanted.trim().startsWith("#")) return rl.equals(w);
        var type = BuiltInRegistries.ENTITY_TYPE.getOptional(rl);
        return type.isPresent() && type.get().is(TagKey.create(Registries.ENTITY_TYPE, w));
    }

    public static @Nullable Component sourceName(ResourceLocation quest) {
        var s = SOURCES.get(quest.getNamespace());
        return s == null ? null : s.name();
    }

    private Quests() {}
}
