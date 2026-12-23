package com.repit.guidingwind.compat.questlog;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.guide.Tiers;
import com.repit.guidingwind.quest.Journey;
import com.repit.guidingwind.quest.JourneyEvent;
import com.repit.guidingwind.quest.QuestSource;
import com.repit.guidingwind.quest.QuestTarget;
import com.repit.guidingwind.quest.Quests;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.infernalstudios.questlog.Questlog;
import org.infernalstudios.questlog.core.DefinitionUtil;
import org.infernalstudios.questlog.core.QuestManager;
import org.infernalstudios.questlog.core.ServerPlayerManager;
import org.infernalstudios.questlog.core.quests.EditorMetadata;
import org.infernalstudios.questlog.core.quests.Quest;
import org.infernalstudios.questlog.core.quests.QuestObjectiveRegistry;
import org.infernalstudios.questlog.core.quests.QuestRewardRegistry;
import org.infernalstudios.questlog.core.quests.objectives.Objective;
import org.infernalstudios.questlog.core.quests.objectives.logic.NotObjective;
import org.infernalstudios.questlog.core.quests.rewards.Reward;
import org.infernalstudios.questlog.event.events.QuestEvent;
import org.jetbrains.annotations.Nullable;

/**
 * QuestLog integration, only loaded when QuestLog is installed. A quest, or one of its objectives, may carry a
 * {@code "guidingwind": {...}} block (see {@link Journey}). Besides:
 * <ul>
 *   <li>rewards {@code guidingwind:guide} (a journey), {@code guidingwind:give_guide}, {@code guidingwind:unlock_tier};</li>
 *   <li>objectives {@code guidingwind:journey} (follow the wind to the end) and {@code guidingwind:capture}.</li>
 * </ul>
 */
public final class QuestlogCompat implements QuestSource {
    private static final String BLOCK = "guidingwind";

    public static void init() {
        QuestRewardRegistry.register(
                GuidingWind.id("guide"),
                GuideReward::new,
                new EditorMetadata("target", "Where to: structure, biome, creature... (#tag allowed)", null));
        QuestRewardRegistry.register(
                GuidingWind.id("give_guide"),
                GiveGuideReward::new,
                new EditorMetadata(
                        "guide",
                        "Guide: a creature's id, or a pack guide",
                        null,
                        EditorMetadata.SuggestionType.ENTITY_TYPE));
        QuestRewardRegistry.register(
                GuidingWind.id("unlock_tier"),
                UnlockTierReward::new,
                new EditorMetadata(
                        "unlock", "Book chapter:tier (structures|biomes|groups|bestiary):(2|3), e.g. biomes:2", null));
        QuestObjectiveRegistry.register(
                GuidingWind.id("journey"),
                JourneyObjective::new,
                new EditorMetadata(
                        "target", "Where to: structure, biome, creature... (#tag allowed)", "required_amount"));
        QuestObjectiveRegistry.register(
                GuidingWind.id("capture"),
                CaptureObjective::new,
                new EditorMetadata(
                        "entity",
                        "Creature to capture (empty: any, #tag allowed)",
                        "required_amount",
                        EditorMetadata.SuggestionType.ENTITY_TYPE));
        Questlog.EVENTS.addListener(QuestEvent.Completed.class, e -> {
            if (e.isServer && e.player instanceof ServerPlayer sp) GuideManager.stopQuest(sp, e.quest.getId());
        });
        Quests.add("questlog", new QuestlogCompat());
        GuidingWind.LOGGER.info("QuestLog integration enabled");
    }

    @Override
    public Component name() {
        return Component.translatable("screen.guidingwind.mission.source.questlog");
    }

    @Override
    public List<Active> active(ServerPlayer player) {
        List<Active> out = new ArrayList<>();
        for (Quest quest : open(player)) {
            JsonObject json = DefinitionUtil.getCachedQuest(quest.getId());
            if (json == null) continue;
            List<Step> steps = new ArrayList<>();
            walk(quest.objectives, json, "", (o, s) -> steps.add(s));
            Component title;
            try {
                title = quest.getDisplay().getTitle();
            } catch (RuntimeException e) {
                // a quest without a readable title: its id
                title = Component.literal(quest.getId().getPath());
            }
            JsonObject own = block(json);
            if (!steps.isEmpty() || own != null) out.add(new Active(quest.getId(), title, true, own, steps));
        }
        return out;
    }

    private static List<Quest> open(ServerPlayer player) {
        ServerPlayerManager spm = ServerPlayerManager.INSTANCE;
        QuestManager qm = spm == null ? null : spm.getManagerIfPresent(player);
        return qm == null
                ? List.of()
                : qm.getAllQuests().stream()
                        .filter(q -> q.isTriggered() && !q.isCompleted() && !q.isFailed())
                        .toList();
    }

    /** Unfinished objectives with their own data, groups opened: "1", "2", "2.1"... Never what must NOT be done. */
    private static void walk(
            List<Objective> objectives, JsonObject json, String prefix, BiConsumer<Objective, Step> each) {
        List<JsonObject> written = new ArrayList<>();
        if (json.get("objectives") instanceof JsonArray array)
            for (JsonElement e : array) if (e instanceof JsonObject o) written.add(o);
        for (int i = 0; i < objectives.size() && i < written.size(); i++) {
            Objective o = objectives.get(i);
            if (o.isCompleted() || o instanceof NotObjective) continue;
            String key = prefix + (i + 1);
            JsonObject data = written.get(i);
            if (!o.getChildren().isEmpty()) walk(o.getChildren(), data, key + ".", each);
            else each.accept(o, new Step(key, data, settings(o, data)));
        }
    }

    private static @Nullable JsonObject settings(Objective o, JsonObject data) {
        JsonObject own = block(data);
        return o instanceof JourneyObjective ? Journey.merge(filled(data), own) : own;
    }

    /** The words of a journey written straight on a reward or an objective; what the editor left empty does not count. */
    private static JsonObject filled(JsonObject from) {
        JsonObject out = Journey.only(from);
        out.entrySet()
                .removeIf(e -> e.getValue().isJsonPrimitive()
                        && e.getValue().getAsString().isBlank());
        return out;
    }

    private static @Nullable JsonObject block(JsonObject o) {
        return o.get(BLOCK) instanceof JsonObject b ? b : null;
    }

    // ------------------------------------------------------------------ objectives

    @Override
    public void arrived(ServerPlayer player, JourneyEvent.Arrived journey) {
        for (Quest quest : open(player)) {
            JsonObject json = DefinitionUtil.getCachedQuest(quest.getId());
            if (json != null)
                walk(quest.objectives, json, "", (o, s) -> {
                    if (o instanceof JourneyObjective
                            && journey.fulfils(
                                    quest.getId(),
                                    s.key(),
                                    QuestTarget.written(filled(s.data()), player.registryAccess())))
                        o.setUnits(o.getUnits() + 1);
                });
        }
    }

    @Override
    public void captured(ServerPlayer player, String creature) {
        for (Quest q : open(player)) {
            JsonObject json = DefinitionUtil.getCachedQuest(q.getId());
            if (json != null)
                walk(q.objectives, json, "", (o, s) -> {
                    if (o instanceof CaptureObjective c && Quests.creature(c.creature, creature))
                        o.setUnits(o.getUnits() + 1);
                });
        }
    }

    /** Follow the wind to the end: {"type": "guidingwind:journey", "target": "#minecraft:village", "guide": {...}}. */
    public static final class JourneyObjective extends Objective {
        public JourneyObjective(JsonObject json) {
            super(json);
        }
    }

    /** Capture a creature with the Wind Lasso: {"type": "guidingwind:capture", "entity": "minecraft:fox", "required_amount": 1}. */
    public static final class CaptureObjective extends Objective {
        private final String creature;

        public CaptureObjective(JsonObject json) {
            super(json);
            creature = json.has("entity") && json.get("entity").isJsonPrimitive()
                    ? json.get("entity").getAsString()
                    : "";
        }
    }

    // ------------------------------------------------------------------ rewards

    /** Opens a chapter of the book up to a tier: {"type": "guidingwind:unlock_tier", "unlock": "biomes:2"}. Works in every tier mode. */
    public static final class UnlockTierReward extends Reward {
        private final Tiers.Chapter chapter;
        private final int tier;

        public UnlockTierReward(JsonObject json) {
            super(json);
            String raw = json.has("unlock")
                    ? json.get("unlock").getAsString()
                    : json.get("chapter").getAsString() + ":" + json.get("tier").getAsInt();
            int c = raw.indexOf(':');
            this.chapter = Tiers.Chapter.byKey(c > 0 ? raw.substring(0, c).trim() : raw.trim());
            if (chapter == null)
                throw new IllegalArgumentException(
                        "Unknown Guiding Wind chapter in '" + raw + "' (structures, biomes, groups, bestiary)");
            this.tier = c > 0 ? Integer.parseInt(raw.substring(c + 1).trim()) : Tiers.MAX;
        }

        @Override
        public void applyReward(ServerPlayer player) {
            Tiers.unlock(player, chapter, tier);
            super.applyReward(player);
        }
    }

    /** A guide of the player's own, on their board: {"type": "guidingwind:give_guide", "guide": "minecraft:fox"}. */
    public static final class GiveGuideReward extends Reward {
        private final String guide;

        public GiveGuideReward(JsonObject json) {
            super(json);
            guide = json.get("guide").getAsString();
        }

        @Override
        public void applyReward(ServerPlayer player) {
            GuidingWindApi.giveGuide(player, guide);
            super.applyReward(player);
        }
    }

    /** A journey begins when it is claimed: {"type": "guidingwind:guide", "target": "minecraft:village_plains", "guide": "minecraft:fox"}. */
    public static final class GuideReward extends Reward {
        private final JsonObject journey;

        public GuideReward(JsonObject json) {
            super(json);
            JsonObject own = block(json);
            journey = Journey.merge(filled(json), own);
        }

        @Override
        public void applyReward(ServerPlayer player) {
            Quests.reward(
                    player,
                    journey,
                    getParent() == null ? "a reward" : getParent().getId().toString());
            super.applyReward(player);
        }
    }
}
