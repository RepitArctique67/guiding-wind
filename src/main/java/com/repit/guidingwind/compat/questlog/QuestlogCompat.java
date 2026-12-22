package com.repit.guidingwind.compat.questlog;

import com.google.gson.JsonObject;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.search.SearchScheduler;
import com.repit.guidingwind.target.CompassTarget;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import org.infernalstudios.questlog.Questlog;
import org.infernalstudios.questlog.core.QuestManager;
import org.infernalstudios.questlog.core.ServerPlayerManager;
import org.infernalstudios.questlog.core.quests.EditorMetadata;
import org.infernalstudios.questlog.core.quests.Quest;
import org.infernalstudios.questlog.core.quests.QuestRewardRegistry;
import org.infernalstudios.questlog.core.quests.objectives.Objective;
import org.infernalstudios.questlog.core.quests.objectives.misc.VisitBiomeObjective;
import org.infernalstudios.questlog.core.quests.objectives.misc.VisitStructureObjective;
import org.infernalstudios.questlog.core.quests.rewards.Reward;
import org.infernalstudios.questlog.event.events.QuestEvent;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.*;

/**
 * QuestLog integration. Only loaded when QuestLog is installed.
 * <ol>
 *   <li>Reward type {@code guidingwind:guide}: {"type": "guidingwind:guide", "target": "minecraft:village_plains", "target_type": "structure"}.
 *       Optional {@code "guide"}: who shows the way, e.g. "minecraft:fox" (else the player's own choice).</li>
 *   <li>A guide started for a quest stops when that quest completes.</li>
 *   <li>Auto-guide toward unfinished questlog:visit_structure / visit_biome objectives of active quests.</li>
 * </ol>
 */
public final class QuestlogCompat {

    private static final Set<String> ATTEMPTED = new HashSet<>();
    private static Field structureKey, structureTag, biome, biomeTag;
    private static int ticks;

    public static void init() {
        QuestRewardRegistry.register(GuidingWind.id("guide"), GuideReward::new,
                new EditorMetadata("target", "Structure/biome id (#tag allowed):", null));
        QuestRewardRegistry.register(GuidingWind.id("unlock_tier"), UnlockTierReward::new,
                new EditorMetadata("unlock", "Grimoire chapter:tier (structures|biomes|groups|bestiary):(2|3), e.g. biomes:2", null));
        Questlog.EVENTS.addListener(QuestEvent.Completed.class, e -> {
            if (e.isServer && e.player instanceof ServerPlayer sp) GuideManager.stopQuest(sp, e.quest.getId());
        });
        try {
            structureKey = field(VisitStructureObjective.class, "structureKey");
            structureTag = field(VisitStructureObjective.class, "structureTag");
            biome = field(VisitBiomeObjective.class, "biome");
            biomeTag = field(VisitBiomeObjective.class, "biomeTag");
        } catch (ReflectiveOperationException e) {
            GuidingWind.LOGGER.warn("QuestLog changed its objectives; auto-guide disabled", e);
        }
        GuidingWind.LOGGER.info("QuestLog integration enabled");
    }

    /** Server stopping: another world has its own quests. */
    public static void clear() {
        ATTEMPTED.clear();
    }

    /** Every 5 s: a player with no guide and no search gets guided to his first visitable objective. */
    public static void tick(MinecraftServer server) {
        if (++ticks % 100 != 0 || biome == null || !ServerConfig.AUTO_GUIDE_QUESTS.get()) return;
        ServerPlayerManager spm = ServerPlayerManager.INSTANCE;
        if (spm == null) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (GuideManager.isGuiding(player) || SearchScheduler.isSearching(player.getUUID())) continue;
            QuestManager qm = spm.getManagerIfPresent(player);
            if (qm == null) continue;
            for (Quest quest : qm.getAllQuests()) {
                if (!quest.isTriggered() || quest.isCompleted() || quest.isFailed()) continue;
                CompassTarget target = findTarget(quest.objectives);
                if (target == null) continue;
                String key = player.getUUID() + "|" + quest.getId() + "|" + target;
                if (!ATTEMPTED.add(key)) continue; // one try per quest objective, no endless re-search
                GuidingWindApi.searchAndGuide(player, target, GuidingWindApi.Source.QUEST, quest.getId());
                break;
            }
        }
    }

    /** An active quest with an unfinished place objective (for the grimoire's Missions tab). */
    public record ActiveQuest(ResourceLocation id, net.minecraft.network.chat.Component title, CompassTarget target) {}

    public static List<ActiveQuest> activeTargets(ServerPlayer player) {
        List<ActiveQuest> out = new java.util.ArrayList<>();
        ServerPlayerManager spm = ServerPlayerManager.INSTANCE;
        if (biome == null || spm == null) return out;
        QuestManager qm = spm.getManagerIfPresent(player);
        if (qm == null) return out;
        for (Quest quest : qm.getAllQuests()) {
            if (!quest.isTriggered() || quest.isCompleted() || quest.isFailed()) continue;
            CompassTarget target = findTarget(quest.objectives);
            if (target == null) continue;
            net.minecraft.network.chat.Component title;
            try {
                title = quest.getDisplay().getTitle();
            } catch (RuntimeException e) {
                title = net.minecraft.network.chat.Component.literal(quest.getId().getPath());
            }
            out.add(new ActiveQuest(quest.getId(), title, target));
        }
        return out;
    }

    private static @Nullable CompassTarget findTarget(List<Objective> objectives) {
        for (Objective o : objectives) {
            if (o.isCompleted()) continue;
            try {
                if (o instanceof VisitStructureObjective) {
                    if (structureKey.get(o) instanceof ResourceKey<?> k) return new CompassTarget(CompassTarget.Kind.STRUCTURE, k.location());
                    if (structureTag.get(o) instanceof TagKey<?> t) return new CompassTarget(CompassTarget.Kind.STRUCTURE_TAG, t.location());
                } else if (o instanceof VisitBiomeObjective) {
                    if (biome.get(o) instanceof ResourceLocation id) return new CompassTarget(CompassTarget.Kind.BIOME, id);
                    if (biomeTag.get(o) instanceof TagKey<?> t) return new CompassTarget(CompassTarget.Kind.BIOME_TAG, t.location());
                }
            } catch (IllegalAccessException ignored) {
            }
            CompassTarget child = findTarget(o.getChildren());
            if (child != null) return child;
        }
        return null;
    }

    private static Field field(Class<?> c, String name) throws NoSuchFieldException {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    /** {"type": "guidingwind:guide", "target": "&lt;id or #tag&gt;", "target_type": "structure" | "biome"} */
    /**
     * QuestLog reward {@code guidingwind:unlock_tier}: opens a grimoire chapter up to a tier, e.g.
     * {"type": "guidingwind:unlock_tier", "unlock": "biomes:2"}. Chapters: structures, biomes, groups,
     * bestiary. Works in every tier mode (with mode QUESTS it is the only way).
     */
    public static final class UnlockTierReward extends Reward {
        private final com.repit.guidingwind.guide.Tiers.Chapter chapter;
        private final int tier;

        public UnlockTierReward(JsonObject json) {
            super(json);
            String raw = json.has("unlock") ? json.get("unlock").getAsString() : json.get("chapter").getAsString() + ":" + json.get("tier").getAsInt();
            int c = raw.indexOf(':');
            var ch = com.repit.guidingwind.guide.Tiers.Chapter.byKey(c > 0 ? raw.substring(0, c).trim() : raw.trim());
            if (ch == null) throw new IllegalArgumentException("Unknown Guiding Wind chapter in '" + raw + "' (structures, biomes, groups, bestiary)");
            this.chapter = ch;
            this.tier = c > 0 ? Integer.parseInt(raw.substring(c + 1).trim()) : com.repit.guidingwind.guide.Tiers.MAX;
        }

        @Override
        public void applyReward(ServerPlayer player) {
            com.repit.guidingwind.guide.Tiers.grant(player, chapter, tier);
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.guidingwind.tier_unlocked", tier,
                    net.minecraft.network.chat.Component.translatable("screen.guidingwind.tab." + chapter.key())), true);
            super.applyReward(player);
        }
    }

    public static final class GuideReward extends Reward {
        private final CompassTarget target;
        /** Who shows the way (optional): wind, a creature's id, a model, or a guide of a pack. */
        private final String guide;

        public GuideReward(JsonObject json) {
            super(json);
            String raw = json.get("target").getAsString();
            boolean isBiome = json.has("target_type") && "biome".equals(json.get("target_type").getAsString());
            boolean tag = raw.startsWith("#");
            ResourceLocation id = ResourceLocation.parse(tag ? raw.substring(1) : raw);
            CompassTarget.Kind kind = isBiome
                    ? (tag ? CompassTarget.Kind.BIOME_TAG : CompassTarget.Kind.BIOME)
                    : (tag ? CompassTarget.Kind.STRUCTURE_TAG : CompassTarget.Kind.STRUCTURE);
            this.target = new CompassTarget(kind, id);
            this.guide = json.has("guide") ? json.get("guide").getAsString() : "";
        }

        @Override
        public void applyReward(ServerPlayer player) {
            if (!guide.isEmpty()) GuidingWindApi.guideWith(player, guide);
            GuidingWindApi.searchAndGuide(player, target, GuidingWindApi.Source.QUEST);
            super.applyReward(player);
        }
    }

    private QuestlogCompat() {}
}
