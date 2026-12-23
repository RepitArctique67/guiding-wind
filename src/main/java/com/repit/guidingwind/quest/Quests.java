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

    public static List<Way> ways(ServerPlayer player, QuestSource.Active q) {
        List<Way> out = new ArrayList<>();
        JsonObject whole = Journey.merge(JourneyFiles.of(q.id(), ""), used(q.settings()));
        boolean led = false;
        for (var s : q.steps()) {
            JsonObject own = Journey.merge(
                    JourneyFiles.about(q.id()) && !s.key().isEmpty() ? JourneyFiles.of(q.id(), s.key()) : null,
                    used(s.settings()));
            if (!own.has("target")
                    && whole.has("target")) { // said for the whole quest: one journey, whatever the objective
                if (!led) add(out, q, "", QuestTarget.written(whole, player.registryAccess()), whole);
                led = true;
                continue;
            }
            JsonObject under = whole;
            if (own.has("target")) {
                under = whole.deepCopy();
                for (String k : List.of("target", "target_type", "dimension")) under.remove(k);
            }
            JsonObject j = Journey.merge(under, own);
            add(
                    out,
                    q,
                    s.key(),
                    own.has("target") ? QuestTarget.written(j, player.registryAccess()) : QuestTarget.read(s.data()),
                    j);
        }
        if (q.steps().isEmpty() && whole.has("target"))
            add(out, q, "", QuestTarget.written(whole, player.registryAccess()), whole);
        return out;
    }

    private static void add(List<Way> out, QuestSource.Active q, String step, @Nullable QuestTarget t, JsonObject j) {
        if (t == null) {
            if (j.has("target")) Journey.once(q.id().toString(), "the target " + j.get("target") + " is not valid");
            return;
        }
        Journey journey = Journey.parse(j, q.id().toString());
        if (journey.mode() != Journey.Mode.OFF) out.add(new Way(q.id(), q.title(), step, t, journey, q.followed()));
    }

    /** Settings with the file they are built on ("use"), if they name one. */
    public static @Nullable JsonObject used(@Nullable JsonObject j) {
        if (j == null || !j.has("use")) return j;
        String name = QuestTarget.text(j, "use");
        ResourceLocation id = ResourceLocation.tryParse(name);
        JsonObject base = id == null || !name.contains(":") ? JourneyFiles.named(name) : JourneyFiles.get(id);
        if (base == null) Journey.once(name, "no such journey file");
        JsonObject out = Journey.merge(base, j);
        out.remove("use");
        return out;
    }

    /** How this journey begins for this player: what the quest asks, within what the server and the player accept. */
    static Journey.Mode mode(Way w, Choice c, boolean server) {
        Journey.Mode m = w.journey().mode();
        if (m == null) m = w.followed() && w.target().place() ? Journey.Mode.AUTO : Journey.Mode.MANUAL;
        if (m == Journey.Mode.AUTO && !server) m = Journey.Mode.MANUAL;
        return m.ordinal() < c.most().ordinal() ? c.most() : m;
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
        Choice c = CHOICES.getOrDefault(player.getUUID(), Choice.ALL);
        // (kept while offline: coming back does not begin it again)
        Set<String> done = DONE.computeIfAbsent(player.getUUID(), k -> new HashSet<>());
        done.retainAll(ways.stream().map(Way::key).toList()); // finished, unpinned: a quest taken again leads again
        Set<ResourceLocation> seen = new HashSet<>();
        for (Way w : ways) {
            if (!seen.add(w.quest())) continue; // the first objective left of each quest
            if (done.contains(w.key())) continue;
            Journey.Mode m = mode(w, c, ServerConfig.AUTO_GUIDE_QUESTS.get());
            if (m != Journey.Mode.AUTO && m != Journey.Mode.ASK) continue;
            if (MissionRoutes.questRoutes(player, w).stream().noneMatch(MissionRoutes::leads))
                continue; // nothing to find from here for now
            if (m == Journey.Mode.ASK) {
                done.add(w.key());
                offer(player, w);
            } else if (now == null || now.quest() == null && w.journey().takeover() && c.takeover()) {
                done.add(w.key());
                begin(player, w);
                return;
            }
        }
    }

    /** Begins the journey of a quest; false: nothing leads there from here. */
    static boolean begin(ServerPlayer player, Way w) {
        for (var r : MissionRoutes.questRoutes(player, w)) {
            if (!MissionRoutes.leads(r)) continue;
            Missions.run(r);
            return true;
        }
        return false;
    }

    private static void offer(ServerPlayer player, Way w) {
        offer(
                player,
                Component.translatable(
                        "message.guidingwind.quest.offer", w.title(), w.target().describe()),
                "/guidingwind follow " + w.quest());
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
        JsonObject j = used(settings);
        Choice c = CHOICES.getOrDefault(player.getUUID(), Choice.ALL);
        Journey.Mode m = Journey.parse(j, where).mode();
        QuestTarget t = QuestTarget.written(j, player.registryAccess());
        boolean ask = m == Journey.Mode.ASK
                || c.most() != Journey.Mode.AUTO
                || !ServerConfig.AUTO_GUIDE_QUESTS.get()
                || !c.takeover() && GuideManager.isGuiding(player);
        if (t == null || !ask) {
            String why = start(player, j, where);
            if (t == null) Journey.once(where, why);
            return;
        }
        OFFERED.put(player.getUUID(), j);
        offer(
                player,
                Component.translatable("message.guidingwind.quest.offer_reward", t.describe()),
                "/guidingwind follow");
    }

    /**
     * Begins a journey at once: a command, another mod, an accepted offer. The journey going on comes back afterwards.
     *
     * @return why it cannot begin, or null when it does
     */
    public static @Nullable String start(ServerPlayer player, JsonObject settings, String where) {
        JsonObject j = used(settings);
        QuestTarget t = QuestTarget.written(j, player.registryAccess());
        if (t == null) return "no valid target";
        Journey journey = Journey.parse(j, where);
        for (var r : MissionRoutes.routes(player, t, JourneyRequest.of(journey, null, "", true))) {
            if (!MissionRoutes.leads(r)) continue;
            Missions.run(r);
            return null;
        }
        player.displayClientMessage(Component.translatable("message.guidingwind.not_found", t.describe()), true);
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
